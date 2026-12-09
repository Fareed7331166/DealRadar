package com.dealradar.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

// UNVERIFIED (see README): needs androidx.activity:activity-compose from Google Maven.
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
