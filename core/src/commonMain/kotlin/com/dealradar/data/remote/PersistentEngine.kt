package com.dealradar.data.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A document database: path (`collection/id`) -> JSON text. Firestore in production, a map in tests. */
interface DocStore {
    suspend fun loadAll(): Map<String, String>

    /**
     * Applies the changes together or not at all. [atomic] = false is for the one-off first import, which may be larger than a
     * single database transaction allows and is split into several.
     *
     * A store may throw [BackendError] to refuse a change with a reason the caller should see (for example "only an admin may do that");
     * any other exception is reported as a temporary storage outage.
     */
    suspend fun commit(upserts: Map<String, String>, deletes: Collection<String>, atomic: Boolean = true)
}

class InMemoryDocStore(initial: Map<String, String> = emptyMap()) : DocStore {
    val docs = initial.toMutableMap()
    var failNextCommit = false
    var commits = 0
        private set

    override suspend fun loadAll() = docs.toMap()

    override suspend fun commit(upserts: Map<String, String>, deletes: Collection<String>, atomic: Boolean) {
        if (failNextCommit) { failNextCommit = false; error("simulated database outage") }
        commits++
        docs.putAll(upserts); deletes.forEach { docs.remove(it) }
    }
}

/**
 * Keeps the authoritative rules and state in memory ([BackendEngine]) and the database as the durable copy.
 *
 * - Every request runs under one lock, because the engine is not thread-safe.
 * - After a request that changes money, accounts, offers or codes, the changed documents are written BEFORE the reply goes out.
 *   If that write fails, memory is rolled back to what the database holds and the caller gets 503, so what the user was told
 *   always matches what is stored.
 * - Ad metering (views and taps) and reports are written within [flushIntervalMs] instead of per request. A crash can lose a
 *   couple of seconds of them: that under-bills (merchants are never over-charged) and loses no balance.
 *
 * This is a single-writer design: run exactly one instance (`--max-instances=1`). Two instances would each hold their own
 * copy and overwrite one another. docs/BACKEND.md explains what to change to scale out.
 *
 * The same class also runs inside the app in "no server" mode (docs/NO_SERVER.md), where the store is Firestore over REST and only the
 * shared catalogue is durable. [log] receives a message and an optional cause; the server routes it to its log, the app ignores it.
 */
class PersistentEngine(
    val engine: BackendEngine,
    private val store: DocStore,
    private val flushIntervalMs: Long = 2_000,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
    /** Which successful calls are saved to the database. The server saves them all; the app's no-server mode saves only an admin's. */
    private val persistWhen: (ApiCall) -> Boolean = { true },
) {
    private val lock = Mutex()
    private var committed: Map<String, String> = emptyMap()
    @Volatile private var dirty = false
    private var flusher: Job? = null

    /** Loads state from the database. If it is empty, [seed] (when given) is imported first. */
    suspend fun start(scope: CoroutineScope, seed: (() -> EngineSnapshot)? = null) = lock.withLock {
        val docs = store.loadAll()
        if (docs.isEmpty() && seed != null) {
            engine.restore(seed())
            val first = EngineDocs.encode(engine.snapshot())
            store.commit(first, emptyList(), atomic = false)
            committed = first
            log("Database was empty: imported ${first.size} sample documents.", null)
        } else {
            engine.restore(decode(docs))
            committed = EngineDocs.encode(engine.snapshot())
            log("Loaded ${docs.size} documents.", null)
        }
        if (flushIntervalMs > 0) flusher = scope.launch {
            while (isActive) {
                delay(flushIntervalMs)
                if (dirty) try { flushNow() } catch (e: Exception) { log("Background write failed; will retry.", e) }
            }
        }
    }

    /** For hosts that fill the engine themselves later (see [refreshCatalogue]): starts from what the engine holds now, reading nothing. */
    suspend fun startEmpty() = lock.withLock { committed = EngineDocs.encode(engine.snapshot()) }

    suspend fun stop() { flusher?.cancel(); runCatching { flushNow() }.onFailure { log("Final write failed.", it) } }

    suspend fun flushNow() = lock.withLock { flushLocked() }

    /** Runs [block] against the engine without persisting (for reads that need engine data, e.g. validating a merchant id). */
    suspend fun <T> read(block: (BackendEngine) -> T): T = lock.withLock { block(engine) }

    /**
     * Re-reads the database and replaces the shared catalogue in memory (merchants, branches, products, offers, prices, price history,
     * owners, audit), keeping everything that is only held in memory (codes, reports, ad metering, wallet). Used by the app's no-server mode
     * to pick up what an admin changed on another device.
     */
    suspend fun refreshCatalogue(): Map<String, String> = lock.withLock {
        val docs = store.loadAll()
        applyLocked(docs)
        docs
    }

    /** Replaces the shared catalogue with [docs] that the caller already has (read earlier, or kept on the phone). Same effect as [refreshCatalogue]. */
    suspend fun applyCatalogue(docs: Map<String, String>) = lock.withLock { applyLocked(docs) }

    private fun applyLocked(docs: Map<String, String>) {
        engine.restore(engine.snapshot().withCatalogueFrom(decode(docs)))
        committed = EngineDocs.encode(engine.snapshot())
        dirty = false
    }

    suspend fun handle(call: ApiCall): ApiReply? = lock.withLock {
        val reply = ApiRouter.route(engine, call)
        dirty = true   // even GETs: asking for a wallet or boost list settles boosts that have run out
        if (reply != null && reply.status < 400 && isDurable(call) && persistWhen(call)) {
            try {
                flushLocked()
            } catch (e: BackendError) {
                rollbackLocked()
                return@withLock ApiReply.error(e)
            } catch (e: Exception) {
                log("Database write failed; rolling back ${call.method} ${call.path.joinToString("/")}.", e)
                rollbackLocked()
                return@withLock ApiReply.error(BackendError(503, "storage_unavailable", "We couldn't save that just now. Nothing was changed. Please try again."))
            }
        }
        reply
    }

    private fun isDurable(call: ApiCall): Boolean = call.method != "GET" && call.path !in listOf(
        listOf("ads", "decide"), listOf("ads", "events"), listOf("reports"),
    )

    private suspend fun flushLocked() {
        val now = EngineDocs.encode(engine.snapshot())
        val upserts = now.filter { (k, v) -> committed[k] != v }
        val deletes = committed.keys - now.keys
        if (upserts.isNotEmpty() || deletes.isNotEmpty()) store.commit(upserts, deletes)
        committed = now
        dirty = false
    }

    private fun rollbackLocked() = engine.restore(decode(committed))

    private fun decode(docs: Map<String, String>) = try {
        EngineDocs.decode(docs)
    } catch (e: Exception) {
        throw IllegalStateException("A stored document could not be read (${e.message}). Fix or delete it in the Firestore console.", e)
    }
}
