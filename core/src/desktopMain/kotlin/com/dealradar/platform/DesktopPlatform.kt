package com.dealradar.platform

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.dealradar.db.DealRadarDb
import com.dealradar.domain.model.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File
import kotlin.random.Random

/**
 * Desktop (JVM) database: a file under ~/.dealradar, or in-memory when DEALRADAR_DB=:memory: (tests, screenshots).
 * Schema versioning uses PRAGMA user_version.
 */
actual class DatabaseDriverFactory actual constructor() {
    actual fun create(): SqlDriver {
        val configured = System.getenv("DEALRADAR_DB")
        val driver = if (configured == ":memory:") JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY) else {
            val file = File(configured ?: (System.getProperty("user.home") + "/.dealradar/dealradar.db"))
            file.parentFile?.mkdirs()
            JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
        }
        val version = driver.executeQuery(null, "PRAGMA user_version", { c ->
            QueryResult.Value(if (c.next().value) c.getLong(0) ?: 0L else 0L)
        }, 0).value
        if (version == 0L) {
            DealRadarDb.Schema.create(driver)
            driver.execute(null, "PRAGMA user_version = ${DealRadarDb.Schema.version}", 0)
        }
        return driver
    }
}

/** Desktop has no GPS: simulates a granted fix in Gulberg, Lahore so the nearby/radar features can be exercised. */
class SimulatedLocationProvider(private val willGrant: Boolean = true) : LocationProvider {
    private val _perm = MutableStateFlow(LocationPermission.NotDetermined)
    override val permission: StateFlow<LocationPermission> = _perm.asStateFlow()

    override suspend fun requestPermission(): LocationPermission {
        _perm.value = if (willGrant) LocationPermission.Granted else LocationPermission.Denied
        return _perm.value
    }

    override suspend fun currentLocation(): GeoPoint? =
        if (_perm.value == LocationPermission.Granted) GeoPoint(31.5120 + Random.nextDouble(-0.0004, 0.0004), 74.3430 + Random.nextDouble(-0.0004, 0.0004)) else null
}

class DesktopPlatformActions : PlatformActions {
    override fun openDirections(label: String, geo: GeoPoint) =
        openUrl("https://www.openstreetmap.org/?mlat=${geo.lat}&mlon=${geo.lon}#map=17/${geo.lat}/${geo.lon}")

    override fun openUrl(url: String) {
        runCatching { if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
    }

    override fun share(text: String) = copyToClipboard(text)

    override fun copyToClipboard(text: String) {
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
        }
    }
}

class LogNotifier : LocalNotifier {
    override fun notify(id: String, title: String, body: String) { println("[notification] $title — $body") }
}

actual fun platformModule(): Module = module {
    single<SqlDriver> { DatabaseDriverFactory().create() }
    single<LocationProvider> { SimulatedLocationProvider() }
    single<PlatformActions> { DesktopPlatformActions() }
    single<LocalNotifier> { LogNotifier() }
}

actual fun platformHttpEngine(): io.ktor.client.engine.HttpClientEngine = io.ktor.client.engine.cio.CIO.create()

actual fun platformSocialProviders(): List<com.dealradar.data.remote.SocialProvider> = com.dealradar.data.remote.SocialProvider.values().toList()
