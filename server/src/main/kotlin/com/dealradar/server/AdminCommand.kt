package com.dealradar.server

import com.dealradar.domain.logic.PhoneNumbers
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The `users/{account}` documents, as the `set-admin` command sees them. An account is a phone number or a lower-case email address. */
interface UserRoleStore {
    /** The document's fields, or null when there is no document. */
    suspend fun read(account: String): Map<String, Any?>?

    /** Merges [fields] into the document, creating it if needed. Fields not named here are kept. */
    suspend fun merge(account: String, fields: Map<String, Any?>)
}

class FirestoreUserRoleStore(private val db: Firestore) : UserRoleStore {
    override suspend fun read(account: String): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val doc = db.collection("users").document(account).get().get()
        if (doc.exists()) doc.data else null
    }

    override suspend fun merge(account: String, fields: Map<String, Any?>) {
        withContext(Dispatchers.IO) { db.collection("users").document(account).set(fields, SetOptions.merge()).get() }
    }
}

/**
 * `set-admin`: makes a phone number or an email address an admin by writing `users/{account}` with `role = "admin"`, the same document you could
 * add by hand in the Firebase console, but with the value normalised for you (`03001234567` becomes `+923001234567`, the form Firebase reports
 * and the server looks up; an email is lower-cased). An email works for someone who signs in with Google or Apple.
 * It runs on your own computer with your own credentials, like `seed-demo`; the server never exposes anything that can do this.
 */
object AdminCommand {
    sealed interface Outcome {
        /** The document now says admin. [before] is the role it had (null: there was no document, or it had no role). */
        data class Set(val account: String, val before: String?) : Outcome

        /** Already an admin through a `users` document: nothing written. */
        data class AlreadyAdmin(val account: String) : Outcome

        /** That account is a merchant in `users`. Making it an admin would take its merchant access away, so it needs `--force`. */
        data class IsMerchant(val account: String, val merchantId: String?) : Outcome

        /** Not a Pakistani mobile number: nothing written. */
        data object InvalidNumber : Outcome

        /** Looked like an email address (it has an @) but is not a usable one: nothing written. */
        data object InvalidEmail : Outcome
    }

    suspend fun setAdmin(store: UserRoleStore, raw: String, force: Boolean = false): Outcome {
        val account = if (AccountKeys.isEmail(raw)) AccountKeys.email(raw) ?: return Outcome.InvalidEmail
        else PhoneNumbers.normalizePk(raw) ?: return Outcome.InvalidNumber
        val existing = store.read(account)
        val role = (existing?.get("role") as? String)?.trim()?.lowercase()
        if (role == "admin") return Outcome.AlreadyAdmin(account)
        if (role == "merchant" && !force) return Outcome.IsMerchant(account, existing?.get("merchantId") as? String)
        store.merge(account, mapOf("role" to "admin"))
        return Outcome.Set(account, role)
    }
}
