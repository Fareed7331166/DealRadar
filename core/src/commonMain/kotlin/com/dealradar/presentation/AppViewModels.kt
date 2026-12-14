package com.dealradar.presentation

import com.dealradar.data.remote.SocialProvider
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.repo.AccountRepository
import com.dealradar.data.repo.AlertsRepository
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.LocationRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SyncCoordinator
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.domain.model.AlertFrequency
import com.dealradar.domain.model.AppLanguage
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.City
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.LocationConsent
import com.dealradar.domain.model.ThemeMode
import com.dealradar.domain.model.UserPrefs
import com.dealradar.platform.DevClock
import com.dealradar.platform.LocationPermission
import com.dealradar.data.remote.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.hours

// ------------------------------------------------------------------------------------------------------------------
// App shell
// ------------------------------------------------------------------------------------------------------------------

data class AppState(
    val prefs: UserPrefs,
    val unreadAlerts: Int,
    val offline: Boolean,
    val syncing: Boolean,
    val lastSynced: Instant?,
    val syncError: String?,
    val role: String?,
    val merchantId: String?,
)

/** Root view-model: sync lifecycle, global flags (offline banner, unread badge) and the snackbar stream. */
class AppViewModel(
    scope: CoroutineScope,
    private val prefs: PrefsRepository,
    private val catalog: CatalogRepository,
    private val sync: SyncCoordinator,
    private val alerts: AlertsRepository,
    private val auth: AuthRepository,
    private val location: LocationRepository,
    val bus: MessageBus,
    private val autoSyncMs: Long = 60_000,
) : ViewModel(scope) {

    val state: StateFlow<AppState> = combine(prefs.prefs, alerts.events, catalog.sync, auth.session) { p, ev, s, sess ->
        AppState(p, ev.count { !it.read }, s.offline, s.refreshing, s.lastSuccess, s.error, sess?.role, sess?.merchantId)
    }.asState(AppState(prefs.value, alerts.unread, false, false, null, null, null, null))

    init {
        scope.launch {
            location.refresh()
            sync.syncAll()
            auth.refreshRole()
            if (autoSyncMs > 0) while (true) { delay(autoSyncMs); sync.syncAll(); auth.refreshRole() }
        }
    }

    fun syncNow() { scope.launch { if (!sync.syncAll()) bus.show("Couldn't refresh. Showing saved deals.", UiMessage.Kind.Error) } }
}

// ------------------------------------------------------------------------------------------------------------------
// Onboarding
// ------------------------------------------------------------------------------------------------------------------

enum class OnboardingStep { Welcome, City, Interests, Location }

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.Welcome,
    val city: City = Cities.lahore,
    val interests: Set<Category> = emptySet(),
    val waitlisted: Set<String> = emptySet(),
    val requestingLocation: Boolean = false,
) {
    val canContinue get() = when (step) {
        OnboardingStep.City -> city.launched
        else -> true
    }
    val stepIndex get() = step.ordinal
}

