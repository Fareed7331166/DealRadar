package com.dealradar.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import androidx.compose.material3.MaterialTheme

// ---------------------------------------------------------------------------------------------------------------
// Interaction
// ---------------------------------------------------------------------------------------------------------------

/** Springy press feedback: the element shrinks slightly under the finger and bounces back. */
fun Modifier.bounceClick(enabled: Boolean = true, role: Role? = Role.Button, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.965f else 1f, spring(dampingRatio = 0.55f, stiffness = 520f), label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }.clickable(src, null, enabled = enabled, role = role, onClick = onClick)
}

fun Modifier.shimmer(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "x")
    val base = Dr.c.surfaceHigh
    val hi = Dr.c.border
    this.background(Brush.linearGradient(listOf(base, hi, base), Offset(x * 600f, 0f), Offset(x * 600f + 400f, 200f)))
}

@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(16.dp)) {
    Box(modifier.clip(shape).shimmer())
}

@Composable
fun rememberPulse(periodMs: Int = 1600, from: Float = 0f, to: Float = 1f): Float {
    val t = rememberInfiniteTransition(label = "pulse")
    val v by t.animateFloat(from, to, infiniteRepeatable(tween(periodMs, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "p")
    return v
}

// ---------------------------------------------------------------------------------------------------------------
// Surfaces
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun DrCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = Dr.c.surface,
    border: Color? = Dr.c.border,
    shape: Shape = RoundedCornerShape(24.dp),
    padding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val m = modifier.clip(shape).background(color).let { if (border != null) it.border(1.dp, border, shape) else it }
        .let { if (onClick != null) it.bounceClick(onClick = onClick) else it }
    Column(m.padding(padding), content = content)
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    bg: Color = Dr.c.surfaceHigh,
    fg: Color = Dr.c.textDim,
    bold: Boolean = false,
) {
    Row(modifier.clip(CircleShape).background(bg).padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(4.dp)) }
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DrChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, badge: String? = null) {
    val bg by animateColorAsState(if (selected) Dr.c.accent else Dr.c.surface, label = "chipBg")
    val fg = if (selected) Dr.c.onAccent else Dr.c.text
    Row(
        modifier.clip(CircleShape).background(bg).border(1.dp, if (selected) Color.Transparent else Dr.c.border, CircleShape)
            .bounceClick(role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        if (badge != null) { Spacer(Modifier.width(6.dp)); Text(badge, color = fg.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
fun IconBubble(icon: ImageVector, tint: Color = Dr.c.accent, bg: Color = tint.copy(alpha = 0.14f), size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = Sp.l), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
        }
        if (action != null && onAction != null) {
            Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(action, color = Dr.c.accent, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, loading: Boolean = false) {
    val shape = RoundedCornerShape(18.dp)
    val bg = if (enabled) Modifier.background(Dr.c.accentGradient, shape) else Modifier.background(Dr.c.surfaceHigh, shape)
    val fg = if (enabled) Dr.c.onAccent else Dr.c.textFaint
    Row(
        modifier.height(54.dp).clip(shape).then(bg).bounceClick(enabled = enabled && !loading, onClick = onClick).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = fg, strokeWidth = 2.5.dp)
        else {
            if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, color = fg, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), maxLines = 1)
        }
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, tint: Color = Dr.c.text) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.height(54.dp).clip(shape).background(Dr.c.surface).border(1.dp, Dr.c.border, shape).bounceClick(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (enabled) tint else Dr.c.textFaint, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = if (enabled) tint else Dr.c.textFaint, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Dr.c.accent, icon: ImageVector? = null) {
    Row(modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun CircleIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Dr.c.text, bg: Color = Dr.c.surface, size: Dp = 44.dp, badge: Int = 0) {
    Box(modifier.size(size)) {
        Box(
            Modifier.matchParentSizeCompat().clip(CircleShape).background(bg).border(1.dp, Dr.c.border, CircleShape)
                .bounceClick(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f)) }
        if (badge > 0) {
            Box(Modifier.align(Alignment.TopEnd).clip(CircleShape).background(Dr.c.hot).padding(horizontal = 5.dp, vertical = 1.dp)) {
                Text(if (badge > 9) "9+" else badge.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun Modifier.matchParentSizeCompat() = this.fillMaxSize()

// ---------------------------------------------------------------------------------------------------------------
// Bars, banners, states
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun DrTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Sp.m, vertical = Sp.s), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { CircleIconButton(Icons.Rounded.ArrowBack, tr("Back"), onBack); Spacer(Modifier.width(Sp.m)) }
        else Spacer(Modifier.width(Sp.s))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Dr.c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

enum class Tone { Info, Warn, Error, Success }

@Composable
fun Banner(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Info, icon: ImageVector? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = when (tone) { Tone.Info -> Dr.c.info; Tone.Warn -> Dr.c.warn; Tone.Error -> Dr.c.hot; Tone.Success -> Dr.c.accent }
    val ic = icon ?: when (tone) { Tone.Info -> Icons.Rounded.Info; Tone.Warn -> Icons.Rounded.Warning; Tone.Error -> Icons.Rounded.ErrorOutline; Tone.Success -> Icons.Rounded.CheckCircle }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.12f)).border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ic, null, tint = c, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Dr.c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) GhostButton(action, onAction, tint = c)
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier, lastSynced: String?) {
    Banner(
        tr("You're offline. Showing deals saved {when}.", "when" to (lastSynced ?: tr("earlier"))),
        modifier, Tone.Warn, Icons.Rounded.WifiOff,
    )
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(Dr.c.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Dr.c.accent, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Dr.c.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim, textAlign = TextAlign.Center)
        if (action != null && onAction != null) { Spacer(Modifier.height(18.dp)); PrimaryButton(action, onAction) }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(Icons.Rounded.ErrorOutline, tr("Something went wrong"), message, modifier, tr("Try again"), onRetry)
}

// ---------------------------------------------------------------------------------------------------------------
// Inputs
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun DrTextField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    leading: ImageVector? = null, keyboardType: KeyboardType = KeyboardType.Text, singleLine: Boolean = true,
    error: String? = null, prefix: String? = null, suffix: String? = null, minLines: Int = 1, placeholder: String? = null, enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(label) }, placeholder = placeholder?.let { { Text(it) } },
        leadingIcon = leading?.let { { Icon(it, null) } },
        prefix = prefix?.let { { Text(it) } }, suffix = suffix?.let { { Text(it) } },
        isError = error != null, supportingText = error?.let { { Text(it) } },
        singleLine = singleLine, minLines = minLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Dr.c.accent, unfocusedBorderColor = Dr.c.border, errorBorderColor = Dr.c.hot,
            focusedContainerColor = Dr.c.surface, unfocusedContainerColor = Dr.c.surface, errorContainerColor = Dr.c.surface,
            cursorColor = Dr.c.accent, focusedLabelColor = Dr.c.accent, unfocusedLabelColor = Dr.c.textDim,
            focusedTextColor = Dr.c.text, unfocusedTextColor = Dr.c.text,
        ),
    )
}

