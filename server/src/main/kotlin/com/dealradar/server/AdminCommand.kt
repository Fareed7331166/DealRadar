package com.dealradar.server

import com.dealradar.domain.logic.PhoneNumbers
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The `users/{phone}` documents, as the `set-admin` command sees them. */
interface UserRoleStore {
    /** The document's fields, or null when there is no document. */
    suspend fun read(phone: String): Map<String, Any?>?

    /** Merges [fields] into the document, creating it if needed. Fields not named here are kept. */
    suspend fun merge(phone: String, fields: Map<String, Any?>)
}

class FirestoreUserRoleStore(private val db: Firestore) : UserRoleStore {
    override suspend fun read(phone: String): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val doc = db.collection("users").document(phone).get().get()
        if (doc.exists()) doc.data else null
    }

    override suspend fun merge(phone: String, fields: Map<String, Any?>) {
        withContext(Dispatchers.IO) { db.collection("users").document(phone).set(fields, SetOptions.merge()).get() }
    }
}

/**
 * `set-admin`: makes a phone number an admin by writing `users/{phone}` with `role = "admin"`, the same document you could add by hand in the
 * Firebase console, but with the number normalised for you (`03001234567` becomes `+923001234567`, the form Firebase reports and the server looks up).
 * It runs on your own computer with your own credentials, like `seed-demo`; the server never exposes anything that can do this.
 */
object AdminCommand {
    sealed interface Outcome {
        /** The document now says admin. [before] is the role it had (null: there was no document, or it had no role). */
        data class Set(val phone: String, val before: String?) : Outcome

        /** Already an admin through a `users` document: nothing written. */
        data class AlreadyAdmin(val phone: String) : Outcome

        /** That number is a merchant in `users`. Making it an admin would take its merchant access away, so it needs `--force`. */
        data class IsMerchant(val phone: String, val merchantId: String?) : Outcome

        /** Not a Pakistani mobile number: nothing written. */
        data object InvalidNumber : Outcome
    }

    suspend fun setAdmin(store: UserRoleStore, rawPhone: String, force: Boolean = false): Outcome {
        val phone = PhoneNumbers.normalizePk(rawPhone) ?: return Outcome.InvalidNumber
        val existing = store.read(phone)
        val role = (existing?.get("role") as? String)?.trim()?.lowercase()
        if (role == "admin") return Outcome.AlreadyAdmin(phone)
        if (role == "merchant" && !force) return Outcome.IsMerchant(phone, existing?.get("merchantId") as? String)
        store.merge(phone, mapOf("role" to "admin"))
        return Outcome.Set(phone, role)
    }
}
