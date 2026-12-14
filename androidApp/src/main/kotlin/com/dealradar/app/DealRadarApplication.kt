package com.dealradar.app

import android.app.Application
import com.dealradar.data.direct.DirectConfig
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.di.createAppKoin
import com.dealradar.platform.AndroidHost
import com.dealradar.ui.ads.NetworkAds
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.dsl.module

class DealRadarApplication : Application() {
    /**
     * The ad network, or null when this build has no AdMob banner unit (a release build without one, which then shows merchant ads only).
     * Debug builds always carry Google's sample unit, so they show test ads.
     */
    val adNetwork: AdMobNetworkAds? = BuildConfig.ADMOB_BANNER_UNIT_ID.takeIf { it.isNotBlank() }?.let { AdMobNetworkAds(it) }

    /**
     * One dependency graph for the process; Activities come and go (rotation, theme changes) but the data stays. Three ways to run:
     *  - built with -Pdealradar.backendUrl=...: talks to your own server (docs/BACKEND.md);
     *  - built with -Pdealradar.demo=true, or without google-services.json: the built-in sample data, no Firebase;
     *  - otherwise: reads and writes your Firestore directly, with Google sign-in (docs/NO_SERVER.md). The project is the one in google-services.json.
     */
    val koin by lazy {
        val options = FirebaseApp.getApps(this).firstOrNull()?.options
        val projectId = options?.projectId
        val apiKey = options?.apiKey
        val server = BuildConfig.BACKEND_URL.isNotBlank()
        val direct = !server && !BuildConfig.DEMO_MODE && !projectId.isNullOrBlank()
        createAppKoin(
            overrides = buildList {
                if (server) add(module {
                    single { BackendConfig(BuildConfig.BACKEND_URL) }
                    single<PhoneAuth> { FirebasePhoneAuth() }
                })
                if (direct) add(module {
                    single { DirectConfig(projectId!!, apiKey = apiKey, headers = androidAppHeaders()) }
                    single<PhoneAuth> { FirebasePhoneAuth() }
                })
                adNetwork?.let { network -> add(module { single<NetworkAds> { network } }) }
            },
        )
    }

    override fun onCreate() {
        super.onCreate()
        AndroidHost.init(this)
        if (adNetwork != null) {
            val testDevices = BuildConfig.ADMOB_TEST_DEVICES.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (testDevices.isNotEmpty()) {
                MobileAds.setRequestConfiguration(RequestConfiguration.Builder().setTestDeviceIds(testDevices).build())
            }
            // Google recommends starting the SDK off the main thread: it can take a while and would otherwise risk an ANR at launch.
            CoroutineScope(Dispatchers.IO).launch { MobileAds.initialize(this@DealRadarApplication) {} }
        }
    }

    /**
     * Which app this is, for a Firebase key restricted to your Android app: the package name and the SHA-1 of the certificate the app was signed with
     * (the debug key in Android Studio, your release key in a store build). Empty if the certificate can't be read, which only matters when the key is restricted.
     */
    private fun androidAppHeaders(): Map<String, String> = try {
        val signer = if (android.os.Build.VERSION.SDK_INT >= 28)
            packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.firstOrNull()
        else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        val sha1 = signer?.let { java.security.MessageDigest.getInstance("SHA-1").digest(it.toByteArray()).joinToString("") { b -> "%02X".format(b) } }
        if (sha1 == null) emptyMap() else mapOf("X-Android-Package" to packageName, "X-Android-Cert" to sha1)
    } catch (_: Exception) { emptyMap() }
}
