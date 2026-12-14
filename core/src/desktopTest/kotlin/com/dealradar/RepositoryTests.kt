package com.dealradar

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.CompareRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.SearchRepository
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.data.repo.WalletRepository
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.data.local.LocalStore
import com.dealradar.db.DealRadarDb
import com.dealradar.di.coreModule
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AlertType
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.UserPrefs
import com.dealradar.domain.model.WatchKind
import com.dealradar.platform.DevClock
import com.dealradar.platform.LocalNotifier
import com.dealradar.platform.LocationPermission
import com.dealradar.platform.LocationProvider
import com.dealradar.platform.PlatformActions
import com.dealradar.platform.TrustedClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

class RepositoryTests {
    @Test fun catalogSyncFillsTheCacheAndSurvivesRestartOffline() = runTest {
        val shared = Env.newDriver()
        val first = Env(shared)
        assertTrue(first.get<CatalogRepository>().catalog.value.offers.isEmpty(), "fresh install starts empty")
        val outcome = first.get<CatalogRepository>().refresh()
        assertTrue(outcome.success)
        assertTrue(outcome.newOffers.isEmpty(), "the very first sync never fires 'new nearby' alerts")
        val liveCount = first.get<CatalogRepository>().publicOffers().size
        assertTrue(liveCount > 20)

        // "restart" the app offline: a new graph over the same database
        val second = Env(shared)
        second.conditions.offline = true
        val repo = second.get<CatalogRepository>()
        assertEquals(liveCount, repo.publicOffers().size, "feed opens from the cache")
        assertNotNull(repo.catalog.value.syncedAt)
        val r = repo.refresh()
        assertFalse(r.success)
        assertTrue(repo.sync.value.offline, "the UI is told it is offline (not shown an error)")
        assertEquals(liveCount, repo.publicOffers().size)
    }

    @Test fun cachedOffersExpireOnTheClientEvenWithoutANetwork() = runTest {
        val shared = Env.newDriver()
        val a = Env(shared); a.get<CatalogRepository>().refresh()
        val b = Env(shared); b.conditions.offline = true
        val repo = b.get<CatalogRepository>()
        val before = repo.publicOffers().size
        b.now = NOW + 3.hours          // the soonest-ending offers pass their expiry offline
        val after = repo.publicOffers()
        assertTrue(after.size < before)
        assertTrue(after.all { OfferRules.isPublic(it, b.now) })
        b.now = NOW + 250.days          // past the last end date in the sample (the real restaurants' offers run to 30 June 2027)
        assertTrue(repo.publicOffers().isEmpty(), "nothing stale is ever presented as active")
    }

    @Test fun savedDealsPersistWithASnapshotAndWorkOffline() = runTest {
        val shared = Env.newDriver()
        val a = Env(shared)
        a.get<CatalogRepository>().refresh()
        val offer = a.get<CatalogRepository>().catalog.value.offer("o_karahi_family")!!
        assertTrue(a.get<SavedRepository>().toggle(offer))

        val b = Env(shared); b.conditions.offline = true
        val saved = b.get<SavedRepository>().saved.value
        assertEquals(listOf("o_karahi_family"), saved.map { it.offer.id })
        assertEquals(offer.title, saved.single().offer.title)
        assertFalse(b.get<SavedRepository>().toggle(offer), "toggle again removes it")
        assertTrue(b.get<SavedRepository>().saved.value.isEmpty())
    }

    @Test fun searchFallsBackToTheCacheWhenOffline() = runTest {
        val e = Env(); e.get<CatalogRepository>().refresh()
        val online = e.get<SearchRepository>().search(SearchRequest("karahi"))
        assertFalse(online.offline)
        e.conditions.offline = true
        val offline = e.get<SearchRepository>().search(SearchRequest("karahi"))
        assertTrue(offline.offline)
        assertEquals(online.page.hits.first().offer.id, offline.page.hits.first().offer.id)
    }

    @Test fun recentSearchesAreDeduplicatedAndCappedAndClearable() {
        val e = Env()
        val s = e.get<SearchRepository>()
        s.remember("pizza"); s.remember(" burger "); s.remember("pizza"); s.remember("x")
        assertEquals(setOf("pizza", "burger"), s.recent.value.toSet())
        assertEquals(2, s.recent.value.size, "duplicates collapse")
        assertFalse("x" in s.recent.value, "one-letter queries aren't stored")
        s.clear(); assertTrue(s.recent.value.isEmpty())
    }

