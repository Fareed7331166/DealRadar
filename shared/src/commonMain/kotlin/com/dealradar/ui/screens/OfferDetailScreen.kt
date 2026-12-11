package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.DealScore
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.Visibility
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.ReportReason
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.BranchInfo
import com.dealradar.presentation.DetailEffect
import com.dealradar.presentation.DetailState
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.OfferDetailViewModel
import com.dealradar.presentation.Route
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.BulletList
import com.dealradar.ui.common.CardOffersCard
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.CompactDealCard
import com.dealradar.ui.common.CountdownRing
import com.dealradar.ui.common.DiscountBadge
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PriceBlock
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.ScoreGauge
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.SaveButton
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.TrustRow
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.common.shortDate
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.PicturePlace
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

@Composable
fun OfferDetailScreen(offerId: String) {
    val vm = koinVm<OfferDetailViewModel>(offerId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    var showReport by remember { mutableStateOf(false) }

    val signInReason = tr("Sign in to get your one-time code")
    LaunchedEffect(vm) {
        vm.effects.events.collect { e ->
            when (e) {
                DetailEffect.NeedSignIn -> nav.push(Route.SignIn(signInReason))
                is DetailEffect.OpenPass -> nav.push(Route.Pass(e.redemptionId))
                is DetailEffect.OpenCompare -> nav.push(Route.Compare(e.productId))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val offer = s.offer
        when {
            s.loading && offer == null -> LoadingDetail()
            offer == null -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.padding(Sp.m)) { CircleIconButton(Icons.Rounded.ArrowBack, tr("Back"), { nav.back() }) }
                if (s.offlineNoCache) EmptyState(Icons.Rounded.WifiOff, tr("You're offline"), tr("We don't have this deal saved on your device yet. Connect and try again."), action = tr("Try again"), onAction = vm::load)
                else EmptyState(Icons.Rounded.SearchOff, tr("This offer isn't available"), tr("It may have been removed, or it hasn't been approved yet."), action = tr("Go back"), onAction = { nav.back() })
            }
            else -> DetailContent(offer, s, now, vm, nav, onReport = { showReport = true })
        }
    }

    if (showReport) ReportSheet(s.reportSent, s.reporting, { r, n -> vm.report(r, n) }, { showReport = false })
}

@Composable
private fun LoadingDetail() {
    Column(Modifier.fillMaxSize()) {
        Skeleton(Modifier.fillMaxWidth().height(280.dp), RoundedCornerShape(0.dp))
        Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Skeleton(Modifier.fillMaxWidth(0.8f).height(28.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.5f).height(18.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth().height(120.dp), RoundedCornerShape(24.dp))
        }
    }
}

@Composable
private fun DetailContent(offer: Offer, s: DetailState, now: Instant, vm: OfferDetailViewModel, nav: Navigator, onReport: () -> Unit) {
    val vis = OfferRules.visibility(offer, now)
    val live = vis == Visibility.Live && !s.ended
    val total = (offer.expiresAt - offer.startsAt).inWholeSeconds.coerceAtLeast(1)
    val left = (offer.expiresAt - now).inWholeSeconds.coerceAtLeast(0)

    // Two strips share one view-model so they never show the same ad; never an ad for this very offer or one already shown in "More like this".
    val bannerVm = koinVm<AdsViewModel>(AdPlacement.Banner)
    val shown = remember(offer.id, s.related) { setOf(offer.id) + s.related.map { it.id } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
            item {
                ArtBox(offer.art, Modifier.fillMaxWidth().height(300.dp), RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp), glyphSize = 230.dp, picture = PicturePlace.Top(0.74f)) {
                    Box(Modifier.align(Alignment.BottomStart).padding(Sp.l)) { DiscountBadge(offer, large = true) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = Sp.l).padding(top = Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(offer.title, style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                    if (offer.subtitle.isNotBlank()) Text(offer.subtitle, style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
                    s.merchant?.let { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBubble(Icons.Rounded.Storefront, Dr.c.violet)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(m.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                                    if (m.verified) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.Verified, tr("Verified merchant"), tint = Dr.c.accent, modifier = Modifier.size(16.dp)) }
                                }
                                Text(m.tagline, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                            }
                            m.ratingTenths?.let { Pill("★ ${it / 10.0}", fg = Dr.c.warn, bg = Dr.c.warn.copy(alpha = 0.14f)) }
                        }
                    }

                    if (s.ended || vis == Visibility.Ended) Banner(tr("This offer has ended. You can still read the details."), tone = Tone.Error)
                    else if (vis == Visibility.Scheduled) Banner(tr("Starts {d}.", "d" to shortDate(offer.startsAt)), tone = Tone.Info)
                    else if (vis == Visibility.Paused) Banner(tr("The merchant has paused this offer."), tone = Tone.Warn)
                    if (s.stale) Banner(tr("You're offline: showing the details saved on this device. Check the terms in store."), tone = Tone.Warn, icon = Icons.Rounded.WifiOff)

                    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PriceBlock(offer, large = true)
                                Text(
                                    if (live) tr("Valid until {d}", "d" to shortDate(offer.expiresAt)) else tr("Ended {d}", "d" to shortDate(offer.expiresAt)),
                                    style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
                                )
                                offer.terms.minSpend?.let { Text(tr("Minimum spend {p}", "p" to Fmt.money(it)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                            }
                            if (live) CountdownRing(left.toFloat() / total, Fmt.timeLeft(offer.expiresAt - now))
                        }
                    }
                    CardOffersCard(offer)
                    TrustRow(offer, now)
                }
            }
            s.score?.let { score -> item { Spacer(Modifier.height(16.dp)); ScoreCard(score, Modifier.padding(horizontal = Sp.l)) } }
            item { Spacer(Modifier.height(20.dp)); Section(tr("Terms")) { BulletList(offer.terms.conditions) } }
            item { Spacer(Modifier.height(20.dp)); Section(tr("How to redeem")) { BulletList(offer.terms.redemptionSteps, numbered = true) } }
            if (s.branches.isNotEmpty()) item {
                Spacer(Modifier.height(20.dp))
                Section(tr("Where")) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { s.branches.forEach { BranchRow(it) { vm.openDirections(it.branch) } } }
                }
            }
            if (offer.productId != null) item {
                Spacer(Modifier.height(20.dp))
                DrCard(Modifier.padding(horizontal = Sp.l).fillMaxWidth(), onClick = vm::openCompare, padding = PaddingValues(Sp.l)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Rounded.CompareArrows, Dr.c.info)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr("Compare prices across sellers"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                            Text(tr("Total cost with delivery, 90-day history, price alerts"), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                        }
                    }
                }
            }
            if (s.related.isNotEmpty()) item {
                Spacer(Modifier.height(24.dp))
                SectionHeader(tr("More like this"))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(s.related, key = { it.id }) { c -> CompactDealCard(c, now, { nav.openOffer(c.id) }) }
                }
            }
            item(key = "banner-ad-1") { BannerAd(Modifier.padding(horizontal = Sp.l).padding(top = 16.dp), organic = shown, slot = 0, screen = "offer", vm = bannerVm) }
            item {
                Spacer(Modifier.height(16.dp))
                Row(Modifier.padding(horizontal = Sp.l)) {
                    GhostButton(tr("Report a problem with this offer"), onReport, tint = Dr.c.textDim, icon = Icons.Rounded.Flag)
                }
            }
            // After the deal's own details and its report link, never above them or beside the "Get code" button. Never an ad for this very offer.
            item(key = "banner-ad-2") { BannerAd(Modifier.padding(horizontal = Sp.l).padding(top = 12.dp), organic = shown, slot = 1, screen = "offer", vm = bannerVm) }
        }

        // floating top controls
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(Sp.m), horizontalArrangement = Arrangement.SpaceBetween) {
            CircleIconButton(Icons.Rounded.ArrowBack, tr("Back"), { nav.back() }, bg = Color.Black.copy(alpha = 0.4f), tint = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircleIconButton(Icons.Rounded.Share, tr("Share"), vm::share, bg = Color.Black.copy(alpha = 0.4f), tint = Color.White)
                SaveButton(s.saved, vm::toggleSave, size = 44.dp)
            }
        }

        // bottom action bar
        ActionBar(offer, s, live, vm, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Sp.l), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
        content()
    }
}

