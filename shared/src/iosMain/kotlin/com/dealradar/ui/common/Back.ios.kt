package com.dealradar.ui.common

import androidx.compose.runtime.Composable

/** iOS has no system back button; the edge-swipe in the shared shell (App.kt) covers it. */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) { /* intentionally empty */ }
