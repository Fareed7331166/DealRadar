package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Wallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.WatchKind
import com.dealradar.presentation.DealCard
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.presentation.SavedRow
import com.dealradar.presentation.SavedSort
import com.dealradar.presentation.SavedViewModel
import com.dealradar.presentation.Tab
import com.dealradar.presentation.WalletRow
import com.dealradar.presentation.WalletViewModel
import com.dealradar.presentation.WatchRow
import com.dealradar.presentation.WatchStatus
import com.dealradar.presentation.WatchlistViewModel
import com.dealradar.ui.common.AnimatedAmount
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.DealRow
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.common.shortDate
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

private enum class Hub(val label: String) { Saved("Saved"), Watching("Watching"), Wallet("Wallet") }

/** "My deals": saved offers, price/expiry watches and claimed codes in one place. */
@Composable
fun SavedScreen() {
    val nav = koinGet<Navigator>()
    var hub by remember { mutableStateOf(Hub.Saved) }
    val unread = koinGet<com.dealradar.data.repo.AlertsRepository>().events.collectAsState().value.count { !it.read }
    // Two strips per list share one view-model so they never show the same ad.
    val bannerVm = koinVm<com.dealradar.presentation.AdsViewModel>(com.dealradar.domain.model.AdPlacement.Banner)
    val savedIds = koinGet<com.dealradar.data.repo.SavedRepository>().saved.collectAsState().value.map { it.offer.id }.toSet()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(horizontal = Sp.l).padding(top = Sp.s), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("My deals"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text, modifier = Modifier.weight(1f))
                CircleIconButton(Icons.Rounded.Notifications, tr("Alerts"), { nav.push(Route.Alerts) }, badge = unread)
            }
            Segmented(Hub.entries, hub, { tr(it.label) }, { hub = it })
        }
        Spacer(Modifier.height(10.dp))
        // No ad on the codes tab (shown at a shop counter). The saved and watching lists place their own first strip below their header,
        // so there is none over an empty list (AdMob forbids ads on a screen with no content).
        when (hub) {
            Hub.Saved -> SavedList(bannerVm, savedIds)
            Hub.Watching -> WatchList(bannerVm, savedIds)
            Hub.Wallet -> WalletList()
        }
    }
}

private fun SavedRow.toCard(now: Instant) = DealCard(offer, merchantName.ifBlank { "Merchant" }, false, null, null, DealScorer.score(offer, now, null), true)

@Composable
private fun SavedList(bannerVm: com.dealradar.presentation.AdsViewModel, savedIds: Set<String>) {
    val vm = koinVm<SavedViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    if (s.isEmpty) {
        EmptyState(Icons.Rounded.FavoriteBorder, tr("Nothing saved yet"), tr("Tap the heart on any deal and it waits for you here, even offline."), action = tr("Browse deals"), onAction = { nav.selectTab(Tab.Explore) })
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = NavInset), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.endingSoonCount > 0) Banner(tr("{n} saved deals end within 24 hours.", "n" to s.endingSoonCount), tone = Tone.Warn, icon = Icons.Rounded.Timer)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(SavedSort.entries, key = { it.name }) { o -> DrChip(tr(o.label), s.sort == o, { vm.setSort(o) }) } }
            }
        }
        item(key = "banner-ad-1") { BannerAd(Modifier.padding(vertical = 8.dp), organic = savedIds, slot = 0, screen = "saved", vm = bannerVm) }
        items(s.live, key = { it.offer.id }) { row ->
            val state = rememberSwipeToDismissBoxState(confirmValueChange = { if (it == SwipeToDismissBoxValue.EndToStart) { vm.remove(row.offer); true } else false })
            SwipeToDismissBox(state, enableDismissFromStartToEnd = false, backgroundContent = {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Dr.c.hot.copy(alpha = 0.85f)).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
                    Icon(Icons.Rounded.Delete, tr("Remove"), tint = androidx.compose.ui.graphics.Color.White)
                }
            }) { DealRow(row.toCard(now), now, { nav.openOffer(row.offer.id) }, { vm.remove(row.offer) }) }
        }
        if (s.ended.isNotEmpty()) {
            item {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Ended"), style = MaterialTheme.typography.titleMedium, color = Dr.c.textDim, modifier = Modifier.weight(1f))
                    GhostButton(tr("Clear all"), vm::clearEnded, tint = Dr.c.textDim)
                }
            }
            items(s.ended, key = { "e" + it.offer.id }) { row ->
                Box(Modifier.alpha(0.55f)) { DealRow(row.toCard(now), now, { nav.openOffer(row.offer.id) }, null, trailingNote = tr("Ended")) }
            }
        }
        // Last in the list, away from the swipe-to-remove rows.
        item(key = "banner-ad-2") { BannerAd(organic = savedIds, slot = 1, screen = "saved", vm = bannerVm) }
    }
}

// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun WatchList(bannerVm: com.dealradar.presentation.AdsViewModel, savedIds: Set<String>) {
    val vm = koinVm<WatchlistViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    var editing by remember { mutableStateOf<WatchRow?>(null) }
    if (s.isEmpty) {
        EmptyState(Icons.Rounded.NotificationsNone, tr("Nothing watched yet"), tr("Watch a product's price, or tap the bell on a deal to be reminded before it ends."), action = tr("Compare prices"), onAction = { nav.selectTab(Tab.Explore) })
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = NavInset), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(tr("{p} price alerts · {o} reminders", "p" to s.priceCount, "o" to s.offerCount), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim) }
        item(key = "banner-ad-1") { BannerAd(Modifier.padding(vertical = 4.dp), organic = savedIds, slot = 0, screen = "saved", vm = bannerVm) }
        items(s.rows, key = { it.item.id }) { row ->
            WatchCard(row, onOpen = {
                if (row.item.kind == WatchKind.Variant) row.productId?.let { p -> nav.push(Route.Compare(p, row.item.refId)) } else nav.openOffer(row.item.refId)
            }, onEdit = { editing = row }, onRemove = { vm.remove(row) })
        }
        item(key = "banner-ad-2") { BannerAd(organic = savedIds, slot = 1, screen = "saved", vm = bannerVm) }
    }
    editing?.let { row -> TargetDialog(row, { vm.setTarget(row, it); editing = null }, { editing = null }) }
}