class OnboardingViewModel(
    scope: CoroutineScope,
    private val prefs: PrefsRepository,
    private val location: LocationRepository,
    private val sync: SyncCoordinator,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(OnboardingState(city = Cities.byId(prefs.value.city), waitlisted = prefs.value.waitlistCities))
    val state: StateFlow<OnboardingState> = _state.asStateFlow()
    val finished = Effects<Unit>()

    fun pickCity(c: City) = _state.update { it.copy(city = c) }

    /** For a city that has not launched: remember interest instead of leaving the user on a dead end. */
    fun joinWaitlist(c: City) {
        prefs.update { it.copy(waitlistCities = it.waitlistCities + c.id) }
        _state.update { it.copy(waitlisted = it.waitlisted + c.id) }
    }

    fun toggleInterest(c: Category) = _state.update { it.copy(interests = if (c in it.interests) it.interests - c else it.interests + c) }

    fun next() {
        val s = _state.value
        if (!s.canContinue) return
        when (s.step) {
            OnboardingStep.Welcome -> _state.update { it.copy(step = OnboardingStep.City) }
            OnboardingStep.City -> _state.update { it.copy(step = OnboardingStep.Interests) }
            OnboardingStep.Interests -> _state.update { it.copy(step = OnboardingStep.Location) }
            OnboardingStep.Location -> Unit
        }
    }

    fun back() = _state.update {
        it.copy(step = OnboardingStep.entries[maxOf(0, it.step.ordinal - 1)])
    }

    /** Called from the rationale screen *after* the user chose; never before. */
    fun finish(enableLocation: Boolean) {
        scope.launch {
            val s = _state.value
            prefs.update { it.copy(onboardingDone = true, city = s.city.id, interests = s.interests) }
            if (enableLocation) {
                _state.update { it.copy(requestingLocation = true) }
                location.enable()
            } else {
                prefs.update { it.copy(locationConsent = LocationConsent.Denied) }
                location.refresh()
            }
            _state.update { it.copy(requestingLocation = false) }
            finished.emit(Unit)
            sync.syncAll()
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Sign in (Google on Android and the web, Apple on iOS: there is no phone number and no code to type)
// ------------------------------------------------------------------------------------------------------------------

data class AuthState(
    val busy: Boolean = false,
    val error: String? = null,
    val done: Session? = null,
    /** What this device can sign in with: Google on Android, Apple on iOS. Empty means signing in is not possible here. */
    val socialProviders: List<SocialProvider> = emptyList(),
)

class AuthViewModel(scope: CoroutineScope, private val auth: AuthRepository) : ViewModel(scope) {
    private val _state = MutableStateFlow(AuthState(socialProviders = auth.socialProviders))
    val state: StateFlow<AuthState> = _state.asStateFlow()

    /** The provider's own sheet, nothing to type. Closing the sheet is not an error. */
    fun signInWith(provider: SocialProvider) {
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val session = auth.signInWith(provider)
                _state.update { it.copy(busy = false, done = session ?: it.done) }
            } catch (e: Exception) { _state.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Settings
// ------------------------------------------------------------------------------------------------------------------

data class SettingsState(
    val prefs: UserPrefs,
    val locationLabel: String,
    val locationPrecise: Boolean,
    val locationPermission: LocationPermission,
    val role: String?,
    val city: City,
)

class SettingsViewModel(
    scope: CoroutineScope,
    private val prefs: PrefsRepository,
    private val location: LocationRepository,
    private val auth: AuthRepository,
    private val account: AccountRepository,
    private val sync: SyncCoordinator,
    private val bus: MessageBus,
) : ViewModel(scope) {

    val state: StateFlow<SettingsState> = combine(prefs.prefs, location.current, location.permission, auth.session) { p, l, perm, s ->
        SettingsState(p, l.label, l.precise, perm, s?.role, Cities.byId(p.city))
    }.asState(SettingsState(prefs.value, location.current.value.label, false, LocationPermission.NotDetermined, null, Cities.byId(prefs.value.city)))

    /** Opening Me checks the role again, so an admin role given after sign-in shows at once, and says why when Firebase would not answer. */
    fun refreshRole() { scope.launch { auth.refreshRole(force = true)?.let { bus.show(it, UiMessage.Kind.Error) } } }

    fun setLanguage(l: AppLanguage) = prefs.update { it.copy(language = l) }
    fun setTheme(t: ThemeMode) = prefs.update { it.copy(theme = t) }
    fun setRadius(km: Int) = prefs.update { it.copy(radiusKm = km) }
    fun setNotifyPriceDrop(v: Boolean) = prefs.update { it.copy(notifyPriceDrop = v) }
    fun setNotifyNearby(v: Boolean) = prefs.update { it.copy(notifyNearby = v) }
    fun setNotifyExpiry(v: Boolean) = prefs.update { it.copy(notifyExpiry = v) }
    fun setQuietHours(v: Boolean) = prefs.update { it.copy(quietHours = v) }
    fun setFrequency(f: AlertFrequency) = prefs.update { it.copy(alertFrequency = f) }
    fun toggleInterest(c: Category) = prefs.update { it.copy(interests = if (c in it.interests) it.interests - c else it.interests + c) }
    fun toggleBank(bank: String) = prefs.update { it.copy(myBanks = if (bank in it.myBanks) it.myBanks - bank else it.myBanks + bank) }

    fun enableLocation() { scope.launch {
        val p = location.enable()
        if (p != LocationPermission.Granted) bus.show("Location is off. DealRadar uses the city centre instead.", UiMessage.Kind.Info)
    } }

    fun disableLocation() { scope.launch { prefs.update { it.copy(locationConsent = LocationConsent.Denied) }; location.refresh() } }

    /** Only launched cities can be selected; others join the waitlist (shown in the city picker). */
    fun selectCity(c: City): Boolean {
        if (!c.launched) { prefs.update { it.copy(waitlistCities = it.waitlistCities + c.id) }; bus.show("You're on the ${c.name} waitlist. We'll tell you when we launch.", UiMessage.Kind.Success); return false }
        prefs.update { it.copy(city = c.id) }
        scope.launch { location.refresh(); sync.syncAll() }
        return true
    }

    fun signOut() { auth.signOut(); bus.show("Signed out.", UiMessage.Kind.Info) }

    /**
     * Deletes the account on the server (when signed in) and then everything on this device. If the server can't be reached nothing is
     * deleted at all and the person is told so. [onDone] runs only after a successful delete.
     */
    fun deleteAccount(onDone: () -> Unit = {}) {
        scope.launch {
            try {
                val erased = account.deleteAccount()
                bus.show(if (erased == null) "Your data on this device was deleted." else "Your account and its data were deleted.", UiMessage.Kind.Success)
                onDone()
            } catch (e: Exception) {
                bus.show(
                    if (e is ApiException.Network) "We couldn't reach DealRadar, so nothing was deleted. Check your connection and try again." else e.userMessage(),
                    UiMessage.Kind.Error,
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Developer tools (the mock backend is controllable so every state can be demonstrated)
// ------------------------------------------------------------------------------------------------------------------

data class DevToolsState(val offline: Boolean, val skewHours: Int, val log: List<String>, val busy: Boolean = false)

class DevToolsViewModel(
    scope: CoroutineScope,
    private val net: NetworkConditions,
    private val devClock: DevClock,
    private val api: DealRadarApi,
    private val sync: SyncCoordinator,
    private val prefs: PrefsRepository,
    private val account: AccountRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(DevToolsState(net.offline, devClock.skew.inWholeHours.toInt(), emptyList()))
    val state: StateFlow<DevToolsState> = _state.asStateFlow()

    private fun log(s: String) = _state.update { it.copy(log = (listOf(s) + it.log).take(8)) }

    fun setOffline(v: Boolean) { net.offline = v; _state.update { it.copy(offline = v) }; log(if (v) "Network off" else "Network on") }

    /** Moves the *server* clock forward: offers expire for real, alerts fire, the cache goes stale. */
    fun skewHours(h: Int) { scope.launch {
        devClock.skew = h.hours
        _state.update { it.copy(skewHours = h) }
        log("Server clock +${h}h"); sync.syncAll()
    } }

    fun marketTick() { scope.launch {
        _state.update { it.copy(busy = true) }
        try { api.devTick(); log("Market moved: prices changed, maybe a flash deal"); sync.syncAll() }
        catch (e: Exception) { log("Tick failed: ${e.userMessage()}") }
        _state.update { it.copy(busy = false) }
    } }

    fun resetEverything() { account.deleteAllData(); log("Local data wiped"); bus.show("Demo reset. Reopen the app to start over.", UiMessage.Kind.Info) }

    fun replayOnboarding() { prefs.update { it.copy(onboardingDone = false) }; log("Onboarding will show again") }
}
