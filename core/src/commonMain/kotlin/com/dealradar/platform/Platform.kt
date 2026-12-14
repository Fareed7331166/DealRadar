package com.dealradar.platform

import app.cash.sqldelight.db.SqlDriver
import com.dealradar.domain.model.GeoPoint
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import org.koin.core.module.Module
import kotlin.time.Duration

/**
 * Everything platform-specific hides behind these interfaces, so the shared code (and the tests) never touch
 * Android / iOS / desktop APIs. Each target supplies an implementation in `platformModule()`.
 */
enum class LocationPermission { NotDetermined, Granted, Denied }

interface LocationProvider {
    val permission: StateFlow<LocationPermission>

    /** Must only be called after a user action (the UI shows a rationale first). */
    suspend fun requestPermission(): LocationPermission

    /** Null when permission is not granted or no fix is available. */
    suspend fun currentLocation(): GeoPoint?
}

interface PlatformActions {
    fun openDirections(label: String, geo: GeoPoint)
    fun openUrl(url: String)
    fun share(text: String)
    fun copyToClipboard(text: String)
}

interface LocalNotifier {
    /** Posts a system notification. Implementations must respect the OS notification permission. */
    fun notify(id: String, title: String, body: String)
}

/** Creates the platform SQLite driver with the schema applied. */
expect class DatabaseDriverFactory() {
    fun create(): SqlDriver
}

/** Time source. Expiry decisions use [TrustedClock] so a wrong device clock can't resurrect an expired offer. */
interface AppClock { fun now(): Instant }

/**
 * Device time corrected by the offset observed against the server's `serverTime`. Expiry and "last checked" use this,
 * which also keeps offline sessions consistent with the last server sync.
 */
class TrustedClock(private val system: () -> Instant = { Clock.System.now() }) : AppClock {
    private var offset: Duration = Duration.ZERO
    override fun now(): Instant = system() + offset
    fun syncWith(serverTime: Instant) { offset = serverTime - system() }
    val currentOffset: Duration get() = offset
}

/** The mock server's clock; the dev tools can fast-forward it to test expiry without waiting. */
class DevClock(private val system: () -> Instant = { Clock.System.now() }) {
    var skew: Duration = Duration.ZERO
    fun now(): Instant = system() + skew
}

/** The HTTP engine for talking to the real backend: OkHttp on Android, Darwin on iOS, CIO on desktop. */
expect fun platformHttpEngine(): io.ktor.client.engine.HttpClientEngine

/**
 * The sign-in buttons this platform shows: Google on Android, Apple on iOS (Apple requires its own button next to any other social
 * sign-in, and iOS shows only Apple). The desktop build, a developer tool, shows both.
 */
expect fun platformSocialProviders(): List<com.dealradar.data.remote.SocialProvider>

/** Platform bindings: SqlDriver, LocationProvider, PlatformActions, LocalNotifier. One actual per target. */
expect fun platformModule(): Module
