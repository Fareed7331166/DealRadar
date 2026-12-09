package com.dealradar.data.repo

import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.domain.logic.AlertEvaluator
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SearchDoc
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchPage
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.LocationConsent
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.ProductComparison
import com.dealradar.domain.model.WatchKind
import com.dealradar.platform.LocationPermission
import com.dealradar.platform.LocationProvider
import com.dealradar.platform.TrustedClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

data class Catalog(
    val offers: List<Offer> = emptyList(),
    val merchants: Map<String, Merchant> = emptyMap(),
    val branches: Map<String, Branch> = emptyMap(),
    val products: List<Product> = emptyList(),
    val syncedAt: Instant? = null,
) {
    fun merchantOf(o: Offer): Merchant? = merchants[o.merchantId]
    fun branchesOf(o: Offer): List<Branch> = o.branchIds.mapNotNull { branches[it] }
    fun offer(id: String): Offer? = offers.firstOrNull { it.id == id }
    fun product(id: String): Product? = products.firstOrNull { it.id == id }
    fun docs(): List<SearchDoc> = offers.map { SearchDoc(it, merchantOf(it), branchesOf(it)) }
}

data class SyncState(val refreshing: Boolean = false, val offline: Boolean = false, val error: String? = null, val lastSuccess: Instant? = null)

sealed interface OfferLookup {
    data class Found(val offer: Offer, val stale: Boolean) : OfferLookup
    data class Ended(val lastKnown: Offer?) : OfferLookup
    data object NotFound : OfferLookup
    data object Offline : OfferLookup
}

data class RefreshOutcome(val success: Boolean, val newOffers: List<Offer> = emptyList())

/**
 * Cache-first catalogue. The app opens instantly from the local cache; [refresh] pages through /v1/feed, replaces the
 * cache atomically, and records whether the last attempt was offline so the UI can say so honestly.
 * Public visibility is NOT stored here: it is recomputed from the trusted clock at read time (see [OfferRules]).
 */
class CatalogRepository(
    private val api: DealRadarApi,
    private val store: LocalStore,
    private val clock: TrustedClock,
    private val prefs: PrefsRepository,
) {
    private val _catalog = MutableStateFlow(readCache())
    val catalog: StateFlow<Catalog> = _catalog.asStateFlow()
    private val _sync = MutableStateFlow(SyncState(lastSuccess = _catalog.value.syncedAt))
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    private fun readCache(): Catalog {
        val offers = store.cached(OFFER, Offer.serializer())
        if (offers.isEmpty()) return Catalog()
        return Catalog(
            offers = offers.map { it.first },
            merchants = store.cached(MERCHANT, Merchant.serializer()).associate { it.first.id to it.first },
            branches = store.cached(BRANCH, Branch.serializer()).associate { it.first.id to it.first },
            products = store.cached(PRODUCT, Product.serializer()).map { it.first },
            syncedAt = Instant.fromEpochMilliseconds(offers.maxOf { it.second }),
        )
    }

    fun publicOffers(): List<Offer> {
        val now = clock.now()
        return _catalog.value.offers.filter { OfferRules.isPublic(it, now) }
    }

    /** Opens one offer: live from the server, else the cached copy (flagged stale). 410/404 are reported, not hidden. */
    suspend fun lookup(id: String): OfferLookup = try {
        OfferLookup.Found(api.offer(id), stale = false)
    } catch (e: ApiException.Http) {
        val cached = _catalog.value.offer(id)
        when (e.status) {
            410 -> OfferLookup.Ended(cached)
            404 -> OfferLookup.NotFound
            else -> cached?.let { OfferLookup.Found(it, stale = true) } ?: throw e
        }
    } catch (e: ApiException.Network) {
        _catalog.value.offer(id)?.let { OfferLookup.Found(it, stale = true) } ?: OfferLookup.Offline
    }

    /** Reports a problem with an offer. The server rate-limits (429); that surfaces as an [ApiException.Http]. */
    suspend fun report(offerId: String, reason: com.dealradar.domain.model.ReportReason, note: String) =
        api.report(com.dealradar.domain.model.OfferReport(offerId, reason, note.trim().take(300)))

    suspend fun refresh(): RefreshOutcome {
        _sync.update { it.copy(refreshing = true) }
        return try {
            val city = prefs.value.city
            val offers = mutableListOf<Offer>()
            var cursor: String? = null
            var serverTime: Instant? = null
            do {
                val page = api.feed(city, null, cursor, 20)
                offers += page.offers
                cursor = page.nextCursor
                serverTime = page.serverTime
            } while (cursor != null)
            serverTime?.let { clock.syncWith(it) }
            val dir = api.directory(city)
            val at = clock.now()
            val ms = at.toEpochMilliseconds()
            store.transaction {
                store.replaceCache(OFFER, offers.map { it.id to it }, Offer.serializer(), ms)
                store.replaceCache(MERCHANT, dir.merchants.map { it.id to it }, Merchant.serializer(), ms)
                store.replaceCache(BRANCH, dir.branches.map { it.id to it }, Branch.serializer(), ms)
                store.replaceCache(PRODUCT, dir.products.map { it.id to it }, Product.serializer(), ms)
            }
            val seen = store.getJson(SEEN, ListSerializer(String.serializer()))?.toSet()
            val fresh = if (seen == null) emptyList() else offers.filter { it.id !in seen }
            store.putJson(SEEN, offers.map { it.id }, ListSerializer(String.serializer()))
            _catalog.value = Catalog(offers, dir.merchants.associateBy { it.id }, dir.branches.associateBy { it.id }, dir.products, at)
            _sync.value = SyncState(refreshing = false, offline = false, error = null, lastSuccess = at)
            RefreshOutcome(true, fresh)
        } catch (e: ApiException) {
            _sync.update { it.copy(refreshing = false, offline = e.isOffline, error = if (e.isOffline) null else e.message) }
            RefreshOutcome(false)
        }
    }

    companion object {
        private const val OFFER = "offer"; private const val MERCHANT = "merchant"; private const val BRANCH = "branch"
        private const val PRODUCT = "product"; private const val SEEN = "seen_offers"
    }
}

