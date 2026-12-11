package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import com.dealradar.domain.logic.ExpiryFilter
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SortOrder
import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Product
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.domain.logic.AdFill
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdPlacement
import com.dealradar.presentation.AdsViewModel
import com.dealradar.ui.ads.NetworkAdSlot
import com.dealradar.ui.ads.NetworkBannerSize
import com.dealradar.ui.ads.rememberNetworkAds
import com.dealradar.presentation.DealCard
import com.dealradar.presentation.SearchViewModel
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DealRow
import com.dealradar.ui.common.CardDealCard
import com.dealradar.ui.common.DealRowSkeleton
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.LocalMyBanks
import com.dealradar.ui.common.DrSwitch
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.ErrorState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon

@Composable
fun ExploreScreen(initialQuery: String = "", initialCategory: Category? = null, initialCardsOnly: Boolean = false, onBack: (() -> Unit)? = null) {
    val vm = koinVm<SearchViewModel>(initialQuery, initialCategory, initialCardsOnly)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(1000)
    val adsVm = koinVm<AdsViewModel>(AdPlacement.Search)
    val adState by adsVm.state.collectAsState()
    LaunchedEffect(s.query, s.filters.categories) { adsVm.setContext(s.query, s.filters.categories) }
    val adWhy = when {
        s.query.isNotBlank() -> tr("It matches your search for “{q}”.", "q" to s.query.trim())
        s.filters.categories.isNotEmpty() -> tr("It matches the categories you picked.")
        else -> tr("It's a boosted deal in your city.")
    }
    // Ads go in their own labelled slots (after the 3rd result, then the 11th), never first, and never for an offer already listed.
    val network = rememberNetworkAds()
    val feed = remember(s.cards, adState.ads, adState.loaded, network) {
        // merchant ads first; a network banner only takes a position no merchant bought
        val merchantAds = adState.visible(s.cards.map { it.id }.toSet())
        val adRows = AdPolicy.fills(AdPolicy.SEARCH_MAX, merchantAds.size, adState.loaded, network.available)
            .mapIndexed { i, fill -> if (fill == AdFill.Merchant) FeedRow.Sponsored(merchantAds[i]) else FeedRow.Network(i) }
        interleaveAds(s.cards, adRows)
    }
    var showFilters by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { val l = listState.layoutInfo; (l.visibleItemsInfo.lastOrNull()?.index ?: 0) >= l.totalItemsCount - 3 } }
    LaunchedEffect(nearEnd, s.hasMore) { if (nearEnd && s.hasMore) vm.loadMore() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(horizontal = Sp.l).padding(top = Sp.s), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) { com.dealradar.ui.common.CircleIconButton(Icons.Rounded.ArrowBack, tr("Back"), onBack); Spacer(Modifier.width(10.dp)) }
                SearchField(s.query, vm::onQuery, vm::submit, Modifier.weight(1f))
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = Sp.l)) {
                item {
                    DrChip(tr("Filters"), s.filters.activeCount > 0, { showFilters = true }, icon = Icons.Rounded.Tune, badge = s.filters.activeCount.takeIf { it > 0 }?.toString())
                }
                item {
                    Box {
                        DrChip(tr(s.filters.sort.label), false, { sortMenu = true }, icon = Icons.Rounded.Sort)
                        DropdownMenu(sortMenu, { sortMenu = false }, containerColor = Dr.c.surfaceHigh) {
                            SortOrder.entries.forEach { o ->
                                DropdownMenuItem(text = { Text(tr(o.label), color = if (o == s.filters.sort) Dr.c.accent else Dr.c.text) }, onClick = { vm.setSort(o); sortMenu = false })
                            }
                        }
                    }
                }
                items(Category.entries, key = { it.name }) { c -> DrChip(tr(c.label), c in s.filters.categories, { vm.toggleCategory(c) }, icon = categoryIcon(c)) }
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = NavInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.suggestions.isNotEmpty() && s.query.length >= 2) {
                items(s.suggestions, key = { "s$it" }) { sug ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.pick(sug) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, tint = Dr.c.textFaint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                        Text(sug, color = Dr.c.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                return@LazyColumn
            }

            if (s.isBrowsing) {
                if (s.recent.isNotEmpty()) item("recent") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Recent searches"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text, modifier = Modifier.weight(1f))
                            GhostButton(tr("Clear"), vm::clearRecents, tint = Dr.c.textDim)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.recent.take(8).forEach { q -> RecentChip(q, { vm.pick(q) }, { vm.forget(q) }) }
                        }
                    }
                }
                item("trending") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Trending in Lahore"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.trending.forEach { q -> DrChip(q, false, { vm.pick(q) }, icon = Icons.Rounded.TrendingUp) }
                        }
                    }
                }
                if (s.trendingCards.isNotEmpty()) item("trending-cards") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.CreditCard, null, tint = Dr.c.info, modifier = Modifier.size(20.dp))
                            Text(tr("Trending card deals"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                        }
                        Text(tr("The most saved deals that take a bank card's discount."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(s.trendingCards, key = { "tc" + it.id }) { c -> CardDealCard(c, now, { nav.openOffer(c.id) }) } }
                    }
                }
                // an ad strip between the trending rows and the product comparisons (never for a deal already in the trending row)
                item("banner-ad") { BannerAd(screen = "explore", organic = remember(s.trendingCards) { s.trendingCards.map { it.id }.toSet() }) }
                if (s.products.isNotEmpty()) item("compare") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Compare prices"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                        Text(tr("Same product, every seller: total cost with delivery, price history and alerts."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(s.products, key = { it.id }) { p -> ProductCard(p) { nav.push(Route.Compare(p.id)) } } }
                    }
                }
                item("allhdr") { Text(tr("All live deals"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text, modifier = Modifier.padding(top = 4.dp)) }
            } else item("hdr") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.corrected != null) Banner(tr("Showing results for “{q}”", "q" to s.corrected!!), tone = Tone.Info)
                    if (s.partial && s.hits.isNotEmpty()) Banner(tr("No deal matched every word, so these match some of them."), tone = Tone.Info)
                    if (s.offline) Banner(tr("You're offline. Searching deals saved on this device."), tone = Tone.Warn, icon = Icons.Rounded.WifiOff)
                    if (s.searched && !s.loading) Text(tr("{n} deals", "n" to s.total), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                }
            }
            if (s.isBrowsing && s.offline) item("offb") { Banner(tr("You're offline. Searching deals saved on this device."), tone = Tone.Warn, icon = Icons.Rounded.WifiOff) }

            when {
                s.error != null && s.cards.isEmpty() -> item("err") { ErrorState(s.error!!, { vm.onQuery(s.query) }) }
                s.loading && s.cards.isEmpty() -> items(4, key = { "sk$it" }) { DealRowSkeleton() }
                s.searched && s.cards.isEmpty() -> item("empty") {
                    EmptyState(
                        Icons.Rounded.SearchOff, tr("No deals found"),
                        tr("Try fewer words, a different spelling, or clear the filters."),
                        action = if (s.filters.activeCount > 0) tr("Clear filters") else null, onAction = vm::clearFilters,
                    )
                }
                else -> {
                    items(feed, key = { it.key }) { row ->
                        when (row) {
                            is FeedRow.Deal -> DealRow(row.card, now, { nav.openOffer(row.card.id) }, { vm.toggleSave(row.card.offer) })
                            is FeedRow.Sponsored -> AdSlot(row.ad, now, adsVm, adWhy)
                            is FeedRow.Network -> NetworkAdSlot("search-${row.index}", NetworkBannerSize.Card)
                        }
                    }
                    if (s.loadingMore) items(2, key = { "more$it" }) { DealRowSkeleton() }
                }
            }
        }
    }

    if (showFilters) FilterSheet(s.filters, { vm.setFilters(it); showFilters = false }, { showFilters = false })
}

