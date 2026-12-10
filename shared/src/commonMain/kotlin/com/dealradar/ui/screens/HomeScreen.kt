package com.dealradar.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.AdFill
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Nearby
import com.dealradar.domain.logic.Pkt
import com.dealradar.domain.model.AdPlacement
import com.dealradar.presentation.AdsViewModel
import com.dealradar.ui.ads.NetworkAdSlot
import com.dealradar.ui.ads.NetworkBannerSize
import com.dealradar.ui.ads.rememberNetworkAds
import com.dealradar.presentation.CategoryChip
import com.dealradar.presentation.HomeViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.PriceDrop
import com.dealradar.presentation.Route
import com.dealradar.domain.logic.CardOffers
import com.dealradar.ui.common.CardDealCard
import com.dealradar.ui.common.LocalMyBanks
import com.dealradar.presentation.Tab
import com.dealradar.ui.common.AnimatedAmount
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.CompactDealCard
import com.dealradar.ui.common.DealRow
import com.dealradar.ui.common.DealRowSkeleton
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.HeroDealCard
import com.dealradar.ui.common.OfflineBanner
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon
import kotlinx.datetime.toLocalDateTime

val NavInset = 108.dp

@Composable
fun HomeScreen() {
    val vm = koinVm<HomeViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    val adsVm = koinVm<AdsViewModel>(AdPlacement.Home)
    val adState by adsVm.state.collectAsState()
    // An offer that is already on this screen as a normal deal is never also shown as an ad.
    val organicIds = remember(s.forYou, s.flash, s.nearby, s.collections, s.cardDeals) {
        buildSet { s.cardDeals.forEach { add(it.id) }; s.forYou.forEach { add(it.id) }; s.flash.forEach { add(it.id) }; s.nearby.take(5).forEach { add(it.id) }; s.collections.forEach { c -> c.deals.forEach { add(it.id) } } }
    }
    val homeAds = adState.visible(organicIds)
    val adWhy = tr("It's a boosted deal in your city.")
    val network = rememberNetworkAds()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavInset), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { HomeHeader(s.city.name, s.locationLabel, s.locationPrecise, s.unread, s.refreshing, { vm.refresh(); adsVm.reload() }) { nav.push(Route.Alerts) } }
        item { SearchPill { nav.selectTab(Tab.Explore) } }
        if (s.offline) item { OfflineBanner(Modifier.padding(horizontal = Sp.l), s.lastSynced?.let { com.dealradar.domain.logic.Fmt.timeAgo(now - it) }) }

        if (s.loading) {
            item { Skeleton(Modifier.padding(horizontal = Sp.l).fillMaxWidth().height(168.dp), RoundedCornerShape(28.dp)) }
            items(3) { DealRowSkeleton(Modifier.padding(horizontal = Sp.l)) }
            return@LazyColumn
        }
        if (s.liveCount == 0) {
            item { EmptyState(Icons.Rounded.WifiOff, tr("No deals to show yet"), if (s.offline) tr("Connect to the internet once and we'll keep deals ready for next time.") else tr("Pull to refresh, or try again in a moment."), action = tr("Refresh"), onAction = vm::refresh) }
            return@LazyColumn
        }

        // An ad follows every second section (a section is a headed block of deals: the tiles and the category chips don't count).
        var sections = 0
        fun sectionShown() {
            sections++
            AdPolicy.adIndexAfterSection(sections, AdPolicy.HOME_MAX)?.let { i ->
                // merchants first; a network banner only fills a position no merchant bought
                when (AdPolicy.fill(i, homeAds.size, adState.loaded, network.available)) {
                    AdFill.Merchant -> homeAds.getOrNull(i)?.let { ad -> item(key = "ad" + ad.id) { AdSlot(ad, now, adsVm, adWhy, Modifier.padding(horizontal = Sp.l)) } }
                    AdFill.Network -> item(key = "netad$i") { NetworkAdSlot("home-$i", NetworkBannerSize.Card, Modifier.padding(horizontal = Sp.l)) }
                    AdFill.None -> Unit
                }
            }
        }

        item {
            Row(Modifier.padding(horizontal = Sp.l).height(176.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadarTile(s.radarCount, s.radiusKm, Modifier.weight(1.25f)) { nav.selectTab(Tab.Radar) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SavingsTile(s.totalSaved, s.savedCount, s.activeCodes, Modifier.weight(1f)) { nav.selectTab(Tab.Saved) }
                    DeckTile(Modifier.weight(1f)) { nav.push(Route.Deck) }
                }
            }
        }

        if (s.flash.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(tr("⚡ Flash deals"), subtitle = tr("Ending within 3 hours"))
                    LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.flash, key = { "f" + it.id }) { c -> CompactDealCard(c, now, { nav.openOffer(c.id) }) }
                    }
                }
            }
            sectionShown()
        }

        item { CategoryRow(s.categories) { nav.push(Route.Search("", it)) } }

        if (s.forYou.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(tr("Hot for you"), subtitle = tr("Ranked by Radar Score"), action = tr("How it works"), onAction = { nav.push(Route.About) })
                    val st = rememberLazyListState()
                    LazyRow(state = st, flingBehavior = rememberSnapFlingBehavior(st), contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(s.forYou, key = { "h" + it.id }) { c -> HeroDealCard(c, now, { nav.openOffer(c.id) }, { vm.toggleSave(c.offer) }) }
                    }
                }
            }
            sectionShown()
        }

        if (s.cardDeals.isNotEmpty()) {
            item {
                val mine = LocalMyBanks.current
                val hasMine = s.cardDeals.any { CardOffers.matching(it.offer, mine).isNotEmpty() }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        tr("💳 Card discounts"),
                        subtitle = if (hasMine) tr("Deals for the cards you hold come first") else tr("Pay with a bank card and pay less"),
                        action = tr("See all"), onAction = { nav.push(Route.Search("", null, true)) },
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.cardDeals, key = { "cd" + it.id }) { c -> CardDealCard(c, now, { nav.openOffer(c.id) }) }
                    }
                }
            }
            sectionShown()
        }

        if (s.priceDrops.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(tr("Price drops"), subtitle = tr("On things you're watching"), action = tr("Watchlist"), onAction = { nav.selectTab(Tab.Saved) })
                    LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.priceDrops, key = { it.item.id }) { d -> DropCard(d) { d.item.productId?.let { p -> nav.push(Route.Compare(p, d.item.refId)) } } }
                    }
                }
            }
            sectionShown()
        }

        for (col in s.collections) {
            item(key = "c" + col.id) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("${col.glyph}  ${tr(col.title)}", subtitle = tr(col.subtitle))
                    LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(col.deals, key = { col.id + it.id }) { c -> CompactDealCard(c, now, { nav.openOffer(c.id) }) }
                    }
                }
            }
            sectionShown()
        }

        if (s.nearby.isNotEmpty()) {
            item {
                SectionHeader(
                    tr("Near you"),
                    subtitle = if (s.locationPrecise) tr("Within {r} km of you", "r" to s.radiusKm) else tr("Within {r} km of the city centre (approximate)", "r" to s.radiusKm),
                    action = tr("Radar"), onAction = { nav.selectTab(Tab.Radar) },
                )
            }
            items(s.nearby.take(5), key = { "n" + it.id }) { c ->
                DealRow(c, now, { nav.openOffer(c.id) }, { vm.toggleSave(c.offer) }, Modifier.padding(horizontal = Sp.l))
            }
            sectionShown()
        }

        item {
            Column(Modifier.padding(horizontal = Sp.l).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    tr("Prices and availability can change. {n} live deals in {city}.", "n" to s.liveCount, "city" to s.city.name),
                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
                )
                Text(tr("How we rank and verify deals"), style = MaterialTheme.typography.labelLarge, color = Dr.c.accent, modifier = Modifier.clickable { nav.push(Route.About) })
            }
        }
    }
}

