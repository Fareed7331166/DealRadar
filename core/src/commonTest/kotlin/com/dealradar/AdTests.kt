package com.dealradar

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.remote.SeedData
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.domain.logic.AdBilling
import com.dealradar.domain.logic.AdEngine
import com.dealradar.domain.logic.AdFill
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.AdPricing
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventIn
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.CampaignEnd
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.LedgerKind
import com.dealradar.domain.model.MILLI
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.TopUpRequest
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

// ---------------------------------------------------------------------------------------------------------------------
// Pure rules: placement, pricing, billing, selection
// ---------------------------------------------------------------------------------------------------------------------

class AdRulesTests {
    private val offers = SeedData.build(NOW).offers
    private fun offer(id: String) = offers.first { it.id == id }
    private fun rs(n: Long) = Money.rupees(n)

    private fun camp(
        id: String, merchant: String, offerId: String, model: BidModel = BidModel.Cpm, bid: Money = rs(200),
        budget: Money = rs(2000), daily: Money = rs(500), state: CampaignState = CampaignState.Active,
        spentToday: Long = 0, impressions: Int = 0, clicks: Int = 0, starts: Instant = NOW - 1.days, ends: Instant = NOW + 5.days,
    ): AdCampaign {
        val o = offer(offerId)
        return AdCampaign(
            id = id, merchantId = merchant, offerId = offerId, offerTitle = o.title, art = o.art, city = o.city, category = o.category,
            model = model, bid = bid, budget = budget, dailyCap = daily, startsAt = starts, endsAt = ends, state = state,
            spentTodayMilli = spentToday, spentDay = AdPolicy.dayKey(NOW), impressions = impressions, clicks = clicks, createdAt = NOW - 1.days,
        )
    }

    private fun req(placement: AdPlacement = AdPlacement.Home, exclude: Set<String> = emptySet(), max: Int = 2) =
        AdRequest(placement, "lahore", exclude = exclude, max = max)

    private fun pick(cs: List<AdCampaign>, r: AdRequest = req(), relevant: Set<String>? = null) =
        AdEngine.select(cs, { id -> offers.firstOrNull { it.id == id } }, relevant, r, NOW).map { it.campaign.id }

    // ---- placement -------------------------------------------------------------------------------------------------

    @Test fun anAdFollowsEverySecondSectionAndTheyTakeTheScreensAdsInOrder() {
        // sections are counted from 1; nothing after the first one, then one ad after the 2nd, 4th, 6th ...
        val after = (1..12).associateWith { AdPolicy.adIndexAfterSection(it, max = 5) }
        assertEquals(
            mapOf(1 to null, 2 to 0, 3 to null, 4 to 1, 5 to null, 6 to 2, 7 to null, 8 to 3, 9 to null, 10 to 4, 11 to null, 12 to null),
            after, "after every 2nd section, using the ads in order, and never more than the screen's limit",
        )
        assertEquals(null, AdPolicy.adIndexAfterSection(0, 5), "no sections, no ad")
        assertEquals(null, AdPolicy.adIndexAfterSection(-2, 5))
        assertEquals(null, AdPolicy.adIndexAfterSection(4, 1), "a limit of one ad is used up after the 2nd section")
        assertEquals(0, AdPolicy.adIndexAfterSection(2, 1))
        assertEquals(null, AdPolicy.adIndexAfterSection(2, 0), "a limit of zero means no ads")
        // however many sections a screen has, the number of ads is sections / 2, capped by the limit, and no position repeats
        for (n in 0..14) for (max in 0..6) {
            val used = (1..n).mapNotNull { AdPolicy.adIndexAfterSection(it, max) }
            assertEquals(minOf(n / AdPolicy.SECTIONS_PER_AD, max), used.size, "$n sections, limit $max")
            assertEquals(used.indices.toList(), used, "positions are 0, 1, 2 ... with no gaps or repeats")
        }
        assertEquals(2, AdPolicy.SECTIONS_PER_AD)
    }

    // ---- ad network (AdMob) fills only what merchants did not buy ---------------------------------------------------------------

    @Test fun merchantAdsAlwaysWinAndTheNetworkOnlyFillsWhatIsLeft() {
        // 2 merchant ads, network available and merchants loaded: positions 0,1 are merchants, 2,3,4 network, then nothing
        val fills = (0..6).map { AdPolicy.fill(it, merchantAdCount = 2, merchantsLoaded = true, networkAvailable = true) }
        assertEquals(
            listOf(AdFill.Merchant, AdFill.Merchant, AdFill.Network, AdFill.Network, AdFill.Network, AdFill.None, AdFill.None), fills,
            "merchant ads are never displaced, and the network is capped per screen",
        )
        assertEquals(3, AdPolicy.NETWORK_MAX_PER_SCREEN)
        // with no merchant ads at all the network fills the first three positions only: a screen is not wall-to-wall banners
        assertEquals(
            listOf(AdFill.Network, AdFill.Network, AdFill.Network, AdFill.None),
            (0..3).map { AdPolicy.fill(it, 0, merchantsLoaded = true, networkAvailable = true) },
        )
        // every merchant position is a merchant position whatever the network state is
        for (loaded in listOf(true, false)) for (net in listOf(true, false)) for (m in 0..5) for (i in 0 until m) {
            assertEquals(AdFill.Merchant, AdPolicy.fill(i, m, loaded, net), "position $i of $m merchant ads (loaded=$loaded, network=$net)")
        }
    }

