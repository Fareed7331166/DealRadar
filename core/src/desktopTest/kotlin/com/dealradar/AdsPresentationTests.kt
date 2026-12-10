package com.dealradar

import com.dealradar.data.repo.AccountRepository
import com.dealradar.data.repo.AdsRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.AdPricing
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PayMethod
import com.dealradar.presentation.AdWalletViewModel
import com.dealradar.presentation.AdminRevenueViewModel
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.BoostViewModel
import com.dealradar.presentation.MerchantViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/** Ads on a "device": the real repositories and view-models over the in-process server. */
class AdsPresentationTests {
    private val limit = 60.seconds
    private fun rs(n: Long) = Money.rupees(n)
    private suspend fun Env.sync() { assertTrue(get<SyncCoordinator>().syncAll()) }

    // ---- the device side: hide, cap, queue --------------------------------------------------------------------------

    @Test fun hiddenAdsComeBackNeverAndUnhideResets() = runTest(timeout = limit) {
        val env = Env(); val ads = env.get<AdsRepository>()
        val first = ads.decide(AdPlacement.Home)
        assertEquals(AdPolicy.HOME_MAX, first.size)
        ads.hide(first[0].campaignId)
        assertTrue(ads.decide(AdPlacement.Home).none { it.campaignId == first[0].campaignId })
        ads.unhideAll()
        assertTrue(ads.decide(AdPlacement.Home).any { it.campaignId == first[0].campaignId })
    }

    @Test fun aCampaignIsCappedOnThisDeviceAfterItsDailyViewsAndResetsTomorrow() = runTest(timeout = limit) {
        val env = Env(); val ads = env.get<AdsRepository>()
        val target = ads.decide(AdPlacement.Home).first().campaignId
        repeat(AdPolicy.DEVICE_VIEWS_PER_CAMPAIGN_PER_DAY) {
            ads.recordView(ads.decide(AdPlacement.Home).first { it.campaignId == target })
        }
        assertTrue(target in ads.cappedIds())
        assertTrue(ads.decide(AdPlacement.Home).none { it.campaignId == target }, "enough is enough for today")
        env.now += 1.days; env.devNow += 1.days
        assertFalse(target in ads.cappedIds(), "the cap is per Pakistan day")
        assertTrue(ads.decide(AdPlacement.Home).isNotEmpty())
    }

    @Test fun eventsQueueOfflineAndAreSentOnceWhenBackOnline() = runTest(timeout = limit) {
        val env = Env(); val ads = env.get<AdsRepository>(); val merchantRepo = env.get<MerchantRepository>()
        val ad = ads.decide(AdPlacement.Search, "falooda").single()
        env.conditions.offline = true
        ads.recordView(ad)
        assertEquals(1, ads.pendingEvents(), "kept while offline")
        env.conditions.offline = false
        merchantRepo.signInDemoAdmin()
        val before = merchantRepo.revenue().impressions
        ads.flush()
        assertEquals(0, ads.pendingEvents())
        assertEquals(before + 1, merchantRepo.revenue().impressions, "billed once, after reconnecting")
        ads.flush()
        assertEquals(before + 1, merchantRepo.revenue().impressions, "flushing an empty queue sends nothing")
    }

    @Test fun adsFailQuietlyOffline() = runTest(timeout = limit) {
        val env = Env(); env.conditions.offline = true
        assertEquals(emptyList(), env.get<AdsRepository>().decide(AdPlacement.Home))
    }

    @Test fun deletingMyDataClearsAdState() = runTest(timeout = limit) {
        val env = Env(); val ads = env.get<AdsRepository>()
        val ad = ads.decide(AdPlacement.Home).first()
        ads.hide(ad.campaignId)
        env.conditions.offline = true; ads.recordView(ad)
        assertTrue(ads.hiddenIds().isNotEmpty() && ads.pendingEvents() == 1)
        env.get<AccountRepository>().deleteAllData()
        assertTrue(ads.hiddenIds().isEmpty() && ads.pendingEvents() == 0 && ads.cappedIds().isEmpty())
    }

    // ---- view-models ----------------------------------------------------------------------------------------------------

