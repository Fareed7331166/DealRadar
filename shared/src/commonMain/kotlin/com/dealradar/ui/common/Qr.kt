package com.dealradar.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.QrCode

/** Draws a real, scannable QR code (always dark-on-white with the required 4-module quiet zone, whatever the app theme). */
@Composable
fun QrView(text: String, modifier: Modifier = Modifier, size: Dp = 200.dp, description: String = "QR code") {
    val matrix = remember(text) { runCatching { QrCode.encode(text) }.getOrNull() } ?: return
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        val n = matrix.size
        val quiet = 4
        val cell = this.size.minDimension / (n + 2 * quiet)
        drawRect(Color.White)
        for (y in 0 until n) for (x in 0 until n) if (matrix[y][x]) {
            drawRect(Color(0xFF0B0F14), Offset((x + quiet) * cell, (y + quiet) * cell), Size(cell + 0.6f, cell + 0.6f))
        }
    }
}
