package com.dealradar.server

import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.WhatsAppTokens
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.UserRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder

/** The Firebase user that belongs to a phone number, and whether this call created it. */
data class FirebaseAccount(val uid: String, val created: Boolean)

/** Finds or creates the Firebase user for a phone number, and mints a sign-in token for it. */
interface FirebaseAccounts {
    suspend fun findOrCreate(phone: String): FirebaseAccount
    suspend fun customToken(uid: String): String
}

/**
 * Uses the same Firebase user pool as the SMS sign-in, keyed by phone number: a person who signs in by SMS one day and by WhatsApp the next
 * is the same user with the same uid, so their records stay together. The number is stored on the Firebase user, so the ID token carries the
 * same `phone_number` claim as an SMS sign-in and the rest of the server needs no change.
 *
 * Minting a custom token needs the server's credentials to be able to sign: a service-account key does; on Cloud Run's default account
 * the account needs the "Service Account Token Creator" role on itself (docs/BACKEND.md).
 */
class AdminFirebaseAccounts(private val auth: FirebaseAuth) : FirebaseAccounts {
    override suspend fun findOrCreate(phone: String): FirebaseAccount = withContext(Dispatchers.IO) {
        try {
            FirebaseAccount(auth.getUserByPhoneNumber(phone).uid, created = false)
        } catch (e: FirebaseAuthException) {
            if (e.authErrorCode != AuthErrorCode.USER_NOT_FOUND) throw e
            try {
                FirebaseAccount(auth.createUser(UserRecord.CreateRequest().setPhoneNumber(phone)).uid, created = true)
            } catch (e2: FirebaseAuthException) {
                // someone signed in with this number a moment ago, so the user exists now
                if (e2.authErrorCode != AuthErrorCode.PHONE_NUMBER_ALREADY_EXISTS) throw e2
                FirebaseAccount(auth.getUserByPhoneNumber(phone).uid, created = false)
            }
        }
    }

    override suspend fun customToken(uid: String): String = withContext(Dispatchers.IO) { auth.createCustomToken(uid) }
}

/** An ID token (sent with every request), the refresh token that gets the next one, and how long the ID token lasts. */
data class IssuedTokens(val idToken: String, val refreshToken: String, val expiresInSeconds: Int)

/** Turns a custom token into the person's real Firebase session, and renews it. */
interface TokenExchange {
    /** Throws [IOException] when Firebase can't be reached or refuses the token. */
    suspend fun fromCustomToken(customToken: String): IssuedTokens

    /** Null when Firebase refuses the refresh token (revoked, expired, or the user was deleted); throws [IOException] when Firebase can't be reached. */
    suspend fun refresh(refreshToken: String): IssuedTokens?
}

/**
 * Firebase Authentication's public REST endpoints (`accounts:signInWithCustomToken` and the secure-token refresh), called by the server so
 * the app needs no Firebase code for this sign-in and the web API key stays on the server. [emulatorHost] (`host:port`) points them at the
 * local Auth emulator.
 */
class IdentityToolkitExchange(
    private val http: HttpPoster,
    private val apiKey: String,
    emulatorHost: String = "",
) : TokenExchange {
    private val identityBase = if (emulatorHost.isBlank()) "https://identitytoolkit.googleapis.com" else "http://$emulatorHost/identitytoolkit.googleapis.com"
    private val secureTokenBase = if (emulatorHost.isBlank()) "https://securetoken.googleapis.com" else "http://$emulatorHost/securetoken.googleapis.com"

    override suspend fun fromCustomToken(customToken: String): IssuedTokens {
        val body = buildJsonObject { put("token", customToken); put("returnSecureToken", true) }.toString()
        val r = http.post("$identityBase/v1/accounts:signInWithCustomToken?key=${enc(apiKey)}", mapOf("Content-Type" to "application/json"), body)
        if (r.status !in 200..299) throw IOException("Firebase refused the sign-in token (HTTP ${r.status})")
        val j = Json.parseToJsonElement(r.body).jsonObject
        return IssuedTokens(
            idToken = j.str("idToken"), refreshToken = j.str("refreshToken"),
            expiresInSeconds = j["expiresIn"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 3600,
        )
    }

    override suspend fun refresh(refreshToken: String): IssuedTokens? {
        val r = http.post(
            "$secureTokenBase/v1/token?key=${enc(apiKey)}", mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            "grant_type=refresh_token&refresh_token=${enc(refreshToken)}",
        )
        if (r.status in 400..499) return null
        if (r.status !in 200..299) throw IOException("Firebase could not refresh the sign-in (HTTP ${r.status})")
        val j = Json.parseToJsonElement(r.body).jsonObject
        return IssuedTokens(
            idToken = j.str("id_token"), refreshToken = j.str("refresh_token"),
            expiresInSeconds = j["expires_in"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 3600,
        )
    }

    private fun kotlinx.serialization.json.JsonObject.str(k: String): String =
        this[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: throw IOException("Firebase's answer had no $k")

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
}

/** What happened to a code the person typed in. */
sealed interface WhatsAppVerify {
    data class SignedIn(val tokens: WhatsAppTokens) : WhatsAppVerify
    data class Rejected(val check: CodeCheck) : WhatsAppVerify
}

/**
 * Sign-in with a code sent through WhatsApp: send the code, check it, then (and only then) find or create the person's Firebase user and
 * hand back a real Firebase session. Account detection is the lookup: a number with no Firebase user and no merchant or admin role is a
 * new account; anything else is a returning one.
 */
class WhatsAppSignIn(
    private val codes: WhatsAppCodes,
    private val accounts: FirebaseAccounts,
    private val exchange: TokenExchange,
    private val users: UserDirectory,
) {
    suspend fun send(phone: String): CodeSend = codes.send(phone)

    /** Throws [IOException] or a Firebase exception when the sign-in itself can't be completed after the code was right; the person asks for a new code. */
    suspend fun verify(phone: String, code: String): WhatsAppVerify {
        val check = codes.check(phone, code)
        if (check != CodeCheck.Ok) return WhatsAppVerify.Rejected(check)
        val account = accounts.findOrCreate(phone)
        val returning = !account.created || users.lookup(phone).role != Principal.Role.Consumer
        val t = exchange.fromCustomToken(accounts.customToken(account.uid))
        return WhatsAppVerify.SignedIn(WhatsAppTokens(t.idToken, t.refreshToken, t.expiresInSeconds, newAccount = !returning))
    }

    suspend fun refresh(refreshToken: String): IssuedTokens? = exchange.refresh(refreshToken)
}
