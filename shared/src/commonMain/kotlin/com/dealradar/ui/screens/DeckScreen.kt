package com.dealradar.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dealradar.presentation.DealCard
import com.dealradar.presentation.DeckViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.ui.common.DiscountBadge
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PriceBlock
import com.dealradar.ui.common.ScorePill
import com.dealradar.ui.common.TimeChip
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.PicturePlace
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tinder-style deal triage: swipe right to save, left to skip; skipped deals stay out of the deck on later visits. */
@Composable
fun DeckScreen() {
    val vm = koinVm<DeckViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    var request by remember { mutableStateOf(0 to 0) }   // (direction, token) so a button press can drive the top card's animation

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        DrTopBar(tr("Deal Deck"), { nav.back() }) {
            Pill(tr("{n} saved", "n" to s.savedThisSession), icon = Icons.Rounded.Favorite, fg = Dr.c.hot, bg = Dr.c.hot.copy(alpha = 0.12f))
            Spacer(Modifier.width(6.dp))
            Pill(tr("{n} skipped", "n" to s.skippedThisSession), icon = Icons.Rounded.Close)
        }
        // Under the top bar, far from the swipe card and the Skip/Save buttons so a swipe or a tap can't land on it. Never an ad for a card in the deck.
        // No ad on the "all caught up" screen: AdMob forbids ads on a screen with no content.
        if (s.cards.isNotEmpty()) BannerAd(Modifier.padding(horizontal = Sp.l), screen = "deck", organic = remember(s.cards) { s.cards.map { it.id }.toSet() })
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Sp.l, vertical = Sp.s), contentAlignment = Alignment.Center) {
            if (s.cards.isEmpty()) {
                EmptyState(Icons.Rounded.Style, tr("You're all caught up"), tr("No more deals to triage right now. Skipped deals can be brought back."), action = tr("Bring back skipped deals"), onAction = vm::resetSkipped)
            } else {
                val visible = s.cards.take(3)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    visible.asReversed().forEachIndexed { revIdx, card ->
                        val depth = visible.size - 1 - revIdx
                        if (depth == 0) {
                            androidx.compose.runtime.key(card.id) {
                                SwipeCard(card, now, request, { right -> if (right) vm.swipeRight(card) else vm.swipeLeft(card) }, { nav.openOffer(card.id) })
                            }
                        } else {
                            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1f - depth * 0.05f; scaleY = 1f - depth * 0.05f; translationY = depth * 22.dp.toPx() }) { DeckCardFace(card, now, 0f) }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = Sp.l), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundAction(Icons.Rounded.Close, tr("Skip"), Dr.c.hot, 64.dp, s.cards.isNotEmpty()) { request = -1 to request.second + 1 }
            RoundAction(Icons.Rounded.Undo, tr("Undo"), Dr.c.warn, 48.dp, s.canUndo) { vm.undo() }
            RoundAction(Icons.Rounded.Favorite, tr("Save"), Dr.c.accent, 64.dp, s.cards.isNotEmpty()) { request = 1 to request.second + 1 }
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, size: androidx.compose.ui.unit.Dp, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(CircleShape).background(Dr.c.surface).border(1.5.dp, if (enabled) tint else Dr.c.border, CircleShape).bounceClick(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = if (enabled) tint else Dr.c.textFaint, modifier = Modifier.size(size * 0.45f)) }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
    }
}

@Composable
private fun SwipeCard(card: DealCard, now: Instant, request: Pair<Int, Int>, onSwiped: (Boolean) -> Unit, onOpen: () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var handled by remember { mutableStateOf(request.second) }
    fun fling(dir: Int) { scope.launch { x.animateTo(dir * 1600f, tween(240)); onSwiped(dir > 0) } }
    LaunchedEffect(request) { if (request.second != handled) { handled = request.second; fling(request.first) } }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationX = x.value; rotationZ = x.value / 38f }
            .pointerInput(card.id) {
                detectDragGestures(
                    onDragEnd = { when { x.value > 260f -> fling(1); x.value < -260f -> fling(-1); else -> scope.launch { x.animateTo(0f, spring(Spring.DampingRatioMediumBouncy)) } } },
                    onDragCancel = { scope.launch { x.animateTo(0f, spring()) } },
                ) { change, drag -> change.consume(); scope.launch { x.snapTo(x.value + drag.x) } }
            }
            .bounceClick(role = null, onClick = onOpen),
    ) { DeckCardFace(card, now, x.value) }
}

@Composable
private fun DeckCardFace(card: DealCard, now: Instant, dragX: Float) {
    val o = card.offer
    ArtBox(o.art, Modifier.fillMaxSize(), RoundedCornerShape(32.dp), glyphSize = 300.dp, picture = PicturePlace.Top(0.66f)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)), startY = 500f)))
        Row(Modifier.padding(Sp.l)) { DiscountBadge(o, large = true) }
        // swipe stamps
        val a = (abs(dragX) / 260f).coerceIn(0f, 1f)
        if (dragX > 20f) Stamp(tr("SAVE"), Dr.c.accent, a, Modifier.align(Alignment.TopStart).padding(top = 70.dp, start = 28.dp))
        if (dragX < -20f) Stamp(tr("SKIP"), Dr.c.hot, a, Modifier.align(Alignment.TopEnd).padding(top = 70.dp, end = 28.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(o.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(card.merchantName, card.area, card.distanceLabel).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ScorePill(card.score, onDark = true); TimeChip(o, now, onDark = true); Spacer(Modifier.weight(1f)); PriceBlock(o, onDark = true, large = true)
            }
        }
    }
}

@Composable
private fun Stamp(text: String, color: Color, alpha: Float, modifier: Modifier) {
    Box(modifier.graphicsLayer { this.alpha = alpha; rotationZ = if (color == Color.Unspecified) 0f else -10f }.border(4.dp, color, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text, color = color, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
    }
}
