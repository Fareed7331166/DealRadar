package com.dealradar.server

import com.dealradar.domain.logic.AdPolicy
import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.Session
import com.dealradar.domain.model.AdEventIn
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.TopUpRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private fun rs(n: Long) = Money.rupees(n)

/**
 * The real routes, the real engine and the app's own API client (`KtorDealRadarApi`), talking over a test connection.
 * The database is in memory here; the emulator tests run the same flows against Firestore.
 */
class ContractTests {

    private inline fun status(e: () -> Unit): Int = assertFailsWith<ApiException.Http> { e() }.status

    @Test fun healthAndPublicCatalogueNeedNoSignIn() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        assertEquals("ok", client.get("/healthz").bodyAsText())
        val feed = client.api(null).feed("lahore", null, null, 20)
        assertTrue(feed.offers.isNotEmpty(), "seeded sample data is served")
        assertEquals("no-store", client.get("/v1/feed?city=lahore").headers["Cache-Control"])
        h.stop()
    }

    @Test fun protectedEndpointsRejectMissingForgedAndWrongRoleCallers() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        // no token, and a forged one: both are just "not signed in"
        assertEquals(401, status { client.api(null).merchantOffers() })
        assertEquals(401, status { com.dealradar.data.remote.KtorDealRadarApi(client, token = { "forged" }).merchantOffers() })
        // a signed-in shopper is not a merchant or an admin
        assertEquals(403, status { client.api(SHOPPER).merchantOffers() })
        assertEquals(403, status { client.api(SHOPPER).adminQueue() })
        assertEquals(403, status { client.api(MERCHANT).adminRevenue() })
        // the right roles get in
        assertTrue(client.api(MERCHANT).merchantOffers().isNotEmpty())
        client.api(ADMIN).adminQueue()
        client.api(ADMIN).adminRevenue()
        h.stop()
    }

    @Test fun sessionEndpointReportsTheRoleTheServerGrants() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        suspend fun session(phone: String) = client.api(phone).createSession()
        assertEquals("consumer", session(SHOPPER).role)
        session(MERCHANT).let { assertEquals("merchant", it.role); assertEquals("m_karahi", it.merchantId) }
        assertEquals("admin", session(ADMIN).role)
        assertEquals(401, client.post("/v1/auth/session").status.value)
        assertEquals(401, client.post("/v1/auth/session") { header("Authorization", "Bearer forged") }.status.value)
        h.stop()
    }

    @Test fun aMerchantIdThatNamesNoMerchantGrantsNothing() = testApplication {
        val h = Harness().also { it.start() }
        val ghost = ResolvedUsers(StaticUserDirectory(mapOf(MERCHANT to UserRecord(com.dealradar.data.remote.Principal.Role.Merchant, "m_nope"))), emptySet(), { false })
        application { dealRadarModule(ServerDeps(h.persistent, FakeVerifier, ghost)) }
        assertEquals("consumer", client.api(MERCHANT).createSession().role)
        h.stop()
    }

    @Test fun theDemoShortcutsDoNotExistOnARealServer() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        for (path in listOf("/v1/auth/otp", "/v1/auth/verify", "/v1/dev/tick", "/v1/dev/ad-traffic"))
            assertEquals(HttpStatusCode.NotFound, client.post(path) { setBody("{}") }.status, path)
        // and no pretend campaigns or wallet money were created at start
        assertEquals(emptyList(), client.api(MERCHANT).merchantCampaigns())
        assertEquals(0L, client.api(MERCHANT).merchantWallet().balance.minor)
        assertEquals(0L, client.api(ADMIN).adminRevenue().cashCollected.minor)
        h.stop()
    }

    @Test fun selfServeTopUpIsRefusedAndAdminCreditIsTheOnlyWayIn() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val merchant = client.api(MERCHANT)
        val refused = assertFailsWith<ApiException.Http> { merchant.topUp(TopUpRequest(rs(5000), PayMethod.Raast, "free-money")) }
        assertEquals(403, refused.status); assertEquals("payments_manual", refused.error.code)
        assertEquals(0L, merchant.merchantWallet().balance.minor)

        val credit = AdminCreditRequest("m_karahi", rs(5000), PayMethod.BankTransfer, "HBL-TRX-0001")
        assertEquals(403, status { merchant.adminCredit(credit) }, "a merchant can't credit themselves")
        assertEquals(403, status { client.api(SHOPPER).adminCredit(credit) })
        val admin = client.api(ADMIN)
        assertEquals(rs(5000), admin.adminCredit(credit).balance)
        assertEquals(rs(5000), admin.adminCredit(credit).balance, "the same payment reference credits once")
        assertEquals(rs(5000), merchant.merchantWallet().balance)
        assertEquals(404, status { admin.adminCredit(credit.copy(merchantId = "m_nobody", reference = "X")) })
        assertEquals(422, status { admin.adminCredit(credit.copy(reference = " ")) })
        h.stop()
    }

    @Test fun aWholeBoostLifecycleAccountsForEveryRupee() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val merchant = client.api(MERCHANT); val admin = client.api(ADMIN); val shopper = client.api(SHOPPER)
        assertEquals(402, status { merchant.createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7)) }, "no money, no boost")

        admin.adminCredit(AdminCreditRequest("m_karahi", rs(5000), PayMethod.Raast, "RAAST-7781"))
        val c = merchant.createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        assertEquals(rs(3000), merchant.merchantWallet().balance)

        // a shopper sees the ad and views it
        val ad = shopper.decideAds(AdRequest(AdPlacement.Search, query = "karahi")).ads.first { it.campaignId == c.id }
        val res = shopper.recordAdEvents(AdEventBatch("device-1", listOf(AdEventIn(ad.id, AdEventType.Impression))))
        assertEquals(1, res.accepted)
        // the merchant's own views are never billed
        val own = merchant.decideAds(AdRequest(AdPlacement.Search, query = "karahi")).ads.first { it.campaignId == c.id }
        assertEquals(0, merchant.recordAdEvents(AdEventBatch("device-2", listOf(AdEventIn(own.id, AdEventType.Impression)))).accepted)

        merchant.campaignAction(c.id, "stop")
        val report = admin.adminRevenue()
        val balance = merchant.merchantWallet().balance
        assertEquals(rs(5000), report.cashCollected)
        assertTrue(report.adRevenue.minor > 0, "the view was billed")
        assertEquals(report.cashCollected.minor, balance.minor + report.adRevenue.minor, "cash in = balance left + revenue earned")
        h.stop()
    }

    @Test fun manyFundedBoostsFillEveryAdSpotUpToItsLimitWithDifferentMerchants() = testApplication {
        // Six merchants each fund and start one boost on their own live offer: more campaigns than any placement shows.
        val owners = mapOf(
            "+923009000001" to ("m_brew" to "o_brew_bogo"), "+923009000002" to ("m_technest" to "o_tech_pods"),
            "+923009000003" to ("m_kulfa" to "o_kulfa_falooda"), "+923009000004" to ("m_slice" to "o_slice_combo"),
            "+923009000005" to ("m_smash" to "o_smash_double"),
        )
        val h = Harness(extraMerchants = owners.mapValues { it.value.first }).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN); val shopper = client.api(SHOPPER)
        admin.adminCredit(AdminCreditRequest("m_karahi", rs(5000), PayMethod.Raast, "R-0"))
        client.api(MERCHANT).createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        owners.entries.forEachIndexed { i, (phone, m) ->
            admin.adminCredit(AdminCreditRequest(m.first, rs(5000), PayMethod.Raast, "R-${i + 1}"))
            client.api(phone).createCampaign(CampaignInput(m.second, BidModel.Cpm, rs(200), rs(2000), rs(500), 7))
        }

        for (placement in AdPlacement.entries) {
            val limit = AdPolicy.maxFor(placement)
            val ads = shopper.decideAds(AdRequest(placement, max = 9)).ads
            assertTrue(limit < 6, "the test funds six campaigns, so every limit has to be below that")
            assertEquals(limit, ads.size, "$placement: six campaigns are live, the placement still stops at its limit")
            assertEquals(ads.size, ads.map { it.offer.merchantId }.toSet().size, "$placement: never two ads from one merchant")
        }
        // A screen with two strips takes the first two candidates; hiding one on the device (the app sends it as an exclusion) brings the next one in.
        val first = shopper.decideAds(AdRequest(AdPlacement.Banner, max = 9)).ads
        val without = shopper.decideAds(AdRequest(AdPlacement.Banner, exclude = setOf(first[0].campaignId), max = 9)).ads
        assertEquals(AdPolicy.BANNER_MAX, without.size, "another live campaign replaces the excluded one")
        assertTrue(first[0].campaignId !in without.map { it.campaignId })
        h.stop()
    }

    @Test fun reportsNeedSignInAndCountOncePerPersonPerOffer() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val r = OfferReport("o_brew_bogo", ReportReason.Misleading)
        assertEquals(401, status { client.api(null).report(r) })
        val before = client.api(null).offer("o_brew_bogo").flagCount
        repeat(3) { client.api(SHOPPER).report(r) }          // the same person three times...
        assertEquals(before + 1, client.api(null).offer("o_brew_bogo").flagCount)   // ...counts once
        client.api(SHOPPER_2).report(r)
        assertEquals(before + 2, client.api(null).offer("o_brew_bogo").flagCount)
        h.stop()
    }

    @Test fun oversizedAndGarbageRequestsAreRejectedCleanly() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        assertEquals(413, client.post("/v1/search") { setBody("x".repeat(70_000)) }.status.value)
        assertEquals(400, client.post("/v1/search") { setBody("{not json") }.status.value)
        assertEquals(400, client.get("/v1/feed?category=NotACategory").status.value)
        assertEquals(404, client.get("/v1/nothing/here").status.value)
        val err = AppJson.decodeFromString<com.dealradar.data.remote.ApiError>(client.get("/v1/nothing/here").bodyAsText())
        assertEquals("not_found", err.code)
        h.stop()
    }
}
