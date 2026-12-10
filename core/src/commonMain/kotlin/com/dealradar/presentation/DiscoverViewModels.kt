package com.dealradar.presentation

import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.Catalog
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.DeckRepository
import com.dealradar.data.repo.LocationRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.SearchRepository
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.data.repo.UiMessage
import com.dealradar.data.repo.UserLocation
import com.dealradar.data.repo.WalletRepository
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.domain.logic.Blip
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.Nearby
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SearchHit
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.logic.SortOrder
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.City
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.WatchItem
import com.dealradar.domain.model.WatchKind
import com.dealradar.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

// ------------------------------------------------------------------------------------------------------------------
// Home
// ------------------------------------------------------------------------------------------------------------------

data class CategoryChip(val category: Category, val count: Int)
data class DealCollection(val id: String, val title: String, val subtitle: String, val glyph: String, val deals: List<DealCard>)
data class PriceDrop(val item: WatchItem, val now: Money, val was: Money, val percent: Int)

data class HomeState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val offline: Boolean = false,
    val lastSynced: Instant? = null,
    val city: City = Cities.lahore,
    val locationLabel: String = "",
    val locationPrecise: Boolean = false,
    val radiusKm: Int = 5,
    /** Top deals for this user: transparent score, plus a boost for chosen interests. */
    val forYou: List<DealCard> = emptyList(),
    /** Ending within 3 hours. */
    val flash: List<DealCard> = emptyList(),
    val endingToday: List<DealCard> = emptyList(),
    val nearby: List<DealCard> = emptyList(),
    val categories: List<CategoryChip> = emptyList(),
    val collections: List<DealCollection> = emptyList(),
    val priceDrops: List<PriceDrop> = emptyList(),
    /** Live deals with a bank-card discount, for the cards the person holds first (see [CardOffers.forYou]). */
    val cardDeals: List<DealCard> = emptyList(),
    val savedCount: Int = 0,
    val totalSaved: Money = Money.ZERO,
    val activeCodes: Int = 0,
    val unread: Int = 0,
    val radarCount: Int = 0,
    val liveCount: Int = 0,
)