// ------------------------------------------------------------------------------------------------------------------

data class UserLocation(val point: GeoPoint, val precise: Boolean, val label: String)

/**
 * Location is optional: without consent or permission the app falls back to the city centre and says so ("approximate"),
 * so denial never blocks browsing. Permission is requested only from [enable], which the UI calls after a user action.
 */
class LocationRepository(private val provider: LocationProvider, private val prefs: PrefsRepository) {
    private val _loc = MutableStateFlow(fallback())
    val current: StateFlow<UserLocation> = _loc.asStateFlow()
    val permission get() = provider.permission

    private fun fallback(): UserLocation {
        val city = Cities.byId(prefs.value.city)
        return UserLocation(city.center, precise = false, label = "Central ${city.name} (approximate)")
    }

    suspend fun enable(): LocationPermission {
        val p = provider.requestPermission()
        prefs.update { it.copy(locationConsent = if (p == LocationPermission.Granted) LocationConsent.Granted else LocationConsent.Denied) }
        refresh()
        return p
    }

    suspend fun refresh() {
        val fix = if (prefs.value.locationConsent == LocationConsent.Granted && provider.permission.value == LocationPermission.Granted)
            provider.currentLocation() else null
        _loc.value = if (fix != null) UserLocation(fix, precise = true, label = "Near you") else fallback()
    }

    fun distanceTo(branch: Branch): Double = Geo.distanceMeters(_loc.value.point, branch.geo)
}

// ------------------------------------------------------------------------------------------------------------------

data class SearchOutcome(val page: SearchPage, val offline: Boolean)

