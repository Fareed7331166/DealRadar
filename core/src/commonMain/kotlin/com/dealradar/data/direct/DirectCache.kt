package com.dealradar.data.direct

import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.AppJson
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * The last shared catalogue read from Firestore, kept on the phone with the change marker it was read at. A restart then costs ONE read (the
 * marker) instead of one read for every document, which matters because the free Firestore plan allows 50,000 reads a day for everybody, and
 * it lets the app start without a connection. Only the public catalogue is kept here: nothing an admin alone can read.
 */
interface DirectCache {
    class Cached(val stamp: String, val docs: Map<String, String>)

    suspend fun load(): Cached?
    suspend fun save(stamp: String, docs: Map<String, String>)
}

/** No cache: every start reads everything (used by tests and when there is no local database). */
object NoDirectCache : DirectCache {
    override suspend fun load(): DirectCache.Cached? = null
    override suspend fun save(stamp: String, docs: Map<String, String>) {}
}

/**
 * Stored in the phone's key/value table. The documents are split into pieces of about [CHUNK_CHARS], because Android cannot read back one
 * database row larger than about 2 MB. The whole save is one transaction, so an interrupted save leaves the old cache, never a mixture.
 */
class LocalDirectCache(private val store: LocalStore) : DirectCache {
    private val mapSer = MapSerializer(String.serializer(), String.serializer())

    override suspend fun load(): DirectCache.Cached? {
        try {
            val stamp = store.kvGet(STAMP)?.takeIf { it.isNotBlank() } ?: return null
            val n = store.kvGet(COUNT)?.toIntOrNull() ?: return null
            val docs = HashMap<String, String>()
            for (i in 0 until n) docs.putAll(AppJson.decodeFromString(mapSer, store.kvGet("$CHUNK$i") ?: return null))
            return DirectCache.Cached(stamp, docs)
        } catch (_: Exception) {
            return null       // a damaged cache is no cache: the app just reads Firestore again
        }
    }

    override suspend fun save(stamp: String, docs: Map<String, String>) {
        val chunks = ArrayList<Map<String, String>>()
        var current = LinkedHashMap<String, String>(); var size = 0
        for ((k, v) in docs) {
            if (size > 0 && size + v.length > CHUNK_CHARS) { chunks += current; current = LinkedHashMap(); size = 0 }
            current[k] = v; size += k.length + v.length
        }
        if (current.isNotEmpty()) chunks += current
        val before = store.kvGet(COUNT)?.toIntOrNull() ?: 0
        store.transaction {
            chunks.forEachIndexed { i, c -> store.kvPut("$CHUNK$i", AppJson.encodeToString(mapSer, c)) }
            for (i in chunks.size until before) store.kvRemove("$CHUNK$i")
            store.kvPut(COUNT, chunks.size.toString())
            store.kvPut(STAMP, stamp)
        }
    }

    private companion object {
        const val CHUNK_CHARS = 200_000
        const val STAMP = "direct.catalogue.stamp"
        const val COUNT = "direct.catalogue.chunks"
        const val CHUNK = "direct.catalogue.chunk."
    }
}
