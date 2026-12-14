package com.dealradar.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.dealradar.presentation.DealCard
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.PicturePlace
import kotlinx.datetime.Instant
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Weekday
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp

/** The banks the person holds a card from (Me → My bank cards), so their offers can be marked "Your card". Provided once, in the app root. */
val LocalMyBanks = staticCompositionLocalOf<Set<String>> { emptySet() }

@Composable
fun cardKindLabel(k: CardKind): String = when (k) {
    CardKind.Any -> tr("Credit or debit")
    CardKind.Credit -> tr("Credit card")
    CardKind.Debit -> tr("Debit card")
}

/** "HBL card", "Extra 10% · HBL +1" or, when it's one of the person's own cards, "Your HBL card". Nothing for an offer with no card discount. */
@Composable
fun CardChip(offer: Offer, modifier: Modifier = Modifier, onDark: Boolean = false) {
    if (!CardOffers.hasCard(offer)) return
    val mine = CardOffers.matching(offer, LocalMyBanks.current)
    val banks = offer.cardOffers.map { it.bank }.distinct()
    val names = banks.first() + if (banks.size > 1) " +${banks.size - 1}" else ""
    val text = when {
        mine.isNotEmpty() -> tr("Your {bank} card", "bank" to mine.first().bank)
        offer.cardOnly -> tr("{banks} card", "banks" to names)
        else -> tr("Extra {p}% · {banks}", "p" to CardOffers.bestPercent(offer), "banks" to names)
    }
    when {
        onDark -> Pill(text, modifier, icon = Icons.Rounded.CreditCard, bg = Color.Black.copy(alpha = 0.4f), fg = Color.White, bold = mine.isNotEmpty())
        mine.isNotEmpty() -> Pill(text, modifier, icon = Icons.Rounded.CreditCard, bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
        else -> Pill(text, modifier, icon = Icons.Rounded.CreditCard, bg = Dr.c.info.copy(alpha = 0.14f), fg = Dr.c.info)
    }
}

/**
 * A deal in a "card discounts" row (Home, Trending): the picture, the card that takes the most off, and what the shopper would pay with it.
 * One of the person's own cards is shown in preference to a bigger percentage on a card they don't hold.
 */
@Composable
fun CardDealCard(card: DealCard, now: Instant, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 196.dp) {
    val o = card.offer
    val myBanks = LocalMyBanks.current
    val mine = CardOffers.matching(o, myBanks).maxByOrNull { it.percent }
    val best = mine ?: o.cardOffers.maxByOrNull { it.percent }
    DrCard(modifier.width(width), onClick = onClick, shape = RoundedCornerShape(22.dp)) {
        ArtBox(o.art, Modifier.fillMaxWidth().height(104.dp), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp), glyphSize = 84.dp, picture = PicturePlace.Right) {
            Box(Modifier.padding(10.dp)) { DiscountBadge(o) }
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(o.title, color = Dr.c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
            Text(card.merchantName, color = Dr.c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (best != null) {
                val tint = if (mine != null) Dr.c.accent else Dr.c.info
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CreditCard, null, tint = tint, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text(tr("{bank} · {p}% off", "bank" to best.bank, "p" to best.percent), color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (mine != null) Text(tr("Your card"), color = Dr.c.accent, style = MaterialTheme.typography.labelSmall)
                CardOffers.priceWith(o, best)?.let { Text(tr("You pay {p}", "p" to Fmt.money(it)), color = Dr.c.textDim, style = MaterialTheme.typography.bodySmall) }
            }
            TimeChip(o, now)
        }
    }
}

/** On the offer page: which cards, how much off, and what the shopper would pay with each. */
@Composable
fun CardOffersCard(offer: Offer, modifier: Modifier = Modifier) {
    if (!CardOffers.hasCard(offer)) return
    val mine = LocalMyBanks.current
    DrCard(modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Rounded.CreditCard, Dr.c.info)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (offer.cardOnly) tr("Only with a bank card") else tr("Extra off with a bank card"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                    Text(
                        if (offer.cardOnly) tr("The discount above applies when you pay with one of these cards.") else tr("Pay with one of these cards to take more off the price above."),
                        style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                    )
                }
            }
            offer.cardOffers.forEach { c -> CardOfferRow(offer, c, mine = c.bank in mine) }
            val nav = koinGet<Navigator>()
            Row(Modifier.fillMaxWidth().clickable { nav.push(Route.CardOffers(offer.merchantId)) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("All card offers at this place"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Dr.c.accent)
                Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.accent)
            }
        }
    }
}

@Composable
private fun CardOfferRow(offer: Offer, c: CardOffer, mine: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.bank, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                if (mine) Pill(tr("Your card"), bg = Dr.c.accent.copy(alpha = 0.16f), fg = Dr.c.accent, bold = true)
            }
            val details = listOfNotNull(
                CardOffers.levelName(c).takeIf { it.isNotEmpty() }, cardKindLabel(c.kind), daysText(c),
                c.maxOff?.let { tr("up to {p} off", "p" to Fmt.money(it)) },
                c.minSpend?.let { tr("bill of {p} or more", "p" to Fmt.money(it)) },
            ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(tr("{p}% off", "p" to c.percent), style = MaterialTheme.typography.titleSmall, color = Dr.c.accent, fontWeight = FontWeight.ExtraBold)
            CardOffers.priceWith(offer, c)?.let { Text(tr("You pay {p}", "p" to Fmt.money(it)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
        }
    }
}

/** "Every day", "Weekdays", "Fri–Sun"...: the days a card discount applies on, in the app's language. */
@Composable
fun daysText(c: CardOffer): String {
    val names = Weekday.entries.associateWith { tr(it.short) }
    return CardOffers.daysLabel(c, { names.getValue(it) }, tr("Every day"), tr("Weekdays"), tr("Weekends"))
}
