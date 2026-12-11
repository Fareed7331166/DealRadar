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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.WifiOff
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.domain.logic.BuyVerdict
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Freshness
import com.dealradar.domain.logic.FreshnessLevel
import com.dealradar.domain.logic.PriceInsight
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.SellerPrice
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.CompareState
import com.dealradar.presentation.CompareViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.PriceSort
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.ErrorState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PriceChart
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.common.sourceLabel
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

@Composable
fun CompareScreen(productId: String, variantId: String?) {
    val vm = koinVm<CompareViewModel>(productId, variantId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow(30_000)
    // Two strips share one view-model so they never show the same ad.
    val bannerVm = koinVm<AdsViewModel>(AdPlacement.Banner)

    Column(Modifier.fillMaxSize()) {
        DrTopBar(s.product?.name ?: tr("Compare prices"), { nav.back() })
        if (s.product != null) BannerAd(Modifier.padding(horizontal = Sp.l).padding(bottom = 8.dp), slot = 0, screen = "compare", vm = bannerVm)
        when {
            s.error != null && s.product == null -> ErrorState(s.error!!, vm::load)
            s.product == null -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Skeleton(Modifier.fillMaxWidth().height(110.dp), RoundedCornerShape(24.dp)); Skeleton(Modifier.fillMaxWidth().height(200.dp), RoundedCornerShape(24.dp))
            }
            else -> CompareBody(s, vm, now, bannerVm)
        }
    }
}

@Composable
private fun CompareBody(s: CompareState, vm: CompareViewModel, now: Instant, bannerVm: AdsViewModel) {
    val product = s.product!!
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Sp.l, end = Sp.l, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (s.fromCache) item { Banner(tr("You're offline: these prices were saved earlier and may be out of date."), tone = Tone.Warn, icon = Icons.Rounded.WifiOff) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(product.art, Modifier.size(72.dp), RoundedCornerShape(20.dp), glyphSize = 56.dp) {}
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(product.name, style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                    Text(product.brand, style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Variant"), style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(product.variants, key = { it.id }) { v -> DrChip(v.label.removePrefix(product.name).trim().ifBlank { v.label }, v.id == s.variantId, { vm.selectVariant(v.id) }) }
                }
                Text(tr("Different storage, colour or model are separate products with their own prices. We never mix them."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            }
        }
        s.best?.let { b -> item { BestCard(b, s.savingsVsHighest, vm) } }
        s.insight?.let { i -> item { InsightCard(i) } }
        if (s.history.size >= 2) item {
            DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Price history"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text, modifier = Modifier.weight(1f))
                    Pill(tr("Lowest in-stock new price"), icon = Icons.Rounded.TrendingDown)
                }
                Spacer(Modifier.height(10.dp))
                PriceChart(s.history, s.target)
                Text(tr("Touch and drag the chart to read a day."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            }
        }
        item { AlertCard(s, vm) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Sellers"), style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { DrChip(tr("New only"), s.onlyNew, { vm.setOnlyNew(!s.onlyNew) }) }
                    item { DrChip(tr("In stock"), s.inStockOnly, { vm.setInStockOnly(!s.inStockOnly) }) }
                    items(PriceSort.entries, key = { it.name }) { o -> DrChip(tr(o.label), s.sort == o, { vm.setSort(o) }) }
                }
                if (s.hiddenCount > 0) Text(tr("{n} listings hidden by your filters (refurbished or out of stock).", "n" to s.hiddenCount), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            }
        }
        items(s.prices, key = { it.id }) { p -> SellerRow(p, p.id == s.best?.id, now) { vm.open(p) } }
        item {
            Text(
                tr("Ranking uses total cost only. Sponsored listings are labelled and never change the order. Prices come from partner feeds and affiliate listings and can be out of date: check the seller before paying."),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
            )
        }
        // Below the seller list, never between price rows: the ranking must stay unbroken.
        item(key = "banner-ad-2") { BannerAd(slot = 1, screen = "compare", vm = bannerVm) }
    }
}