class HomeViewModel(
    scope: CoroutineScope,
    private val catalog: CatalogRepository,
    location: LocationRepository,
    prefs: PrefsRepository,
    private val saved: SavedRepository,
    watchlist: WatchlistRepository,
    wallet: WalletRepository,
    alerts: AlertsRepository,
    private val sync: SyncCoordinator,
    private val clock: AppClock,
    private val bus: MessageBus,
) : ViewModel(scope) {

    private data class Core(val forYou: List<DealCard>, val flash: List<DealCard>, val endingToday: List<DealCard>, val nearby: List<DealCard>,
                            val categories: List<CategoryChip>, val collections: List<DealCollection>, val cardDeals: List<DealCard>, val radarCount: Int, val live: Int)

    private val core = combine(catalog.catalog, location.current, prefs.prefs, saved.saved, ticker(30_000)) { cat, loc, p, sv, _ ->
        compute(cat, loc, p.interests, p.radiusKm, p.myBanks, sv.map { it.offer.id }.toSet(), clock.now())
    }

    val state: StateFlow<HomeState> = combine(
        core, catalog.sync, location.current, prefs.prefs, combine(saved.saved, watchlist.items, watchlist.prices, wallet.redemptions, alerts.events) { sv, items, prices, red, ev ->
            Extras(sv.size, drops(items, prices), wallet.totalSaved, red.count { wallet.effectiveStatus(it) == RedemptionStatus.Active }, ev.count { !it.read })
        },
    ) { c, sync, loc, p, x ->
        HomeState(
            loading = catalog.catalog.value.offers.isEmpty() && (sync.refreshing || sync.lastSuccess == null && !sync.offline),
            refreshing = sync.refreshing, offline = sync.offline, lastSynced = sync.lastSuccess,
            city = Cities.byId(p.city), locationLabel = loc.label, locationPrecise = loc.precise, radiusKm = p.radiusKm,
            forYou = c.forYou, flash = c.flash, endingToday = c.endingToday, nearby = c.nearby, categories = c.categories,
            collections = c.collections, cardDeals = c.cardDeals, priceDrops = x.drops, savedCount = x.savedCount, totalSaved = x.totalSaved,
            activeCodes = x.active, unread = x.unread, radarCount = c.radarCount, liveCount = c.live,
        )
    }.asState(HomeState())

    private data class Extras(val savedCount: Int, val drops: List<PriceDrop>, val totalSaved: Money, val active: Int, val unread: Int)

    private fun drops(items: List<WatchItem>, prices: Map<String, Money?>): List<PriceDrop> = items.mapNotNull { w ->
        val now = prices[w.refId] ?: return@mapNotNull null
        val was = w.baseline ?: return@mapNotNull null
        if (now >= was) return@mapNotNull null
        PriceDrop(w, now, was, (((was.minor - now.minor) * 100.0) / was.minor).toInt())
    }.sortedByDescending { it.percent }

    private fun compute(cat: Catalog, loc: UserLocation, interests: Set<Category>, radiusKm: Int, myBanks: Set<String>, savedIds: Set<String>, now: Instant): Core {
        val live = cat.offers.filter { OfferRules.isPublic(it, now) }
        val cards = live.map { DealCards.build(it, cat, loc, savedIds, now) }
        val forYou = cards.sortedByDescending { rank(it, interests) }.take(8)
        val flash = cards.filter { val left = OfferRules.timeLeft(it.offer, now); left > Duration.ZERO && left <= 3.hours }.sortedBy { it.offer.expiresAt }
        val today = cards.filter { OfferRules.endingSoon(it.offer, now) }.sortedBy { it.offer.expiresAt }
        val nearby = cards.filter { (it.distanceMeters ?: Double.MAX_VALUE) <= radiusKm * 1000.0 }.sortedBy { it.distanceMeters }
        val chips = Category.entries.map { c -> CategoryChip(c, live.count { it.category == c }) }.filter { it.count > 0 }
        val radar = Nearby.blips(cat.docs(), loc.point, radiusKm * 1000.0, now).map { it.offer.id }.distinct().size
        val byId = cards.associateBy { it.offer.id }
        val cardDeals = CardOffers.forYou(live, myBanks).mapNotNull { byId[it.id] }
        return Core(forYou, flash, today, nearby, chips, collections(cards), cardDeals, radar, live.size)
    }

    private fun rank(c: DealCard, interests: Set<Category>): Int =
        c.score.total + (if (c.offer.category in interests) 15 else 0) - (if (c.offer.sponsored) 5 else 0)

    /** Rule-based "collections": shown only when they have content, never padded with weak deals. */
    private fun collections(cards: List<DealCard>): List<DealCollection> {
        fun priced(c: DealCard) = SearchEngine.effectivePrice(c.offer)
        val list = listOf(
            DealCollection("bogo", "Buy one, get one", "Double the fun", "⇄", cards.filter { it.offer.discount is Discount.BuyGet }),
            DealCollection("under1k", "Under Rs 1,000", "Pocket-friendly picks", "₨", cards.filter { priced(it)?.let { p -> p <= Money.rupees(1000) } == true }.sortedBy { priced(it) }),
            DealCollection("free", "Free extras", "Something on the house", "★", cards.filter { it.offer.discount is Discount.FreeItem }),
            DealCollection("big", "Half price or better", "50%+ off, price evidence shown", "%", cards.filter { (OfferRules.headlinePercent(it.offer) ?: 0) >= 50 }),
            DealCollection("tea", "Chai o' clock", "Cafés near you", "☕", cards.filter { it.offer.category == Category.Cafe }),
        )
        return list.filter { it.deals.size >= 2 }.map { it.copy(deals = it.deals.take(8)) }
    }

    fun refresh() { scope.launch { if (!sync.syncAll()) bus.show("Couldn't refresh. Showing saved deals.", UiMessage.Kind.Error) } }

    fun toggleSave(offer: Offer) {
        val now = saved.toggle(offer)
        bus.show(if (now) "Saved “${offer.title}”" else "Removed from saved", UiMessage.Kind.Success, if (now) null else "Undo", if (now) null else "undo-save")
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Search / Explore
// ------------------------------------------------------------------------------------------------------------------

data class SearchState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val hits: List<SearchHit> = emptyList(),
    /** [hits] decorated for display (merchant, distance, score, saved). */
    val cards: List<DealCard> = emptyList(),
    val products: List<com.dealradar.domain.model.Product> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val corrected: String? = null,
    val partial: Boolean = false,
    val offline: Boolean = false,
    val error: String? = null,
    val suggestions: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val trending: List<String> = emptyList(),
    /** The most-saved live deals that come with a bank-card discount, shown under the trending searches. */
    val trendingCards: List<DealCard> = emptyList(),
    val savedIds: Set<String> = emptySet(),
    val searched: Boolean = false,
) {
    val isBrowsing get() = query.isBlank() && filters.activeCount == 0
}

class SearchViewModel(
    scope: CoroutineScope,
    private val search: SearchRepository,
    private val location: LocationRepository,
    private val prefs: PrefsRepository,
    private val saved: SavedRepository,
    private val catalog: CatalogRepository,
    private val bus: MessageBus,
    private val clock: AppClock,
    initialQuery: String = "",
    initialCategory: Category? = null,
    initialCardsOnly: Boolean = false,
    private val debounceMs: Long = 280,
) : ViewModel(scope) {

    private val _state = MutableStateFlow(
        SearchState(query = initialQuery, filters = SearchFilters(categories = setOfNotNull(initialCategory), cardOffersOnly = initialCardsOnly), recent = search.recent.value, trending = TRENDING)
    )
    val state: StateFlow<SearchState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch { search.recent.collect { r -> _state.update { it.copy(recent = r) } } }
        scope.launch { saved.saved.collect { s -> _state.update { it.withSaved(s.map { x -> x.offer.id }.toSet()) } } }
        scope.launch { catalog.catalog.collect { c -> _state.update { it.copy(products = c.products) } } }
        scope.launch {
            combine(catalog.catalog, prefs.prefs, ticker(60_000)) { c, p, _ -> trendingCardDeals(c, p.city) }.collect { t -> _state.update { it.copy(trendingCards = t) } }
        }
        run(reset = true, immediate = true)
    }

    private fun trendingCardDeals(cat: Catalog, city: String): List<DealCard> {
        val loc = location.current.value; val now = clock.now()
        val live = cat.offers.filter { it.city == city && OfferRules.isPublic(it, now) }
        val byId = live.associateBy { it.id }
        return CardOffers.trending(live).mapNotNull { byId[it.id] }.map { DealCards.build(it, cat, loc, emptySet(), now) }
    }

    private fun SearchState.withSaved(ids: Set<String>) = copy(savedIds = ids, cards = cardsFor(hits, ids))

    private fun cardsFor(hits: List<SearchHit>, savedIds: Set<String>): List<DealCard> {
        val cat = catalog.catalog.value; val loc = location.current.value; val now = clock.now()
        return hits.map { DealCards.build(it.offer, cat, loc, savedIds, now) }
    }

    fun onQuery(q: String) {
        _state.update { it.copy(query = q, suggestions = if (q.length >= 2) search.suggest(q) else emptyList()) }
        run(reset = true, immediate = false)
    }

    fun submit() { search.remember(_state.value.query); _state.update { it.copy(suggestions = emptyList()) }; run(reset = true, immediate = true) }
    fun pick(q: String) { _state.update { it.copy(query = q, suggestions = emptyList()) }; submit() }
    fun forget(q: String) = search.forget(q)
    fun clearRecents() = search.clear()

    fun setFilters(f: SearchFilters) { _state.update { it.copy(filters = f) }; run(reset = true, immediate = true) }
    fun setSort(s: SortOrder) = setFilters(_state.value.filters.copy(sort = s))
    fun toggleCategory(c: Category) {
        val f = _state.value.filters
        setFilters(f.copy(categories = if (c in f.categories) f.categories - c else f.categories + c))
    }
    fun clearFilters() = setFilters(SearchFilters(sort = _state.value.filters.sort))

    fun loadMore() { if (_state.value.hasMore && !_state.value.loadingMore && !_state.value.loading) run(reset = false, immediate = true) }

    fun toggleSave(offer: Offer) {
        val now = saved.toggle(offer)
        bus.show(if (now) "Saved “${offer.title}”" else "Removed from saved", UiMessage.Kind.Success)
    }

    private fun run(reset: Boolean, immediate: Boolean) {
        job?.cancel()
        job = scope.launch {
            if (!immediate) delay(debounceMs)
            val s = _state.value
            val page = if (reset) 0 else (s.hits.size + PAGE - 1) / PAGE
            _state.update { if (reset) it.copy(loading = true, error = null) else it.copy(loadingMore = true) }
            try {
                val city = prefs.value.city
                val out = search.search(SearchRequest(s.query, s.filters, location.current.value.point, page, PAGE, city))
                _state.update {
                    val all = if (reset) out.page.hits else it.hits + out.page.hits
                    it.copy(
                        hits = all, cards = cardsFor(all, it.savedIds), total = out.page.total,
                        hasMore = out.page.hasMore, corrected = out.page.correctedQuery, partial = out.page.partial,
                        offline = out.offline, loading = false, loadingMore = false, searched = true,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, loadingMore = false, error = e.userMessage()) }
            }
        }
    }

    companion object {
        const val PAGE = 10
        val TRENDING = listOf("biryani", "pizza", "coffee", "sneakers", "gym", "laptop", "sasta khana")
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Radar (nearby)
// ------------------------------------------------------------------------------------------------------------------

enum class RadarMode(val label: String) { Radar("Radar"), Map("Map"), List("List") }

data class RadarState(
    val mode: RadarMode = RadarMode.Radar,
    val radiusKm: Int = 3,
    val categories: Set<Category> = emptySet(),
    val blips: List<Blip> = emptyList(),
    val selected: Blip? = null,
    val locationLabel: String = "",
    val precise: Boolean = false,
    val offerCount: Int = 0,
)

class RadarViewModel(
    scope: CoroutineScope,
    private val catalog: CatalogRepository,
    private val location: LocationRepository,
    prefs: PrefsRepository,
    private val clock: AppClock,
) : ViewModel(scope) {
    private data class Controls(val mode: RadarMode, val radiusKm: Int, val categories: Set<Category>, val selectedKey: String?)

    private val controls = MutableStateFlow(Controls(RadarMode.Radar, prefs.value.radiusKm.coerceIn(1, 10), emptySet(), null))

    val state: StateFlow<RadarState> = combine(catalog.catalog, location.current, controls, ticker(30_000)) { cat, loc, c, _ ->
        val blips = Nearby.blips(cat.docs(), loc.point, c.radiusKm * 1000.0, clock.now(), c.categories)
        RadarState(c.mode, c.radiusKm, c.categories, blips, blips.firstOrNull { key(it) == c.selectedKey }, loc.label, loc.precise, blips.map { it.offer.id }.distinct().size)
    }.asState(RadarState(radiusKm = controls.value.radiusKm))

    private fun key(b: Blip) = b.offer.id + "@" + b.branch.id

    fun setMode(m: RadarMode) = controls.update { it.copy(mode = m) }
    fun setRadius(km: Int) = controls.update { it.copy(radiusKm = km, selectedKey = null) }
    fun toggleCategory(c: Category) = controls.update { it.copy(categories = if (c in it.categories) it.categories - c else it.categories + c, selectedKey = null) }
    fun select(b: Blip?) = controls.update { it.copy(selectedKey = b?.let(::key)) }
    fun recenter() { scope.launch { location.refresh() } }
}

// ------------------------------------------------------------------------------------------------------------------
// Deal Deck (swipe to save / skip)
// ------------------------------------------------------------------------------------------------------------------

data class DeckState(
    val cards: List<DealCard> = emptyList(),
    val savedThisSession: Int = 0,
    val skippedThisSession: Int = 0,
    val canUndo: Boolean = false,
    val loading: Boolean = true,
)

class DeckViewModel(
    scope: CoroutineScope,
    catalog: CatalogRepository,
    location: LocationRepository,
    prefs: PrefsRepository,
    private val saved: SavedRepository,
    private val deck: DeckRepository,
    private val clock: AppClock,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private enum class Act { Save, Skip }
    private data class Last(val offer: Offer, val act: Act)
    private val session = MutableStateFlow(Triple(0, 0, null as Last?))

    val state: StateFlow<DeckState> = combine(catalog.catalog, location.current, prefs.prefs, saved.saved, deck.dismissed) { cat, loc, p, sv, dis ->
        val now = clock.now()
        val savedIds = sv.map { it.offer.id }.toSet()
        cat.offers.filter { OfferRules.isPublic(it, now) && it.id !in savedIds && it.id !in dis }
            .map { DealCards.build(it, cat, loc, savedIds, now) }
            .sortedByDescending { it.score.total + (if (it.offer.category in p.interests) 15 else 0) }
    }.let { q -> combine(q, session) { cards, (s, k, last) -> DeckState(cards, s, k, last != null, loading = false) } }.asState(DeckState())

    fun swipeRight(card: DealCard) {
        if (!saved.isSaved(card.id)) saved.toggle(card.offer)
        session.update { (s, k, _) -> Triple(s + 1, k, Last(card.offer, Act.Save)) }
    }

    fun swipeLeft(card: DealCard) {
        deck.dismiss(card.id)
        session.update { (s, k, _) -> Triple(s, k + 1, Last(card.offer, Act.Skip)) }
    }

    fun undo() {
        val last = session.value.third ?: return
        when (last.act) {
            Act.Save -> { saved.remove(last.offer.id); session.update { (s, k, _) -> Triple(s - 1, k, null) } }
            Act.Skip -> { deck.restore(last.offer.id); session.update { (s, k, _) -> Triple(s, k - 1, null) } }
        }
    }

    fun resetSkipped() { deck.reset(); bus.show("Skipped deals are back in the deck.", UiMessage.Kind.Info) }
}
