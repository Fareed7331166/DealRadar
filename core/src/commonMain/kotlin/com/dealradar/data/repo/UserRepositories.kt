package com.dealradar.data.repo

import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.Session
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.AlertType
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.UserPrefs
import com.dealradar.domain.model.WatchItem
import com.dealradar.domain.model.WatchKind
import com.dealradar.platform.AppClock
import com.dealradar.platform.LocalNotifier
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.Instant
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.random.Random

/** One-shot UI messages (snackbars) emitted from anywhere in the shared code. */
data class UiMessage(val text: String, val kind: Kind = Kind.Info, val actionLabel: String? = null, val actionId: String? = null) {
    enum class Kind { Info, Success, Error }
}

class MessageBus {
    private val _flow = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _flow.asSharedFlow()
    fun show(text: String, kind: UiMessage.Kind = UiMessage.Kind.Info, actionLabel: String? = null, actionId: String? = null) {
        _flow.tryEmit(UiMessage(text, kind, actionLabel, actionId))
    }
}

class IdGen {
    fun next(prefix: String) = "${prefix}_${Random.nextLong(0, Long.MAX_VALUE).toString(36)}"
}

// ------------------------------------------------------------------------------------------------------------------

class PrefsRepository(private val store: LocalStore) {
    private val _prefs = MutableStateFlow(store.getJson("prefs", UserPrefs.serializer()) ?: UserPrefs())
    val prefs: StateFlow<UserPrefs> = _prefs.asStateFlow()
    val value: UserPrefs get() = _prefs.value

    fun update(block: (UserPrefs) -> UserPrefs) {
        val next = block(_prefs.value)
        _prefs.value = next
        store.putJson("prefs", next, UserPrefs.serializer())
    }

    fun reset() { _prefs.value = UserPrefs(); store.kvRemove("prefs") }
}

/**
 * Holds the auth session. NOTE: persisted in the app database for the mock stage. Before production, back this with the
 * platform keystore (Android Keystore / iOS Keychain) behind the same interface.
 */
class SessionHolder(private val store: LocalStore) {
    private val _session = MutableStateFlow(store.getJson("session", Session.serializer()))
    val session: StateFlow<Session?> = _session.asStateFlow()
    fun token(): String? = _session.value?.token

    fun set(s: Session?) {
        _session.value = s
        if (s == null) store.kvRemove("session") else store.putJson("session", s, Session.serializer())
    }
}

