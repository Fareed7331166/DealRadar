package com.dealradar.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Pkt
import com.dealradar.domain.model.DailyStat
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PriceObservation
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import kotlinx.datetime.Instant
import kotlinx.datetime.toLocalDateTime

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "8 Dec" in Pakistan time. */
fun shortDate(at: Instant): String = at.toLocalDateTime(Pkt.zone).let { "${it.dayOfMonth} ${MONTHS[it.monthNumber - 1]}" }
fun shortDateTime(at: Instant): String = at.toLocalDateTime(Pkt.zone).let { "${it.dayOfMonth} ${MONTHS[it.monthNumber - 1]}, ${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}" }

/**
 * Price history line with a gradient fill, an optional dashed alert-target line and touch scrubbing. The Y range always
 * includes the target so the line is visible; the scale starts near the data (not at zero) because the story is the *change*.
 */
@Composable
fun PriceChart(points: List<PriceObservation>, target: Money?, modifier: Modifier = Modifier.fillMaxWidth().height(190.dp)) {
    if (points.size < 2) return
    val measurer = rememberTextMeasurer()
    var scrub by remember { mutableStateOf<Float?>(null) }
    val line = Dr.c.accent
    val grid = Dr.c.border
    val dim = Dr.c.textFaint
    val textColor = Dr.c.text
    val hot = Dr.c.warn
    val tipBg = Dr.c.surfaceHigh
    val label = TextStyle(fontSize = 10.sp, color = dim)
    val values = points.map { it.lowest.minor }
    val lo0 = minOf(values.min(), target?.minor ?: Long.MAX_VALUE)
    val hi0 = maxOf(values.max(), target?.minor ?: Long.MIN_VALUE)
    val pad = ((hi0 - lo0) * 0.12).toLong().coerceAtLeast(100)
    val lo = lo0 - pad
    val hi = hi0 + pad
    val todayTxt = tr("Today")
    val tTarget = tr("Alert at {p}", "p" to (target?.let { Fmt.moneyCompact(it) } ?: ""))
    Box(
        modifier.pointerInput(points) { detectTapGestures(onPress = { scrub = it.x; tryAwaitRelease(); scrub = null }) }
            .pointerInput(points) { detectDragGestures(onDragStart = { scrub = it.x }, onDrag = { c, _ -> scrub = c.position.x }, onDragEnd = { scrub = null }, onDragCancel = { scrub = null }) },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val left = 44.dp.toPx(); val right = size.width - 6.dp.toPx(); val top = 8.dp.toPx(); val bottom = size.height - 22.dp.toPx()
            fun x(i: Int) = left + (right - left) * i / (points.size - 1)
            fun y(v: Long) = bottom - (bottom - top) * (v - lo).toFloat() / (hi - lo).toFloat()
            // grid + Y labels
            for (g in 0..3) {
                val v = lo + (hi - lo) * g / 3
                val yy = y(v)
                drawLine(grid, Offset(left, yy), Offset(right, yy), 1f)
                drawText(measurer, Fmt.moneyCompact(Money(v)), Offset(0f, yy - 7.dp.toPx()), label)
            }
            drawText(measurer, shortDate(points.first().at), Offset(left, bottom + 5.dp.toPx()), label)
            val endTxt = todayTxt
            val endW = measurer.measure(endTxt, label).size.width
            drawText(measurer, endTxt, Offset(right - endW, bottom + 5.dp.toPx()), label)
            // area + line
            val path = Path()
            points.forEachIndexed { i, p ->
                val px = x(i); val py = y(p.lowest.minor)
                if (i == 0) path.moveTo(px, py) else {
                    val prevX = x(i - 1); val prevY = y(points[i - 1].lowest.minor)
                    val cx = (prevX + px) / 2
                    path.cubicTo(cx, prevY, cx, py, px, py)
                }
            }
            val fill = Path().apply { addPath(path); lineTo(right, bottom); lineTo(left, bottom); close() }
            drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.32f), line.copy(alpha = 0f)), top, bottom))
            drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // alert target
            if (target != null) {
                val ty = y(target.minor)
                drawLine(hot, Offset(left, ty), Offset(right, ty), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                val w = measurer.measure(tTarget, label.copy(color = hot)).size.width
                drawText(measurer, tTarget, Offset(right - w, ty - 15.dp.toPx()), label.copy(color = hot))
            }
            // scrub
            scrub?.let { sx ->
                val idx = (((sx - left) / (right - left)) * (points.size - 1)).toInt().coerceIn(0, points.size - 1)
                val p = points[idx]
                val px = x(idx); val py = y(p.lowest.minor)
                drawLine(dim, Offset(px, top), Offset(px, bottom), 1.dp.toPx())
                drawCircle(Color.White, 6.dp.toPx(), Offset(px, py)); drawCircle(line, 4.dp.toPx(), Offset(px, py))
                val txt = Fmt.money(p.lowest) + "  ·  " + shortDate(p.at)
                val m = measurer.measure(txt, TextStyle(fontSize = 12.sp, color = textColor))
                val bx = (px - m.size.width / 2f).coerceIn(left, right - m.size.width - 12.dp.toPx())
                drawRoundRect(tipBg, Offset(bx, top), Size(m.size.width + 12.dp.toPx(), m.size.height + 8.dp.toPx()), CornerRadius(10.dp.toPx()))
                drawText(m, topLeft = Offset(bx + 6.dp.toPx(), top + 4.dp.toPx()))
            }
        }
    }
}

@Composable
fun Sparkline(values: List<Long>, modifier: Modifier = Modifier, color: Color = Dr.c.accent) {
    if (values.size < 2) return
    Canvas(modifier) {
        val lo = values.min(); val hi = values.max().coerceAtLeast(lo + 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1); val y = size.height - size.height * (v - lo).toFloat() / (hi - lo).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Grouped daily bars for the merchant dashboard (views / saves / redemptions share one chart; one series at a time). */
@Composable
fun BarChart(days: List<DailyStat>, series: (DailyStat) -> Int, color: Color, modifier: Modifier = Modifier.fillMaxWidth().height(140.dp)) =
    DayBars(days.map { series(it).toLong() }, color, modifier)

/** Same chart for any daily series, oldest first, the last bar being today. */
@Composable
fun DayBars(values: List<Long>, color: Color, modifier: Modifier = Modifier.fillMaxWidth().height(140.dp)) {
    val measurer = rememberTextMeasurer()
    val dim = Dr.c.textFaint
    val grid = Dr.c.border
    val today = tr("Today")
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val days = values
        val max = values.max().coerceAtLeast(1)
        val bottom = size.height - 18.dp.toPx(); val top = 6.dp.toPx()
        drawLine(grid, Offset(0f, bottom), Offset(size.width, bottom), 1f)
        val slot = size.width / days.size
        val bw = slot * 0.55f
        values.forEachIndexed { i, v ->
            val h = (bottom - top) * v / max
            val x = slot * i + (slot - bw) / 2
            drawRoundRect(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.45f)), bottom - h, bottom), Offset(x, bottom - h), Size(bw, h.coerceAtLeast(2f)), CornerRadius(6.dp.toPx()))
            val lbl = if (days.size - 1 - i == 0) today else "-${days.size - 1 - i}d"
            val m = measurer.measure(lbl, TextStyle(fontSize = 9.sp, color = dim))
            drawText(m, topLeft = Offset(slot * i + (slot - m.size.width) / 2, bottom + 3.dp.toPx()))
        }
    }
}
