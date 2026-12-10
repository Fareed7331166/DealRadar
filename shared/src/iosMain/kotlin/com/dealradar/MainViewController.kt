package com.dealradar

import androidx.compose.ui.window.ComposeUIViewController
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.di.createAppKoin
import com.dealradar.ui.DealRadarApp
import com.dealradar.ui.ads.NetworkAds
import org.koin.dsl.module
import platform.UIKit.UIViewController

// UNVERIFIED: Apple targets cannot be compiled on Linux. Called from iosApp/iosApp/ContentView.swift.
private var koinInstance: org.koin.core.Koin? = null

/**
 * [backendUrl] and [phoneAuth] are both given to use the real backend with Firebase phone sign-in; pass nulls (the default)
 * to run on the built-in demo server. [networkAds] is given only when the build has a Google AdMob banner unit: it then fills the
 * ad positions no merchant bought. Null means merchant ads only.
 */
fun MainViewController(
    backendUrl: String? = null, phoneAuth: IosPhoneAuthBridge? = null, networkAds: IosBannerBridge? = null,
): UIViewController {
    // One graph for the process, even if SwiftUI asks for the view controller again.
    val koin = koinInstance ?: createAppKoin(
        overrides = buildList {
            if (!backendUrl.isNullOrBlank() && phoneAuth != null) add(module {
                single { BackendConfig(backendUrl) }
                single<PhoneAuth> { IosPhoneAuth(phoneAuth) }
            })
            if (networkAds != null) add(module { single<NetworkAds> { IosNetworkAds(networkAds) } })
        },
    ).also { koinInstance = it }
    return ComposeUIViewController { DealRadarApp(koin) }
}
