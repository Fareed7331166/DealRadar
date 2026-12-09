package com.dealradar.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.dealradar.domain.logic.Blip
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.OfferRules
import com.dealradar.ui.common.rememberPulse
import com.dealradar.ui.theme.ArtPalettes
import com.dealradar.ui.theme.Dr
import kotlinx.datetime.Instant
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.hours

/** All offers at one physical branch: one dot on the radar/map, one tap target, a list in the detail panel. */
data class BranchGroup(val key: String, val blips: List<Blip>) {
    val first get() = blips.first()
    val x get() = first.xMeters
    val y get() = first.yMeters
    val distance get() = first.distanceMeters
    val bearing get() = first.bearingDegrees
    val best get() = blips.maxOf { it.score }
}

fun groupByBranch(blips: List<Blip>): List<BranchGroup> =
    blips.groupBy { it.branch.id }.map { (k, v) -> BranchGroup(k, v.sortedByDescending { it.score }) }.sortedBy { it.distance }

private fun groupColor(g: BranchGroup): Color = ArtPalettes.dominant(g.first.offer.art.palette)

/**
 * The signature screen element: a radar sweep with every nearby deal plotted by real distance and bearing from you.
 * North is up. Dots pulse when a deal there ends within three hours.
 */
@Composable
fun RadarCanvas(
    groups: List<BranchGroup>, radiusMeters: Double, selectedKey: String?, now: Instant,
    onSelect: (BranchGroup?) -> Unit, modifier: Modifier = Modifier, mini: Boolean = false,
) {
    val t = rememberInfiniteTransition(label = "radar")
    val sweep by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (mini) 3200 else 4200, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val pulse = rememberPulse(1500)
    val measurer = rememberTextMeasurer()
    val accent = Dr.c.accent; val grid = Dr.c.border; val dim = Dr.c.textFaint; val text = Dr.c.text
    val kmLabel = { r: Double -> if (radiusMeters >= 2000) "${(radiusMeters * r / 1000).let { if (it % 1.0 == 0.0) it.toInt().toString() else (kotlin.math.round(it * 10) / 10).toString() }} km" else "${(radiusMeters * r).toInt()} m" }
    var size by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier.pointerInput(groups, radiusMeters) {
            detectTapGestures { tap ->
                if (mini) return@detectTapGestures
                val c = Offset(size.x / 2, size.y / 2); val rpx = min(size.x, size.y) / 2 - 14.dp.toPx()
                val hit = groups.minByOrNull { g -> hypot(c.x + (g.x / radiusMeters).toFloat() * rpx - tap.x, c.y - (g.y / radiusMeters).toFloat() * rpx - tap.y) }
                val d = hit?.let { g -> hypot(c.x + (g.x / radiusMeters).toFloat() * rpx - tap.x, c.y - (g.y / radiusMeters).toFloat() * rpx - tap.y) }
                onSelect(if (hit != null && d != null && d < 30.dp.toPx()) hit else null)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            size = Offset(this.size.width, this.size.height)
            val c = center
            val r = min(this.size.width, this.size.height) / 2 - (if (mini) 4.dp.toPx() else 14.dp.toPx())
            // disc
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent), c, r), r, c)
            // rings
            listOf(1f / 3, 2f / 3, 1f).forEach { f -> drawCircle(grid, r * f, c, style = Stroke(1.2.dp.toPx())) }
            // crosshair
            drawLine(grid, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1f); drawLine(grid, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1f)
            // sweep
            rotate(sweep, c) {
                drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.78f to Color.Transparent, 1f to accent.copy(alpha = 0.42f), center = c), r, c)
                drawLine(accent.copy(alpha = 0.9f), c, Offset(c.x + r, c.y), 2.dp.toPx())
            }
            if (!mini) {
                listOf(1f / 3, 2f / 3, 1f).forEach { f ->
                    drawText(measurer, kmLabel(f.toDouble()), Offset(c.x + 4.dp.toPx(), c.y - r * f - 14.dp.toPx()), TextStyle(fontSize = 10.sp, color = dim))
                }
                val n = measurer.measure("N", TextStyle(fontSize = 12.sp, color = text))
                drawText(n, topLeft = Offset(c.x - n.size.width / 2f, c.y - r - n.size.height - 1.dp.toPx() + 14.dp.toPx() - 14.dp.toPx()))
            }
            // blips
            groups.forEach { g ->
                val p = Offset(c.x + (g.x / radiusMeters).toFloat() * r, c.y - (g.y / radiusMeters).toFloat() * r)
                val color = groupColor(g)
                val urgent = g.blips.any { it.offer.expiresAt - now < 3.hours }
                val sel = g.key == selectedKey
                val base = (if (mini) 3.5f else 6f + g.best / 25f).let { it.dp.toPx() }
                if (urgent || sel) drawCircle(color.copy(alpha = (1f - pulse) * 0.5f), base + pulse * 16.dp.toPx(), p)
                drawCircle(Color.Black.copy(alpha = 0.4f), base + 2.dp.toPx(), p)
                drawCircle(color, base, p)
                if (sel) drawCircle(Color.White, base + 4.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                if (!mini && g.blips.size > 1) {
                    val m = measurer.measure(g.blips.size.toString(), TextStyle(fontSize = 10.sp, color = Color.White))
                    drawText(m, topLeft = Offset(p.x - m.size.width / 2f, p.y - m.size.height / 2f))
                }
            }
            // you
            drawCircle(accent.copy(alpha = 0.25f), (if (mini) 6 else 13).dp.toPx(), c)
            drawCircle(Color.White, (if (mini) 3 else 6).dp.toPx(), c)
            drawCircle(accent, (if (mini) 2 else 4).dp.toPx(), c)
        }
    }
}