class AuthRepository(
    private val api: DealRadarApi,
    private val holder: SessionHolder,
    private val prefs: PrefsRepository,
    /** Set only against the real backend: signing out must also end the Firebase session on the device. */
    private val phoneAuth: com.dealradar.data.remote.PhoneAuth? = null,
    /** What the demo build shows on this platform (Google on Android, Apple on iOS). Unused against the real backend. */
    private val demoProviders: List<com.dealradar.data.remote.SocialProvider> = emptyList(),
    private val nowMs: () -> Long = { kotlinx.datetime.Clock.System.now().toEpochMilliseconds() },
) {
    private companion object { const val ROLE_CHECK_MS = 5 * 60_000L; const val ROLE_FORCE_GAP_MS = 15_000L }

    val session: StateFlow<Session?> get() = holder.session

    suspend fun requestOtp(phone: String) = api.requestOtp(phone)

    suspend fun verify(phone: String, code: String): Session {
        val s = api.verifyOtp(phone, code)
        holder.set(s)
        prefs.update { it.copy(phone = phone, email = null) }
        return s
    }

    /**
     * What this device can sign in with: the real backend's providers (Google on Android, Apple on iOS), or, in the demo build
     * which has no Firebase, stand-ins for the same buttons that open a sample account. Empty means signing in is not possible.
     */
    val socialProviders: List<com.dealradar.data.remote.SocialProvider> get() = if (phoneAuth != null) phoneAuth.socialProviders else demoProviders

    /** True when the buttons open a sample account instead of a Google or Apple one, so the screen can say so honestly. */
    val isDemoSignIn: Boolean get() = phoneAuth == null && demoProviders.isNotEmpty()

    /** Signs in with Google or Apple. Null when the person closed the sheet: nothing changed and there is nothing to report. */
    suspend fun signInWith(provider: com.dealradar.data.remote.SocialProvider): Session? {
        if (isDemoSignIn) return demoSignIn(provider)
        val r = api.signInWithProvider(provider) ?: return null
        holder.set(r.session)
        prefs.update { it.copy(phone = null, email = r.account.email?.trim()?.takeIf { e -> e.isNotEmpty() }) }
        return r.session
    }

    /** Demo build only: no Google or Apple account is involved. The in-app server signs a fixed sample shopper in. */
    private suspend fun demoSignIn(provider: com.dealradar.data.remote.SocialProvider): Session? {
        if (provider !in demoProviders) return null
        api.requestOtp(com.dealradar.data.remote.MockBackend.DEMO_SHOPPER_PHONE)
        val s = api.verifyOtp(com.dealradar.data.remote.MockBackend.DEMO_SHOPPER_PHONE, com.dealradar.data.remote.MockBackend.DEMO_OTP)
        holder.set(s)
        prefs.update { it.copy(phone = null, email = com.dealradar.data.remote.MockBackend.DEMO_SHOPPER_EMAIL) }
        return s
    }

    private var lastRoleCheck = 0L

    /**
     * Asks the backend who this person is NOW and updates the stored role if it changed. The role used to be written once, at sign-in, so an admin
     * document created afterwards (or a lookup that failed the first time) left "Signed in · consumer" on screen until the person signed out and in.
     * Returns the reason when Firebase would not say (security rules not published, say); null when all is well, when offline, or when there is
     * nothing to check. Checks at most every [ROLE_CHECK_MS] unless [force].
     */
    suspend fun refreshRole(force: Boolean = false): String? {
        val current = holder.session.value ?: return null
        if (phoneAuth == null) return null                              // the demo build: one fixed sample shopper
        val t = nowMs()
        if (!force && lastRoleCheck != 0L && t - lastRoleCheck < ROLE_CHECK_MS) return null
        if (force && lastRoleCheck != 0L && t - lastRoleCheck < ROLE_FORCE_GAP_MS) return null
        lastRoleCheck = t
        return try {
            val fresh = api.currentSession() ?: return null
            if (fresh.role != current.role || fresh.merchantId != current.merchantId) holder.set(fresh)
            null
        } catch (e: ApiException.Http) {
            if (e.error.code == "role_unavailable") { lastRoleCheck = 0L; e.error.message } else null
        } catch (e: ApiException.Network) {
            null                                                       // offline: keep what we know
        }
    }

    fun signOut() { phoneAuth?.signOut(); holder.set(null); prefs.update { it.copy(phone = null, email = null) } }
}

// ------------------------------------------------------------------------------------------------------------------

data class SavedOffer(val offer: Offer, val savedAt: Instant)

/** Saved deals keep a full snapshot so they remain readable (and honestly labelled "ended") offline. */
class SavedRepository(private val store: LocalStore, private val clock: AppClock) {
    private fun read() = store.savedAll().map { (o, t) -> SavedOffer(o, Instant.fromEpochMilliseconds(t)) }
    private val _saved = MutableStateFlow(read())
    val saved: StateFlow<List<SavedOffer>> = _saved.asStateFlow()

    fun isSaved(id: String) = _saved.value.any { it.offer.id == id }

    private var lastRemoved: SavedOffer? = null

    /** @return true when the offer is saved after the call. */
    fun toggle(offer: Offer): Boolean {
        val now = isSaved(offer.id)
        if (now) { lastRemoved = _saved.value.firstOrNull { it.offer.id == offer.id }; store.savedRemove(offer.id) }
        else store.savedPut(offer, clock.now().toEpochMilliseconds())
        _saved.value = read()
        return !now
    }