    @Test fun theNetworkStaysOutUntilMerchantAdsHaveLoadedAndWhereThereIsNoNetwork() {
        // not loaded yet: a banner would be drawn and then replaced by a merchant ad a moment later, so wait
        assertEquals(AdFill.None, AdPolicy.fill(0, 0, merchantsLoaded = false, networkAvailable = true))
        assertEquals(AdFill.None, AdPolicy.fill(3, 2, merchantsLoaded = false, networkAvailable = true))
        // no network on this build (demo, desktop, a build with no AdMob unit): nothing fills the gaps
        assertEquals(AdFill.None, AdPolicy.fill(0, 0, merchantsLoaded = true, networkAvailable = false))
        assertEquals(AdFill.None, AdPolicy.fill(2, 2, merchantsLoaded = true, networkAvailable = false))
        // nonsense positions are empty, never a crash
        assertEquals(AdFill.None, AdPolicy.fill(-1, 0, merchantsLoaded = true, networkAvailable = true))
    }

    // ---- strips (every page but Home's cards and search): the Google banner first, a merchant ad as the fallback ----------------

    @Test fun stripsShowTheGoogleBannerFirstWhateverMerchantAdsExist() {
        // Google available and working: the first three strips are Google banners even when merchants have ads for them
        for (merchants in 0..5) {
            assertEquals(
                listOf(AdFill.Network, AdFill.Network, AdFill.Network),
                (0..2).map { AdPolicy.stripFill(it, merchants, networkAvailable = true, networkFailed = false) },
                "$merchants merchant ads must not displace the banner on a strip",
            )
        }
        // the per-screen cap still holds: a fourth strip is not a banner, and with no merchant ad it stays empty
        assertEquals(AdFill.None, AdPolicy.stripFill(3, 0, networkAvailable = true, networkFailed = false))
        assertEquals(AdFill.Merchant, AdPolicy.stripFill(3, 4, networkAvailable = true, networkFailed = false), "past the cap a merchant ad may still fill it")
    }

    @Test fun aStripFallsBackToTheMerchantAdAtTheSameIndexWhenGoogleHasNothing() {
        // no AdMob on this build (demo, desktop, no unit id): merchants fill the strips exactly as before
        assertEquals(
            listOf(AdFill.Merchant, AdFill.Merchant, AdFill.None),
            (0..2).map { AdPolicy.stripFill(it, 2, networkAvailable = false, networkFailed = false) },
        )
        // Google reported no fill for this strip: that strip (only) falls back
        assertEquals(AdFill.Merchant, AdPolicy.stripFill(1, 2, networkAvailable = true, networkFailed = true))
        assertEquals(AdFill.Network, AdPolicy.stripFill(0, 2, networkAvailable = true, networkFailed = false), "the other strip keeps its banner")
        // nothing from Google and no merchant ad: the strip is empty, never a crash or an "Ad" label over nothing
        assertEquals(AdFill.None, AdPolicy.stripFill(0, 0, networkAvailable = true, networkFailed = true))
        assertEquals(AdFill.None, AdPolicy.stripFill(0, 0, networkAvailable = false, networkFailed = false))
        assertEquals(AdFill.None, AdPolicy.stripFill(-1, 3, networkAvailable = true, networkFailed = false))
    }

    @Test fun twoStripsOnOnePageNeverShowTheSameMerchantAd() {
        // both strips fall back: strip N takes merchant ad N, so they differ
        val fills = (0..1).map { AdPolicy.stripFill(it, 2, networkAvailable = false, networkFailed = false) }
        assertEquals(listOf(AdFill.Merchant, AdFill.Merchant), fills)
        // a strip whose merchant index is past the ads it has gets nothing rather than repeating strip 0's ad
        assertEquals(AdFill.None, AdPolicy.stripFill(1, 1, networkAvailable = false, networkFailed = false))
    }

    @Test fun fillsListStopsAtTheFirstEmptyPosition() {
        assertEquals(listOf(AdFill.Merchant, AdFill.Network, AdFill.Network, AdFill.Network), AdPolicy.fills(4, 1, true, true))
        assertEquals(listOf(AdFill.Merchant, AdFill.Merchant), AdPolicy.fills(4, 2, true, false), "no network: just the merchant ads")
        assertEquals(emptyList(), AdPolicy.fills(4, 0, false, true), "nothing before merchants have loaded")
        assertEquals(emptyList(), AdPolicy.fills(0, 3, true, true), "zero positions, zero ads")
        // a search page with room for 4 ads and 3 merchant ads gets one network banner, not three
        assertEquals(listOf(AdFill.Merchant, AdFill.Merchant, AdFill.Merchant, AdFill.Network), AdPolicy.fills(AdPolicy.SEARCH_MAX, 3, true, true))
    }

    @Test fun homeCanCarryAnAdForEverySecondOfItsTenSections() {
        // Home's most sections: flash deals, hot for you, card discounts, price drops, five collections and near you
        val homeSections = 1 + 1 + 1 + 1 + 5 + 1
        val ads = (1..homeSections).mapNotNull { AdPolicy.adIndexAfterSection(it, AdPolicy.HOME_MAX) }
        assertEquals(homeSections / AdPolicy.SECTIONS_PER_AD, ads.size)
        assertEquals(AdPolicy.HOME_MAX, ads.size, "the limit is just enough for a full Home, so none of its pairs of sections goes without an ad")
    }