@Composable
private fun BestCard(b: SellerPrice, savings: Money?, vm: CompareViewModel) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Dr.c.heroGradient).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("LOWEST TOTAL COST"), style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f))
        Text(Fmt.money(b.total), style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.ExtraBold)
        Text(b.sellerName, style = MaterialTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color.White)
        if (savings != null) Text(tr("{p} less than the most expensive in-stock seller", "p" to Fmt.money(savings)), style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f))
        Spacer(Modifier.height(6.dp))
        Row(Modifier.clip(CircleShape).background(androidx.compose.ui.graphics.Color.White).clickable { vm.open(b) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.OpenInNew, null, tint = androidx.compose.ui.graphics.Color.Black, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
            Text(if (b.url != null) tr("Visit seller") else tr("Find in store"), color = androidx.compose.ui.graphics.Color.Black, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun InsightCard(i: PriceInsight) {
    val (tone, icon) = when (i.verdict) {
        BuyVerdict.GoodTime -> Dr.c.accent to Icons.Rounded.TrendingDown
        BuyVerdict.Typical -> Dr.c.info to Icons.Rounded.Storefront
        BuyVerdict.PricierThanUsual -> Dr.c.warn to Icons.Rounded.TrendingDown
        BuyVerdict.NotEnoughData -> Dr.c.textFaint to Icons.Rounded.Storefront
    }
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, tone)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(i.verdict.label), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                Text(tr(i.verdict.hint), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
        }
        if (i.verdict != BuyVerdict.NotEnoughData) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(tr("Lowest"), Fmt.moneyCompact(i.lowest), Modifier.weight(1f))
                Stat(tr("Average"), Fmt.moneyCompact(i.average), Modifier.weight(1f))
                Stat(tr("Highest"), Fmt.moneyCompact(i.highest), Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                (if (i.vsAveragePercent < 0) tr("Today is {p}% below the average.", "p" to -i.vsAveragePercent) else if (i.vsAveragePercent > 0) tr("Today is {p}% above the average.", "p" to i.vsAveragePercent) else tr("Today matches the average.")) +
                    " " + tr("Based on {d} days of prices. This describes the past; it is not a prediction.", "d" to i.daysCovered),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Dr.c.surfaceHigh).padding(10.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
        Text(value, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
    }
}

@Composable
private fun AlertCard(s: CompareState, vm: CompareViewModel) {
    val current = s.best?.total
    val suggested = s.insight?.suggestedTarget ?: current?.let { Money(it.minor * 95 / 100 / 100 * 100) }
    var draft by remember(s.variantId, s.watch?.target, suggested) { mutableStateOf(s.watch?.target ?: suggested ?: Money.ZERO) }
    val step = when { (current?.minor ?: 0) >= 5_000_000 -> 100_000L; (current?.minor ?: 0) >= 1_000_000 -> 50_000L; (current?.minor ?: 0) >= 200_000 -> 10_000L else -> 5_000L }
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Rounded.NotificationsActive, Dr.c.violet)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (s.watch != null) tr("Price alert is on") else tr("Get a price alert"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                Text(tr("We notify you when the lowest total drops to your target or by 5% or more."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(Icons.Rounded.Remove, tr("Lower target"), { draft = Money((draft.minor - step).coerceAtLeast(step)) })
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Fmt.money(draft), style = MaterialTheme.typography.headlineSmall, color = Dr.c.text)
                Text(tr("Target price"), style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
            }
            CircleIconButton(Icons.Rounded.Add, tr("Raise target"), { draft = Money(draft.minor + step) })
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(if (s.watch != null) tr("Update alert") else tr("Set alert"), { vm.setTarget(draft) }, Modifier.weight(1f))
            if (s.watch != null) SecondaryButton(tr("Stop"), vm::stopWatching)
        }
    }
}

@Composable
private fun SellerRow(p: SellerPrice, best: Boolean, now: Instant, onOpen: () -> Unit) {
    val level = Freshness.level(p.checkedAt, now)
    val fresh = when (level) { FreshnessLevel.Fresh -> Dr.c.accent; FreshnessLevel.Aging -> Dr.c.warn; FreshnessLevel.Stale -> Dr.c.hot }
    DrCard(Modifier.fillMaxWidth(), onClick = onOpen, border = if (best) Dr.c.accent else Dr.c.border, padding = PaddingValues(Sp.m)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (best) Pill(tr("Best total"), bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
                    if (p.sponsored) Pill(tr("Sponsored"), bg = Dr.c.violet.copy(alpha = 0.16f), fg = Dr.c.violet, bold = true)
                }
                Text(p.sellerName, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(tr(p.kind.label))
                    if (p.condition != ItemCondition.New) Pill(tr(p.condition.label), bg = Dr.c.warn.copy(alpha = 0.14f), fg = Dr.c.warn)
                    p.warranty?.let { Pill(it) }
                    if (!p.inStock) Pill(tr("Out of stock"), bg = Dr.c.hot.copy(alpha = 0.14f), fg = Dr.c.hot)
                }
                Text(
                    buildString {
                        append(tr("Item {p}", "p" to Fmt.money(p.price)))
                        append(" + "); append(p.delivery?.let { if (it.isZero) tr("free delivery") else tr("delivery {p}", "p" to Fmt.money(it)) } ?: tr("delivery not stated"))
                        p.mandatoryFees?.takeIf { !it.isZero }?.let { append(" + "); append(tr("fees {p}", "p" to Fmt.money(it))) }
                    },
                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(fresh)); Spacer(Modifier.width(5.dp))
                    Text(tr("Checked {t} · {s}", "t" to Fmt.timeAgo(now - p.checkedAt), "s" to sourceLabel(p.source)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.money(p.total), style = MaterialTheme.typography.titleLarge, color = if (p.inStock) Dr.c.text else Dr.c.textFaint, fontWeight = FontWeight.ExtraBold)
                Text(tr("total"), style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
            }
        }
    }
}
