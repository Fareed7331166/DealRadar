package com.dealradar.server

import com.dealradar.data.remote.Principal
import com.google.cloud.firestore.Firestore
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * How a person's account is named on the server. A phone sign-in is named by the verified E.164 number; a Google or Apple sign-in by the
 * verified email address, lower-cased. Everything the server keeps per person (codes, reports, `users/{key}`, the admin log) uses this key.
 * The two are different accounts even for the same human: nothing links a phone number to an email address.
 */
object AccountKeys {
    /** The only Firebase sign-in providers whose email address is trusted as an identity (see [of]). */
    val EMAIL_PROVIDERS = setOf("google.com", "apple.com")

    private val EMAIL = Regex("^[^\\s@/]{1,64}@[^\\s@/]{1,190}\\.[^\\s@/]{2,63}$")

    /** A normalised email address, or null when it doesn't look like one. */
    fun email(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { it.length <= 254 && EMAIL.matches(it) }

    fun isEmail(key: String) = '@' in key

    /**
     * The account key for a checked Firebase token, or null when it proves nothing we accept. The email counts only when the provider is Google or
     * Apple AND that provider says it verified the address: an email/password sign-up could otherwise claim someone else's address, and an admin
     * listed by email would be handed to whoever typed it first.
     */
    fun of(phone: String?, email: String?, provider: String?, emailVerified: Boolean): String? {
        phone?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return if (provider in EMAIL_PROVIDERS && emailVerified) email(email) else null
    }
}

/**
 * Someone whose Firebase sign-in has been checked. [phone] is the verified E.164 number (null for Google and Apple sign-ins); [email], [provider]
 * (`google.com`, `apple.com`, `phone`, ...) and [emailVerified] come from the token. Use [account], never the raw fields, to decide who someone is.
 */
data class VerifiedUser(
    val uid: String,
    val phone: String?,
    val email: String? = null,
    val provider: String? = null,
    val emailVerified: Boolean = false,
) {
    /** The key this person's data is stored under; null when the sign-in is not one we accept (see [AccountKeys.of]). */
    val account: String? get() = AccountKeys.of(phone, email, provider, emailVerified)
}

fun interface TokenVerifier {
    /** Null when the token is missing, forged, expired or issued for another project. */
    suspend fun verify(idToken: String): VerifiedUser?
}

/** Checks Firebase ID tokens with Google's own Admin SDK: signature, expiry, audience and issuer. */
class FirebaseTokenVerifier(private val auth: FirebaseAuth) : TokenVerifier {
    override suspend fun verify(idToken: String): VerifiedUser? = withContext(Dispatchers.IO) {
        try {
            val t = auth.verifyIdToken(idToken)
            val provider = (t.claims["firebase"] as? Map<*, *>)?.get("sign_in_provider") as? String
            VerifiedUser(t.uid, t.claims["phone_number"] as? String, t.email, provider, t.isEmailVerified)
        } catch (e: FirebaseAuthException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Removes what the host itself keeps about a person, once the engine has erased its own records: their Firebase sign-in and their
 * `users/{account}` role document. Must be safe to repeat: if it failed halfway the app asks again.
 */
fun interface AccountEraser {
    suspend fun erase(uid: String, account: String)
}

class FirebaseAccountEraser(
    private val auth: FirebaseAuth,
    private val db: Firestore,
    /** Told after the person is gone, so a cached role for that account is dropped at once. */
    private val onErased: (account: String) -> Unit = {},
) : AccountEraser {
    override suspend fun erase(uid: String, account: String) = withContext(Dispatchers.IO) {
        db.collection("users").document(account).delete().get()
        try {
            auth.deleteUser(uid)
        } catch (e: FirebaseAuthException) {
            if (e.authErrorCode != AuthErrorCode.USER_NOT_FOUND) throw e   // already gone (an earlier try got this far): fine
        }
        onErased(account)
    }
}

data class UserRecord(val role: Principal.Role, val merchantId: String? = null) {
    companion object { val CONSUMER = UserRecord(Principal.Role.Consumer) }
}

/**
 * Who is a merchant or an admin. Sign-in proves an account (a phone number, or a verified Google or Apple email: see [AccountKeys]); this decides
 * what that account may do. Stored server-side only (`users/{account}` documents that clients cannot read or write), so nobody can promote themselves.
 */
fun interface UserDirectory {
    suspend fun lookup(account: String): UserRecord
}

class StaticUserDirectory(private val users: Map<String, UserRecord> = emptyMap()) : UserDirectory {
    override suspend fun lookup(account: String) = users[account] ?: UserRecord.CONSUMER
}

/**
 * Wraps a directory: [adminAccounts] (phone numbers, and lower-case email addresses) are always admins, results are cached briefly, and a merchant
 * id that names no merchant is ignored. [ownerOf] is the last resort for an account that the directory knows nothing about: merchants an admin
 * created in the app are registered with the engine, not in the directory. It is deliberately not cached, so a new merchant can sign in the moment
 * it is created.
 */
class ResolvedUsers(
    private val source: UserDirectory,
    adminAccounts: Set<String>,
    private val merchantExists: suspend (String) -> Boolean,
    private val ownerOf: suspend (String) -> String? = { null },
    private val ttlMs: Long = 60_000,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : UserDirectory {
    private val admins = adminAccounts.map { if (AccountKeys.isEmail(it)) it.trim().lowercase() else it.trim() }.toSet()
    private val cache = ConcurrentHashMap<String, Pair<Long, UserRecord>>()

    override suspend fun lookup(account: String): UserRecord {
        if (account in admins) return UserRecord(Principal.Role.Admin)
        val rec = fromDirectory(account)
        if (rec.role == Principal.Role.Consumer) ownerOf(account)?.let { return UserRecord(Principal.Role.Merchant, it) }
        return rec
    }

    private suspend fun fromDirectory(account: String): UserRecord {
        cache[account]?.let { (at, rec) -> if (nowMs() - at < ttlMs) return rec }
        var rec = source.lookup(account)
        if (rec.role == Principal.Role.Merchant && (rec.merchantId == null || !merchantExists(rec.merchantId!!))) rec = UserRecord.CONSUMER
        if (rec.role == Principal.Role.Anonymous) rec = UserRecord.CONSUMER
        cache[account] = nowMs() to rec
        return rec
    }

    fun forget(account: String) { cache.remove(account) }
}