    @Test fun searchSlotsAreNeverFirstAndNeverInShortLists() {
        assertEquals(emptyList(), AdPolicy.searchSlots(0, 2))
        assertEquals(emptyList(), AdPolicy.searchSlots(2, 2), "fewer than 3 results: no ads")
        assertEquals(listOf(3), AdPolicy.searchSlots(3, 2))
        assertEquals(listOf(3), AdPolicy.searchSlots(7, 2), "second slot needs 8 organic results before it")
        assertEquals(listOf(3, 8), AdPolicy.searchSlots(8, 2))
        assertEquals(listOf(3, 8), AdPolicy.searchSlots(12, 4), "third slot needs 13 organic results before it")
        assertEquals(listOf(3, 8, 13), AdPolicy.searchSlots(13, 4))
        assertEquals(listOf(3, 8, 13, 18), AdPolicy.searchSlots(40, 9), "never more than the placement allows")
        assertEquals(AdPolicy.SEARCH_MAX, AdPolicy.searchSlots(40, 9).size)
        assertEquals(emptyList(), AdPolicy.searchSlots(40, 0))
        assertTrue(AdPolicy.searchSlots(40, 4).none { it == 0 }, "never first")
        assertTrue(AdPolicy.searchSlots(40, 4).zipWithNext().all { (a, b) -> b - a >= AdPolicy.SEARCH_EVERY }, "ads are never closer together than the spacing")
    }

    // ---- pricing ---------------------------------------------------------------------------------------------------

    @Test fun estimateIsPlainArithmetic() {
        val cpm = AdPricing.estimate(BidModel.Cpm, rs(250), rs(2000))
        assertEquals(8000, cpm.views); assertEquals(160, cpm.taps)   // Rs 2,000 / Rs 250 per 1,000 views; 2% tap rate
        val cpc = AdPricing.estimate(BidModel.Cpc, rs(15), rs(1500))
        assertEquals(100, cpc.taps); assertEquals(5000, cpc.views)
        assertEquals(0, AdPricing.estimate(BidModel.Cpm, Money.ZERO, rs(2000)).views)
    }

    @Test fun billingUnitsAreExactInMilliPaisa() {
        val cpm = camp("c1", "m_brew", "o_brew_bogo", BidModel.Cpm, rs(250))
        assertEquals(25_000, AdBilling.costMilli(cpm, AdEventType.Impression), "Rs 250 per 1,000 views = 25 paisa a view")
        assertEquals(0, AdBilling.costMilli(cpm, AdEventType.Click))
        val cpc = camp("c2", "m_technest", "o_tech_pods", BidModel.Cpc, rs(15))
        assertEquals(0, AdBilling.costMilli(cpc, AdEventType.Impression))
        assertEquals(1_500_000, AdBilling.costMilli(cpc, AdEventType.Click), "Rs 15 a tap = 1,500 paisa")
    }

    @Test fun validationCatchesEachProblemInOrder() {
        val live = offer("o_karahi_family")
        val ok = CampaignInput(live.id, BidModel.Cpm, rs(250), rs(2000), rs(500), 7)
        fun check(i: CampaignInput = ok, o: com.dealradar.domain.model.Offer? = live, balance: Money = rs(5000), forOffer: Boolean = false, total: Int = 0) =
            AdPricing.validate(i, o, "m_karahi", balance, NOW, forOffer, total).map { it.code }
        assertEquals(emptyList(), check())
        assertEquals(listOf("offer_not_yours"), check(o = offer("o_brew_bogo")), "someone else's offer")
        assertEquals(listOf("offer_not_yours"), check(o = null))
        assertEquals(listOf("offer_not_live"), check(o = offer("o_karahi_feast")), "a draft can't be boosted")
        assertEquals(listOf("offer_not_live"), check(o = offer("o_karahi_ended")))
        assertEquals(listOf("already_boosted"), check(forOffer = true))
        assertEquals(listOf("too_many_campaigns"), check(total = AdPricing.MAX_RUNNING_CAMPAIGNS))
        assertEquals(listOf("bad_days"), check(ok.copy(days = 0)))
        assertEquals(listOf("bad_days"), check(ok.copy(days = 31)))
        assertEquals(listOf("bad_bid"), check(ok.copy(bid = rs(99))))
        assertEquals(listOf("bad_bid"), check(ok.copy(model = BidModel.Cpc, bid = rs(250))), "250 is a fine CPM and far too high for a per-tap bid")
        assertEquals(listOf("bad_budget"), check(ok.copy(budget = rs(499))))
        assertEquals(listOf("bad_daily_cap"), check(ok.copy(dailyCap = rs(99))))
        assertEquals(listOf("bad_daily_cap"), check(ok.copy(dailyCap = rs(2001))), "daily limit can't exceed the budget")
        assertEquals(listOf("insufficient_funds"), check(balance = rs(1999)))
        assertTrue(AdPricing.validate(ok, live, "m_karahi", rs(1999), NOW, false, 0).first().message.contains("Rs 1"), "the message says how much to add")
    }

    // ---- selection ----------------------------------------------------------------------------------------------------

