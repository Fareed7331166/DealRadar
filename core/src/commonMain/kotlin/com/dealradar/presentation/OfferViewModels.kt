package com.dealradar.presentation

import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.CompareRepository
import com.dealradar.data.repo.LocationRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.OfferLookup
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.UiMessage
import com.dealradar.data.repo.WalletRepository
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.domain.logic.DealScore
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.OfferText
import com.dealradar.domain.logic.PriceInsight
import com.dealradar.domain.logic.PriceInsights
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.PriceObservation
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.SellerPrice
import com.dealradar.domain.model.WatchItem
import com.dealradar.domain.model.WatchKind
import com.dealradar.platform.AppClock
import com.dealradar.platform.PlatformActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

// ------------------------------------------------------------------------------------------------------------------
// Offer detail
// ------------------------------------------------------------------------------------------------------------------

data class BranchInfo(val branch: Branch, val distanceMeters: Double)

data class DetailState(
    val loading: Boolean = true,
    val offer: Offer? = null,
    val merchant: Merchant? = null,
    val branches: List<BranchInfo> = emptyList(),
    val score: DealScore? = null,
    val saved: Boolean = false,
    val watching: Boolean = false,
    val redemption: Redemption? = null,
    /** Shown from the local cache because the network was unavailable. */
    val stale: Boolean = false,
    /** The server says this offer has ended (we may still show the last known copy). */
    val ended: Boolean = false,
    val notFound: Boolean = false,
    val offlineNoCache: Boolean = false,
    val related: List<DealCard> = emptyList(),
    val claiming: Boolean = false,
    val reportSent: Boolean = false,
    val reporting: Boolean = false,
) {
    val productId get() = offer?.productId
}

sealed interface DetailEffect {
    data object NeedSignIn : DetailEffect
    data class OpenPass(val redemptionId: String) : DetailEffect
    data class OpenCompare(val productId: String) : DetailEffect
}

