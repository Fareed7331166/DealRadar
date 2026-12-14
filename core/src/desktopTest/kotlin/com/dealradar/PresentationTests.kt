package com.dealradar

import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.DeckRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SortOrder
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.WatchKind
import com.dealradar.presentation.AdminViewModel
import com.dealradar.presentation.AuthViewModel
import com.dealradar.presentation.CompareViewModel
import com.dealradar.presentation.DeckViewModel
import com.dealradar.presentation.DetailEffect
import com.dealradar.presentation.HomeViewModel
import com.dealradar.presentation.MerchantEditorViewModel
import com.dealradar.presentation.MerchantRedeemViewModel
import com.dealradar.presentation.MerchantViewModel
import com.dealradar.presentation.OfferDetailViewModel
import com.dealradar.presentation.OnboardingStep
import com.dealradar.presentation.OnboardingViewModel
import com.dealradar.presentation.PriceSort
import com.dealradar.presentation.RadarViewModel
import com.dealradar.presentation.SavedViewModel
import com.dealradar.presentation.SearchViewModel
import com.dealradar.presentation.SettingsViewModel
import com.dealradar.presentation.WatchStatus
import com.dealradar.presentation.WatchlistViewModel
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * View-model tests run the REAL stack (repositories + Ktor MockEngine + in-memory SQLite) with only the platform faked,
 * so they check what the screens will actually see. Waiting is done by awaiting state, never by sleeping.
 */
class PresentationTests {
    private val limit = 60.seconds

    private suspend fun Env.sync() { assertTrue(get<SyncCoordinator>().syncAll()) }

    @Test fun homeShowsOnlyLiveRankedDealsAndExplainsOffline() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<HomeViewModel>(backgroundScope)
        val s = vm.state.first { !it.loading && it.forYou.isNotEmpty() }
        assertTrue(s.forYou.all { OfferRules.isPublic(it.offer, env.now) }, "nothing unapproved or expired on the home feed")
        assertEquals(s.forYou.map { it.score.total }.sortedDescending().take(3), s.forYou.map { it.score.total }.take(3).sortedDescending())
        assertTrue(s.flash.all { it.offer.expiresAt - env.now <= 3.hours })
        assertEquals(s.nearby.map { it.distanceMeters }, s.nearby.map { it.distanceMeters }.sortedBy { it })
        assertTrue(s.categories.isNotEmpty() && s.categories.sumOf { it.count } == s.liveCount)
        assertTrue(s.collections.all { it.deals.size >= 2 }, "collections are never padded")
        assertFalse(s.offline)

