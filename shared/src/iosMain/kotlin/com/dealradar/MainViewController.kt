package com.dealradar

import androidx.compose.ui.window.ComposeUIViewController
import com.dealradar.di.createAppKoin
import com.dealradar.ui.DealRadarApp

// UNVERIFIED: Apple targets cannot be compiled on Linux. Called from iosApp/iosApp/ContentView.swift.
private val koin by lazy { createAppKoin() }

fun MainViewController() = ComposeUIViewController { DealRadarApp(koin) }
