package com.dealradar.app

import android.app.Application
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.di.createAppKoin
import com.dealradar.platform.AndroidHost
import org.koin.dsl.module

class DealRadarApplication : Application() {
    /**
     * One dependency graph for the process; Activities come and go (rotation, theme changes) but the data stays.
     * With a backend URL baked in at build time (-Pdealradar.backendUrl=...) the app uses the real backend and Firebase phone
     * sign-in; without one it runs on the built-in demo server.
     */
    val koin by lazy {
        val live = BuildConfig.BACKEND_URL.isNotBlank()
        createAppKoin(
            overrides = if (!live) emptyList() else listOf(module {
                single { BackendConfig(BuildConfig.BACKEND_URL) }
                single<PhoneAuth> { FirebasePhoneAuth() }
            }),
        )
    }

    override fun onCreate() {
        super.onCreate()
        AndroidHost.init(this)
    }
}
