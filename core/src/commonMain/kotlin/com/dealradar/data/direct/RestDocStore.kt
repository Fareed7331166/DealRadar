package com.dealradar.data.direct

import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.DocStore
import com.dealradar.data.remote.EngineDocs

/**
 * The shared catalogue in Firestore, reached straight from the app (no server). Only these collections are ever read or written here:
 *
 *  - [PUBLIC]: the catalogue every shopper sees. Anyone may read it; only an admin may write it (firebase/firestore.direct.rules).
 *  - [ADMIN_ONLY]: who owns which merchant and the admin activity log. Only an admin may read or write them.
 *
 * Everything else the engine keeps (codes, reports, ad metering, the wallet) stays in the phone's memory: it needs a server that can be
 * trusted, which this mode does not have (see docs/NO_SERVER.md).
 *
 * Every write also touches [META] so that other phones can tell with one cheap read that the catalogue changed.
 *
 * [token] returns the signed-in person's Firebase ID token (null when signed out); Firestore's security rules decide whether it may write.
 */
class RestDocStore(
    private val rest: FirestoreRest,
    private val token: suspend () -> String?,
    /** Whether to read [ADMIN_ONLY] too. Only an admin's phone asks: a shopper would just be refused, and a refused read still counts against the free quota. */
    private val adminData: () -> Boolean = { true },
) : DocStore {

    /** How many commits went through, so the caller can tell whether a request wrote anything. */
    var commits = 0
        private set

    override suspend fun loadAll(): Map<String, String> = loadPublic() + (if (token() != null && adminData()) loadAdminOnly() else emptyMap())

    /** The shared catalogue: what anyone may read, so no token is sent. */
    suspend fun loadPublic(): Map<String, String> {
        val out = HashMap<String, String>()
        for (c in PUBLIC) for (d in rest.list(c)) d.json?.let { out[d.path] = it }
        return out
    }

    /** Owners and the activity log: only an admin's token can read them; a refusal is not an error (it just means this person is not one). */
    suspend fun loadAdminOnly(): Map<String, String> {
        val out = HashMap<String, String>()
        val t = token() ?: return out
        for (c in ADMIN_ONLY) {
            try {
                for (d in rest.list(c, t)) d.json?.let { out[d.path] = it }
            } catch (e: FirestoreRestException) {
                if (e.status != 403 && e.status != 401) throw e
            }
        }
        return out
    }

    override suspend fun commit(upserts: Map<String, String>, deletes: Collection<String>, atomic: Boolean) {
        val ups = upserts.filterKeys { collectionOf(it) in WRITABLE }
        val dels = deletes.filter { collectionOf(it) in WRITABLE }
        if (ups.isEmpty() && dels.isEmpty()) return          // only things that are never stored here changed
        val t = token() ?: throw BackendError(401, "unauthenticated", "Sign in as an admin to change the catalogue.")
        val ops = ups.map { it.key to (it.value as String?) } + dels.map { it to null }
        val per = FirestoreRest.MAX_WRITES - 1                  // one slot in every commit is the meta document
        require(!atomic || ops.size <= per) { "${ops.size} changes do not fit one commit" }
        try {
            for (chunk in ops.chunked(per)) {
                rest.commit(
                    upserts = chunk.filter { it.second != null }.associate { it.first to it.second!! } + (META to "{}"),
                    deletes = chunk.filter { it.second == null }.map { it.first },
                    token = t,
                )
                commits++
            }
        } catch (e: FirestoreRestException) {
            throw when (e.status) {
                401, 403 -> BackendError(403, "forbidden", "Only an admin can change the catalogue. Check that your Google account has a users document with role admin and that the Firestore rules from docs/NO_SERVER.md are published.")
                0 -> BackendError(503, "storage_unavailable", "No connection to Firebase. Nothing was changed.")
                else -> BackendError(503, "storage_unavailable", "Firebase refused the change (${e.status}). Nothing was changed.")
            }
        }
    }

    companion object {
        val PUBLIC = listOf(EngineDocs.MERCHANTS, EngineDocs.BRANCHES, EngineDocs.PRODUCTS, EngineDocs.OFFERS, EngineDocs.SELLER_PRICES, EngineDocs.HISTORY)
        val ADMIN_ONLY = listOf(EngineDocs.OWNERS, EngineDocs.AUDIT)
        val WRITABLE = (PUBLIC + ADMIN_ONLY).toSet()

        /** A document whose last-change time tells every phone whether the catalogue changed. */
        const val META = "meta/catalog"

        private fun collectionOf(path: String) = path.substringBefore('/')
    }
}
