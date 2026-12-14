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
 * Firestore without deploying the server anywhere. It never includes campaigns, wallet money or sign-in accounts: those come from
 * [seedAds], a separate command, because they are made-up money and only belong on a staging project.
 */
object DemoSeeding {
    fun snapshot(): EngineSnapshot =
        BackendEngine({ Clock.System.now() }, SeedData.build(Clock.System.now()), EngineConfig.Production, ::randomId).snapshot()

    /**
     * The made-up sample boosts: eight funded campaigns on the sample merchants' offers, each with a made-up Rs 5,000 wallet credit behind it
     * (the in-app demo has the same ones). Built from the demo engine, so the figures are exactly the ones the rules tests cover.
     */
    fun adsSnapshot(): EngineSnapshot =
        BackendEngine({ Clock.System.now() }, SeedData.build(Clock.System.now()), EngineConfig.Production.copy(seedDemoCampaigns = true), ::randomId).snapshot()

    sealed interface AdsOutcome {
        /** The sample boosts were written. [skipped] sample campaigns were left out because their offer or merchant isn't in the database. */
        data class Seeded(val campaigns: Int, val merchants: Int, val skipped: Int, val documents: Int, val cashCredited: com.dealradar.domain.model.Money) : AdsOutcome

        /** The database has none of the sample offers, so there is nothing to boost: run the catalogue command first. */
        data class NoCatalogue(val offersInDatabase: Int) : AdsOutcome

        /** The database already holds campaigns or wallet entries, so nothing was written: this never mixes with real ads or money. */
        data class AdsExist(val documents: Int) : AdsOutcome
    }

    /**
     * Adds the sample boosts to a database that already holds the sample catalogue, once. A campaign is only written when its offer and
     * merchant are in the database (so an older or edited catalogue gets the ones that fit), and the wallet entries only for merchants that
     * got one. Everything goes in one atomic batch: all of it or none of it.
     */
    suspend fun seedAds(store: DocStore, snapshot: () -> EngineSnapshot = ::adsSnapshot): AdsOutcome {
        val existing = store.loadAll()
        val adDocs = existing.keys.count { k -> EngineDocs.AD_COLLECTIONS.any { k.startsWith("$it/") } }
        if (adDocs > 0) return AdsOutcome.AdsExist(adDocs)
        val full = snapshot()
        val keep = full.campaigns.filter { c ->
            "${EngineDocs.OFFERS}/${EngineDocs.safeId(c.offerId)}" in existing && "${EngineDocs.MERCHANTS}/${EngineDocs.safeId(c.merchantId)}" in existing
        }
        if (keep.isEmpty()) return AdsOutcome.NoCatalogue(existing.keys.count { it.startsWith("${EngineDocs.OFFERS}/") })
        val merchants = keep.map { it.merchantId }.toSet()
        val ledger = full.ledger.filter { it.merchantId in merchants }
        val docs = EngineDocs.encodeAds(keep, ledger)
        store.commit(docs, emptyList())
        val cash = com.dealradar.domain.model.Money(ledger.filter { it.entry.kind == com.dealradar.domain.model.LedgerKind.TopUp }.sumOf { it.entry.amount.minor })
        return AdsOutcome.Seeded(keep.size, merchants.size, full.campaigns.size - keep.size, docs.size, cash)
    }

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