    @Test fun watchedPriceTargetTriggersAnAlertAndANotification() = runTest {
        val e = Env()
        e.get<PrefsRepository>().update { it.copy(quietHours = false) }
        e.get<CatalogRepository>().refresh()
        val compare = e.get<CompareRepository>().compare("p_nova", "v_nova_128_black")
        val low = CompareRepository.lowestTotal(compare.comparison)!!
        assertEquals(Money.rupees(87_999), low)        // ShopSphere is the cheapest NEW in-stock total

        val wl = e.get<WatchlistRepository>()
        wl.watchVariant("p_nova", "v_nova_128_black", "Nova X5 128GB Black", Money.rupees(90_999), Money.rupees(88_000), OfferArt(6, "phone"))
        assertTrue(e.get<SyncCoordinator>().syncAll())
        val alerts = e.get<AlertsRepository>().events.value
        assertEquals(AlertType.PriceTarget, alerts.single { it.refKind == WatchKind.Variant }.type)
        assertEquals(1, e.notifier.sent.count { it == "Target price reached" })
        assertEquals(Money.rupees(87_999), wl.find(WatchKind.Variant, "v_nova_128_black")!!.lastNotified)

        // a second sync with the same price must not re-alert
        e.get<SyncCoordinator>().syncAll()
        assertEquals(1, e.get<AlertsRepository>().events.value.count { it.type == AlertType.PriceTarget })
    }

    @Test fun marketMovesProduceDropAlertsAndANewNearbySummary() = runTest {
        val e = Env()
        e.get<PrefsRepository>().update { it.copy(quietHours = false, interests = emptySet()) }
        e.get<SyncCoordinator>().syncAll()                         // baseline sync
        e.get<WatchlistRepository>().watchVariant("p_nova", "v_nova_128_black", "Nova X5 128GB Black", Money.rupees(90_999), null, OfferArt(6, "phone"))
        e.get<com.dealradar.data.remote.DealRadarApi>().apply { repeat(6) { devTick() } }
        e.get<SyncCoordinator>().syncAll()
        val types = e.get<AlertsRepository>().events.value.map { it.type }
        assertTrue(AlertType.NewNearby in types, "flash offers within the radius are summarised into one alert: $types")
        assertEquals(1, types.count { it == AlertType.NewNearby })
    }

    @Test fun redemptionWalletEndToEnd() = runTest {
        val e = Env()
        e.get<CatalogRepository>().refresh()
        e.get<AuthRepository>().apply { requestOtp("+92 321 5550101"); verify("+92 321 5550101", MockBackend.DEMO_OTP) }
        val offer = e.get<CatalogRepository>().catalog.value.offer("o_karahi_family")!!
        val wallet = e.get<WalletRepository>()
        val r = wallet.claim(offer, "b_karahi_g3")
        assertEquals(RedemptionStatus.Active, wallet.redemptions.value.single().status)
        assertEquals(r.code, wallet.activeFor(offer.id)!!.code)

        // the cashier confirms on the merchant side
        val merchant = Env(seedBackend = e.get<MockBackend>())
        merchant.get<MerchantRepository>().signInDemoMerchant()
        merchant.get<MerchantRepository>().redeem(r.code)

        wallet.refreshStatuses()
        assertEquals(RedemptionStatus.Redeemed, wallet.redemptions.value.single().status)
        assertEquals(Money.rupees(960), wallet.totalSaved)
    }

    @Test fun claimingRequiresSignInAndConnection() = runTest {
        val e = Env()
        e.get<CatalogRepository>().refresh()
        val offer = e.get<CatalogRepository>().catalog.value.offer("o_karahi_family")!!
        val err = runCatching { e.get<WalletRepository>().claim(offer, null) }.exceptionOrNull()
        assertTrue(err is com.dealradar.data.remote.ApiException.Http && err.status == 401)
        e.get<AuthRepository>().apply { requestOtp("+92 321 5550101"); verify("+92 321 5550101", MockBackend.DEMO_OTP) }
        e.conditions.offline = true
        assertTrue((runCatching { e.get<WalletRepository>().claim(offer, null) }.exceptionOrNull() as com.dealradar.data.remote.ApiException).isOffline)
    }

    @Test fun deletingTheAccountWipesEveryUserTable() = runTest {
        val e = Env(); e.get<CatalogRepository>().refresh()
        val offer = e.get<CatalogRepository>().catalog.value.offers.first()
        e.get<SavedRepository>().toggle(offer)
        e.get<SearchRepository>().remember("pizza")
        e.get<PrefsRepository>().update { it.copy(onboardingDone = true, phone = "+92 300 1") }
        e.get<LocalStore>().wipeUserData()
        val fresh = Env(e.driver)
        assertTrue(fresh.get<SavedRepository>().saved.value.isEmpty())
        assertTrue(fresh.get<SearchRepository>().recent.value.isEmpty())
        assertEquals(UserPrefs(), fresh.get<PrefsRepository>().value)
    }
}