    @Test fun cpmAndCpcCompeteOnExpectedRevenuePerView() {
        val a = camp("a", "m_brew", "o_brew_bogo", BidModel.Cpm, rs(100))
        val cpcNew = camp("b", "m_technest", "o_tech_pods", BidModel.Cpc, rs(100))
        assertEquals(listOf("b", "a"), pick(listOf(a, cpcNew)), "an unproven Rs 100 tap bid assumes a 2% tap rate: far above Rs 100 per 1,000 views")
        val cpcBad = cpcNew.copy(impressions = 10_000, clicks = 0)
        assertEquals(listOf("a", "b"), pick(listOf(a, cpcBad)), "once the tap rate is known to be tiny, the CPC bid earns less")
    }

    @Test fun weakDealsEarnLessThanTheirBid() {
        val strong = offer("o_karahi_family"); val weak = offers.filter { OfferRules.isPublic(it, NOW) && it.id != strong.id }
            .minBy { DealScorer.score(it, NOW, null).total }
        assertTrue(DealScorer.score(strong, NOW, null).total > DealScorer.score(weak, NOW, null).total)
        val cs = listOf(camp("weak", "m_x", weak.id), camp("strong", "m_y", strong.id))
        assertEquals(listOf("strong", "weak"), pick(cs), "same bid: the better deal goes first")
    }

    @Test fun pacingStepsAsideAHeavilySpentCampaign() {
        val fresh = camp("fresh", "m_x", "o_brew_bogo")
        val spent = camp("spent", "m_y", "o_brew_bogo", spentToday = 450 * 100 * MILLI)
        assertEquals(listOf("fresh", "spent"), pick(listOf(spent, fresh)))
        val yesterday = spent.copy(spentDay = "2026-12-07")
        assertEquals(listOf("fresh", "spent"), pick(listOf(yesterday, fresh)), "yesterday's spend doesn't count today: now equal, so ties break by id")
    }

    @Test fun thingsThatMustNeverServe() {
        val base = camp("ok", "m_brew", "o_brew_bogo")
        assertEquals(listOf("ok"), pick(listOf(base)))
        assertEquals(emptyList(), pick(listOf(base.copy(state = CampaignState.Paused))))
        assertEquals(emptyList(), pick(listOf(base.copy(state = CampaignState.Ended))))
        assertEquals(emptyList(), pick(listOf(base.copy(startsAt = NOW + 1.hours))), "not started")
        assertEquals(emptyList(), pick(listOf(base.copy(endsAt = NOW))), "schedule over")
        assertEquals(emptyList(), pick(listOf(base), req(exclude = setOf("ok"))), "hidden or frequency-capped on this device")
        assertEquals(emptyList(), pick(listOf(base.copy(spentMilli = base.budgetMilli - 1))), "can't afford another view")
        assertEquals(emptyList(), pick(listOf(base.copy(spentTodayMilli = rs(500).minor * MILLI))), "daily limit reached")
        assertEquals(emptyList(), pick(listOf(base), req().copy(city = "karachi")), "other city")
        for (notLive in listOf("o_karahi_feast", "o_karahi_ended", "o_karahi_paused", "o_wrap_flagged"))
            assertEquals(emptyList(), pick(listOf(camp("x", "m_karahi", notLive))), "$notLive is not a public offer, so it can't be advertised")
    }

    @Test fun oneAdPerMerchantAndPlacementLimitsApply() {
        val cs = listOf(
            camp("brew1", "m_brew", "o_brew_bogo", bid = rs(300)), camp("brew2", "m_brew", "o_brew_cold", bid = rs(200)),
            camp("tech", "m_technest", "o_tech_pods"), camp("kulfa", "m_kulfa", "o_kulfa_falooda"),
            camp("slice", "m_slice", "o_slice_combo"), camp("smash", "m_smash", "o_smash_double"), camp("threads", "m_threads", "o_threads_lawn"),
        )
        val got = pick(cs, req(max = 9))
        assertEquals(AdPolicy.HOME_MAX, got.size, "six merchants are eligible but Home takes only its limit")
        assertEquals(1, got.count { it.startsWith("brew") }.coerceAtMost(1))
        assertEquals(got.size, got.map { id -> cs.first { it.id == id }.merchantId }.toSet().size, "never two ads from one merchant")
        assertEquals(1, pick(cs, req(max = 1)).size)
        assertEquals(emptyList(), pick(cs, req(max = 0)))
        assertEquals(AdPolicy.SEARCH_MAX, pick(cs, req(AdPlacement.Search, max = 9)).size, "max is capped by the placement")
    }

    @Test fun aBannerOffersTwoCandidatesSoAScreenCanSkipARepeat() {
        val cs = listOf(
            camp("brew", "m_brew", "o_brew_bogo"), camp("tech", "m_technest", "o_tech_pods"), camp("kulfa", "m_kulfa", "o_kulfa_falooda"),
            camp("slice", "m_slice", "o_slice_combo"), camp("smash", "m_smash", "o_smash_double"),
        )
        assertEquals(AdPolicy.BANNER_MAX, pick(cs, req(AdPlacement.Banner, max = 9)).size, "max is capped by the placement")
        assertEquals(1, pick(cs, req(AdPlacement.Banner, max = 1)).size)
        val top = pick(cs, req(AdPlacement.Banner, max = 9))
        val without = pick(cs, req(AdPlacement.Banner, max = 9, exclude = setOf(top.first())))
        assertEquals(AdPolicy.BANNER_MAX, without.size, "an excluded campaign is replaced by the next best one")
        assertTrue(top.first() !in without)
    }

