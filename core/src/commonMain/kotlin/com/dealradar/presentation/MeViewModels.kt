package com.dealradar.presentation

import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.SavedOffer
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.UiMessage
import com.dealradar.data.repo.WalletRepository
import com.dealradar.data.repo.WatchlistRepository
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.Visibility
import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.AlertType
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.RedemptionStatus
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
// Saved
// ------------------------------------------------------------------------------------------------------------------

enum class SavedSort(val label: String) { RecentlySaved("Recently saved"), EndingSoon("Ending soon"), BiggestDiscount("Biggest discount") }

data class SavedRow(val offer: Offer, val savedAt: Instant, val visibility: Visibility, val merchantName: String) {
    val live get() = visibility == Visibility.Live
}

data class SavedState(
    val live: List<SavedRow> = emptyList(),
    val ended: List<SavedRow> = emptyList(),
    val sort: SavedSort = SavedSort.RecentlySaved,
    val endingSoonCount: Int = 0,
) { val isEmpty get() = live.isEmpty() && ended.isEmpty() }

class SavedViewModel(
    scope: CoroutineScope,
    private val saved: SavedRepository,
    catalog: CatalogRepository,
    private val clock: AppClock,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val sort = MutableStateFlow(SavedSort.RecentlySaved)

    val state: StateFlow<SavedState> = combine(saved.saved, catalog.catalog, sort, ticker(30_000)) { list, cat, s, _ ->
        val now = clock.now()
        val rows = list.map { SavedRow(it.offer, it.savedAt, OfferRules.visibility(it.offer, now), cat.merchantOf(it.offer)?.name ?: "") }
        val live = rows.filter { it.live }.let { l ->
            when (s) {
                SavedSort.RecentlySaved -> l.sortedByDescending { it.savedAt }
                SavedSort.EndingSoon -> l.sortedBy { it.offer.expiresAt }
                SavedSort.BiggestDiscount -> l.sortedByDescending { OfferRules.headlinePercent(it.offer) ?: 0 }
            }
        }
        SavedState(live, rows.filter { !it.live }.sortedByDescending { it.savedAt }, s, live.count { OfferRules.endingSoon(it.offer, now) })
    }.asState(SavedState())

    fun setSort(s: SavedSort) { sort.value = s }

    fun remove(offer: Offer) {
        saved.remove(offer.id)
        bus.show("Removed “${offer.title}”", UiMessage.Kind.Info, "Undo", "undo-save")
    }

    fun undoRemove() { saved.undoLastRemoval() }

    fun clearEnded() { state.value.ended.forEach { saved.remove(it.offer.id) }; bus.show("Cleared ended deals", UiMessage.Kind.Info) }
}

// ------------------------------------------------------------------------------------------------------------------
// Watchlist (price + expiry alerts)
// ------------------------------------------------------------------------------------------------------------------

enum class WatchStatus { TargetReached, Dropped, Rose, Flat, NoPrice, EndsSoon, Ended, Waiting }

data class WatchRow(
    val item: WatchItem,
    val current: Money?,
    val baseline: Money?,
    /** negative = cheaper than when you started watching */
    val changePercent: Int?,
    val status: WatchStatus,
    val expiresAt: Instant?,
    val productId: String?,
)

data class WatchlistState(val rows: List<WatchRow> = emptyList(), val loading: Boolean = false) {
    val isEmpty get() = rows.isEmpty()
    val priceCount get() = rows.count { it.item.kind == WatchKind.Variant }
    val offerCount get() = rows.count { it.item.kind == WatchKind.Offer }
}

class WatchlistViewModel(
    scope: CoroutineScope,
    private val watchlist: WatchlistRepository,
    private val catalog: CatalogRepository,
    private val clock: AppClock,
    private val bus: MessageBus,
    private val sync: com.dealradar.data.repo.SyncCoordinator,
) : ViewModel(scope) {
    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<WatchlistState> = combine(watchlist.items, watchlist.prices, catalog.catalog, refreshing, ticker(30_000)) { items, prices, cat, r, _ ->
        val now = clock.now()
        WatchlistState(items.map { w ->
            when (w.kind) {
                WatchKind.Variant -> {
                    val cur = prices[w.refId]
                    val base = w.baseline
                    val change = if (cur != null && base != null && base.minor > 0) (((cur.minor - base.minor) * 100.0) / base.minor).toInt() else null
                    val status = when {
                        cur == null -> WatchStatus.NoPrice
                        w.target != null && cur <= w.target -> WatchStatus.TargetReached
                        change != null && change <= -3 -> WatchStatus.Dropped
                        change != null && change >= 3 -> WatchStatus.Rose
                        else -> WatchStatus.Flat
                    }
                    WatchRow(w, cur, base, change, status, null, w.productId)
                }
                WatchKind.Offer -> {
                    val offer = cat.offer(w.refId)
                    val status = when {
                        offer == null || !OfferRules.isPublic(offer, now) -> WatchStatus.Ended
                        OfferRules.endingSoon(offer, now) -> WatchStatus.EndsSoon
                        else -> WatchStatus.Waiting
                    }
                    WatchRow(w, null, null, null, status, offer?.expiresAt, null)
                }
            }
        }.sortedWith(compareBy<WatchRow> { it.status == WatchStatus.Ended }.thenByDescending { it.item.createdAt }), r)
    }.asState(WatchlistState())

    fun remove(row: WatchRow) { watchlist.remove(row.item.id); bus.show("Stopped watching “${row.item.title}”", UiMessage.Kind.Info) }

    /** Price alert target changes keep the original baseline so "since you started watching" stays truthful. */
    fun setTarget(row: WatchRow, target: Money?) { watchlist.put(row.item.copy(target = target, lastNotified = null)) }
    fun setAlertOnDrop(row: WatchRow, v: Boolean) { watchlist.put(row.item.copy(alertOnDrop = v)) }
    fun setAlertOnExpiry(row: WatchRow, v: Boolean) { watchlist.put(row.item.copy(alertOnExpiry = v)) }

    fun refresh() { scope.launch { refreshing.value = true; sync.syncAll(); refreshing.value = false } }
}