private sealed interface FeedRow {
    val key: String
    data class Deal(val card: DealCard) : FeedRow { override val key get() = "d" + card.id }
    data class Sponsored(val ad: AdDecision) : FeedRow { override val key get() = "ad" + ad.id }
    /** A banner from the ad network, in the position [index] that no merchant bought. */
    data class Network(val index: Int) : FeedRow { override val key get() = "net$index" }
}

/** Organic results in their own order, with the [ads] rows (merchant or network) inserted at the slots [AdPolicy.searchSlots] allows. */
private fun interleaveAds(cards: List<DealCard>, ads: List<FeedRow>): List<FeedRow> {
    val slots = AdPolicy.searchSlots(cards.size, ads.size)
    if (slots.isEmpty()) return cards.map { FeedRow.Deal(it) }
    val out = ArrayList<FeedRow>(cards.size + slots.size)
    cards.forEachIndexed { i, c ->
        out += FeedRow.Deal(c)
        val slot = slots.indexOf(i + 1)
        if (slot >= 0) out += ads[slot]
    }
    return out
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    Row(
        modifier.height(54.dp).clip(CircleShape).background(Dr.c.surface).border(1.dp, Dr.c.border, CircleShape).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Dr.c.textDim)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(tr("Try “pizza”, “laptop” or “sasta khana”"), color = Dr.c.textFaint, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Dr.c.text),
                cursorBrush = SolidColor(Dr.c.accent), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            )
        }
        if (value.isNotEmpty()) Box(Modifier.size(28.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, tr("Clear"), tint = Dr.c.textDim, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun RecentChip(q: String, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(Dr.c.surface).border(1.dp, Dr.c.border, CircleShape).padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.History, null, tint = Dr.c.textFaint, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(6.dp))
        Text(q, color = Dr.c.text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clickable(onClick = onClick))
        Box(Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onRemove), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, tr("Remove"), tint = Dr.c.textFaint, modifier = Modifier.size(14.dp)) }
    }
}