    fun remove(id: String) {
        lastRemoved = _saved.value.firstOrNull { it.offer.id == id }
        store.savedRemove(id); _saved.value = read()
    }

    /** Snackbar "Undo": restores the most recently removed deal with its original saved time. */
    fun undoLastRemoval(): Boolean {
        val r = lastRemoved ?: return false
        lastRemoved = null
        if (!isSaved(r.offer.id)) { store.savedPut(r.offer, r.savedAt.toEpochMilliseconds()); _saved.value = read() }
        return true
    }
    fun reload() { _saved.value = read() }

    /** Keeps snapshots fresh when the catalogue syncs (new expiry, new terms) without changing save order. */
    fun refreshSnapshots(latest: List<Offer>) {
        val byId = latest.associateBy { it.id }
        var changed = false
        for (s in _saved.value) byId[s.offer.id]?.let { fresh ->
            if (fresh != s.offer) { store.savedPut(fresh, s.savedAt.toEpochMilliseconds()); changed = true }
        }
        if (changed) _saved.value = read()
    }
}

class WatchlistRepository(private val store: LocalStore, private val clock: AppClock, private val ids: IdGen) {
    private val _items = MutableStateFlow(store.watchAll())
    val items: StateFlow<List<WatchItem>> = _items.asStateFlow()

    /** variantId -> current lowest total price (in-stock, new). Filled by the sync coordinator. */
    private val _prices = MutableStateFlow<Map<String, Money?>>(emptyMap())
    val prices: StateFlow<Map<String, Money?>> = _prices.asStateFlow()

    fun setPrices(map: Map<String, Money?>) { _prices.update { it + map } }

    fun find(kind: WatchKind, refId: String) = _items.value.firstOrNull { it.kind == kind && it.refId == refId }

    fun put(item: WatchItem) { store.watchPut(item); _items.value = store.watchAll() }
    fun remove(id: String) { store.watchRemove(id); _items.value = store.watchAll() }
    fun reload() { _items.value = store.watchAll(); _prices.value = emptyMap() }

    fun watchOffer(offer: Offer): WatchItem = find(WatchKind.Offer, offer.id) ?: WatchItem(
        id = ids.next("w"), kind = WatchKind.Offer, refId = offer.id, title = offer.title, subtitle = "Expiry reminder",
        createdAt = clock.now(), art = offer.art,
    ).also { put(it) }

    fun watchVariant(productId: String, variantId: String, title: String, current: Money?, target: Money?, art: com.dealradar.domain.model.OfferArt): WatchItem {
        val existing = find(WatchKind.Variant, variantId)
        val item = (existing ?: WatchItem(ids.next("w"), WatchKind.Variant, variantId, productId, title, "", null, true, true, clock.now(), current, null, art))
            .copy(target = target, baseline = existing?.baseline ?: current)
        put(item)
        return item
    }
}

class AlertsRepository(
    private val store: LocalStore,
    private val notifier: LocalNotifier,
    private val bus: MessageBus,
) {
    private val _events = MutableStateFlow(store.alertsAll())
    val events: StateFlow<List<AlertEvent>> = _events.asStateFlow()
    val unread: Int get() = _events.value.count { !it.read }

    fun publish(events: List<AlertEvent>) {
        if (events.isEmpty()) return
        events.forEach { store.alertInsert(it) }
        _events.value = store.alertsAll()
        events.filter { it.pushed }.forEach { notifier.notify(it.id, it.title, it.body) }
        events.firstOrNull { it.pushed }?.let { bus.show(it.title + " — " + it.body, UiMessage.Kind.Info, "View", "alerts") }
    }

    fun markRead(id: String) { store.alertMarkRead(id); _events.value = store.alertsAll() }
    fun markAllRead() { store.alertMarkAllRead(); _events.value = store.alertsAll() }
    fun reload() { _events.value = store.alertsAll() }
    fun recent(type: AlertType? = null) = _events.value.filter { type == null || it.type == type }
}