/**
 * A stylised planar map: pan and pinch-zoom around you, pins at real offsets. There are no map tiles in the demo (the real
 * app would plug in a maps SDK here); distances and bearings are real.
 */
@Composable
fun StylisedMap(
    groups: List<BranchGroup>, radiusMeters: Double, selectedKey: String?, approximate: Boolean,
    onSelect: (BranchGroup?) -> Unit, recenterToken: Int, modifier: Modifier = Modifier,
) {
    var zoom by remember(radiusMeters, recenterToken) { mutableStateOf(0f) }   // pixels per metre; 0 = not initialised
    var pan by remember(radiusMeters, recenterToken) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Offset.Zero) }
    val measurer = rememberTextMeasurer()
    val accent = Dr.c.accent; val grid = Dr.c.border; val dim = Dr.c.textFaint; val surface = Dr.c.surface; val road = Dr.c.surfaceHigh
    val pulse = rememberPulse(1600)

    Box(
        modifier
            .pointerInput(Unit) {
                detectTransformGestures { centroid, p, gesture, _ ->
                    val z = if (zoom == 0f) min(size.width, size.height) / 2f / radiusMeters.toFloat() else zoom
                    val nz = (z * gesture).coerceIn(0.01f, 2f)
                    // keep the point under the fingers stationary while zooming
                    val c = Offset(size.width / 2f, size.height / 2f) + pan
                    pan += p + (centroid - c) * (1 - nz / z)
                    zoom = nz
                }
            }
            .pointerInput(groups) {
                detectTapGestures { tap ->
                    val z = if (zoom == 0f) min(viewport.x, viewport.y) / 2f / radiusMeters.toFloat() else zoom
                    val c = Offset(viewport.x / 2f, viewport.y / 2f) + pan
                    val hit = groups.minByOrNull { g -> hypot(c.x + g.x.toFloat() * z - tap.x, c.y - g.y.toFloat() * z - tap.y) }
                    val d = hit?.let { g -> hypot(c.x + g.x.toFloat() * z - tap.x, c.y - g.y.toFloat() * z - tap.y) }
                    onSelect(if (hit != null && d != null && d < 32.dp.toPx()) hit else null)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            viewport = Offset(size.width, size.height)
            val z = if (zoom == 0f) min(size.width, size.height) / 2f / radiusMeters.toFloat() else zoom
            val c = Offset(size.width / 2f, size.height / 2f) + pan
            drawRect(surface)
            // block grid every ~250 m (adapts so lines never get denser than ~28 dp)
            var step = 250f
            while (step * z < 28.dp.toPx()) step *= 2
            val ox = ((c.x % (step * z)) + step * z) % (step * z); val oy = ((c.y % (step * z)) + step * z) % (step * z)
            var x = ox; while (x < size.width) { drawLine(grid.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 1f); x += step * z }
            var y = oy; while (y < size.height) { drawLine(grid.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1f); y += step * z }
            // a few "arterial roads" through the centre, purely decorative
            drawLine(road, Offset(c.x - size.width, c.y + size.width * 0.35f), Offset(c.x + size.width, c.y - size.width * 0.35f), 10.dp.toPx())
            drawLine(road, Offset(c.x - size.width * 0.25f, c.y - size.height), Offset(c.x + size.width * 0.25f, c.y + size.height), 8.dp.toPx())
            // radius circle
            drawCircle(accent.copy(alpha = 0.05f), radiusMeters.toFloat() * z, c)
            drawCircle(accent.copy(alpha = 0.35f), radiusMeters.toFloat() * z, c, style = Stroke(1.5.dp.toPx()))
            // pins
            groups.forEach { g ->
                val p = Offset(c.x + g.x.toFloat() * z, c.y - g.y.toFloat() * z)
                val color = groupColor(g)
                val sel = g.key == selectedKey
                val r = (if (sel) 15 else 12).dp.toPx()
                if (sel) drawCircle(color.copy(alpha = (1 - pulse) * 0.5f), r + pulse * 18.dp.toPx(), p)
                drawCircle(Color.Black.copy(alpha = 0.35f), r + 2.dp.toPx(), Offset(p.x, p.y + 2.dp.toPx()))
                drawCircle(color, r, p)
                drawCircle(Color.White, r, p, style = Stroke(2.dp.toPx()))
                val lbl = if (g.blips.size > 1) g.blips.size.toString() else (g.first.merchant?.name?.firstOrNull()?.uppercase() ?: "•")
                val m = measurer.measure(lbl, TextStyle(fontSize = 12.sp, color = Color.White))
                drawText(m, topLeft = Offset(p.x - m.size.width / 2f, p.y - m.size.height / 2f))
            }
            // you
            if (approximate) drawCircle(accent.copy(alpha = 0.14f), 700f * z, c)
            drawCircle(accent.copy(alpha = 0.25f), 16.dp.toPx(), c)
            drawCircle(Color.White, 8.dp.toPx(), c)
            drawCircle(accent, 5.5.dp.toPx(), c)
            // scale bar
            var bar = 100f
            while (bar * z < 56.dp.toPx()) bar *= if (bar.toInt().toString().startsWith("1")) 2.5f else 2f
            val bx = 16.dp.toPx(); val by = size.height - 18.dp.toPx()
            drawLine(dim, Offset(bx, by), Offset(bx + bar * z, by), 2.dp.toPx())
            val label = if (bar >= 1000) "${bar / 1000f} km" else "${bar.toInt()} m"
            drawText(measurer, label, Offset(bx, by - 16.dp.toPx()), TextStyle(fontSize = 10.sp, color = dim))
        }
    }
}

/** Compass-style direction text, e.g. "350 m NE". */
fun directionLabel(g: BranchGroup): String = Geo.formatDistance(g.distance) + " " + com.dealradar.domain.logic.Nearby.compass(g.bearing)