        env.conditions.offline = true
        env.get<SyncCoordinator>().syncAll()
        val off = vm.state.first { it.offline }
        assertTrue(off.forYou.isNotEmpty(), "cached deals stay visible offline")
    }

    @Test fun interestsBoostMatchingCategories() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val plain = env.vm<HomeViewModel>(backgroundScope).state.first { it.forYou.isNotEmpty() }
        env.get<PrefsRepository>().update { it.copy(interests = setOf(Category.Cafe)) }
        val boosted = env.vm<HomeViewModel>(backgroundScope).state.first { it.forYou.isNotEmpty() }
        fun cafes(l: List<com.dealradar.presentation.DealCard>) = l.count { it.offer.category == Category.Cafe }
        assertTrue(cafes(boosted.forYou) >= cafes(plain.forYou))
    }

    @Test fun searchCorrectsTyposPagesAndFallsBackOffline() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<SearchViewModel>(backgroundScope, "", null, false)
        val browse = vm.state.first { it.searched }
        assertTrue(browse.isBrowsing && browse.hits.size <= SearchViewModel.PAGE)
        assertTrue(browse.hasMore, "the seeded catalogue spans more than one page")
        val sizeBefore = browse.hits.size
        vm.loadMore()
        val more = vm.state.first { it.hits.size > sizeBefore }
        assertEquals(more.hits.map { it.offer.id }.distinct().size, more.hits.size, "pages do not overlap")

        vm.onQuery("pizaa")
        val typo = vm.state.first { it.corrected != null }
        assertEquals("pizza", typo.corrected)
        assertTrue(typo.hits.isNotEmpty())

        vm.onQuery("")
        vm.setSort(SortOrder.EndingSoon)
        val sorted = vm.state.first { !it.loading && it.filters.sort == SortOrder.EndingSoon && it.query.isEmpty() && it.hits.isNotEmpty() }
        assertEquals(sorted.hits.map { it.offer.expiresAt }, sorted.hits.map { it.offer.expiresAt }.sorted())

        env.conditions.offline = true
        vm.onQuery("karahi")
        val off = vm.state.first { it.offline && it.query == "karahi" && !it.loading }
        assertTrue(off.hits.isNotEmpty(), "search keeps working from the cache")
    }

    @Test fun detailFlowsSaveWatchClaimAndHonestUnknownOffer() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<OfferDetailViewModel>(backgroundScope, "o_karahi_family")
        val d = vm.state.first { !it.loading && it.offer != null }
        assertEquals("Karahi Junction", d.merchant?.name)
        assertTrue(d.branches.zipWithNext().all { (a, b) -> a.distanceMeters <= b.distanceMeters }, "nearest branch first")
        assertNotNull(d.score)
        assertTrue(d.related.none { it.id == "o_karahi_family" })

        vm.toggleSave(); assertTrue(vm.state.first { it.saved }.saved)
        vm.toggleWatch(); assertTrue(vm.state.first { it.watching }.watching)
        assertEquals(1, env.get<WatchlistRepository>().items.value.count { it.kind == WatchKind.Offer })

        val effects = mutableListOf<DetailEffect>()
        val job = backgroundScope.launch { vm.effects.events.collect { effects += it } }
        kotlinx.coroutines.yield()
        vm.claim(null)                                              // signed out
        kotlinx.coroutines.yield()
        assertEquals(DetailEffect.NeedSignIn, effects.single())

        env.get<AuthRepository>().apply { requestOtp(MockBackend.DEMO_MERCHANT_PHONE); verify(MockBackend.DEMO_MERCHANT_PHONE, MockBackend.DEMO_OTP) }
        vm.claim(null)
        val withPass = vm.state.first { it.redemption != null }
        assertEquals("o_karahi_family", withPass.redemption!!.offerId)
        assertTrue(withPass.redemption!!.code.startsWith("DR-"))
        job.cancel()

        val gone = env.vm<OfferDetailViewModel>(backgroundScope, "does_not_exist").state.first { !it.loading }
        assertTrue(gone.notFound && gone.offer == null)
    }

    @Test fun detailOfAnEndedOfferSaysSoInsteadOfOfferingIt() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val offer = env.get<CatalogRepository>().catalog.value.offer("o_karahi_family")!!
        env.get<SavedRepository>().toggle(offer)
        env.devNow = offer.expiresAt + 1.hours; env.now = env.devNow
        val d = env.vm<OfferDetailViewModel>(backgroundScope, offer.id).state.first { !it.loading }
        assertTrue(d.ended, "the server answers 410 and the UI shows the last known copy as ended")
        assertEquals(offer.id, d.offer?.id)
    }

    @Test fun compareFiltersSortsAndSetsPriceAlerts() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<CompareViewModel>(backgroundScope, "p_nova", null)
        val c = vm.state.first { !it.loading && it.product != null }
        assertNotNull(c.best)
        assertTrue(c.prices.all { it.inStock && it.condition.label == "New" }, "defaults hide refurbished and out-of-stock")
        assertTrue(c.hiddenCount > 0)
        assertEquals(c.prices.map { it.total }, c.prices.map { it.total }.sorted())
        assertEquals(c.best!!.total, c.prices.first().total)
        assertNotNull(c.insight, "90 days of seeded history")
        assertTrue(c.history.size > 30)

        vm.setOnlyNew(false); vm.setInStockOnly(false)
        val all = vm.state.first { !it.onlyNew && !it.inStockOnly }
        assertTrue(all.prices.size > c.prices.size && all.hiddenCount == 0)
        vm.setSort(PriceSort.ItemPrice)
        assertEquals(vm.state.first { it.sort == PriceSort.ItemPrice }.prices.map { it.price }, all.prices.map { it.price }.sorted())

        vm.selectVariant("v_nova_256_black")
        val v2 = vm.state.first { it.variantId == "v_nova_256_black" && !it.loading }
        assertTrue(v2.best!!.total > c.best!!.total, "the 256GB variant is priced separately")

        vm.setTarget(Money.rupees(95_000))
        val watched = vm.state.first { it.watch != null }
        assertEquals(Money.rupees(95_000), watched.target)
        assertEquals("p_nova", watched.watch!!.productId)
        vm.stopWatching()
        assertNull(vm.state.first { it.watch == null }.watch)
    }

    @Test fun watchlistReflectsTargetsAndMarketMoves() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val compare = env.vm<CompareViewModel>(backgroundScope, "p_nova", "v_nova_128_black")
        val cmp = compare.state.first { it.best != null }
        compare.setTarget(cmp.best!!.total + Money.rupees(1_000))    // already satisfied
        val vm = env.vm<WatchlistViewModel>(backgroundScope)
        val row = vm.state.first { it.rows.isNotEmpty() }.rows.single()
        assertEquals(WatchStatus.TargetReached, row.status)
        vm.setTarget(row, Money.rupees(10_000))
        assertEquals(WatchStatus.Flat, vm.state.first { it.rows.single().item.target == Money.rupees(10_000) }.rows.single().status)
        vm.remove(row); assertTrue(vm.state.first { it.rows.isEmpty() }.isEmpty)
    }

    @Test fun radarRespectsRadiusAndCategory() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<RadarViewModel>(backgroundScope)
        vm.setRadius(10)
        val wide = vm.state.first { it.radiusKm == 10 && it.blips.isNotEmpty() }
        vm.setRadius(1)
        val tight = vm.state.first { it.radiusKm == 1 }
        assertTrue(tight.blips.size < wide.blips.size)
        assertTrue(tight.blips.all { it.distanceMeters <= 1_000 })
        assertTrue(wide.blips.zipWithNext().all { (a, b) -> a.distanceMeters <= b.distanceMeters })
        vm.setRadius(10); vm.toggleCategory(Category.Cafe)
        val cafes = vm.state.first { Category.Cafe in it.categories }
        assertTrue(cafes.blips.isNotEmpty() && cafes.blips.all { it.offer.category == Category.Cafe })
    }

    @Test fun deckSavesSkipsRemembersAndUndoes() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<DeckViewModel>(backgroundScope)
        val start = vm.state.first { it.cards.isNotEmpty() }
        val a = start.cards[0]; val b = start.cards[1]
        vm.swipeRight(a)
        vm.swipeLeft(b)
        val after = vm.state.first { it.savedThisSession == 1 && it.skippedThisSession == 1 }
        assertTrue(after.cards.none { it.id == a.id || it.id == b.id })
        assertTrue(env.get<SavedRepository>().isSaved(a.id))
        assertTrue(b.id in env.get<DeckRepository>().dismissed.value)
        vm.undo()
        val undone = vm.state.first { it.skippedThisSession == 0 }
        assertTrue(undone.cards.any { it.id == b.id } && b.id !in env.get<DeckRepository>().dismissed.value)
        assertTrue(env.get<SavedRepository>().isSaved(a.id), "undo only reverts the last swipe")
    }

    @Test fun savedListSplitsLiveFromEndedAndOffersUndo() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val cat = env.get<CatalogRepository>().catalog.value
        val first = cat.offer("o_karahi_family")!!
        val soon = env.get<CatalogRepository>().publicOffers().minByOrNull { it.expiresAt }!!
        env.get<SavedRepository>().toggle(first); env.get<SavedRepository>().toggle(soon)
        val vm = env.vm<SavedViewModel>(backgroundScope)
        assertEquals(2, vm.state.first { !it.isEmpty }.live.size)
        env.now = soon.expiresAt + 1.hours
        val s = vm.state.first { it.ended.isNotEmpty() || false }.let { vm.state.value }
        // the periodic ticker is virtual-time based: force a recompute by touching the sort
        vm.setSort(com.dealradar.presentation.SavedSort.EndingSoon)
        val st = vm.state.first { it.sort == com.dealradar.presentation.SavedSort.EndingSoon }
        assertTrue(st.ended.any { it.offer.id == soon.id }, "an ended deal is labelled ended, not live")
        assertTrue(st.live.none { it.offer.id == soon.id })
        vm.remove(first); vm.undoRemove()
        assertTrue(env.get<SavedRepository>().isSaved(first.id))
        assertNotNull(s)
    }

    @Test fun signInHasNoPhoneStepAndTheDemoOpensASampleAccount() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AuthViewModel>(backgroundScope)
        assertTrue(vm.state.value.socialProviders.isNotEmpty(), "the demo build shows the platform's sign-in button, not a phone box")
        assertTrue(env.get<AuthRepository>().isDemoSignIn)
        vm.signInWith(vm.state.value.socialProviders.first())
        val done = vm.state.first { it.done != null }
        assertEquals("consumer", done.done!!.role, "a sample shopper, never a merchant or an admin")
        val prefs = env.get<PrefsRepository>().value
        assertEquals(com.dealradar.data.remote.MockBackend.DEMO_SHOPPER_EMAIL, prefs.email)
        assertNull(prefs.phone, "no phone number is asked for or kept")
        assertTrue(prefs.signedIn)
    }

    @Test fun onboardingBlocksUnlaunchedCitiesAndStoresChoices() = runTest(timeout = limit) {
        val env = Env(startOnboarding = true)
        val vm = env.vm<OnboardingViewModel>(backgroundScope)
        vm.next(); assertEquals(OnboardingStep.City, vm.state.value.step)
        vm.pickCity(Cities.karachi)
        assertFalse(vm.state.value.canContinue, "a city we have not launched in cannot be selected")
        vm.next(); assertEquals(OnboardingStep.City, vm.state.value.step)
        vm.joinWaitlist(Cities.karachi)
        assertTrue("karachi" in env.get<PrefsRepository>().value.waitlistCities)
        vm.pickCity(Cities.lahore); vm.next()
        vm.toggleInterest(Category.Food); vm.toggleInterest(Category.Cafe); vm.toggleInterest(Category.Food)
        vm.next(); assertEquals(OnboardingStep.Location, vm.state.value.step)
        vm.finish(enableLocation = false)
        env.get<PrefsRepository>().prefs.first { it.onboardingDone }
        val p = env.get<PrefsRepository>().value
        assertEquals(setOf(Category.Cafe), p.interests)
        assertEquals(com.dealradar.domain.model.LocationConsent.Denied, p.locationConsent)
        assertFalse(env.get<com.dealradar.data.repo.LocationRepository>().current.value.precise, "denied location falls back to the city centre")
    }

    @Test fun deletingTheAccountWipesEverythingTheUserCreated() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val offer = env.get<CatalogRepository>().publicOffers().first()
        env.get<SavedRepository>().toggle(offer)
        env.get<WatchlistRepository>().watchOffer(offer)
        env.get<AuthRepository>().apply { requestOtp(MockBackend.DEMO_MERCHANT_PHONE); verify(MockBackend.DEMO_MERCHANT_PHONE, MockBackend.DEMO_OTP) }
        env.get<PrefsRepository>().update { it.copy(interests = setOf(Category.Food), onboardingDone = true) }
        val vm = env.vm<SettingsViewModel>(backgroundScope)
        val told = async(start = CoroutineStart.UNDISPATCHED) { env.get<MessageBus>().messages.first() }
        val done = CompletableDeferred<Unit>()
        vm.deleteAccount { done.complete(Unit) }   // signed in: the server is asked first, then the device is wiped
        done.await()
        assertEquals("Your account and its data were deleted." to UiMessage.Kind.Success, told.await().let { it.text to it.kind })
        assertTrue(env.get<SavedRepository>().saved.value.isEmpty())
        assertTrue(env.get<WatchlistRepository>().items.value.isEmpty())
        assertNull(env.get<AuthRepository>().session.value)
        assertEquals(com.dealradar.domain.model.UserPrefs(), env.get<PrefsRepository>().value)
    }

    @Test fun homeHasACardDiscountsRowWithTheCardsThePersonHoldsFirst() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val plain = env.vm<HomeViewModel>(backgroundScope).state.first { it.forYou.isNotEmpty() }
        assertTrue(plain.cardDeals.isNotEmpty(), "the sample has card discounts")
        assertTrue(plain.cardDeals.size <= com.dealradar.domain.logic.CardOffers.SHOWCASE)
        assertTrue(plain.cardDeals.all { com.dealradar.domain.logic.CardOffers.hasCard(it.offer) && OfferRules.isPublic(it.offer, env.now) }, "live deals with a card discount, nothing else")
        assertEquals(plain.cardDeals.map { it.id }.distinct().size, plain.cardDeals.size)
        // hold a card from a bank that has a smaller discount than the best one on offer: its deals move to the front
        val best = plain.cardDeals.first().offer.cardOffers.maxOf { it.percent }
        // the row is the top ten by percentage, so look at every live card discount, not only the ones in the row
        val live = env.get<CatalogRepository>().catalog.first { it.offers.isNotEmpty() }.offers.filter { OfferRules.isPublic(it, env.now) }
        val mine = live.flatMap { it.cardOffers }.filter { it.percent < best }.map { it.bank }.first { b -> plain.cardDeals.first().offer.cardOffers.none { it.bank == b } }
        env.get<PrefsRepository>().update { it.copy(myBanks = setOf(mine)) }
        val after = env.vm<HomeViewModel>(backgroundScope).state.first { it.cardDeals.isNotEmpty() }
        assertTrue(after.cardDeals.first().offer.cardOffers.any { it.bank == mine }, "a deal for the held bank comes first")
    }

    @Test fun trendingCardDealsAreUnderTheTrendingSearchesAndTheCardFilterCanBeOpenedFromHome() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<SearchViewModel>(backgroundScope, "", null, false)
        val s = vm.state.first { it.searched && it.trendingCards.isNotEmpty() }
        assertTrue(s.trendingCards.all { com.dealradar.domain.logic.CardOffers.hasCard(it.offer) && OfferRules.isPublic(it.offer, env.now) })
        assertEquals(s.trendingCards.map { it.offer.saves }, s.trendingCards.map { it.offer.saves }.sortedDescending(), "most saved first")
        assertTrue(s.isBrowsing, "they sit on the page you see before you search")

        val cards = env.vm<SearchViewModel>(backgroundScope, "", null, true).state.first { it.searched && !it.loading }
        assertTrue(cards.filters.cardOffersOnly, "\"See all\" on Home opens the card filter")
        assertTrue(cards.hits.isNotEmpty() && cards.hits.all { com.dealradar.domain.logic.CardOffers.hasCard(it.offer) })
        assertFalse(cards.isBrowsing)
    }

    @Test fun theBanksAPersonHoldsCardsFromAreKeptAndCanBeTakenOffAgain() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val vm = env.vm<SettingsViewModel>(backgroundScope)
        vm.toggleBank("HBL"); vm.toggleBank("Meezan Bank")
        assertEquals(setOf("HBL", "Meezan Bank"), env.get<PrefsRepository>().value.myBanks)
        vm.toggleBank("HBL")
        assertEquals(setOf("Meezan Bank"), env.get<PrefsRepository>().value.myBanks)
    }

    @Test fun signedOutDeletionOnlyClearsTheDeviceAndSaysSo() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        env.get<SavedRepository>().toggle(env.get<CatalogRepository>().publicOffers().first())
        val told = async(start = CoroutineStart.UNDISPATCHED) { env.get<MessageBus>().messages.first() }
        val done = CompletableDeferred<Unit>()
        env.vm<SettingsViewModel>(backgroundScope).deleteAccount { done.complete(Unit) }
        done.await()
        assertEquals("Your data on this device was deleted.", told.await().text)
        assertTrue(env.get<SavedRepository>().saved.value.isEmpty())
    }

    @Test fun ifTheServerCannotBeReachedNothingIsDeletedAndTheyCanTryAgain() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        env.get<SavedRepository>().toggle(env.get<CatalogRepository>().publicOffers().first())
        env.get<AuthRepository>().apply { requestOtp("+92 300 1111111"); verify("+92 300 1111111", MockBackend.DEMO_OTP) }
        val vm = env.vm<SettingsViewModel>(backgroundScope)

        env.conditions.offline = true
        val told = async(start = CoroutineStart.UNDISPATCHED) { env.get<MessageBus>().messages.first() }
        vm.deleteAccount { error("must not report success") }
        val msg = told.await()
        assertEquals(UiMessage.Kind.Error, msg.kind); assertTrue("nothing was deleted" in msg.text)
        assertEquals(1, env.get<SavedRepository>().saved.value.size, "the device was not wiped")
        assertNotNull(env.get<AuthRepository>().session.value, "and they are still signed in")

        env.conditions.offline = false
        val done = CompletableDeferred<Unit>()
        vm.deleteAccount { done.complete(Unit) }
        done.await()
        assertTrue(env.get<SavedRepository>().saved.value.isEmpty()); assertNull(env.get<AuthRepository>().session.value)
    }

    @Test fun merchantEditorValidatesLiveSubmitsAndAdminPublishes() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val dash = env.vm<MerchantViewModel>(backgroundScope)
        assertFalse(dash.state.first { !it.loading }.signedIn)
        dash.signInDemo()
        val d = dash.state.first { it.signedIn && it.offers.isNotEmpty() && !it.loading }
        assertTrue(d.needsAction.isNotEmpty() && d.drafts.isNotEmpty() && d.stats != null)

        val ed = env.vm<MerchantEditorViewModel>(backgroundScope, null)
        val blank = ed.state.value
        assertTrue(blank.errors.isNotEmpty() && blank.errorsFor(com.dealradar.domain.logic.DraftField.Title).isEmpty(), "errors stay quiet until the user tries to submit")
        assertTrue(blank.branches.all { it.merchantId == "m_karahi" } && blank.branches.isNotEmpty())
        ed.submit()
        assertTrue(ed.state.value.showErrors && ed.state.value.errorsFor(com.dealradar.domain.logic.DraftField.Title).isNotEmpty())

        ed.edit { it.copy(title = "Student lunch combo", percent = 25, conditions = listOf("Dine-in only"), steps = listOf("Show your student card")) }
        ed.toggleBranch(blank.branches.first().id)
        ed.setSchedule(startInDays = 0, durationDays = 14)
        val ready = ed.state.value
        assertTrue(ready.readyToSubmit, ready.errors.toString())
        assertEquals("Student lunch combo", ready.preview?.title)
        ed.submit()
        val submitted = ed.state.first { it.done }
        assertEquals(OfferState.Submitted, submitted.savedOffer!!.state)

        val admin = env.vm<AdminViewModel>(backgroundScope)
        env.signInAsAdmin()
        val q = admin.state.first { it.signedIn && !it.loading && it.queue.any { o -> o.id == submitted.savedOffer!!.id } }
        admin.select(q.queue.first { it.id == submitted.savedOffer!!.id })
        assertFalse(admin.state.value.canDecide(ReviewDecision.Reject), "a rejection needs a written reason")
        admin.decide(ReviewDecision.Approve)
        admin.state.first { it.reviewedCount == 1 && !it.busy && it.queue.none { o -> o.id == submitted.savedOffer!!.id } }
    }

    @Test fun cashierRedeemsAClaimedCodeOnceOnly() = runTest(timeout = limit) {
        val env = Env(); env.sync()
        val offer = env.get<CatalogRepository>().catalog.value.offer("o_karahi_family")!!
        env.get<AuthRepository>().apply { requestOtp("+92 300 5550001"); verify("+92 300 5550001", MockBackend.DEMO_OTP) }
        val r = env.get<com.dealradar.data.repo.WalletRepository>().claim(offer, null)

        val cashier = env.vm<MerchantRedeemViewModel>(backgroundScope)
        cashier.signInDemo(); cashier.state.first { it.signedIn }
        cashier.onCode(r.code.lowercase().replace("-", ""))
        assertTrue(cashier.state.value.complete)
        cashier.redeem()
        val ok = cashier.state.first { it.result != null }
        assertEquals(r.code, ok.result!!.code)
        cashier.onCode(r.code); cashier.redeem()
        val again = cashier.state.first { it.error != null }
        assertNotNull(again.error, "a code works once")
    }
}
