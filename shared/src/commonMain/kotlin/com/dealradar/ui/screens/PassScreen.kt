package com.dealradar.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.PassViewModel
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.QrView
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.shortDateTime
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.PicturePlace
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp

/** The one-time redemption pass. It updates live: it flips to "Redeemed" the moment the cashier confirms the code. */
@Composable
fun PassScreen(redemptionId: String) {
    val vm = koinVm<PassViewModel>(redemptionId)
    val nav = koinGet<Navigator>()
    val catalog = koinGet<CatalogRepository>()
    val s by vm.state.collectAsState()
    val r = s.redemption

    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Your code"), { nav.back() })
        if (r == null) { EmptyState(Icons.Rounded.QrCode2, tr("Code not found"), tr("It may have been removed from this device."), action = tr("Back"), onAction = { nav.back() }); return@Column }
        val art = catalog.catalog.value.offer(r.offerId)?.art ?: OfferArt(r.offerId.hashCode(), "tag")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Sp.l).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Dr.c.surface)) {
                ArtBox(art, Modifier.fillMaxWidth().height(130.dp), RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 0.dp, bottomEnd = 0.dp), glyphSize = 120.dp, picture = PicturePlace.None) {
                    Column(Modifier.align(Alignment.BottomStart).padding(Sp.l)) {
                        Text(r.offerTitle, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 2)
                        Text(listOfNotNull(r.merchantName, r.branchName).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
                    }
                }
                Column(Modifier.fillMaxWidth().padding(Sp.l), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (s.status) {
                        RedemptionStatus.Active -> {
                            QrView(r.code, size = 220.dp, description = tr("QR code for {c}", "c" to r.code))
                            Text(r.code, style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 3.sp), color = Dr.c.text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            Pill(tr("Valid for {t}", "t" to Fmt.timeLeft(r.expiresAt - s.now)), icon = Icons.Rounded.Schedule, bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent, bold = true)
                            Text(tr("Show this to the cashier. It works once; if it is not scanned, read the code out."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim, textAlign = TextAlign.Center)
                            SecondaryButton(tr("Copy code"), { vm.copy(r.code) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.ContentCopy)
                        }
                        RedemptionStatus.Redeemed -> {
                            AnimatedCheck()
                            Text(tr("Redeemed"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                            r.savedAmount?.let { Text(tr("You saved {p}", "p" to Fmt.money(it)), style = MaterialTheme.typography.titleLarge, color = Dr.c.accent) }
                            r.redeemedAt?.let { Text(tr("Confirmed by the merchant on {d}", "d" to shortDateTime(it)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                        }
                        RedemptionStatus.Expired -> {
                            Text(r.code, style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 3.sp), color = Dr.c.textFaint, fontFamily = FontFamily.Monospace)
                            Banner(tr("This code has expired. Open the deal to get a new one if the offer is still running."), tone = Tone.Error)
                            PrimaryButton(tr("Open the deal"), { nav.back(); nav.openOffer(r.offerId) }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            Text(tr("Codes are single-use and tied to this deal. Never share a code for a deal you already used."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AnimatedCheck() {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(700)) }
    val accent = Dr.c.accent
    Canvas(Modifier.size(96.dp)) {
        drawCircle(accent.copy(alpha = 0.16f), radius = size.minDimension / 2 * p.value.coerceAtMost(1f))
        val path = Path().apply { moveTo(size.width * 0.28f, size.height * 0.52f); lineTo(size.width * 0.44f, size.height * 0.68f); lineTo(size.width * 0.74f, size.height * 0.36f) }
        val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
        val seg = Path(); measure.getSegment(0f, measure.length * p.value, seg, true)
        drawPath(seg, accent, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
