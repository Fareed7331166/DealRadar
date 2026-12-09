package com.dealradar

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.dealradar.di.createAppKoin
import com.dealradar.presentation.Navigator
import com.dealradar.ui.DealRadarApp

/**
 * Desktop host: a phone-shaped, resizable window so the mobile layout can be developed and demoed without an emulator.
 * Esc = back. Set DEALRADAR_DB=:memory: for a throwaway database.
 */
fun main() = application {
    val koin = remember { createAppKoin() }
    val nav = remember { koin.get<Navigator>() }
    Window(
        onCloseRequest = ::exitApplication,
        title = "DealRadar",
        state = rememberWindowState(size = DpSize(412.dp, 860.dp)),
        onPreviewKeyEvent = { e -> e.type == KeyEventType.KeyDown && e.key == Key.Escape && nav.back() },
    ) {
        window.minimumSize = java.awt.Dimension(360, 640)
        DealRadarApp(koin)
    }
}
