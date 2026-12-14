package com.dealradar.platform

// UNVERIFIED: written without an Android SDK to compile against (Google Maven was unreachable while authoring).
// Expect to fix small API/import details on the first real build.

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.dealradar.db.DealRadarDb
import com.dealradar.domain.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.coroutines.resume

/**
 * The bridge between the shared code and the Android host. The Application calls [init] in `onCreate`; the Activity
 * registers [permissionRequester] (backed by the Activity Result API) while it is alive.
 */
object AndroidHost {
    lateinit var appContext: Context
        private set

    /** Asks for runtime permissions; true when at least one of them was granted. Null while no Activity is in front. */
    @Volatile var permissionRequester: (suspend (Array<String>) -> Boolean)? = null

    fun init(app: Application) { appContext = app.applicationContext }
}

actual class DatabaseDriverFactory actual constructor() {
    actual fun create(): SqlDriver = AndroidSqliteDriver(DealRadarDb.Schema, AndroidHost.appContext, "dealradar.db")
}

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Android can't tell "never asked" from "denied" without extra bookkeeping, so denial is remembered in memory. */
class AndroidLocationProvider(private val context: Context) : LocationProvider {
    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private fun hasPermission() = context.granted(fine) || context.granted(coarse)

    private val _perm = MutableStateFlow(if (hasPermission()) LocationPermission.Granted else LocationPermission.NotDetermined)
    override val permission: StateFlow<LocationPermission> = _perm.asStateFlow()

    override suspend fun requestPermission(): LocationPermission {
        if (hasPermission()) { _perm.value = LocationPermission.Granted; return _perm.value }
        val ask = AndroidHost.permissionRequester
        _perm.value = if (ask != null && ask(arrayOf(fine, coarse))) LocationPermission.Granted else LocationPermission.Denied
        return _perm.value
    }

    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(): GeoPoint? {
        if (!hasPermission()) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 }, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filterNotNull().filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val cached = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        // A fix younger than two minutes is plenty for "what's near me".
        if (cached != null && System.currentTimeMillis() - cached.time < 120_000) return cached.toGeo()
        if (Build.VERSION.SDK_INT >= 30 && providers.isNotEmpty()) {
            val fresh = withTimeoutOrNull(8_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    lm.getCurrentLocation(providers.first(), null, context.mainExecutor) { cont.resume(it) }
                }
            }
            if (fresh != null) return fresh.toGeo()
        }
        return cached?.toGeo()
    }

    private fun Location.toGeo() = GeoPoint(latitude, longitude)
}

class AndroidPlatformActions(private val context: Context) : PlatformActions {
    private fun start(intent: Intent) { runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    override fun openDirections(label: String, geo: GeoPoint) =
        start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${geo.lat},${geo.lon}?q=${geo.lat},${geo.lon}(${Uri.encode(label)})")))

    override fun openUrl(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    override fun share(text: String) =
        start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    override fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("DealRadar", text))
    }
}

class AndroidNotifier(private val context: Context) : LocalNotifier {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val channelId = "deals"

    override fun notify(id: String, title: String, body: String) {
        scope.launch {
            if (Build.VERSION.SDK_INT >= 33 && !context.granted(Manifest.permission.POST_NOTIFICATIONS)) {
                // Ask in context: this is the first alert the user actually receives.
                val ok = AndroidHost.permissionRequester?.invoke(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) ?: false
                if (!ok) return@launch
            }
            post(id, title, body)
        }
    }

    @SuppressLint("MissingPermission")
    private fun post(id: String, title: String, body: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(channelId, "Deals & price alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pending = open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val n = Notification.Builder(context, channelId)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(pending).build()
        nm.notify(id.hashCode(), n)
    }
}

actual fun platformModule(): Module = module {
    single<SqlDriver> { DatabaseDriverFactory().create() }
    single<LocationProvider> { AndroidLocationProvider(AndroidHost.appContext) }
    single<PlatformActions> { AndroidPlatformActions(AndroidHost.appContext) }
    single<LocalNotifier> { AndroidNotifier(AndroidHost.appContext) }
}

actual fun platformHttpEngine(): io.ktor.client.engine.HttpClientEngine = io.ktor.client.engine.okhttp.OkHttp.create()

actual fun platformSocialProviders(): List<com.dealradar.data.remote.SocialProvider> = listOf(com.dealradar.data.remote.SocialProvider.Google)
