package com.dealradar

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.VerificationStatus
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** Exercises the whole stack: typed Ktor client -> MockEngine routes -> backend rules -> JSON back. */
class ApiTests {
    private var clockNow: Instant = NOW
    private var token: String? = null
    private val conditions = NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0)
    private val backend = MockBackend({ clockNow }, config = TestAccounts.config)
    private val api = KtorDealRadarApi(mockHttpClient(backend, conditions)) { token }

    private suspend fun signIn(phone: String) { api.requestOtp(phone); token = api.verifyOtp(phone, MockBackend.DEMO_OTP).token }

    @Test fun feedIsPaginatedAndPublicOnly() = runTest {
        val all = mutableListOf<String>(); var cursor: String? = null; var pages = 0
        do { val p = api.feed("lahore", null, cursor, 8); all += p.offers.map { it.id }; cursor = p.nextCursor; pages++; assertEquals(NOW, p.serverTime) } while (cursor != null)
        assertTrue(pages > 1)
        assertEquals(all.size, all.toSet().size, "no duplicates across pages")
        for (id in all) assertTrue(OfferRules.isPublic(api.offer(id), NOW))
        assertFalse("o_karahi_feast" in all || "o_loft_flash" in all || "o_wrap_flagged" in all)
    }

    @Test fun unlaunchedCityHasNoOffers() = runTest { assertTrue(api.feed("karachi", null, null, 20).offers.isEmpty()) }

    @Test fun categoryFeedFilter() = runTest {
        assertTrue(api.feed("lahore", Category.Cafe, null, 50).offers.all { it.category == Category.Cafe })
    }

    @Test fun searchOverHttp() = runTest {
        val r = api.search(SearchRequest("karahi"))
        assertEquals("o_karahi_family", r.hits.first().offer.id)
    }

    @Test fun nonPublicOffersAreNotFetchableAndEndedIs410() = runTest {
        val draft = assertFailsWith<ApiException.Http> { api.offer("o_karahi_feast") }
        assertEquals(404, draft.status)
        val ended = assertFailsWith<ApiException.Http> { api.offer("o_karahi_ended") }
        assertEquals(410, ended.status); assertEquals("offer_ended", ended.error.code)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer("nope") }.status)
    }

    @Test fun offlineSurfacesAsTypedNetworkError() = runTest {
        conditions.offline = true
        assertTrue(assertFailsWith<ApiException> { api.feed("lahore", null, null, 5) }.isOffline)
        conditions.offline = false
        assertTrue(api.feed("lahore", null, null, 5).offers.isNotEmpty())
    }

    @Test fun reportsAreRateLimitedAndThreeFlagsPullAnOffer() = runTest {
        repeat(3) { api.report(OfferReport("o_brew_bogo", ReportReason.Expired)) }
        assertEquals(429, assertFailsWith<ApiException.Http> { api.report(OfferReport("o_brew_bogo", ReportReason.Expired)) }.status)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer("o_brew_bogo") }.status, "3 reports suspend the offer pending review")
        clockNow += 2.hours
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer("o_brew_bogo") }.status.also { }, "still hidden until reviewed")
    }

    @Test fun merchantFlowDraftSubmitApproveThenPublic() = runTest {
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        val input = OfferDraftInput(
            title = "Weekday lunch combo Rs 899", category = Category.Food, kind = DiscountKind.FixedPrice, fixedPriceRupees = 899, originalPriceRupees = 1300,
            conditions = listOf("Weekdays only"), steps = listOf("Show your code"), startsAt = NOW, expiresAt = NOW + 20.days, branchIds = listOf("b_karahi_g3"),
        )
        val draft = api.saveDraft(input)
        assertEquals(OfferState.Draft, draft.state)
        // a draft is invisible to the public
        token = null
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer(draft.id) }.status)
        assertFalse(api.search(SearchRequest("lunch combo")).hits.any { it.offer.id == draft.id })
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        val submitted = api.submitOffer(draft.id)
        assertEquals(OfferState.Submitted, submitted.state); assertEquals(VerificationStatus.Pending, submitted.source.verification)
        token = null
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer(draft.id) }.status, "submitted is still not public")
        // merchants can't self-approve
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminReview(draft.id, ReviewDecision.Approve, "") }.status)
        signIn(TestAccounts.ADMIN_PHONE)
        assertTrue(api.adminQueue().any { it.id == draft.id })
        val approved = api.adminReview(draft.id, ReviewDecision.Approve, "Looks good")
        assertEquals(OfferState.Active, approved.state)
        assertEquals(VerificationStatus.Verified, approved.source.verification)
        token = null
        assertEquals(draft.id, api.offer(draft.id).id)
    }

    @Test fun submitRunsServerSideValidation() = runTest {
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        val bad = api.saveDraft(OfferDraftInput(title = "70% off", kind = DiscountKind.Percent, percent = 70, startsAt = NOW, expiresAt = NOW + 5.days))
        val e = assertFailsWith<ApiException.Http> { api.submitOffer(bad.id) }
        assertEquals(422, e.status)
    }

    @Test fun editingALiveOfferSendsItBackToDraft() = runTest {
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        val live = api.merchantOffers().first { it.id == "o_karahi_family" }
        assertEquals(OfferState.Active, live.state)
        api.saveDraft(OfferDraftInput(id = live.id, title = live.title + " (new terms)", kind = DiscountKind.Percent, percent = 30, originalPriceRupees = 3200,
            conditions = live.terms.conditions, steps = live.terms.redemptionSteps, startsAt = live.startsAt, expiresAt = live.expiresAt, branchIds = live.branchIds))
        token = null
        assertEquals(404, assertFailsWith<ApiException.Http> { api.offer("o_karahi_family") }.status, "edited offers leave public view until re-approved")
    }

    @Test fun merchantsCannotTouchOthersOffers() = runTest {
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.submitOffer("o_brew_bogo") }.status)
        assertTrue(api.merchantOffers().all { it.merchantId == "m_karahi" })
    }

    @Test fun anonymousCannotRedeem() = runTest {
        assertEquals(401, assertFailsWith<ApiException.Http> { api.requestRedemption("o_karahi_family", null) }.status)
    }

    @Test fun redemptionCodeIsSingleUseAndMerchantScoped() = runTest {
        signIn("+92 321 5550101")
        val r = api.requestRedemption("o_karahi_family", "b_karahi_g3")
        assertEquals(RedemptionStatus.Active, r.status)
        assertTrue(Regex("DR-[A-Z2-9]{4}-[A-Z2-9]{4}").matches(r.code), r.code)
        assertEquals(r.code, api.requestRedemption("o_karahi_family", null).code, "same user gets the same active code")
        assertEquals(r.expiresAt.coerceAtMost(NOW + 24.hours), r.expiresAt)

        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        val done = api.merchantRedeem(r.code.lowercase())
        assertEquals(RedemptionStatus.Redeemed, done.status)
        assertEquals(com.dealradar.domain.model.Money.rupees(960), done.savedAmount)   // 30% of Rs 3,200
        assertEquals(409, assertFailsWith<ApiException.Http> { api.merchantRedeem(r.code) }.status)
        assertEquals(RedemptionStatus.Redeemed, api.redemptionStatus(r.code).status)
        assertTrue(api.merchantStats().redemptions > 0)

        // another merchant's code is refused
        signIn("+92 321 5550101")
        val other = api.requestRedemption("o_brew_bogo", null)
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.merchantRedeem(other.code) }.status)
    }

    @Test fun codesExpireWithTheOffer() = runTest {
        signIn("+92 321 5550101")
        val r = api.requestRedemption("o_slice_combo", null)   // ends in ~2.4h
        clockNow += 3.hours
        assertEquals(RedemptionStatus.Expired, api.redemptionStatus(r.code).status)
    }

    @Test fun otpValidation() = runTest {
        assertEquals(422, assertFailsWith<ApiException.Http> { api.requestOtp("123") }.status)
        assertEquals(401, assertFailsWith<ApiException.Http> { api.verifyOtp("+92 321 5550101", "000000") }.status)
    }

    @Test fun compareReturnsVariantsPricesAndHistory() = runTest {
        val c = api.compare("p_nova", "v_nova_256_black")
        assertEquals("v_nova_256_black", c.variantId)
        assertTrue(c.prices.all { it.variantId == "v_nova_256_black" })
        assertTrue(c.history.size >= 90)
        assertEquals(3, c.product.variants.size)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.compare("nope", null) }.status)
    }

    @Test fun marketTickMovesPricesAndAppendsHistory() = runTest {
        val before = api.compare("p_nova", "v_nova_128_black")
        repeat(4) { api.devTick() }
        val after = api.compare("p_nova", "v_nova_128_black")
        assertTrue(after.history.size > before.history.size)
        assertTrue(before.prices.map { it.price } != after.prices.map { it.price })
        assertTrue(api.allLiveOffers().any { it.id.startsWith("o_flash") }, "a flash offer appears every second tick")
    }
}
