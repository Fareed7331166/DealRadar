package com.dealradar.server

import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The one-off "put the sample catalogue into my Firestore" command (`seed-demo`). */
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
}
