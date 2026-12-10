package com.dealradar.server

import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.EngineSnapshot
import com.dealradar.data.remote.SeedData
import kotlinx.datetime.Clock

/**
 * Puts the made-up Lahore sample catalogue (merchants, branches, products, offers, seller prices and price history) into an empty
 * database, once. It is what `SEED_DEMO_DATA=true` does at server start, also available as a one-off command
 * (`dealradar-server seed-demo`, or `./gradlew :server:run --args=seed-demo`) so it can run from your own computer against your
 * Firestore without deploying the server anywhere. It never includes campaigns, wallet money or sign-in numbers.
 */
object DemoSeeding {
    fun snapshot(): EngineSnapshot =
        BackendEngine({ Clock.System.now() }, SeedData.build(Clock.System.now()), EngineConfig.Production, ::randomId).snapshot()

    sealed interface Outcome {
        /** The sample catalogue was written: how many documents went into each collection. */
        data class Seeded(val perCollection: Map<String, Int>) : Outcome { val total: Int get() = perCollection.values.sum() }

        /** The database already holds catalogue documents, so nothing was written: this never overwrites or mixes with real data. */
        data class NotEmpty(val documents: Int) : Outcome
    }

    suspend fun seed(store: DocStore, snapshot: () -> EngineSnapshot = ::snapshot): Outcome {
        val existing = store.loadAll()
        if (existing.isNotEmpty()) return Outcome.NotEmpty(existing.size)
        val docs = EngineDocs.encode(snapshot())
        store.commit(docs, emptyList(), atomic = false)
        return Outcome.Seeded(docs.keys.groupingBy { it.substringBefore('/') }.eachCount().toSortedMap())
    }
}
