package com.dealradar.ui.common

import androidx.compose.runtime.Composable

/** System back (Android back button / gesture). Desktop uses Esc, iOS uses the in-app edge swipe. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