// ------------------------------------------------------------------------------------------------------------------
// Wallet (claimed codes + savings)
// ------------------------------------------------------------------------------------------------------------------

data class WalletRow(val redemption: Redemption, val status: RedemptionStatus)

data class WalletState(
    val active: List<WalletRow> = emptyList(),
    val history: List<WalletRow> = emptyList(),
    val totalSaved: Money = Money.ZERO,
    val redeemedCount: Int = 0,
) { val isEmpty get() = active.isEmpty() && history.isEmpty() }

class WalletViewModel(
    scope: CoroutineScope,
    private val wallet: WalletRepository,
    private val bus: MessageBus,
    private val actions: PlatformActions,
) : ViewModel(scope) {
    val state: StateFlow<WalletState> = combine(wallet.redemptions, ticker(15_000)) { list, _ ->
        val rows = list.map { WalletRow(it, wallet.effectiveStatus(it)) }
        WalletState(
            active = rows.filter { it.status == RedemptionStatus.Active }.sortedBy { it.redemption.expiresAt },
            history = rows.filter { it.status != RedemptionStatus.Active }.sortedByDescending { it.redemption.createdAt },
            totalSaved = wallet.totalSaved, redeemedCount = rows.count { it.status == RedemptionStatus.Redeemed },
        )
    }.asState(WalletState())

    init { scope.launch { while (true) { wallet.refreshStatuses(); kotlinx.coroutines.delay(10_000) } } }

    fun redemption(id: String): Redemption? = wallet.redemptions.value.firstOrNull { it.id == id }
    fun copy(code: String) { actions.copyToClipboard(code); bus.show("Code copied", UiMessage.Kind.Success) }
}

/** Live status for the full-screen pass: flips to "Redeemed" the moment the merchant confirms the code. */
class PassViewModel(scope: CoroutineScope, private val redemptionId: String, private val wallet: WalletRepository, private val clock: AppClock, private val actions: PlatformActions, private val bus: MessageBus) : ViewModel(scope) {
    data class PassState(val redemption: Redemption? = null, val status: RedemptionStatus = RedemptionStatus.Active, val now: Instant)

    val state: StateFlow<PassState> = combine(wallet.redemptions, ticker(1_000)) { list, _ ->
        val r = list.firstOrNull { it.id == redemptionId }
        PassState(r, r?.let(wallet::effectiveStatus) ?: RedemptionStatus.Expired, clock.now())
    }.asState(PassState(now = clock.now()))

    init { scope.launch { while (true) { wallet.refreshStatuses(); kotlinx.coroutines.delay(4_000) } } }

    fun copy(code: String) { actions.copyToClipboard(code); bus.show("Code copied", UiMessage.Kind.Success) }
}

// ------------------------------------------------------------------------------------------------------------------
// Alerts inbox
// ------------------------------------------------------------------------------------------------------------------

data class AlertsState(val events: List<AlertEvent> = emptyList(), val filter: AlertType? = null, val unread: Int = 0, val counts: Map<AlertType, Int> = emptyMap())

class AlertsViewModel(
    scope: CoroutineScope,
    private val alerts: AlertsRepository,
    private val watchlist: WatchlistRepository,
) : ViewModel(scope) {
    private val filter = MutableStateFlow<AlertType?>(null)

    val state: StateFlow<AlertsState> = combine(alerts.events, filter) { ev, f ->
        AlertsState(ev.filter { f == null || it.type == f }.sortedByDescending { it.createdAt }, f, ev.count { !it.read }, ev.groupingBy { it.type }.eachCount())
    }.asState(AlertsState())

    fun setFilter(t: AlertType?) { filter.value = t }
    fun markAllRead() = alerts.markAllRead()

    /** Marks the alert read and says where it should lead. */
    fun open(e: AlertEvent): Route? {
        alerts.markRead(e.id)
        return when (e.refKind) {
            WatchKind.Offer -> e.refId?.let { Route.OfferDetail(it) }
            WatchKind.Variant -> e.refId?.let { v -> watchlist.find(WatchKind.Variant, v)?.productId?.let { Route.Compare(it, v) } }
            null -> null
        }
    }
}