@Composable
private fun HomeHeader(city: String, location: String, precise: Boolean, unread: Int, refreshing: Boolean, onRefresh: () -> Unit, onAlerts: () -> Unit) {
    val nav = koinGet<Navigator>()
    val hour = kotlinx.datetime.Clock.System.now().toLocalDateTime(Pkt.zone).hour
    val greeting = when { hour < 5 -> tr("Late night deals"); hour < 12 -> tr("Good morning"); hour < 17 -> tr("Good afternoon"); else -> tr("Good evening") }
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Sp.l).padding(top = Sp.s), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(greeting, style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
            Row(Modifier.clip(CircleShape).clickable { nav.push(Route.CityPicker) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NearMe, null, tint = Dr.c.accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    if (precise) tr("{city} · near you", "city" to city) else tr("{city} · approximate area", "city" to city),
                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val spin = rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "r").value
        Box(Modifier.rotate(if (refreshing) spin else 0f)) { CircleIconButton(Icons.Rounded.Refresh, tr("Refresh deals"), onRefresh) }
        Spacer(Modifier.width(8.dp))
        CircleIconButton(Icons.Rounded.Notifications, tr("Alerts"), onAlerts, badge = unread)
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = Sp.l).fillMaxWidth().height(54.dp).clip(CircleShape).background(Dr.c.surface).border(1.dp, Dr.c.border, CircleShape)
            .bounceClick(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Dr.c.textDim)
        Spacer(Modifier.width(12.dp))
        Text(tr("Search deals, brands, areas…"), color = Dr.c.textDim, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun RadarTile(count: Int, radiusKm: Int, modifier: Modifier, onClick: () -> Unit) {
    DrCard(modifier.fillMaxSize(), onClick = onClick, color = Dr.c.surface, shape = RoundedCornerShape(28.dp)) {
        Box(Modifier.fillMaxSize()) {
            RadarCanvas(emptyList(), 1.0, null, kotlinx.datetime.Clock.System.now(), {}, Modifier.align(Alignment.CenterEnd).size(150.dp).padding(end = 0.dp), mini = true)
            Column(Modifier.padding(16.dp).align(Alignment.TopStart)) {
                Pill(tr("RADAR"), bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
                Spacer(Modifier.height(10.dp))
                Text(count.toString(), style = MaterialTheme.typography.displayLarge, color = Dr.c.text)
                Text(tr("deals within {r} km", "r" to radiusKm), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
            }
        }
    }
}

@Composable
private fun SavingsTile(total: com.dealradar.domain.model.Money, saved: Int, codes: Int, modifier: Modifier, onClick: () -> Unit) {
    DrCard(modifier.fillMaxWidth(), onClick = onClick, shape = RoundedCornerShape(24.dp), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Savings, null, tint = Dr.c.accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(tr("You saved"), style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim)
        }
        Spacer(Modifier.weight(1f))
        AnimatedAmount(total.minor / 100, { Fmt.money(com.dealradar.domain.model.Money(it * 100)) }, MaterialTheme.typography.titleLarge, Dr.c.text)
        Text(
            if (codes > 0) tr("{n} codes ready", "n" to codes) else tr("{n} saved deals", "n" to saved),
            style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
        )
    }
}

@Composable
private fun DeckTile(modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Dr.c.heroGradient).bounceClick(onClick = onClick).padding(14.dp)) {
        Column(Modifier.align(Alignment.CenterStart)) {
            Text(tr("Deal Deck"), style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.ExtraBold)
            Text(tr("Swipe to save"), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
        }
        Icon(Icons.Rounded.SwipeRight, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.CenterEnd).size(30.dp))
    }
}

@Composable
private fun CategoryRow(chips: List<CategoryChip>, onPick: (com.dealradar.domain.model.Category) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(chips, key = { it.category.name }) { c ->
            DrChip(tr(c.category.label), false, { onPick(c.category) }, icon = categoryIcon(c.category), badge = c.count.toString())
        }
    }
}

@Composable
private fun DropCard(d: PriceDrop, onClick: () -> Unit) {
    DrCard(Modifier.width(236.dp), onClick = onClick, shape = RoundedCornerShape(22.dp), padding = PaddingValues(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(d.item.art, Modifier.size(64.dp), RoundedCornerShape(16.dp), glyphSize = 48.dp) {}
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(d.item.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("-${d.percent}%", icon = Icons.Rounded.TrendingDown, bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
                    Text(Fmt.moneyCompact(d.now), style = MaterialTheme.typography.labelLarge, color = Dr.c.text)
                }
            }
        }
    }
}