@Composable
private fun ScoreCard(score: DealScore, modifier: Modifier) {
    DrCard(modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreGauge(score.total, tr(score.tier.label))
            Spacer(Modifier.width(Sp.l))
            Column(Modifier.weight(1f)) {
                Text(tr("Radar Score"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                Text(tr("A transparent 0–100 rating. Every point below is explained; it is a heuristic, not a price guarantee."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            score.parts.forEach { p ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(tr(p.label), style = MaterialTheme.typography.labelLarge, color = Dr.c.text, modifier = Modifier.weight(1f))
                        Text("${p.points}/${p.max}", style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim)
                    }
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Dr.c.surfaceHigh)) {
                        Box(Modifier.fillMaxWidth(p.points.toFloat() / p.max).height(6.dp).clip(CircleShape).background(Dr.c.accentGradient))
                    }
                    Text(p.note, style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                }
            }
        }
    }
}

@Composable
private fun BranchRow(b: BranchInfo, onDirections: () -> Unit) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(b.branch.name, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                Text(b.branch.address, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                Text(tr("Open {h} · {d} away", "h" to b.branch.hours, "d" to Geo.formatDistance(b.distanceMeters)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            }
            SecondaryButton(tr("Directions"), onDirections, icon = Icons.Rounded.Directions, modifier = Modifier.height(44.dp))
        }
    }
}

@Composable
private fun ActionBar(offer: Offer, s: DetailState, live: Boolean, vm: OfferDetailViewModel, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().background(Dr.c.bg.copy(alpha = 0.96f)).navigationBarsPadding().padding(horizontal = Sp.l, vertical = Sp.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircleIconButton(
            if (s.watching) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            if (s.watching) tr("Stop reminder") else tr("Remind me before it ends"), vm::toggleWatch,
            tint = if (s.watching) Dr.c.accent else Dr.c.text, size = 54.dp,
        )
        when {
            !live -> SecondaryButton(tr("Offer ended"), {}, Modifier.weight(1f), enabled = false)
            s.redemption != null -> PrimaryButton(tr("View my code"), { vm.claim(null) }, Modifier.weight(1f), icon = Icons.Rounded.QrCode2)
            offer.affiliateUrl != null && offer.branchIds.isEmpty() -> PrimaryButton(tr("Open offer"), vm::openLink, Modifier.weight(1f), icon = Icons.Rounded.OpenInNew)
            else -> PrimaryButton(tr("Get code"), { vm.claim(null) }, Modifier.weight(1f), icon = Icons.Rounded.QrCode2, loading = s.claiming)
        }
    }
}

@Composable
private fun ReportSheet(sent: Boolean, busy: Boolean, onSubmit: (ReportReason, String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf(ReportReason.Expired) }
    var note by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Dr.c.surface) {
        Column(Modifier.padding(horizontal = Sp.l).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (sent) {
                EmptyState(Icons.Rounded.Flag, tr("Thanks for telling us"), tr("Enough reports hide an offer until our team has checked it."), action = tr("Done"), onAction = onDismiss)
            } else {
                Text(tr("Report a problem"), style = MaterialTheme.typography.headlineSmall, color = Dr.c.text)
                Text(tr("Reports keep deals honest. Please tell us what is wrong."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                ReportReason.entries.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { reason = r }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(reason == r, { reason = r }, colors = RadioButtonDefaults.colors(selectedColor = Dr.c.accent, unselectedColor = Dr.c.textFaint))
                        Text(tr(r.label), color = Dr.c.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                DrTextField(note, { note = it.take(300) }, tr("Details (optional)"), singleLine = false, minLines = 2)
                PrimaryButton(tr("Send report"), { onSubmit(reason, note) }, Modifier.fillMaxWidth(), loading = busy)
            }
        }
    }
}
