package com.dealradar.server

import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.Principal
import com.google.cloud.firestore.FieldValue
import com.google.cloud.firestore.Firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Firestore layout: one document per entity at `<collection>/<id>`, with the entity as JSON text in the `json` field and a server
 * `updatedAt` timestamp. The text stays readable in the console, and promoting fields later for native queries is easy.
 */
class FirestoreDocStore(private val db: Firestore) : DocStore {

    override suspend fun loadAll(): Map<String, String> = withContext(Dispatchers.IO) {
        buildMap {
            for (c in EngineDocs.collections) for (d in db.collection(c).get().get().documents) {
                d.getString("json")?.let { put("$c/${d.id}", it) }
            }
        }
    }

    override suspend fun commit(upserts: Map<String, String>, deletes: Collection<String>, atomic: Boolean) = withContext(Dispatchers.IO) {
        val total = upserts.size + deletes.size
        require(!atomic || total <= MAX_BATCH) { "$total changes do not fit one transaction" }
        val ops = upserts.map { Op(it.key, it.value) } + deletes.map { Op(it, null) }
        for (chunk in ops.chunked(MAX_BATCH)) {
            val batch = db.batch()
            for (op in chunk) {
                val ref = db.document(op.path)
                if (op.json == null) batch.delete(ref) else batch.set(ref, mapOf("json" to op.json, "updatedAt" to FieldValue.serverTimestamp()))
            }
            batch.commit().get()
        }
    }

    private class Op(val path: String, val json: String?)

    private companion object { const val MAX_BATCH = 450 }   // Firestore allows 500 writes per batch
}

/** `users/{phone}`: `{ role: "merchant" | "admin" | "consumer", merchantId: "m_..." }`. Edited by hand in the Firebase console. */
class FirestoreUserDirectory(private val db: Firestore) : UserDirectory {
    override suspend fun lookup(phone: String): UserRecord = withContext(Dispatchers.IO) {
        val doc = db.collection("users").document(phone).get().get()
        if (!doc.exists()) return@withContext UserRecord.CONSUMER
        val role = when (doc.getString("role")?.lowercase()) {
            "admin" -> Principal.Role.Admin
            "merchant" -> Principal.Role.Merchant
            else -> Principal.Role.Consumer
        }
        UserRecord(role, doc.getString("merchantId"))
    }
}
