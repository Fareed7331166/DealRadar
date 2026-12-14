package com.dealradar.server

import com.dealradar.data.remote.Principal
import com.google.cloud.firestore.Firestore
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Someone whose Firebase sign-in has been checked. [phone] is the verified E.164 number; null for sign-in methods without one. */
data class VerifiedUser(val uid: String, val phone: String?)

fun interface TokenVerifier {
    /** Null when the token is missing, forged, expired or issued for another project. */
    suspend fun verify(idToken: String): VerifiedUser?
}

/** Checks Firebase ID tokens with Google's own Admin SDK: signature, expiry, audience and issuer. */
class FirebaseTokenVerifier(private val auth: FirebaseAuth) : TokenVerifier {
    override suspend fun verify(idToken: String): VerifiedUser? = withContext(Dispatchers.IO) {
        try {
            val t = auth.verifyIdToken(idToken)
            VerifiedUser(t.uid, t.claims["phone_number"] as? String)
        } catch (e: FirebaseAuthException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Removes what the host itself keeps about a person, once the engine has erased its own records: their Firebase sign-in and their
 * `users/{phone}` role document. Must be safe to repeat: if it failed halfway the app asks again.
 */
fun interface AccountEraser {
    suspend fun erase(uid: String, phone: String)
}

class FirebaseAccountEraser(
    private val auth: FirebaseAuth,
    private val db: Firestore,
    /** Told after the person is gone, so a cached role for that phone is dropped at once. */
    private val onErased: (phone: String) -> Unit = {},
) : AccountEraser {
    override suspend fun erase(uid: String, phone: String) = withContext(Dispatchers.IO) {
        db.collection("users").document(phone).delete().get()
        try {
            auth.deleteUser(uid)
        } catch (e: FirebaseAuthException) {
            if (e.authErrorCode != AuthErrorCode.USER_NOT_FOUND) throw e   // already gone (an earlier try got this far): fine
        }
        onErased(phone)
    }
}

data class UserRecord(val role: Principal.Role, val merchantId: String? = null) {
    companion object { val CONSUMER = UserRecord(Principal.Role.Consumer) }
}

/**
 * Who is a merchant or an admin. Sign-in proves a phone number; this decides what that number may do. Stored server-side only
 * (`users/{phone}` documents that clients cannot read or write), so nobody can promote themselves.
 */
fun interface UserDirectory {
    suspend fun lookup(phone: String): UserRecord
}

class StaticUserDirectory(private val users: Map<String, UserRecord> = emptyMap()) : UserDirectory {
    override suspend fun lookup(phone: String) = users[phone] ?: UserRecord.CONSUMER
}

/**
 * Wraps a directory: [adminPhones] are always admins, results are cached briefly, and a merchant id that names no merchant is ignored.
 * [ownerOf] is the last resort for a phone that the directory knows nothing about: merchants an admin created in the app are registered
 * with the engine, not in the directory. It is deliberately not cached, so a new merchant can sign in the moment it is created.
 */
class ResolvedUsers(
    private val source: UserDirectory,
    private val adminPhones: Set<String>,
    private val merchantExists: suspend (String) -> Boolean,
    private val ownerOf: suspend (String) -> String? = { null },
    private val ttlMs: Long = 60_000,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : UserDirectory {
    private val cache = ConcurrentHashMap<String, Pair<Long, UserRecord>>()

    override suspend fun lookup(phone: String): UserRecord {
        if (phone in adminPhones) return UserRecord(Principal.Role.Admin)
        val rec = fromDirectory(phone)
        if (rec.role == Principal.Role.Consumer) ownerOf(phone)?.let { return UserRecord(Principal.Role.Merchant, it) }
        return rec
    }

    private suspend fun fromDirectory(phone: String): UserRecord {
        cache[phone]?.let { (at, rec) -> if (nowMs() - at < ttlMs) return rec }
        var rec = source.lookup(phone)
        if (rec.role == Principal.Role.Merchant && (rec.merchantId == null || !merchantExists(rec.merchantId!!))) rec = UserRecord.CONSUMER
        if (rec.role == Principal.Role.Anonymous) rec = UserRecord.CONSUMER
        cache[phone] = nowMs() to rec
        return rec
    }

    fun forget(phone: String) { cache.remove(phone) }
}