@Composable
private fun WatchCard(row: WatchRow, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    val now by rememberNow(30_000)
    DrCard(Modifier.fillMaxWidth(), onClick = onOpen, padding = PaddingValues(Sp.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(row.item.art, Modifier.size(60.dp), RoundedCornerShape(16.dp), glyphSize = 46.dp) {}
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.item.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val (label, bg, fg) = when (row.status) {
                    WatchStatus.TargetReached -> Triple(tr("Target reached"), Dr.c.accent.copy(alpha = 0.16f), Dr.c.accent)
                    WatchStatus.Dropped -> Triple(tr("Price dropped"), Dr.c.accent.copy(alpha = 0.16f), Dr.c.accent)
                    WatchStatus.Rose -> Triple(tr("Price rose"), Dr.c.hot.copy(alpha = 0.14f), Dr.c.hot)
                    WatchStatus.Flat -> Triple(tr("No change"), Dr.c.surfaceHigh, Dr.c.textDim)
                    WatchStatus.NoPrice -> Triple(tr("Checking price…"), Dr.c.surfaceHigh, Dr.c.textDim)
                    WatchStatus.EndsSoon -> Triple(tr("Ends soon"), Dr.c.warn.copy(alpha = 0.16f), Dr.c.warn)
                    WatchStatus.Ended -> Triple(tr("Ended"), Dr.c.hot.copy(alpha = 0.14f), Dr.c.hot)
                    WatchStatus.Waiting -> Triple(tr("Reminder on"), Dr.c.surfaceHigh, Dr.c.textDim)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(label, bg = bg, fg = fg, bold = true)
                    row.changePercent?.takeIf { it != 0 }?.let { c -> Pill((if (c > 0) "+" else "") + "$c%", icon = if (c < 0) Icons.Rounded.TrendingDown else Icons.Rounded.TrendingUp, fg = if (c < 0) Dr.c.accent else Dr.c.hot) }
                }
                if (row.item.kind == WatchKind.Variant) {
                    Text(
                        listOfNotNull(
                            row.current?.let { tr("Now {p}", "p" to Fmt.money(it)) },
                            row.item.target?.let { tr("Target {p}", "p" to Fmt.money(it)) },
                        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                    )
                } else row.expiresAt?.let { Text(tr("Ends {d}", "d" to shortDate(it)) + " · " + Fmt.timeLeft(it - now), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (row.item.kind == WatchKind.Variant) CircleIconButton(Icons.Rounded.Edit, tr("Edit target"), onEdit, size = 36.dp)
                CircleIconButton(Icons.Rounded.Delete, tr("Stop watching"), onRemove, size = 36.dp, tint = Dr.c.textDim)
            }
        }
    }
}

@Composable
private fun TargetDialog(row: WatchRow, onSave: (Money?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(row.item.target?.let { (it.minor / 100).toString() } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Dr.c.surface,
        title = { Text(tr("Target price"), color = Dr.c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("We alert you when the lowest total reaches this price. Leave empty to only alert on 5% drops."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                DrTextField(text, { text = it.filter(Char::isDigit).take(8) }, tr("Price (Rs)"), keyboardType = KeyboardType.Number, prefix = "Rs ")
            }
        },
        confirmButton = { TextButton({ onSave(text.toLongOrNull()?.let { Money.rupees(it) }) }) { Text(tr("Save"), color = Dr.c.accent) } },
        dismissButton = { TextButton(onDismiss) { Text(tr("Cancel"), color = Dr.c.textDim) } },
    )
}

// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun WalletList() {
    val vm = koinVm<WalletViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = NavInset), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Dr.c.heroGradient).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Savings, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("TOTAL SAVED WITH DEALRADAR"), style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f)) }
                AnimatedAmount(s.totalSaved.minor / 100, { Fmt.money(Money(it * 100)) }, MaterialTheme.typography.displayLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(38f, androidx.compose.ui.unit.TextUnitType.Sp)), androidx.compose.ui.graphics.Color.White)
                Text(tr("{n} deals redeemed. Only counts codes a merchant confirmed.", "n" to s.redeemedCount), style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f))
            }
        }
        if (s.isEmpty) item { EmptyState(Icons.Rounded.Wallet, tr("No codes yet"), tr("Open a deal and tap “Get code”. Show it at the till and it appears here as redeemed."), action = tr("Browse deals"), onAction = { nav.selectTab(Tab.Explore) }) }
        if (s.active.isNotEmpty()) {
            item { Text(tr("Ready to use"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text, modifier = Modifier.padding(top = 6.dp)) }
            items(s.active, key = { it.redemption.id }) { r -> CodeCard(r, now) { nav.push(Route.Pass(r.redemption.id)) } }
        }
        if (s.history.isNotEmpty()) {
            item { Text(tr("History"), style = MaterialTheme.typography.titleMedium, color = Dr.c.textDim, modifier = Modifier.padding(top = 6.dp)) }
            items(s.history, key = { "h" + it.redemption.id }) { r -> CodeCard(r, now) { nav.push(Route.Pass(r.redemption.id)) } }
        }
    }
}

@Composable
private fun CodeCard(row: WalletRow, now: Instant, onClick: () -> Unit) {
    val r = row.redemption
    val active = row.status == RedemptionStatus.Active
    DrCard(Modifier.fillMaxWidth(), onClick = onClick, border = if (active) Dr.c.accent.copy(alpha = 0.6f) else Dr.c.border, padding = PaddingValues(Sp.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (active) Dr.c.accent.copy(alpha = 0.14f) else Dr.c.surfaceHigh), contentAlignment = Alignment.Center) {
                Icon(if (row.status == RedemptionStatus.Redeemed) Icons.Rounded.CheckCircle else Icons.Rounded.QrCode2, null, tint = if (active || row.status == RedemptionStatus.Redeemed) Dr.c.accent else Dr.c.textFaint)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(r.offerTitle, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(r.merchantName, r.branchName).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1)
                Text(r.code, style = MaterialTheme.typography.labelLarge, color = if (active) Dr.c.accent else Dr.c.textFaint, fontFamily = FontFamily.Monospace)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (row.status) {
                    RedemptionStatus.Active -> Pill(Fmt.timeLeft(r.expiresAt - now), icon = Icons.Rounded.Timer, bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent)
                    RedemptionStatus.Redeemed -> Pill(tr("Redeemed"), bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent)
                    RedemptionStatus.Expired -> Pill(tr("Expired"), bg = Dr.c.hot.copy(alpha = 0.12f), fg = Dr.c.hot)
                }
                r.savedAmount?.takeIf { row.status == RedemptionStatus.Redeemed }?.let { Text(tr("Saved {p}", "p" to Fmt.money(it)), style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim) }
            }
        }
    }
}