@Composable
fun DrSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked, onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Dr.c.onAccent, checkedTrackColor = Dr.c.accent, checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Dr.c.textDim, uncheckedTrackColor = Dr.c.surfaceHigh, uncheckedBorderColor = Dr.c.border,
        ),
    )
}

@Composable
fun SettingRow(title: String, modifier: Modifier = Modifier, subtitle: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.padding(horizontal = Sp.l, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBubble(icon, size = 38.dp); Spacer(Modifier.width(Sp.m)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
        }
        trailing()
    }
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(CircleShape).background(Dr.c.surface).border(1.dp, Dr.c.border, CircleShape).padding(4.dp)) {
        options.forEach { o ->
            val sel = o == selected
            val bg by animateColorAsState(if (sel) Dr.c.accent else Color.Transparent, label = "seg")
            Box(
                Modifier.weight(1f).clip(CircleShape).background(bg).clickable(role = Role.Tab) { onSelect(o) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), color = if (sel) Dr.c.onAccent else Dr.c.textDim, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Numbers & gauges
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun AnimatedAmount(value: Long, format: (Long) -> String, style: androidx.compose.ui.text.TextStyle, color: Color = Dr.c.text, modifier: Modifier = Modifier) {
    val v by animateFloatAsState(value.toFloat(), tween(900, easing = FastOutSlowInEasing), label = "amount")
    Text(format(v.toLong()), style = style, color = color, modifier = modifier)
}

/** Circular countdown: the arc is the share of the offer's life that is left; the colour warns as it runs out. */
@Composable
fun CountdownRing(fraction: Float, label: String, modifier: Modifier = Modifier, size: Dp = 76.dp, urgentColor: Color? = null) {
    val color = urgentColor ?: when { fraction < 0.1f -> Dr.c.hot; fraction < 0.3f -> Dr.c.warn; else -> Dr.c.accent }
    val track = Dr.c.surfaceHigh
    val sweep by animateFloatAsState(360f * fraction.coerceIn(0f, 1f), tween(700), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 7.dp.toPx()
            val inset = w / 2
            drawArc(track, 0f, 360f, false, Offset(inset, inset), Size(this.size.width - w, this.size.height - w), style = Stroke(w))
            drawArc(color, -90f, sweep, false, Offset(inset, inset), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(label, color = Dr.c.text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
    }
}

@Composable
fun ScoreGauge(score: Int, tier: String, modifier: Modifier = Modifier, size: Dp = 110.dp) {
    val target = score.coerceIn(0, 100) / 100f
    val sweep by animateFloatAsState(270f * target, tween(1000, easing = FastOutSlowInEasing), label = "gauge")
    val c = when { score >= 80 -> Dr.c.accent; score >= 60 -> Dr.c.info; else -> Dr.c.warn }
    val track = Dr.c.surfaceHigh
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 10.dp.toPx(); val inset = w / 2
            val sz = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 135f, 270f, false, Offset(inset, inset), sz, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(c.copy(alpha = 0.5f), c, c)), 135f, sweep, false, Offset(inset, inset), sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(score.toString(), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
            Text(tier, style = MaterialTheme.typography.labelSmall, color = c)
        }
    }
}

@Composable
fun StepDots(count: Int, index: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val w by animateFloatAsState(if (i == index) 26f else 8f, spring(), label = "dot")
            Box(Modifier.height(8.dp).width(w.dp).clip(CircleShape).background(if (i <= index) Dr.c.accent else Dr.c.surfaceHigh))
        }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) { Box(modifier.fillMaxWidth().height(1.dp).background(Dr.c.border)) }

@Composable
fun BulletList(items: List<String>, modifier: Modifier = Modifier, numbered: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.Top) {
                if (numbered) Box(Modifier.size(22.dp).clip(CircleShape).background(Dr.c.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = Dr.c.accent, style = MaterialTheme.typography.labelMedium)
                } else Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(Dr.c.accent))
                Spacer(Modifier.width(10.dp))
                Text(t, color = Dr.c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}
