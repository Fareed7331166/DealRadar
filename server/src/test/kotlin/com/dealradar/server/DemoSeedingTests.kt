package com.dealradar.server

import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.Money
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The one-off "put the sample catalogue into my Firestore" command (`seed-demo`), and the one that adds sample ads to it (`seed-demo-ads`). */
class DemoSeedingTests {

    @Test fun anEmptyDatabaseGetsTheSampleCatalogueAndNothingThatIsMoney() = kotlinx.coroutines.runBlocking {
        val store = InMemoryDocStore()
        val r = assertIs<DemoSeeding.Outcome.Seeded>(DemoSeeding.seed(store))
        assertEquals(store.docs.size, r.total, "the summary counts exactly what was written")
        for (c in listOf("merchants", "branches", "products", "offers", "sellerPrices", "priceHistory")) assertTrue((r.perCollection[c] ?: 0) > 0, "some documents in $c")
        for (c in listOf("campaigns", "ledger", "topUpKeys", "adDays", "redemptions", "merchantOwners", "audit")) {
            assertFalse(store.docs.keys.any { it.startsWith("$c/") }, "no $c: the sample catalogue never includes wallets, ads, codes or sign-in numbers")
        }
        assertFalse(store.docs.values.any { Regex("""\+?92\d{10}""").containsMatchIn(it) }, "and no phone numbers")
    }

    @Test fun aDatabaseThatAlreadyHoldsCatalogueDataIsLeftExactlyAsItIs() = kotlinx.coroutines.runBlocking {
        val store = InMemoryDocStore(mapOf("merchants/m_real" to """{"id":"m_real"}"""))
        val before = store.docs.toMap(); val commits = store.commits
        val r = assertIs<DemoSeeding.Outcome.NotEmpty>(DemoSeeding.seed(store))
        assertEquals(1, r.documents)
        assertEquals(before, store.docs, "nothing was overwritten or added")
        assertEquals(commits, store.commits, "and nothing was even attempted")
    }

    @Test fun runningItTwiceSeedsOnceAndTheSecondRunRefuses() = kotlinx.coroutines.runBlocking {
        val store = InMemoryDocStore()
        val first = assertIs<DemoSeeding.Outcome.Seeded>(DemoSeeding.seed(store))
        val after = store.docs.toMap()
        val second = assertIs<DemoSeeding.Outcome.NotEmpty>(DemoSeeding.seed(store))
        assertEquals(first.total, second.documents)
        assertEquals(after, store.docs)
    }

    @Test fun aServerStartedOnTheSeededDatabaseServesTheProductsAndOffersWithoutSeedingItself() = testApplication {
        val store = InMemoryDocStore()
        DemoSeeding.seed(store)
        val h = Harness(store, seed = false).also { it.start() }
        application { dealRadarModule(h.deps) }
        val dir = client.api(null).directory("lahore")
        assertTrue(dir.products.isNotEmpty() && dir.merchants.isNotEmpty() && dir.branches.isNotEmpty(), "products, merchants and branches are served")
        assertTrue(client.api(null).feed("lahore", null, null, 50).offers.isNotEmpty(), "and live offers appear in the feed")
        h.stop()
    }
    // ---- the sample ads (`seed-demo-ads`) -----------------------------------------------------------------------------------

    private suspend fun seededCatalogue() = InMemoryDocStore().also { DemoSeeding.seed(it) }

