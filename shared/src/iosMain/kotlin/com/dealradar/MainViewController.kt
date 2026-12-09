package com.dealradar

import androidx.compose.ui.window.ComposeUIViewController
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.di.createAppKoin
import com.dealradar.ui.DealRadarApp
import org.koin.dsl.module
import platform.UIKit.UIViewController

// UNVERIFIED: Apple targets cannot be compiled on Linux. Called from iosApp/iosApp/ContentView.swift.
private var koinInstance: org.koin.core.Koin? = null

/**
 * [backendUrl] and [phoneAuth] are both given to use the real backend with Firebase phone sign-in; pass nulls (the default)
 * to run on the built-in demo server.
 */
fun MainViewController(backendUrl: String? = null, phoneAuth: IosPhoneAuthBridge? = null): UIViewController {
    // One graph for the process, even if SwiftUI asks for the view controller again.
    val koin = koinInstance ?: createAppKoin(
        overrides = if (backendUrl.isNullOrBlank() || phoneAuth == null) emptyList() else listOf(module {
            single { BackendConfig(backendUrl) }
            single<PhoneAuth> { IosPhoneAuth(phoneAuth) }
        }),
    ).also { koinInstance = it }
    return ComposeUIViewController { DealRadarApp(koin) }
}
