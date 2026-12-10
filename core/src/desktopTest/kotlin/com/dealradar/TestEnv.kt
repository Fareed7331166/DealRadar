package com.dealradar

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.db.DealRadarDb
import com.dealradar.di.coreModule
import com.dealradar.di.presentationModule
import com.dealradar.domain.model.GeoPoint
import com.dealradar.platform.DevClock
import com.dealradar.platform.LocalNotifier
import com.dealradar.platform.LocationPermission
import com.dealradar.platform.LocationProvider
import com.dealradar.platform.PlatformActions
import com.dealradar.platform.TrustedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.Instant
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

internal class FakeLocation(var grant: Boolean = true) : LocationProvider {
    private val _p = MutableStateFlow(LocationPermission.NotDetermined)
    override val permission: StateFlow<LocationPermission> = _p
    override suspend fun requestPermission(): LocationPermission { _p.value = if (grant) LocationPermission.Granted else LocationPermission.Denied; return _p.value }
    override suspend fun currentLocation(): GeoPoint? = if (_p.value == LocationPermission.Granted) GeoPoint(31.5120, 74.3430) else null
}

internal class FakeNotifier : LocalNotifier {
    val sent = mutableListOf<String>()
    override fun notify(id: String, title: String, body: String) { sent += title }
}

internal class NoopActions : PlatformActions {
    val shared = mutableListOf<String>(); val copied = mutableListOf<String>(); val opened = mutableListOf<String>()
    override fun openDirections(label: String, geo: GeoPoint) {}
    override fun openUrl(url: String) { opened += url }
    override fun share(text: String) { shared += text }
    override fun copyToClipboard(text: String) { copied += text }
}

/** One "device": its own Koin graph over a (possibly shared) database and a controllable clock. */
internal class Env(val driver: SqlDriver = newDriver(), val seedBackend: MockBackend? = null, val startOnboarding: Boolean = false, val extraModule: org.koin.core.module.Module? = null) {
    var now: Instant = NOW
    var devNow: Instant = NOW
    val notifier = FakeNotifier()
    val koin: Koin = koinApplication {
        allowOverride(true)
        modules(coreModule(), presentationModule(startOnboarding), module {
            single<SqlDriver> { driver }
            single<LocationProvider> { FakeLocation() }
            single<PlatformActions> { NoopActions() }
            single<com.dealradar.platform.LocalNotifier> { notifier }
            single { TrustedClock { now } }
            single { DevClock { devNow } }
            single { NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0) }
            seedBackend?.let { b -> single { b } }
        }, *listOfNotNull(extraModule).toTypedArray())
    }.koin

    inline fun <reified T : Any> get(): T = koin.get()
    inline fun <reified T : Any> vm(scope: CoroutineScope, vararg args: Any?): T = koin.get { parametersOf(scope, *args) }
    /**
     * Signs this device in as the demo admin of the in-app mock server, the way a real admin signs in: with a phone number and a code, through the session.
     * No screen offers this any more (nobody becomes an admin by tapping a button); every admin view-model follows the session, as it does for a real admin.
     */
    suspend fun signInAsAdmin() = get<com.dealradar.data.repo.MerchantRepository>().signInDemoAdmin()
    val actions get() = get<PlatformActions>() as NoopActions
    val conditions get() = get<NetworkConditions>()

    companion object {
        fun newDriver(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { DealRadarDb.Schema.create(it) }
    }
}