    @Test fun theSampleAdsGoOntoTheSampleCatalogueAndLeaveEverythingThereExactlyAsItWas() = kotlinx.coroutines.runBlocking {
        val store = seededCatalogue()
        val before = store.docs.toMap()
        val r = assertIs<DemoSeeding.AdsOutcome.Seeded>(DemoSeeding.seedAds(store))
        assertEquals(8, r.campaigns); assertEquals(8, r.merchants); assertEquals(0, r.skipped)
        assertEquals(Money.rupees(8 * 5000L), r.cashCredited, "Rs 5,000 of made-up wallet money for each of the eight")
        assertEquals(8, store.docs.keys.count { it.startsWith("campaigns/") })
        assertEquals(16, store.docs.keys.count { it.startsWith("ledger/") }, "a credit and a reserve for each campaign")
        assertEquals(r.documents, store.docs.size - before.size, "the summary counts exactly what was added")
        assertTrue(before.all { (k, v) -> store.docs[k] == v }, "every catalogue document is untouched")
        for (c in listOf("topUpKeys", "adDays", "redemptions", "merchantOwners", "audit")) assertFalse(store.docs.keys.any { it.startsWith("$c/") }, "no $c")
        assertFalse(store.docs.values.any { Regex("""\+?92\d{10}""").containsMatchIn(it) }, "and no phone numbers")
    }

    @Test fun sampleAdsNeverMixWithExistingAdsOrWalletMoneyAndNeedTheCatalogue() = kotlinx.coroutines.runBlocking {
        val store = seededCatalogue()
        DemoSeeding.seedAds(store)
        val after = store.docs.toMap(); val commits = store.commits
        val again = assertIs<DemoSeeding.AdsOutcome.AdsExist>(DemoSeeding.seedAds(store))
        assertEquals(24, again.documents)
        assertEquals(after, store.docs, "the second run changes nothing"); assertEquals(commits, store.commits, "and attempts nothing")

        // one wallet entry from a real merchant is enough to refuse
        val real = seededCatalogue().also { it.docs["ledger/real-1"] = "{}" }
        assertEquals(DemoSeeding.AdsOutcome.AdsExist(1), DemoSeeding.seedAds(real))
        assertFalse(real.docs.keys.any { it.startsWith("campaigns/") })

        // an empty database has nothing to boost
        val empty = InMemoryDocStore()
        assertEquals(DemoSeeding.AdsOutcome.NoCatalogue(0), DemoSeeding.seedAds(empty))
        assertTrue(empty.docs.isEmpty() && empty.commits == 0)
    }

    @Test fun aCampaignWhoseOfferOrMerchantIsNotInTheDatabaseIsLeftOutAndSoIsItsWalletMoney() = kotlinx.coroutines.runBlocking {
        val store = seededCatalogue()
        store.docs.remove("offers/o_smash_double")        // an older catalogue without that offer
        store.docs.remove("merchants/m_fithub")           // a merchant someone deleted
        val r = assertIs<DemoSeeding.AdsOutcome.Seeded>(DemoSeeding.seedAds(store))
        assertEquals(6, r.campaigns); assertEquals(2, r.skipped)
        assertEquals(Money.rupees(6 * 5000L), r.cashCredited)
        val ads = store.docs.filterKeys { it.startsWith("campaigns/") || it.startsWith("ledger/") }.values.joinToString()
        assertFalse("m_smash" in ads || "m_fithub" in ads, "nothing for the two merchants that were left out")
    }

    @Test fun aServerStartedOnThoseDocumentsServesTheSampleAdsAndReportsTheMadeUpMoneyHonestly() = testApplication {
        val store = seededCatalogue()
        DemoSeeding.seedAds(store)
        val h = Harness(store, seed = false).also { it.start() }
        application { dealRadarModule(h.deps) }
        val shopper = client.api(SHOPPER)
        for (placement in AdPlacement.entries) {
            val ads = shopper.decideAds(AdRequest(placement, max = 9)).ads
            assertEquals(com.dealradar.domain.logic.AdPolicy.maxFor(placement), ads.size, "$placement is filled up to its limit")
            assertEquals(ads.size, ads.map { it.offer.merchantId }.toSet().size, "$placement: never two ads from one merchant")
            assertTrue(ads.all { it.offer.title.isNotBlank() })
        }
        val report = client.api(ADMIN).adminRevenue()
        assertEquals(Money.rupees(40_000), report.cashCollected, "the made-up wallet money shows as cash collected, so it can be told apart and removed")
        assertEquals(Money.ZERO, report.adRevenue, "nothing is earned until an ad is shown")
        assertEquals(8, report.activeCampaigns)
        h.stop()
    }
}