    @Test fun homeAdsHideAndOrganicDuplicatesAreDropped() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<AdsViewModel>(backgroundScope, AdPlacement.Home)
        val s = vm.state.first { it.loaded && it.ads.isNotEmpty() }
        val dup = s.ads.first().offer.id
        assertTrue(s.visible(setOf(dup)).none { it.offer.id == dup }, "an offer already shown organically on this screen isn't also shown as an ad")
        assertEquals(s.ads.size, s.visible(emptySet()).size)
        vm.hide(s.ads.first())
        assertTrue(vm.state.value.ads.none { it.campaignId == s.ads.first().campaignId })
        assertTrue(s.ads.first().campaignId in env.get<AdsRepository>().hiddenIds())
    }

    @Test fun bannerAdsSkipTheOfferTheScreenAlreadyShows() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<AdsViewModel>(backgroundScope, AdPlacement.Banner)
        val s = vm.state.first { it.loaded && it.ads.isNotEmpty() }
        assertEquals(AdPolicy.BANNER_MAX, s.ads.size, "the server offers its limit of candidates and the screen's strips pick from them")
        val onScreen = s.ads.first().offer.id        // e.g. the detail page of that very offer
        val shown = s.visible(setOf(onScreen)).firstOrNull()
        assertTrue(shown != null && shown.offer.id != onScreen, "the screen still gets an ad, just not a repeat")
        vm.shown(shown!!)
        vm.shown(shown)                              // reported once, however often the card recomposes
        vm.tapped(shown)
        vm.hide(shown)
        assertTrue(shown.campaignId in env.get<AdsRepository>().hiddenIds())
    }

    @Test fun twoStripsOnOneScreenShowDifferentAdsFromDifferentMerchantsAndNeverARepeatOfTheScreen() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<AdsViewModel>(backgroundScope, AdPlacement.Banner)       // one view-model shared by the screen's strips, as the screens do
        val s = vm.state.first { it.loaded && it.ads.isNotEmpty() }
        val onScreen = s.ads.take(1).map { it.offer.id }.toSet()                  // e.g. an organic card with the same offer
        val strips = s.visible(onScreen)
        val a = strips.getOrNull(0); val b = strips.getOrNull(1)
        assertTrue(a != null && b != null, "a screen with two strips gets two ads")
        assertTrue(a!!.campaignId != b!!.campaignId && a.offer.merchantId != b.offer.merchantId, "the two strips never show the same ad or the same merchant")
        assertTrue(strips.none { it.offer.id in onScreen }, "and neither repeats an offer the screen already shows")
        assertEquals(null, strips.getOrNull(strips.size), "a strip whose slot has no ad shows nothing")
        // Each strip reports its own impression; one device view per ad, however often either recomposes.
        vm.shown(a); vm.shown(a); vm.shown(b)
        assertEquals(setOf(a.campaignId, b.campaignId).size, 2)
    }

    @Test fun searchAdsFollowTheQuery() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<AdsViewModel>(backgroundScope, AdPlacement.Search)
        vm.state.first { it.loaded }
        vm.setContext("falooda", emptySet())
        assertEquals(listOf("o_kulfa_falooda"), vm.state.first { s -> s.ads.isNotEmpty() }.ads.map { it.offer.id })
        vm.setContext("zzqx", emptySet())
        vm.state.first { it.ads.isEmpty() }
    }

    @Test fun boostNeedsFundsThenAddingThemLaunchesIt() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val dash = env.vm<MerchantViewModel>(backgroundScope)
        dash.signInDemo(); dash.state.first { it.signedIn && it.offers.isNotEmpty() && !it.loading }

        val boost = env.vm<BoostViewModel>(backgroundScope, "o_karahi_family")
        val s0 = boost.state.first { !it.loading && it.offer != null }
        assertEquals(Money.ZERO, s0.balance)
        assertTrue(s0.onlyNeedsFunds && !s0.canLaunch, s0.issues.toString())
        assertEquals(AdPricing.BUDGET_DEFAULT, s0.shortfall)

        val wallet = env.vm<AdWalletViewModel>(backgroundScope, s0.shortfall!!.minor / 100)
        assertEquals(AdPricing.BUDGET_DEFAULT, wallet.state.value.amount, "pre-filled with what the boost needs")
        wallet.topUp()
        wallet.state.first { it.balance == AdPricing.BUDGET_DEFAULT && !it.busy }

        val again = env.vm<BoostViewModel>(backgroundScope, "o_karahi_family")
        assertTrue(again.state.first { !it.loading && it.offer != null }.canLaunch)
        again.launch()
        val done = again.state.first { it.launched != null }
        assertEquals(CampaignState.Active, done.launched!!.state)

        dash.reload()
        val d = dash.state.first { it.runningBoosts.size == 1 && !it.loading }
        assertEquals(Money.ZERO, d.adBalance, "the whole budget is held")
        assertTrue(d.boostable.none { it.id == "o_karahi_family" }, "an offer with a running boost isn't offered again")
        dash.boostAction(d.runningBoosts.single(), "stop")
        val after = dash.state.first { it.runningBoosts.isEmpty() && it.endedBoosts.size == 1 && !it.loading && it.busyId == null }
        assertEquals(AdPricing.BUDGET_DEFAULT, after.adBalance, "unused budget comes back")
    }

    @Test fun boostFormValidatesAsYouType() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val dash = env.vm<MerchantViewModel>(backgroundScope)
        dash.signInDemo(); dash.state.first { it.signedIn && !it.loading }
        env.get<MerchantRepository>().apply { topUp(rs(5000), PayMethod.Raast, "seed-pay") }
        val vm = env.vm<BoostViewModel>(backgroundScope, "o_karahi_family")
        val ok = vm.state.first { !it.loading && it.offer != null }
        assertTrue(ok.canLaunch, ok.issues.toString())
        assertEquals(8000, ok.estimate.views)                       // Rs 2,000 at Rs 250 per 1,000 views
        vm.setBid(rs(50)); assertEquals(listOf("bad_bid"), vm.state.value.issues.map { it.code })
        vm.setModel(BidModel.Cpc)
        assertEquals(AdPricing.CPC_DEFAULT, vm.state.value.bid, "switching model resets to that model's default price")
        assertTrue(vm.state.value.canLaunch)
        vm.setBudget(rs(499)); assertEquals(listOf("bad_budget"), vm.state.value.issues.map { it.code })
        vm.setBudget(rs(3500)); vm.setDays(7)
        assertEquals(rs(500), vm.state.value.dailyCap, "daily limit defaults to the budget spread over the days, in whole rupees")
        vm.setBudget(rs(9000))
        assertEquals(listOf("insufficient_funds"), vm.state.value.issues.map { it.code }, "more than the balance holds")
        vm.setDays(31); assertTrue(vm.state.value.issues.any { it.code == "bad_days" })
    }

    @Test fun walletShowsErrorsWhenOfflineAndRecoversOnRetry() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val dash = env.vm<MerchantViewModel>(backgroundScope)
        dash.signInDemo(); dash.state.first { it.signedIn && !it.loading }
        val w = env.vm<AdWalletViewModel>(backgroundScope, null)
        w.state.first { !it.loading }
        val bus = env.get<MessageBus>()
        /** Runs [block] and returns the next message the bus shows: the one reliable "it finished" signal for fire-and-forget actions. */
        suspend fun messageAfter(block: () -> Unit): UiMessage {
            val next = async(start = CoroutineStart.UNDISPATCHED) { bus.messages.first() }
            block()
            return next.await()
        }

        env.conditions.offline = true
        assertEquals(UiMessage.Kind.Error, messageAfter { w.topUp() }.kind)
        assertEquals(Money.ZERO, w.state.value.balance, "nothing was credited")
        assertFalse(w.state.value.busy)

        env.conditions.offline = false
        w.setAmount(rs(1500))
        assertEquals(UiMessage.Kind.Success, messageAfter { w.topUp() }.kind)
        val s = w.state.value
        assertEquals(rs(1500), s.balance)
        assertEquals(1, s.entries.count { it.kind == com.dealradar.domain.model.LedgerKind.TopUp })

        w.setAmount(rs(100))
        assertFalse(w.state.value.amountOk, "below the minimum top-up")
        w.topUp()
        testScheduler.runCurrent()
        assertEquals(rs(1500), w.state.value.balance, "an out-of-range amount is never sent")
    }

    @Test fun adminRevenueDashboardAndDemoTraffic() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<AdminRevenueViewModel>(backgroundScope)
        assertFalse(vm.state.first { !it.loading }.signedIn)
        env.signInAsAdmin()
        val r0 = vm.state.first { it.signedIn && it.report != null && !it.loading }.report!!
        vm.simulateTraffic()
        val r1 = vm.state.first { it.report != null && it.report!!.impressions > r0.impressions && !it.busy }.report!!
        assertTrue(r1.adRevenue > r0.adRevenue)
        assertEquals(r1.cashCollected.minor - r1.adRevenue.minor, r1.heldForMerchants.minor)
    }
}