class WalletRepository(private val store: LocalStore, private val api: DealRadarApi, private val clock: AppClock) {
    private val _items = MutableStateFlow(store.redemptionsAll())
    val redemptions: StateFlow<List<Redemption>> = _items.asStateFlow()

    /** Requests a one-time code from the server (needs a connection and a signed-in user). */
    suspend fun claim(offer: Offer, branchId: String?): Redemption {
        val r = api.requestRedemption(offer.id, branchId)
        store.redemptionPut(r)
        _items.value = store.redemptionsAll()
        return r
    }

    /** Polls the server for status changes (e.g. the cashier confirmed the code). Offline failures are ignored. */
    suspend fun refreshStatuses() {
        for (r in _items.value.filter { it.status == RedemptionStatus.Active }) {
            runCatching { api.redemptionStatus(r.code) }.onSuccess { store.redemptionPut(it) }
        }
        _items.value = store.redemptionsAll()
    }

    fun reload() { _items.value = store.redemptionsAll() }

    fun effectiveStatus(r: Redemption): RedemptionStatus =
        if (r.status == RedemptionStatus.Active && clock.now() >= r.expiresAt) RedemptionStatus.Expired else r.status

    val totalSaved: Money get() = _items.value.filter { it.status == RedemptionStatus.Redeemed }.mapNotNull { it.savedAmount }
        .fold(Money.ZERO) { a, b -> a + b }

    fun activeFor(offerId: String) = _items.value.firstOrNull { it.offerId == offerId && effectiveStatus(it) == RedemptionStatus.Active }
}

/** Deals the user swiped away in the Deal Deck, so they do not come back every session. */
class DeckRepository(private val store: LocalStore) {
    private val _dismissed = MutableStateFlow(load())
    val dismissed: StateFlow<Set<String>> = _dismissed.asStateFlow()

    private fun load(): Set<String> = store.getJson(KEY, SetSerializer(String.serializer())) ?: emptySet()
    private fun save() = store.putJson(KEY, _dismissed.value, SetSerializer(String.serializer()))

    fun dismiss(id: String) { _dismissed.update { it + id }; save() }
    fun restore(id: String) { _dismissed.update { it - id }; save() }
    fun reset() { _dismissed.value = emptySet(); save() }
    fun reload() { _dismissed.value = load() }

    private companion object { const val KEY = "deck_dismissed" }
}

/** Account deletion: removes everything the user created on this device and signs out. */
class AccountRepository(
    private val store: LocalStore,
    private val auth: AuthRepository,
    private val prefs: PrefsRepository,
    private val saved: SavedRepository,
    private val watchlist: WatchlistRepository,
    private val alerts: AlertsRepository,
    private val wallet: WalletRepository,
    private val search: SearchRepository,
    private val deck: DeckRepository,
    private val api: DealRadarApi,
) {
    /**
     * Deletes the account. Signed in, the server is asked first, so if that fails nothing has been deleted anywhere and the person can try
     * again; then the device is wiped. Signed out there is nothing on the server to delete. Returns what the server removed, or null.
     */
    suspend fun deleteAccount(): com.dealradar.domain.model.AccountErasure? {
        val erased = if (auth.session.value != null) api.deleteMyAccount() else null
        deleteAllData()
        return erased
    }

    fun deleteAllData() {
        store.wipeUserData()
        auth.signOut()
        prefs.reset()
        saved.reload(); watchlist.reload(); alerts.reload(); wallet.reload(); search.reload(); deck.reload()
    }
}

/** Utility shared by lists: is this saved/cached offer still live right now? */
fun Offer.isLive(now: Instant) = OfferRules.isPublic(this, now)
