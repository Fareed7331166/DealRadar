package com.dealradar.platform

// UNVERIFIED: written on Linux, where Kotlin/Native's Apple targets cannot be compiled. Needs a Mac build; expect to
// adjust Objective-C interop details (nullability, overload resolution) on the first compile.

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import com.dealradar.db.DealRadarDb
import com.dealradar.domain.model.GeoPoint
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLAuthorizationStatusRestricted
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import kotlin.coroutines.resume

actual class DatabaseDriverFactory actual constructor() {
    actual fun create(): SqlDriver = NativeSqliteDriver(DealRadarDb.Schema, "dealradar.db")
}

@OptIn(ExperimentalForeignApi::class)
class IosLocationProvider : LocationProvider {
    private val manager = CLLocationManager()
    private val _perm = MutableStateFlow(map(manager.authorizationStatus))
    override val permission: StateFlow<LocationPermission> = _perm.asStateFlow()

    private var authWaiter: CancellableContinuation<LocationPermission>? = null
    private var fixWaiter: CancellableContinuation<GeoPoint?>? = null

    private fun map(s: CLAuthorizationStatus) = when (s) {
        kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse -> LocationPermission.Granted
        kCLAuthorizationStatusDenied, kCLAuthorizationStatusRestricted -> LocationPermission.Denied
        kCLAuthorizationStatusNotDetermined -> LocationPermission.NotDetermined
        else -> LocationPermission.NotDetermined
    }

    // Kept as a property: CLLocationManager holds its delegate weakly.
    private val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            val p = map(manager.authorizationStatus)
            _perm.value = p
            if (p != LocationPermission.NotDetermined) authWaiter?.let { authWaiter = null; if (it.isActive) it.resume(p) }
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            val loc = didUpdateLocations.lastOrNull() as? CLLocation
            val geo = loc?.coordinate?.useContents { GeoPoint(latitude, longitude) }
            fixWaiter?.let { fixWaiter = null; if (it.isActive) it.resume(geo) }
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            fixWaiter?.let { fixWaiter = null; if (it.isActive) it.resume(null) }
        }
    }

    init { manager.delegate = delegate }

    override suspend fun requestPermission(): LocationPermission {
        val now = map(manager.authorizationStatus)
        if (now != LocationPermission.NotDetermined) { _perm.value = now; return now }
        return suspendCancellableCoroutine { cont -> authWaiter = cont; manager.requestWhenInUseAuthorization() }
    }

    override suspend fun currentLocation(): GeoPoint? {
        if (map(manager.authorizationStatus) != LocationPermission.Granted) return null
        return withTimeoutOrNull(8_000) { suspendCancellableCoroutine<GeoPoint?> { cont -> fixWaiter = cont; manager.requestLocation() } }
    }
}

class IosPlatformActions : PlatformActions {
    override fun openDirections(label: String, geo: GeoPoint) =
        openUrl("http://maps.apple.com/?daddr=${geo.lat},${geo.lon}&q=${label.replace(" ", "%20")}")

    override fun openUrl(url: String) {
        val u = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(u, emptyMap<Any?, Any>(), null)
    }

    override fun share(text: String) {
        val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
        topViewController()?.presentViewController(sheet, animated = true, completion = null)
    }

    override fun copyToClipboard(text: String) { UIPasteboard.generalPasteboard.string = text }

    private fun topViewController(): UIViewController? {
        var vc: UIViewController? = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (true) { val next = vc?.presentedViewController ?: break; vc = next }
        return vc
    }
}

class IosNotifier : LocalNotifier {
    override fun notify(id: String, title: String, body: String) {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        // Asking here, not at launch: the prompt appears when the first alert is about to be delivered.
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound) { granted, _ ->
            if (!granted) return@requestAuthorizationWithOptions
            val content = UNMutableNotificationContent().apply { setTitle(title); setBody(body) }
            center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, content, null), null)
        }
    }
}

actual fun platformModule(): Module = module {
    single<SqlDriver> { DatabaseDriverFactory().create() }
    single<LocationProvider> { IosLocationProvider() }
    single<PlatformActions> { IosPlatformActions() }
    single<LocalNotifier> { IosNotifier() }
}

actual fun platformHttpEngine(): io.ktor.client.engine.HttpClientEngine = io.ktor.client.engine.darwin.Darwin.create()

actual fun platformSocialProviders(): List<com.dealradar.data.remote.SocialProvider> = listOf(com.dealradar.data.remote.SocialProvider.Apple)
