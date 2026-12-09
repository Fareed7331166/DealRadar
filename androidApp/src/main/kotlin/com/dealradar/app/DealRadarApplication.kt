package com.dealradar.app

import android.app.Application
import com.dealradar.di.createAppKoin
import com.dealradar.platform.AndroidHost

class DealRadarApplication : Application() {
    /** One dependency graph for the process; Activities come and go (rotation, theme changes) but the data stays. */
    val koin by lazy { createAppKoin() }

    override fun onCreate() {
        super.onCreate()
        AndroidHost.init(this)
    }
}
