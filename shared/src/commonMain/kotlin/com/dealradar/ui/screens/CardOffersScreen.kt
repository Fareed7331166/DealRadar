package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.CardBrowseSummary
import com.dealradar.domain.logic.CardDeal
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.CardSort
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Weekday
import com.dealradar.presentation.CardOffersState
import com.dealradar.presentation.CardOffersViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.TimeChip
import com.dealradar.ui.common.cardKindLabel
import com.dealradar.ui.common.daysText
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

/**
 * Every live bank-card discount in the city, or the ones at one place ([merchantId]): who takes how much off, with which card, until when.
 * Filter by bank, by credit or debit and by card level, and sort by the biggest discount, the one ending soonest or your own cards first.
 */
@Composable
fun CardOffersScreen(merchantId: String?) {
    val vm = koinVm<CardOffersViewModel>(merchantId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(s.placeName?.let { tr("Card offers at {m}", "m" to it) } ?: tr("Card offers"), { nav.back() })
        when {
            s.loading -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Skeleton(Modifier.fillMaxWidth().height(84.dp)); Skeleton(Modifier.fillMaxWidth().height(84.dp)); Skeleton(Modifier.fillMaxWidth().height(84.dp))
            }
            s.totalDeals == 0 -> EmptyState(
                Icons.Rounded.CreditCard, tr("No card offers right now"),
                tr("When a shop adds a bank-card discount it is listed here, with the bank, the card and the day it ends."),
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("summary") { SummaryCard(s.summary) }
                item("filters") { Filters(s, vm) }
                if (s.deals.isEmpty()) item("none") {
                    EmptyState(Icons.Rounded.CreditCard, tr("No card offers match"), tr("Try taking a filter off."), action = tr("Clear filters"), onAction = vm::clear)
                } else itemsIndexed(s.deals, key = { i, d -> "$i-${d.offer.id}" }) { _, d ->
                    CardDealRow(d, s.merchants[d.offer.merchantId], s.now, mine = d.card.bank in s.myBanks, showPlace = s.placeName == null) { nav.openOffer(d.offer.id) }
                }
                item("end") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryCard(x: CardBrowseSummary) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(x.topPercent?.let { tr("Up to {p}% off", "p" to it) } ?: tr("No deals"), style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                Text(tr("with a bank card"), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
            Stat(x.deals, tr("Deals")); Spacer(Modifier.width(16.dp)); Stat(x.places, tr("Places")); Spacer(Modifier.width(16.dp)); Stat(x.banks, tr("Banks"))
        }
    }
}

@Composable
private fun Stat(n: Int, label: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(n.toString(), style = MaterialTheme.typography.titleMedium, color = Dr.c.accent, fontWeight = FontWeight.Bold)
    Text(label, style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
}

@Composable
private fun Filters(s: CardOffersState, vm: CardOffersViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Bank"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DrChip(tr("All banks"), s.filter.banks.isEmpty(), vm::clearBanks)
            s.banks.forEach { b -> DrChip(b, b in s.filter.banks, { vm.toggleBank(b) }) }
        }
        Text(tr("Card type"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
        Segmented(CardKind.entries, s.filter.kind, { cardKindLabel(it) }, vm::setKind)
        Text(tr("Day"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DrChip(tr("Any day"), s.filter.day == null, { vm.setDay(null) })
            Weekday.entries.forEach { d ->
                DrChip(if (d == s.today) tr("Today ({d})", "d" to tr(d.short)) else tr(d.short), s.filter.day == d, { vm.setDay(d) })
            }
        }
        if (s.networks.isNotEmpty()) {
            Text(tr("Card network"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DrChip(tr("Any network"), s.filter.network == CardNetwork.Any, { vm.setNetwork(CardNetwork.Any) })
                s.networks.forEach { n -> DrChip(n.label, s.filter.network == n, { vm.setNetwork(n) }) }
            }
        }
        if (s.tiers.isNotEmpty()) {
            Text(tr("Card level"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.tiers.forEach { t -> DrChip(t.label, t in s.filter.tiers, { vm.toggleTier(t) }) }
            }
        }
        Text(tr("Sort by"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
        Segmented(CardSort.entries, s.filter.sort, { tr(it.label) }, vm::setSort)
    }
}

/** One card discount: the percentage, the bank and card, where, what it is worth at most, and how long is left. */
@Composable
private fun CardDealRow(d: CardDeal, place: String?, now: Instant, mine: Boolean, showPlace: Boolean, onClick: () -> Unit) {
    val o = d.offer
    val c = d.card
    DrCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Dr.c.accentGradient), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${c.percent}%", style = MaterialTheme.typography.titleLarge, color = Dr.c.onAccent, fontWeight = FontWeight.Bold)
                    Text(tr("off"), style = MaterialTheme.typography.labelSmall, color = Dr.c.onAccent)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.bank, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                    if (mine) Pill(tr("Your card"), bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
                }
                Text(
                    listOf(CardOffers.levelName(c), cardKindLabel(c.kind)).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                )
                if (showPlace && place != null) Text(place, style = MaterialTheme.typography.labelLarge, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(o.title, style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = listOfNotNull(
                    daysText(c),
                    c.maxOff?.let { tr("up to {p} off", "p" to Fmt.money(it)) },
                    c.minSpend?.let { tr("bill of {p} or more", "p" to Fmt.money(it)) },
                    if (o.cardOnly) tr("Only with this card") else tr("Extra on top of the offer"),
                ).joinToString(" · ")
                Text(details, style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                TimeChip(o, now)
            }
        }
    }
}
