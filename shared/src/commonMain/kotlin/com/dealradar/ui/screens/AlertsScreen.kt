package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PriceCheck
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.AlertType
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.AlertsViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp

private fun AlertType.icon(): ImageVector = when (this) {
    AlertType.PriceTarget -> Icons.Rounded.PriceCheck
    AlertType.PriceDrop -> Icons.Rounded.TrendingDown
    AlertType.NewNearby -> Icons.Rounded.NearMe
    AlertType.ExpiringSoon -> Icons.Rounded.Timer
    AlertType.Info -> Icons.Rounded.Info
}

@Composable
private fun AlertType.tint(): Color = when (this) {
    AlertType.PriceTarget -> Dr.c.accent; AlertType.PriceDrop -> Dr.c.accent; AlertType.NewNearby -> Dr.c.info
    AlertType.ExpiringSoon -> Dr.c.warn; AlertType.Info -> Dr.c.textDim
}

private fun AlertType.label() = when (this) {
    AlertType.PriceTarget -> "Price target"; AlertType.PriceDrop -> "Price drops"; AlertType.NewNearby -> "Nearby"
    AlertType.ExpiringSoon -> "Ending soon"; AlertType.Info -> "Info"
}

@Composable
fun AlertsScreen() {
    val vm = koinVm<AlertsViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(30_000)
    // Two strips share one view-model so they never show the same ad.
    val bannerVm = koinVm<AdsViewModel>(AdPlacement.Banner)
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Alerts"), { nav.back() }) { if (s.unread > 0) GhostButton(tr("Mark all read"), vm::markAllRead, icon = Icons.Rounded.DoneAll) }
        LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { DrChip(tr("All"), s.filter == null, { vm.setFilter(null) }) }
            items(AlertType.entries.filter { (s.counts[it] ?: 0) > 0 || s.filter == it }, key = { it.name }) { t ->
                DrChip(tr(t.label()), s.filter == t, { vm.setFilter(if (s.filter == t) null else t) }, badge = s.counts[t]?.toString())
            }
        }
        // AdMob forbids ads on a screen with no content, so there is no ad over "No alerts yet". The gap keeps the strip off the filter chips.
        if (s.events.isNotEmpty()) BannerAd(Modifier.padding(horizontal = Sp.l).padding(top = 14.dp), slot = 0, screen = "alerts", vm = bannerVm)
        if (s.events.isEmpty()) {
            EmptyState(Icons.Rounded.NotificationsNone, tr("No alerts yet"), tr("Watch a product's price or tap the bell on a deal. Alerts land here, and we cap pushes at 4 a day."))
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.events, key = { it.id }) { e -> AlertRow(e, Fmt.timeAgo(now - e.createdAt)) { vm.open(e)?.let(nav::push) } }
            item(key = "banner-ad-2") { BannerAd(slot = 1, screen = "alerts", vm = bannerVm) }
        }
    }
}

@Composable
private fun AlertRow(e: AlertEvent, ago: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (e.read) Dr.c.surface else Dr.c.surfaceHigh).clickable(onClick = onClick).padding(Sp.m),
        verticalAlignment = Alignment.Top,
    ) {
        IconBubble(e.type.icon(), e.type.tint())
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
            Text(e.body, style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
            Text(ago + if (!e.pushed) " · " + tr("held (quiet hours or digest)") else "", style = MaterialTheme.typography.labelSmall, color = Dr.c.textFaint)
        }
        if (!e.read) Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(Dr.c.accent))
    }
}
