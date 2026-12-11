package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.Blip
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.Nearby
import com.dealradar.domain.logic.OfferRules
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.RadarMode
import com.dealradar.presentation.RadarViewModel
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.DiscountBadge
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.ScorePill
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.TimeChip
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.Category
import kotlinx.datetime.Instant

@Composable
fun RadarScreen() {
    val vm = koinVm<RadarViewModel>()
    // Two strips share one view-model so they never show the same ad (the second sits at the end of the list view).
    val bannerVm = koinVm<AdsViewModel>(AdPlacement.Banner)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    var recenter by remember { mutableStateOf(0) }
    val groups = remember(s.blips) { groupByBranch(s.blips) }
    val selected = groups.firstOrNull { it.key == s.selected?.branch?.id }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(horizontal = Sp.l).padding(top = Sp.s), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Radar"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NearMe, null, tint = if (s.precise) Dr.c.accent else Dr.c.warn, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
                        Text(if (s.precise) tr("Using your location") else tr("Approximate: city centre. Enable location in Me for exact distances."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    }
                }
                CircleIconButton(Icons.Rounded.MyLocation, tr("Recenter"), { recenter++; vm.recenter() })
            }
            Segmented(RadarMode.entries, s.mode, { tr(it.label) }, vm::setMode)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(1, 3, 5, 10), key = { "r$it" }) { km -> DrChip("$km km", s.radiusKm == km, { vm.setRadius(km) }) }
                item { Spacer(Modifier.width(6.dp)) }
                items(Category.entries, key = { it.name }) { c -> DrChip(tr(c.label), c in s.categories, { vm.toggleCategory(c) }, icon = categoryIcon(c)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        val shown = remember(s.blips) { s.blips.map { it.offer.id }.toSet() }
        // No ad when nothing was found (AdMob forbids ads on a screen with no content); the gap keeps it off the filter chips.
        if (s.blips.isNotEmpty()) BannerAd(Modifier.padding(horizontal = Sp.l).padding(top = 6.dp, bottom = 8.dp), organic = shown, slot = 0, screen = "radar", vm = bannerVm)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (s.mode) {
                RadarMode.Radar -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    RadarCanvas(groups, s.radiusKm * 1000.0, selected?.key, now, { vm.select(it?.first) }, Modifier.padding(horizontal = Sp.m).weight(1f, fill = false).aspectRatio(1f))
                    Text(tr("{n} deals · {b} places within {r} km", "n" to s.offerCount, "b" to groups.size, "r" to s.radiusKm), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                    if (groups.isEmpty()) Text(tr("Nothing here. Try a wider radius or fewer filters."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textFaint)
                    Spacer(Modifier.height(NavInset + 8.dp))
                }
                RadarMode.Map -> Box(Modifier.fillMaxSize().padding(horizontal = Sp.m).clip(RoundedCornerShape(28.dp)).border(1.dp, Dr.c.border, RoundedCornerShape(28.dp))) {
                    StylisedMap(groups, s.radiusKm * 1000.0, selected?.key, !s.precise, { vm.select(it?.first) }, recenter, Modifier.fillMaxSize())
                    Pill(tr("Stylised map · drag and pinch"), Modifier.align(Alignment.TopStart).padding(12.dp), icon = Icons.Rounded.Layers)
                }
                RadarMode.List -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = NavInset), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.blips.isEmpty()) item { EmptyState(Icons.Rounded.Radar, tr("Nothing within {r} km", "r" to s.radiusKm), tr("Try a wider radius or fewer filters.")) }
                    items(s.blips, key = { it.offer.id + it.branch.id }) { b -> BlipRow(b, now) { nav.openOffer(b.offer.id) } }
                    if (s.blips.isNotEmpty()) item(key = "banner-ad-2") { BannerAd(organic = shown, slot = 1, screen = "radar", vm = bannerVm) }
                }
            }
            if (selected != null && s.mode != RadarMode.List) {
                SelectedPanel(selected, now, onOpen = { nav.openOffer(it.offer.id) }, onClose = { vm.select(null) }, Modifier.align(Alignment.BottomCenter).padding(bottom = NavInset - 8.dp))
            }
        }
    }
}

@Composable
private fun SelectedPanel(g: BranchGroup, now: Instant, onOpen: (Blip) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    DrCard(modifier.padding(horizontal = Sp.m).fillMaxWidth(), shape = RoundedCornerShape(26.dp), padding = PaddingValues(Sp.m), color = Dr.c.surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(g.first.merchant?.name ?: g.first.branch.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${g.first.branch.name} · ${directionLabel(g)}", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
            CircleIconButton(Icons.Rounded.Close, tr("Close"), onClose, size = 36.dp)
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { g.blips.take(3).forEach { b -> BlipRow(b, now, compact = true) { onOpen(b) } } }
        if (g.blips.size > 3) Text(tr("+{n} more at this place", "n" to g.blips.size - 3), style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun BlipRow(b: Blip, now: Instant, compact: Boolean = false, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(b.offer.art, Modifier.size(if (compact) 52.dp else 72.dp), RoundedCornerShape(14.dp), glyphSize = 44.dp) {}
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { DiscountBadge(b.offer); TimeChip(b.offer, now) }
                Text(b.offer.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!compact) Text("${b.merchant?.name.orEmpty()} · ${b.branch.area}", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(Geo.formatDistance(b.distanceMeters), style = MaterialTheme.typography.labelLarge, color = Dr.c.text)
                Text(Nearby.compass(b.bearingDegrees), style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
            }
        }
    }
    if (compact) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dr.c.surfaceHigh).bounceClick(onClick = onClick).padding(8.dp)) { content() }
    else DrCard(Modifier.fillMaxWidth(), onClick = onClick, shape = RoundedCornerShape(20.dp), padding = PaddingValues(10.dp)) { content() }
}

