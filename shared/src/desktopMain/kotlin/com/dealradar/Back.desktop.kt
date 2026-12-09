package com.dealradar.ui.common

import androidx.compose.runtime.Composable

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) { /* Esc is handled by the window in DesktopMain */ }
