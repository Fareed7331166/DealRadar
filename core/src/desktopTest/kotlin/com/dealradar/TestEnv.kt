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
/**
 * [shippedDemo]: use the demo server exactly as the app ships it (no admin account). Without it the test server has the test-only admin
 * ([TestAccounts]), so tests can exercise the admin screens.
 */
internal class Env(val driver: SqlDriver = newDriver(), val seedBackend: MockBackend? = null, val startOnboarding: Boolean = false, val extraModule: org.koin.core.module.Module? = null, val shippedDemo: Boolean = false) {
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
            if (seedBackend == null && !shippedDemo) single { MockBackend(clock = { get<DevClock>().now() }, config = TestAccounts.config) }
        }, *listOfNotNull(extraModule).toTypedArray())
    }.koin

    inline fun <reified T : Any> get(): T = koin.get()
    inline fun <reified T : Any> vm(scope: CoroutineScope, vararg args: Any?): T = koin.get { parametersOf(scope, *args) }
    /**
     * Signs this device in as the test-only admin of the test server, the way a real admin signs in: with a phone number and a code, through the session.
     * The app's demo has no admin account and no screen offers one; every admin view-model follows the session, as it does for a real admin.
     */
    suspend fun signInAsAdmin(): com.dealradar.data.remote.Session {
        val auth = get<com.dealradar.data.repo.AuthRepository>()
        auth.requestOtp(TestAccounts.ADMIN_PHONE)
        return auth.verify(TestAccounts.ADMIN_PHONE, MockBackend.DEMO_OTP)
    }
    val actions get() = get<PlatformActions>() as NoopActions
    val conditions get() = get<NetworkConditions>()

    companion object {
        fun newDriver(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { DealRadarDb.Schema.create(it) }
    }
}

