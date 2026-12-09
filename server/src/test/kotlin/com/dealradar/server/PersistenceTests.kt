package com.dealradar.server

import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.ApiCall
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.Principal
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventIn
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.RedemptionStatus
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private fun rs(n: Long) = Money.rupees(n)

/** What is in the database is what users were told, across restarts, outages and crashes. Runs against an in-memory store. */
class PersistenceTests {

    @Test fun changesAreSavedBeforeTheReplyAndSurviveARestart() = testApplication {
        val store = InMemoryDocStore()
        val first = Harness(store).also { it.start() }
        application { dealRadarModule(first.deps) }
        val admin = client.api(ADMIN); val merchant = client.api(MERCHANT); val shopper = client.api(SHOPPER)

        admin.adminCredit(AdminCreditRequest("m_karahi", rs(5000), PayMethod.BankTransfer, "REF-1"))
        val c = merchant.createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        val red = shopper.requestRedemption("o_karahi_family", null)
        merchant.merchantRedeem(red.code)
        // no waiting for a background flush: it is already in the database
        assertTrue(store.docs.keys.any { it.startsWith("campaigns/") })
        assertTrue(store.docs.keys.any { it.startsWith("ledger/") })
        assertTrue(store.docs.keys.any { it.startsWith("redemptions/") })

        // "restart": a brand-new engine over the same database
        val second = Harness(store).also { it.start() }
        val wallet = second.persistent.handle(call(MERCHANT, "GET", "merchant", "wallet"))!!
        assertTrue(wallet.body!!.contains("\"minor\":300000"), "balance 3,000 after a 2,000 reserve: ${wallet.body}")
        val camps = second.persistent.handle(call(MERCHANT, "GET", "merchant", "campaigns"))!!.body!!
        assertTrue(camps.contains(c.id))
        val status = second.persistent.handle(call(SHOPPER, "GET", "redemptions", red.code))!!.body!!
        assertTrue(status.contains(RedemptionStatus.Redeemed.name), "a used code stays used after a restart")
        // the same payment reference is still remembered, so a repeated bank slip can't be credited twice
        val again = second.persistent.handle(call(ADMIN, "POST", "admin", "wallet", "credits", body = """{"merchantId":"m_karahi","amount":{"minor":500000},"reference":"REF-1"}"""))!!
        assertEquals(200, again.status)
        assertTrue(second.persistent.handle(call(MERCHANT, "GET", "merchant", "wallet"))!!.body!!.contains("\"minor\":300000"))
        first.stop(); second.stop()
    }

    @Test fun aFailedDatabaseWriteRollsBackAndTheCallerIsToldNothingChanged() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN); val merchant = client.api(MERCHANT)
        admin.adminCredit(AdminCreditRequest("m_karahi", rs(1000), PayMethod.Raast, "A"))

        store.failNextCommit = true
        val e = assertFailsWith<ApiException.Http> { admin.adminCredit(AdminCreditRequest("m_karahi", rs(4000), PayMethod.Raast, "B")) }
        assertEquals(503, e.status); assertEquals("storage_unavailable", e.error.code)
        assertEquals(rs(1000), merchant.merchantWallet().balance, "memory was rolled back to what the database holds")
        // the retry of the same payment works, and credits exactly once
        assertEquals(rs(5000), admin.adminCredit(AdminCreditRequest("m_karahi", rs(4000), PayMethod.Raast, "B")).balance)
        h.stop()
    }

    @Test fun adMeteringIsWrittenInTheBackgroundAndOnShutdown() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store, flushMs = 40).also { it.start() }
        application { dealRadarModule(h.deps) }
        client.api(ADMIN).adminCredit(AdminCreditRequest("m_karahi", rs(5000), PayMethod.Raast, "R"))
        val c = client.api(MERCHANT).createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        val shopper = client.api(SHOPPER)
        val ad = shopper.decideAds(AdRequest(AdPlacement.Search, query = "karahi")).ads.first { it.campaignId == c.id }
        shopper.recordAdEvents(AdEventBatch("d", listOf(AdEventIn(ad.id, AdEventType.Impression))))
        val before = store.docs.getValue("campaigns/${c.id}")
        delay(400)
        assertNotEquals(before, store.docs.getValue("campaigns/${c.id}"), "the view was written without anyone asking")
        h.stop()
    }

    @Test fun anEmptyDatabaseWithoutSeedStartsEmptyAndNeverInventsMoney() = testApplication {
        val h = Harness(InMemoryDocStore(), seed = false).also { it.start() }
        application { dealRadarModule(h.deps) }
        assertTrue(client.api(null).feed("lahore", null, null, 20).offers.isEmpty())
        assertEquals(0L, client.api(ADMIN).adminRevenue().cashCollected.minor)
        h.stop()
    }

    @Test fun redemptionCodesDoNotRepeatAcrossRestartsOrInstances() = testApplication {
        val store = InMemoryDocStore()
        val codes = mutableSetOf<String>()
        repeat(3) { n ->
            val h = Harness(store).also { it.start() }
            application { if (n == 0) dealRadarModule(h.deps) }
            repeat(4) { i -> codes += h.persistent.handle(call("+9230011110${n}$i", "POST", "redemptions", body = """{"offerId":"o_brew_bogo"}"""))!!.body!!.substringAfter("\"code\":\"").substringBefore('"') }
            h.stop()
        }
        assertEquals(12, codes.size, "every code is different, and none overwrote an earlier person's")
    }

    @Test fun aCorruptDocumentStopsStartupWithAClearMessage() = testApplication {
        val store = InMemoryDocStore(mapOf("offers/o_bad" to "{this is not an offer"))
        val h = Harness(store, seed = false)
        val e = assertFailsWith<IllegalStateException> { h.start() }
        assertTrue(e.message!!.contains("could not be read"))
        h.scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test fun documentIdsAreSafeForFirestore() {
        assertEquals("o_brew_bogo", EngineDocs.safeId("o_brew_bogo"))
        assertEquals("DR-ABCD-EFGH", EngineDocs.safeId("DR-ABCD-EFGH"))
        for (bad in listOf("a/b", "..", ".", "__x__", "", "+92300|key", "کلید")) {
            val id = EngineDocs.safeId(bad)
            assertTrue(id.all { it.isLetterOrDigit() || it in "_-.|" } && '/' !in id && id != "." && id != ".." && !(id.startsWith("__") && id.endsWith("__")), "'$bad' -> '$id'")
        }
        assertNotEquals(EngineDocs.safeId("a/b"), EngineDocs.safeId("a_b"))
    }

    private fun call(phone: String, method: String, vararg path: String, body: String = "") = ApiCall(
        method, path.toList(), emptyMap(), body,
        when (phone) {
            ADMIN -> Principal(Principal.Role.Admin, phone)
            MERCHANT -> Principal(Principal.Role.Merchant, phone, "m_karahi")
            else -> Principal(Principal.Role.Consumer, phone)
        },
    )
}