@Composable
private fun ProductCard(p: Product, onClick: () -> Unit) {
    DrCard(Modifier.width(220.dp), onClick = onClick, shape = RoundedCornerShape(22.dp)) {
        ArtBox(p.art, Modifier.fillMaxWidth().height(86.dp), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp), glyphSize = 80.dp) {}
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1)
            Text(tr("{n} variants", "n" to p.variants.size), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CompareArrows, null, tint = Dr.c.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                Text(tr("Compare sellers"), style = MaterialTheme.typography.labelMedium, color = Dr.c.accent)
            }
        }
    }
}

@Composable
private fun FilterSheet(initial: SearchFilters, onApply: (SearchFilters) -> Unit, onDismiss: () -> Unit) {
    var f by remember { mutableStateOf(initial) }
    var min by remember { mutableStateOf(initial.minPrice?.let { (it.minor / 100).toString() } ?: "") }
    var max by remember { mutableStateOf(initial.maxPrice?.let { (it.minor / 100).toString() } ?: "") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Dr.c.surface) {
        LazyColumn(contentPadding = PaddingValues(horizontal = Sp.l, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item { Text(tr("Filters"), style = MaterialTheme.typography.headlineSmall, color = Dr.c.text) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Category"), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Category.entries.forEach { c -> DrChip(tr(c.label), c in f.categories, { f = f.copy(categories = if (c in f.categories) f.categories - c else f.categories + c) }, icon = categoryIcon(c)) }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Distance"), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DrChip(tr("Any"), f.maxDistanceKm == null, { f = f.copy(maxDistanceKm = null) })
                        listOf(1, 3, 5, 10).forEach { km -> DrChip("$km km", f.maxDistanceKm == km, { f = f.copy(maxDistanceKm = km) }) }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Price (Rs)"), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DrTextField(min, { min = it.filter(Char::isDigit).take(7) }, tr("Min"), Modifier.weight(1f), keyboardType = KeyboardType.Number)
                        DrTextField(max, { max = it.filter(Char::isDigit).take(7) }, tr("Max"), Modifier.weight(1f), keyboardType = KeyboardType.Number)
                    }
                    Text(tr("Applies to deals that show a price."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Ends"), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                    Segmented(ExpiryFilter.entries, f.expiry, { tr(it.label) }, { f = f.copy(expiry = it) })
                }
            }
            item {
                val mine = LocalMyBanks.current
                val cardsOn = f.cardOffersOnly || f.banks.isNotEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Bank card discounts"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                            Text(tr("Only deals you get by paying with a bank card."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                        }
                        DrSwitch(cardsOn) { on -> f = if (on) f.copy(cardOffersOnly = true) else f.copy(cardOffersOnly = false, banks = emptySet()) }
                    }
                    if (cardsOn) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (mine.isNotEmpty()) DrChip(tr("My cards"), f.banks == mine, { f = f.copy(banks = if (f.banks == mine) emptySet() else mine) }, icon = Icons.Rounded.CreditCard)
                        Banks.all.forEach { b -> DrChip(b, b in f.banks, { f = f.copy(banks = if (b in f.banks) f.banks - b else f.banks + b) }) }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Verified deals only"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                        Text(tr("Reviewed by the DealRadar team."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    }
                    DrSwitch(f.verifiedOnly) { f = f.copy(verifiedOnly = it) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)) {
                    SecondaryButton(tr("Reset"), { f = SearchFilters(sort = f.sort); min = ""; max = "" }, Modifier.weight(1f))
                    PrimaryButton(tr("Show results"), {
                        onApply(f.copy(minPrice = min.toLongOrNull()?.let { Money.rupees(it) }, maxPrice = max.toLongOrNull()?.let { Money.rupees(it) }))
                    }, Modifier.weight(1.6f))
                }
            }
        }
    }
}