    @Test fun searchAdsMustBeRelevant() {
        val cs = listOf(camp("brew", "m_brew", "o_brew_bogo"), camp("tech", "m_technest", "o_tech_pods"))
        assertEquals(listOf("tech"), pick(cs, req(AdPlacement.Search), relevant = setOf("o_tech_pods")))
        assertEquals(emptyList(), pick(cs, req(AdPlacement.Search), relevant = emptySet()), "no matching offer, no ad")
        assertEquals(2, pick(cs, req(AdPlacement.Home), relevant = null).size)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The whole stack: client -> routes -> ad server -> ledger
// ---------------------------------------------------------------------------------------------------------------------

class AdApiTests {
    private var clockNow: Instant = NOW
    private var token: String? = null
    private val backend = MockBackend({ clockNow }, config = TestAccounts.config)
    private val api = KtorDealRadarApi(mockHttpClient(backend, NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0))) { token }
    private var keys = 0

    private suspend fun signIn(phone: String) { api.requestOtp(phone); token = api.verifyOtp(phone, MockBackend.DEMO_OTP).token }
    private suspend fun asMerchant() = signIn(MockBackend.DEMO_MERCHANT_PHONE)
    private suspend fun asAdmin() = signIn(TestAccounts.ADMIN_PHONE)
    private fun rs(n: Long) = Money.rupees(n)

    private suspend fun fund(n: Long) = api.topUp(TopUpRequest(rs(n), PayMethod.Raast, "key-${keys++}"))
    private fun boost(offerId: String = "o_karahi_family", model: BidModel = BidModel.Cpm, bid: Money = rs(250), budget: Money = rs(2000), daily: Money = rs(500), days: Int = 7) =
        CampaignInput(offerId, model, bid, budget, daily, days)

    /** Search ads for "karahi" can only be the demo merchant's own boosts. */
    private suspend fun karahiAds() = api.decideAds(AdRequest(AdPlacement.Search, query = "karahi")).ads
    private fun events(device: String, vararg e: Pair<AdDecision, AdEventType>) = AdEventBatch(device, e.map { (d, t) -> AdEventIn(d.id, t) })

    // ---- delivery --------------------------------------------------------------------------------------------------------

    @Test fun homeShowsUpToItsLimitOfDistinctLiveAdsFromDifferentMerchants() = runTest {
        assertEquals(2, api.decideAds(AdRequest(AdPlacement.Home)).ads.size, "a request that names no limit gets the conservative default of two")
        val ads = api.decideAds(AdRequest(AdPlacement.Home, max = 9)).ads
        assertEquals(AdPolicy.HOME_MAX, ads.size, "eight demo campaigns are live, but the server never returns more than the placement allows")
        assertEquals(ads.size, ads.map { it.offer.merchantId }.toSet().size, "never two ads from one merchant")
        assertTrue(ads.all { OfferRules.isPublic(it.offer, NOW) })
        assertTrue(ads.all { it.id.isNotBlank() && it.campaignId.isNotBlank() })
        assertEquals(emptyList(), api.decideAds(AdRequest(AdPlacement.Home, city = "karachi")).ads, "no ads in unlaunched cities")
    }

    @Test fun bannerAdsAreContextFreeDistinctMerchantsAndBilledLikeAnyOther() = runTest {
        asAdmin()
        val before = api.adminRevenue()
        val ads = api.decideAds(AdRequest(AdPlacement.Banner, max = 9)).ads
        assertEquals(AdPolicy.BANNER_MAX, ads.size)
        assertEquals(ads.size, ads.map { it.offer.merchantId }.toSet().size, "never two ads from one merchant")
        assertTrue(ads.all { it.placement == AdPlacement.Banner && OfferRules.isPublic(it.offer, NOW) })
        assertEquals(emptyList(), api.decideAds(AdRequest(AdPlacement.Banner, city = "karachi")).ads, "no ads in unlaunched cities")
        val cpm = ads.firstOrNull { it.offer.id == "o_brew_bogo" || it.offer.id == "o_kulfa_falooda" } ?: error("expected a CPM campaign among the banner candidates")
        assertEquals(1, api.recordAdEvents(events("dev-banner", cpm to AdEventType.Impression)).accepted)
        assertEquals(before.impressions + 1, api.adminRevenue().impressions, "a banner view is metered by the same rules")
    }

    @Test fun searchAdsOnlyAppearWhenTheOfferMatchesTheSearch() = runTest {
        val falooda = api.decideAds(AdRequest(AdPlacement.Search, query = "falooda")).ads
        assertEquals(listOf("o_kulfa_falooda"), falooda.map { it.offer.id })
        assertEquals(emptyList(), api.decideAds(AdRequest(AdPlacement.Search, query = "zzqx")).ads)
        assertEquals(emptyList(), api.decideAds(AdRequest(AdPlacement.Search, query = "falooda", categories = setOf(Category.Fitness))).ads, "filters apply to ads too")
    }

    @Test fun hiddenOrCappedCampaignsAreNotReturned() = runTest {
        val first = api.decideAds(AdRequest(AdPlacement.Home)).ads
        val again = api.decideAds(AdRequest(AdPlacement.Home, exclude = first.map { it.campaignId }.toSet())).ads
        assertTrue(again.none { a -> first.any { it.campaignId == a.campaignId } })
    }

    // ---- metering -----------------------------------------------------------------------------------------------------------

    @Test fun anImpressionIsBilledOnceAndAppearsInTheRevenueReport() = runTest {
        asAdmin()
        val before = api.adminRevenue()
        val ad = api.decideAds(AdRequest(AdPlacement.Search, query = "falooda")).ads.single()   // Kulfa Corner, CPM Rs 180
        val r = api.recordAdEvents(events("dev-1", ad to AdEventType.Impression, ad to AdEventType.Impression))
        assertEquals(1, r.accepted); assertEquals(1, r.ignored, "the repeat is not billed")
        val after = api.adminRevenue()
        assertEquals(before.impressions + 1, after.impressions)
        assertEquals(before.adRevenue.minor + 18, after.adRevenue.minor, "Rs 180 per 1,000 views = 18 paisa a view")
        assertEquals(after.cashCollected.minor - after.adRevenue.minor, after.heldForMerchants.minor)
    }

    @Test fun aTapNeedsAViewAndIsBilledOnlyOnCpcCampaigns() = runTest {
        val cpc = api.decideAds(AdRequest(AdPlacement.Search, query = "soundpods")).ads.single()      // TechNest, CPC Rs 18
        assertEquals(0, api.recordAdEvents(events("dev-2", cpc to AdEventType.Click)).accepted, "a tap with no view is not valid")
        assertEquals(1, api.recordAdEvents(events("dev-2", cpc to AdEventType.Impression)).accepted)
        assertEquals(1, api.recordAdEvents(events("dev-2", cpc to AdEventType.Click)).accepted)
        assertEquals(0, api.recordAdEvents(events("dev-2", cpc to AdEventType.Click)).accepted, "one tap per ad shown")
        asAdmin()
        val tech = api.adminRevenue().merchants.first { it.merchantId == "m_technest" }
        assertEquals(1, tech.clicks); assertEquals(1, tech.impressions)
        assertTrue(tech.spend >= rs(18), "the CPC tap cost Rs 18")
    }

    @Test fun unknownAndExpiredTokensAreNeverBilled() = runTest {
        val ad = api.decideAds(AdRequest(AdPlacement.Search, query = "falooda")).ads.single()
        val bogus = ad.copy(id = "ad_nope")
        assertEquals(0, api.recordAdEvents(events("dev-3", bogus to AdEventType.Impression)).accepted)
        clockNow += (AdPolicy.DECISION_TTL_MINUTES + 1).minutes
        assertEquals(0, api.recordAdEvents(events("dev-3", ad to AdEventType.Impression)).accepted, "the token expired")
    }

    @Test fun oneDeviceCannotInflateAnAdvertisersBill() = runTest {
        suspend fun ad() = api.decideAds(AdRequest(AdPlacement.Search, query = "soundpods")).ads.single()   // TechNest: 40 hours left
        var billed = 0
        repeat(AdPolicy.SERVER_VIEWS_PER_DEVICE_CAMPAIGN_DAY + 4) {
            billed += api.recordAdEvents(events("dev-spam", ad() to AdEventType.Impression)).accepted
        }
        assertEquals(AdPolicy.SERVER_VIEWS_PER_DEVICE_CAMPAIGN_DAY, billed)
        clockNow += 1.days
        assertEquals(1, api.recordAdEvents(events("dev-spam", ad() to AdEventType.Impression)).accepted, "caps reset each Pakistan day")
    }

    @Test fun merchantsAreNeverBilledForTheirOwnTraffic() = runTest {
        asMerchant(); fund(3000); api.createCampaign(boost())
        val ad = karahiAds().single()
        assertEquals(0, api.recordAdEvents(events("dev-m", ad to AdEventType.Impression)).accepted, "the owner's own view is ignored")
        token = null
        val again = karahiAds().single()
        assertEquals(1, api.recordAdEvents(events("dev-m", again to AdEventType.Impression)).accepted, "an anonymous shopper's view counts")
    }

    // ---- wallet and campaigns ----------------------------------------------------------------------------------------------------

    @Test fun topUpsAreIdempotentAndRangeChecked() = runTest {
        asMerchant()
        assertEquals(rs(0), api.merchantWallet().balance)
        val key = "pay-abc"
        assertEquals(rs(1000), api.topUp(TopUpRequest(rs(1000), PayMethod.JazzCash, key)).balance)
        assertEquals(rs(1000), api.topUp(TopUpRequest(rs(1000), PayMethod.JazzCash, key)).balance, "the same payment reference credits once")
        assertEquals(1, api.merchantWallet().entries.count { it.kind == LedgerKind.TopUp })
        assertEquals(422, assertFailsWith<ApiException.Http> { api.topUp(TopUpRequest(rs(499), PayMethod.Raast, "k-low")) }.status)
        assertEquals(422, assertFailsWith<ApiException.Http> { api.topUp(TopUpRequest(rs(200_001), PayMethod.Raast, "k-high")) }.status)
        assertEquals(422, assertFailsWith<ApiException.Http> { api.topUp(TopUpRequest(rs(1000), PayMethod.Raast, " ")) }.status)
    }

    @Test fun walletAndCampaignEndpointsNeedAMerchant() = runTest {
        assertEquals(401, assertFailsWith<ApiException.Http> { api.merchantWallet() }.status)
        signIn("+92 321 5550123")
        assertEquals(403, assertFailsWith<ApiException.Http> { api.merchantCampaigns() }.status)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminRevenue() }.status)
        asMerchant()
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminRevenue() }.status, "merchants can't read platform revenue")
    }

    @Test fun creatingABoostReservesBudgetAndStoppingReturnsTheRest() = runTest {
        asMerchant(); fund(3000)
        val c = api.createCampaign(boost(budget = rs(2000)))
        assertEquals(CampaignState.Active, c.state)
        assertEquals(rs(1000), api.merchantWallet().balance, "the budget is held")
        val stopped = api.campaignAction(c.id, "stop")
        assertEquals(CampaignState.Ended, stopped.state); assertEquals(CampaignEnd.Stopped, stopped.ended)
        assertEquals(rs(3000), api.merchantWallet().balance, "nothing was spent, so everything comes back")
        assertEquals(409, assertFailsWith<ApiException.Http> { api.campaignAction(c.id, "stop") }.status)
    }

    @Test fun anUnderfundedBoostIsRefusedAndNothingIsHeld() = runTest {
        asMerchant(); fund(1000)
        val e = assertFailsWith<ApiException.Http> { api.createCampaign(boost(budget = rs(2000))) }
        assertEquals(402, e.status); assertEquals("insufficient_funds", e.error.code)
        assertEquals(rs(1000), api.merchantWallet().balance)
        assertTrue(api.merchantCampaigns().isEmpty())
    }

    @Test fun boostRulesAreEnforcedByTheServer() = runTest {
        asMerchant(); fund(20_000)
        assertEquals("offer_not_yours", assertFailsWith<ApiException.Http> { api.createCampaign(boost("o_brew_bogo")) }.error.code)
        assertEquals("offer_not_live", assertFailsWith<ApiException.Http> { api.createCampaign(boost("o_karahi_feast")) }.error.code)
        assertEquals("bad_bid", assertFailsWith<ApiException.Http> { api.createCampaign(boost(bid = rs(1))) }.error.code)
        api.createCampaign(boost("o_karahi_family"))
        assertEquals("already_boosted", assertFailsWith<ApiException.Http> { api.createCampaign(boost("o_karahi_family")) }.error.code)
        assertEquals(409, assertFailsWith<ApiException.Http> { api.createCampaign(boost("o_karahi_family")) }.status)
    }

    @Test fun pausedBoostsDoNotServeAndResumeWorks() = runTest {
        asMerchant(); fund(3000)
        val c = api.createCampaign(boost())
        assertEquals(1, karahiAds().size)
        assertEquals(CampaignState.Paused, api.campaignAction(c.id, "pause").state)
        assertEquals(0, karahiAds().size)
        assertEquals(409, assertFailsWith<ApiException.Http> { api.campaignAction(c.id, "pause") }.status)
        assertEquals(CampaignState.Active, api.campaignAction(c.id, "resume").state)
        assertEquals(1, karahiAds().size)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.campaignAction("cmp_nope", "pause") }.status)
    }

    @Test fun aCpcBoostEndsWhenItsBudgetIsUsedAndTheMoneyAddsUp() = runTest {
        asMerchant(); fund(3000)
        val c = api.createCampaign(boost(model = BidModel.Cpc, bid = rs(100), budget = rs(500), daily = rs(500)))   // five taps
        token = null
        repeat(5) { i ->
            val ad = karahiAds().single()
            api.recordAdEvents(events("tapper-$i", ad to AdEventType.Impression, ad to AdEventType.Click))
        }
        asMerchant()
        val done = api.merchantCampaigns().first { it.id == c.id }
        assertEquals(CampaignState.Ended, done.state); assertEquals(CampaignEnd.BudgetUsed, done.ended)
        assertEquals(5, done.clicks); assertEquals(rs(500), done.spent)
        assertEquals(rs(2500), api.merchantWallet().balance, "Rs 3,000 paid in, Rs 500 spent")
        token = null
        assertEquals(0, karahiAds().size, "an ended boost never serves again")
        asAdmin()
        val rep = api.adminRevenue()
        assertTrue(rep.adRevenue >= rs(500))
    }

    @Test fun theDailyLimitPausesDeliveryUntilTomorrow() = runTest {
        asMerchant(); fund(3000)
        api.createCampaign(boost("o_karahi_bogo", BidModel.Cpc, rs(50), rs(2000), rs(100)))      // two taps a day; the offer has 30 hours left
        token = null
        suspend fun platter() = api.decideAds(AdRequest(AdPlacement.Search, query = "naan platter")).ads
        repeat(2) { i -> val ad = platter().single(); api.recordAdEvents(events("d$i", ad to AdEventType.Impression, ad to AdEventType.Click)) }
        assertEquals(0, platter().size, "Rs 100 spent today = the daily limit")
        clockNow += 1.days
        assertEquals(1, platter().size, "a new Pakistan day, a fresh limit")
    }

    @Test fun whenTheOfferEndsTheBoostEndsAndTheBudgetComesBack() = runTest {
        asMerchant(); fund(3000)
        val c = api.createCampaign(boost(budget = rs(2000), days = 30))
        val offer = api.merchantOffers().first { it.id == "o_karahi_family" }
        assertTrue(c.endsAt <= offer.expiresAt, "a boost never outlives its offer")
        clockNow = offer.expiresAt + 1.minutes
        val after = api.merchantCampaigns().first { it.id == c.id }
        assertEquals(CampaignState.Ended, after.state)
        assertTrue(after.ended == CampaignEnd.OfferEnded || after.ended == CampaignEnd.ScheduleOver)
        assertEquals(rs(3000), api.merchantWallet().balance)
        token = null
        assertEquals(0, karahiAds().size)
    }

    @Test fun anOfferInReviewStopsServingButKeepsItsBoost() = runTest {
        asMerchant(); fund(3000)
        val c = api.createCampaign(boost(days = 3))
        val live = api.merchantOffers().first { it.id == "o_karahi_family" }
        api.saveDraft(OfferDraftInput(id = live.id, title = live.title + " (new terms)", kind = com.dealradar.domain.model.DiscountKind.Percent, percent = 30, originalPriceRupees = 3200,
            conditions = live.terms.conditions, steps = live.terms.redemptionSteps, startsAt = NOW, expiresAt = live.expiresAt, branchIds = live.branchIds))
        token = null
        assertEquals(0, karahiAds().size, "an edited offer is out of public view, and so is its ad")
        asMerchant()
        assertEquals(CampaignState.Active, api.merchantCampaigns().first { it.id == c.id }.state, "the boost is kept")
        api.submitOffer(live.id)
        asAdmin(); api.adminReview(live.id, ReviewDecision.Approve, "ok")
        token = null
        assertEquals(1, karahiAds().size, "back after re-approval")
    }

    @Test fun anAdForARemovedOfferStopsImmediately() = runTest {
        asMerchant(); fund(3000)
        api.createCampaign(boost())
        token = null
        assertEquals(1, karahiAds().size)
        repeat(3) { api.report(com.dealradar.domain.model.OfferReport("o_karahi_family", com.dealradar.domain.model.ReportReason.Misleading)) }
        assertEquals(0, karahiAds().size, "three reports pull the offer, and the ad with it")
    }

    // ---- accounting ------------------------------------------------------------------------------------------------------------

    @Test fun everyRupeeCollectedIsAccountedFor() = runTest {
        asMerchant(); fund(4000); fund(1000)
        api.createCampaign(boost(model = BidModel.Cpm, bid = rs(300), budget = rs(1000), daily = rs(1000)))
        api.createCampaign(boost("o_karahi_bogo", BidModel.Cpc, rs(20), rs(1500), rs(500)))
        token = null
        repeat(4) { i ->
            val ads = api.decideAds(AdRequest(AdPlacement.Search, query = "karahi", max = 2)).ads
            ads.forEach { api.recordAdEvents(events("acct-$i", it to AdEventType.Impression, it to AdEventType.Click)) }
        }
        asMerchant()
        val wallet = api.merchantWallet()
        val campaigns = api.merchantCampaigns()
        val paidIn = wallet.entries.filter { it.kind == LedgerKind.TopUp }.sumOf { it.amount.minor } * MILLI
        val accounted = wallet.balance.minor * MILLI + campaigns.filter { it.state != CampaignState.Ended }.sumOf { it.remainingMilli } + campaigns.sumOf { it.spentMilli }
        assertEquals(paidIn, accounted, "paid in = free balance + unspent budget + spend, exactly, in milli-paisa")
        assertTrue(campaigns.sumOf { it.spentMilli } > 0)
    }

    @Test fun simulatedTrafficRunsThroughTheRealMeteringPath() = runTest {
        asAdmin()
        val before = api.adminRevenue()
        api.devAdTraffic()
        val after = api.adminRevenue()
        assertTrue(after.impressions > before.impressions && after.adRevenue > before.adRevenue)
        assertTrue(after.clicks <= after.impressions)
        assertEquals(14, after.days.size)
        assertTrue(after.days.first { it.dayOffset == 0 }.revenue > Money.ZERO, "today's bar has revenue")
        assertTrue(after.cashCollected >= after.adRevenue)
        assertNotNull(after.ecpm); assertNotNull(after.ctrPercent)
        assertTrue(after.merchants.isNotEmpty() && after.merchants.zipWithNext().all { (a, b) -> a.spend >= b.spend }, "sorted by spend")
    }

    @Test fun adsNeverChangeOrganicResultsOrRadarScores() = runTest {
        val organic = api.search(com.dealradar.domain.logic.SearchRequest("falooda")).hits.map { it.offer.id }
        api.decideAds(AdRequest(AdPlacement.Search, query = "falooda"))
        assertEquals(organic, api.search(com.dealradar.domain.logic.SearchRequest("falooda")).hits.map { it.offer.id }, "asking for ads reorders nothing")
        asMerchant(); fund(3000)
        val before = api.offer("o_karahi_family")
        val scoreBefore = DealScorer.score(before, NOW, null).total
        api.createCampaign(boost())
        val after = api.offer("o_karahi_family")
        assertEquals(before, after, "boosting does not touch the offer")
        assertEquals(scoreBefore, DealScorer.score(after, NOW, null).total, "boosting does not touch the Radar Score")
        assertEquals(organic, api.search(com.dealradar.domain.logic.SearchRequest("falooda")).hits.map { it.offer.id })
    }
}