class SearchRepository(
    private val api: DealRadarApi,
    private val catalog: CatalogRepository,
    private val store: LocalStore,
    private val clock: TrustedClock,
) {
    private val _recent = MutableStateFlow(store.recentAll())
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    /** Server search with a local fallback over the cached catalogue, so search still works on a train. */
    suspend fun search(req: SearchRequest): SearchOutcome = try {
        SearchOutcome(api.search(req), offline = false)
    } catch (e: ApiException) {
        if (!e.isOffline) throw e
        SearchOutcome(SearchEngine.search(catalog.catalog.value.docs(), req, clock.now()), offline = true)
    }

    fun suggest(prefix: String): List<String> = SearchEngine.suggest(catalog.catalog.value.docs(), prefix, clock.now())

    fun remember(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        store.recentPut(q, clock.now().toEpochMilliseconds()); _recent.value = store.recentAll()
    }

    fun forget(query: String) { store.recentRemove(query); _recent.value = store.recentAll() }
    fun clear() { store.recentClear(); _recent.value = store.recentAll() }
    fun reload() { _recent.value = store.recentAll() }
}

data class CompareOutcome(val comparison: ProductComparison, val fromCache: Boolean)

class CompareRepository(private val api: DealRadarApi, private val store: LocalStore, private val clock: TrustedClock) {
    suspend fun compare(productId: String, variantId: String?): CompareOutcome {
        val key = "$productId|${variantId.orEmpty()}"
        return try {
            val c = api.compare(productId, variantId)
            store.putCache("comparison", key, c, ProductComparison.serializer(), clock.now().toEpochMilliseconds())
            store.putCache("comparison", "$productId|${c.variantId}", c, ProductComparison.serializer(), clock.now().toEpochMilliseconds())
            CompareOutcome(c, fromCache = false)
        } catch (e: ApiException) {
            if (!e.isOffline) throw e
            val cached = store.getCache("comparison", key, ProductComparison.serializer()) ?: throw e
            CompareOutcome(cached, fromCache = true)
        }
    }

    companion object {
        /** Lowest total landed price among in-stock NEW listings: the price we alert on. */
        fun lowestTotal(c: ProductComparison): Money? =
            c.prices.filter { it.inStock && it.condition == ItemCondition.New }.minOfOrNull { it.total }
    }
}

// ------------------------------------------------------------------------------------------------------------------

/**
 * What a real backend job would do server-side after each catalogue change: refresh watched prices, then evaluate the
 * alert rules. It runs here so the offline mock demonstrates the full flow; see [AlertEvaluator] for the rules.
 */
class SyncCoordinator(
    private val catalog: CatalogRepository,
    private val saved: SavedRepository,
    private val watchlist: WatchlistRepository,
    private val alerts: AlertsRepository,
    private val compare: CompareRepository,
    private val prefs: PrefsRepository,
    private val location: LocationRepository,
    private val clock: TrustedClock,
    private val ids: IdGen,
) {
    suspend fun syncAll(): Boolean {
        val outcome = catalog.refresh()
        if (!outcome.success) return false
        saved.refreshSnapshots(catalog.catalog.value.offers)
        refreshWatchedPrices()
        evaluate(outcome.newOffers)
        return true
    }

    private suspend fun refreshWatchedPrices() {
        val prices = mutableMapOf<String, Money?>()
        for (item in watchlist.items.value.filter { it.kind == WatchKind.Variant && it.productId != null }) {
            runCatching { compare.compare(item.productId!!, item.refId) }.onSuccess { o ->
                prices[item.refId] = CompareRepository.lowestTotal(o.comparison)
            }
        }
        watchlist.setPrices(prices)
    }

    fun evaluate(newOffers: List<Offer>) {
        val now = clock.now()
        val p = prefs.value
        val cat = catalog.catalog.value
        val recent = alerts.events.value
        val decisions = AlertEvaluator.evaluateWatchlist(
            now, p, watchlist.items.value, watchlist.prices.value, cat.offers.associateBy { it.id }, recent
        ) { ids.next("a") }
        decisions.forEach { d -> d.updatedWatch?.let(watchlist::put) }
        val nearby = AlertEvaluator.evaluateNewNearby(
            now, p, newOffers.filter { OfferRules.isPublic(it, now) },
            { o -> cat.branchesOf(o).minOfOrNull { location.distanceTo(it) } }, recent + decisions.map { it.event }
        ) { ids.next("a") }
        alerts.publish(decisions.map { it.event } + listOfNotNull(nearby))
    }
}