class OfferDetailViewModel(
    scope: CoroutineScope,
    private val offerId: String,
    private val catalog: CatalogRepository,
    private val location: LocationRepository,
    private val saved: SavedRepository,
    private val watchlist: WatchlistRepository,
    private val wallet: WalletRepository,
    private val auth: AuthRepository,
    private val actions: PlatformActions,
    private val clock: AppClock,
    private val bus: MessageBus,
) : ViewModel(scope) {

    private data class Loaded(val loading: Boolean = true, val offer: Offer? = null, val stale: Boolean = false, val ended: Boolean = false,
                              val notFound: Boolean = false, val offlineNoCache: Boolean = false)

    private val loaded = MutableStateFlow(Loaded())
    private data class Flags(val claiming: Boolean = false, val reporting: Boolean = false, val reportSent: Boolean = false)
    private val flags = MutableStateFlow(Flags())
    val effects = Effects<DetailEffect>()

    val state: StateFlow<DetailState> = combine(
        loaded, catalog.catalog, location.current, flags,
        combine(saved.saved, watchlist.items, wallet.redemptions) { s, w, r -> Triple(s, w, r) },
    ) { l, cat, loc, fl, (sv, watch, red) ->
        val offer = l.offer ?: sv.firstOrNull { it.offer.id == offerId }?.offer?.takeIf { l.ended || l.notFound }
        val now = clock.now()
        val branches = offer?.let { o -> cat.branchesOf(o).map { BranchInfo(it, Geo.distanceMeters(loc.point, it.geo)) }.sortedBy { it.distanceMeters } }.orEmpty()
        val savedIds = sv.map { it.offer.id }.toSet()
        DetailState(
            loading = l.loading, offer = offer, merchant = offer?.let(cat::merchantOf), branches = branches,
            score = offer?.let { DealScorer.score(it, now, if (loc.precise) branches.firstOrNull()?.distanceMeters else null) },
            saved = offerId in savedIds, watching = watch.any { it.kind == WatchKind.Offer && it.refId == offerId },
            redemption = red.firstOrNull { it.offerId == offerId && wallet.effectiveStatus(it) == com.dealradar.domain.model.RedemptionStatus.Active },
            stale = l.stale, ended = l.ended || (offer != null && !OfferRules.isPublic(offer, now) && l.offer != null && now >= offer.expiresAt),
            notFound = l.notFound, offlineNoCache = l.offlineNoCache,
            related = offer?.let { o ->
                cat.offers.filter { it.id != o.id && OfferRules.isPublic(it, now) && (it.merchantId == o.merchantId || it.category == o.category) }
                    .sortedByDescending { (if (it.merchantId == o.merchantId) 1 else 0) * 100 + it.saves }
                    .take(6).map { DealCards.build(it, cat, loc, savedIds, now) }
            }.orEmpty(),
            claiming = fl.claiming, reporting = fl.reporting, reportSent = fl.reportSent,
        )
    }.asState(DetailState())

    init { load() }

    fun load() {
        scope.launch {
            loaded.update { it.copy(loading = true) }
            when (val r = catalog.lookup(offerId)) {
                is OfferLookup.Found -> loaded.value = Loaded(false, r.offer, stale = r.stale)
                is OfferLookup.Ended -> loaded.value = Loaded(false, r.lastKnown, ended = true)
                OfferLookup.NotFound -> loaded.value = Loaded(false, notFound = true)
                OfferLookup.Offline -> loaded.value = Loaded(false, offlineNoCache = true)
            }
        }
    }

    fun toggleSave() {
        val o = state.value.offer ?: return
        val now = saved.toggle(o)
        bus.show(if (now) "Saved for later" else "Removed from saved", UiMessage.Kind.Success)
    }

    /** Offer-level watch = "remind me before it ends". Price-target alerts live on the Compare screen. */
    fun toggleWatch() {
        val s = state.value
        val o = s.offer ?: return
        if (s.watching) {
            watchlist.find(WatchKind.Offer, o.id)?.let { watchlist.remove(it.id) }
            bus.show("Reminder removed", UiMessage.Kind.Info)
        } else {
            watchlist.watchOffer(o)
            bus.show("We'll remind you before it ends", UiMessage.Kind.Success)
        }
    }

    fun claim(branchId: String?) {
        val s = state.value
        val o = s.offer ?: return
        s.redemption?.let { return effects.emit(DetailEffect.OpenPass(it.id)) }
        if (auth.session.value == null) return effects.emit(DetailEffect.NeedSignIn)
        if (!OfferRules.isPublic(o, clock.now())) return bus.show("This offer has ended.", UiMessage.Kind.Error)
        scope.launch {
            flags.update { it.copy(claiming = true) }
            try {
                val r = wallet.claim(o, branchId ?: s.branches.firstOrNull()?.branch?.id)
                effects.emit(DetailEffect.OpenPass(r.id))
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            flags.update { it.copy(claiming = false) }
        }
    }

    fun report(reason: ReportReason, note: String) {
        scope.launch {
            flags.update { it.copy(reporting = true) }
            try {
                catalog.report(offerId, reason, note)
                flags.update { it.copy(reportSent = true) }
                bus.show("Thanks. We'll review this offer.", UiMessage.Kind.Success)
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            flags.update { it.copy(reporting = false) }
        }
    }

    fun openDirections(b: Branch) = actions.openDirections(state.value.merchant?.name ?: b.name, b.geo)
    fun share() { val o = state.value.offer ?: return; actions.share(OfferText.share(o, state.value.merchant, clock.now())) }
    fun copyCode(code: String) { actions.copyToClipboard(code); bus.show("Code copied", UiMessage.Kind.Success) }
    fun openCompare() { state.value.productId?.let { effects.emit(DetailEffect.OpenCompare(it)) } }
    fun openLink() { state.value.offer?.affiliateUrl?.let(actions::openUrl) }
}

// ------------------------------------------------------------------------------------------------------------------
// Compare
// ------------------------------------------------------------------------------------------------------------------

enum class PriceSort(val label: String) { Total("Total cost"), ItemPrice("Item price"), Freshest("Freshest") }

data class CompareState(
    val loading: Boolean = true,
    val error: String? = null,
    val fromCache: Boolean = false,
    val product: Product? = null,
    val variantId: String? = null,
    val prices: List<SellerPrice> = emptyList(),
    val hiddenCount: Int = 0,
    val best: SellerPrice? = null,
    val history: List<PriceObservation> = emptyList(),
    val insight: PriceInsight? = null,
    val watch: WatchItem? = null,
    val onlyNew: Boolean = true,
    val inStockOnly: Boolean = true,
    val sort: PriceSort = PriceSort.Total,
    val savingsVsHighest: Money? = null,
    val variantLabel: String = "",
) {
    val target get() = watch?.target
}

class CompareViewModel(
    scope: CoroutineScope,
    private val productId: String,
    initialVariant: String?,
    private val compare: CompareRepository,
    private val watchlist: WatchlistRepository,
    private val actions: PlatformActions,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private data class Data(val loading: Boolean = true, val error: String? = null, val fromCache: Boolean = false, val c: com.dealradar.domain.model.ProductComparison? = null)
    private data class Opts(val onlyNew: Boolean = true, val inStock: Boolean = true, val sort: PriceSort = PriceSort.Total)

    private val data = MutableStateFlow(Data())
    private val opts = MutableStateFlow(Opts())
    private var requested: String? = initialVariant

    val state: StateFlow<CompareState> = combine(data, opts, watchlist.items) { d, o, items ->
        val c = d.c ?: return@combine CompareState(loading = d.loading, error = d.error)
        val all = c.prices
        val filtered = all.filter { (!o.onlyNew || it.condition == ItemCondition.New) && (!o.inStock || it.inStock) }
        val sorted = when (o.sort) {
            PriceSort.Total -> filtered.sortedBy { it.total }
            PriceSort.ItemPrice -> filtered.sortedBy { it.price }
            PriceSort.Freshest -> filtered.sortedByDescending { it.checkedAt }
        }
        val best = filtered.filter { it.inStock }.minByOrNull { it.total }
        val current = CompareRepository.lowestTotal(c)
        val highest = filtered.filter { it.inStock }.maxOfOrNull { it.total }
        CompareState(
            loading = d.loading, error = d.error, fromCache = d.fromCache, product = c.product, variantId = c.variantId,
            prices = sorted, hiddenCount = all.size - filtered.size, best = best, history = c.history.sortedBy { it.at },
            insight = PriceInsights.analyse(c.history, current), watch = items.firstOrNull { it.kind == WatchKind.Variant && it.refId == c.variantId },
            onlyNew = o.onlyNew, inStockOnly = o.inStock, sort = o.sort,
            savingsVsHighest = if (best != null && highest != null && highest > best.total) highest - best.total else null,
            variantLabel = c.product.variants.firstOrNull { it.id == c.variantId }?.label.orEmpty(),
        )
    }.asState(CompareState())

    init { load() }

    fun load() {
        scope.launch {
            data.update { it.copy(loading = true, error = null) }
            try {
                val out = compare.compare(productId, requested)
                data.value = Data(false, null, out.fromCache, out.comparison)
            } catch (e: Exception) {
                data.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    fun selectVariant(id: String) { if (id == state.value.variantId) return; requested = id; load() }
    fun setOnlyNew(v: Boolean) = opts.update { it.copy(onlyNew = v) }
    fun setInStockOnly(v: Boolean) = opts.update { it.copy(inStock = v) }
    fun setSort(s: PriceSort) = opts.update { it.copy(sort = s) }

    /** Creates or updates the price alert for the current variant. Pass null to keep watching without a target. */
    fun setTarget(target: Money?) {
        val s = state.value
        val p = s.product ?: return
        val v = s.variantId ?: return
        val current = CompareRepository.lowestTotal(data.value.c ?: return)
        watchlist.watchVariant(p.id, v, "${p.name} · ${s.variantLabel}", current, target, p.art)
        watchlist.setPrices(mapOf(v to current))
        bus.show(if (target != null) "Alert set for ${com.dealradar.domain.logic.Fmt.money(target)}" else "Watching this price", UiMessage.Kind.Success)
    }

    fun stopWatching() {
        state.value.watch?.let { watchlist.remove(it.id); bus.show("Stopped watching", UiMessage.Kind.Info) }
    }

    fun open(p: SellerPrice) { p.url?.let(actions::openUrl) ?: bus.show("Visit ${p.sellerName} in store.", UiMessage.Kind.Info) }
}
