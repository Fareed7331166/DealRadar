package com.dealradar.app

import android.app.Application
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.di.createAppKoin
import com.dealradar.platform.AndroidHost
import com.dealradar.ui.ads.NetworkAds
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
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
     * One dependency graph for the process; Activities come and go (rotation, theme changes) but the data stays.
     * With a backend URL baked in at build time (-Pdealradar.backendUrl=...) the app uses the real backend and Firebase phone
     * sign-in; without one it runs on the built-in demo server.
     */
    val koin by lazy {
        val live = BuildConfig.BACKEND_URL.isNotBlank()
        createAppKoin(
            overrides = buildList {
                if (live) add(module {
                    single { BackendConfig(BuildConfig.BACKEND_URL) }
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
}
