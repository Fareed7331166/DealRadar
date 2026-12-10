package com.dealradar.ui.common

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.domain.logic.DealScore
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Freshness
import com.dealradar.domain.logic.FreshnessLevel
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.SourceType
import com.dealradar.presentation.DealCard
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.PicturePlace
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

/** "30% OFF" in a loud gradient pill. The label comes from the domain so the list and the detail never disagree. */
@Composable
fun DiscountBadge(offer: Offer, modifier: Modifier = Modifier, large: Boolean = false) {
    val label = OfferRules.discountLabel(offer)
    Box(
        modifier.clip(RoundedCornerShape(if (large) 14.dp else 10.dp)).background(Dr.c.accentGradient)
            .padding(horizontal = if (large) 14.dp else 9.dp, vertical = if (large) 7.dp else 4.dp),
    ) {
        Text(label, color = Dr.c.onAccent, style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
fun TimeChip(offer: Offer, now: Instant, modifier: Modifier = Modifier, onDark: Boolean = false) {
    val left = OfferRules.timeLeft(offer, now)
    val ended = left.isNegative() || left == kotlin.time.Duration.ZERO
    val hours = left.inWholeHours
    val tint = when {
        ended -> Dr.c.hot
        hours < 3 -> Dr.c.hot
        hours < 24 -> Dr.c.warn
        else -> if (onDark) Color.White else Dr.c.textDim
    }
    val bg = if (onDark) Color.Black.copy(alpha = 0.38f) else tint.copy(alpha = 0.12f)
    val fg = if (onDark && hours >= 24 && !ended) Color.White else tint
    Row(modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Schedule, null, tint = fg, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (ended) tr("Ended") else tr("{t} left", "t" to Fmt.timeLeft(left)), color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun ScorePill(score: DealScore, modifier: Modifier = Modifier, onDark: Boolean = false) {
    val c = when { score.total >= 80 -> Dr.c.accent; score.total >= 60 -> Dr.c.info; else -> Dr.c.warn }
    Row(
        modifier.clip(CircleShape).background(if (onDark) Color.Black.copy(alpha = 0.38f) else c.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(5.dp))
        Text(score.total.toString(), color = if (onDark) Color.White else Dr.c.text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun SaveButton(saved: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, onDark: Boolean = true, size: Dp = 38.dp) {
    val scale by animateFloatAsState(if (saved) 1.0f else 0.92f, spring(Spring.DampingRatioHighBouncy, Spring.StiffnessMedium), label = "heart")
    val desc = if (saved) tr("Remove from saved") else tr("Save deal")
    Box(
        modifier.size(size).scale(scale).clip(CircleShape).background(if (onDark) Color.Black.copy(alpha = 0.35f) else Dr.c.surfaceHigh)
            .bounceClick(onClick = onToggle).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, tint = if (saved) Dr.c.hot else if (onDark) Color.White else Dr.c.textDim, modifier = Modifier.size(size * 0.55f))
    }
}

/** Was / now prices when the offer states them. Nothing is invented: no reference price, no strike-through. */
@Composable
fun PriceBlock(offer: Offer, modifier: Modifier = Modifier, onDark: Boolean = false, large: Boolean = false) {
    val now = SearchEngine.effectivePrice(offer) ?: return
    val was = offer.originalPrice?.takeIf { it > now }
    val main = if (onDark) Color.White else Dr.c.text
    val dim = if (onDark) Color.White.copy(alpha = 0.75f) else Dr.c.textFaint
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(Fmt.money(now), color = main, style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
        if (was != null) {
            Spacer(Modifier.width(8.dp))
            Text(Fmt.money(was), color = dim, style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.LineThrough, fontSize = if (large) 15.sp else 12.sp))
        }
    }
}

/** Where the data came from and how fresh it is: the trust layer made visible on every deal. */
@Composable
fun TrustRow(offer: Offer, now: Instant, modifier: Modifier = Modifier) {
    val src = offer.source
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (OfferRules.isVerified(src)) Pill(tr("Verified by DealRadar"), icon = Icons.Rounded.Verified, bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent, bold = true)
        else Pill(tr("Not yet reviewed"), icon = Icons.Rounded.Verified, fg = Dr.c.textFaint)
        val (bg, fg) = when (Freshness.level(src.checkedAt, now)) {
            FreshnessLevel.Fresh -> Dr.c.accent.copy(alpha = 0.12f) to Dr.c.accent
            FreshnessLevel.Aging -> Dr.c.warn.copy(alpha = 0.14f) to Dr.c.warn
            FreshnessLevel.Stale -> Dr.c.hot.copy(alpha = 0.14f) to Dr.c.hot
        }
        Pill(tr("Checked {t}", "t" to Fmt.timeAgo(now - src.checkedAt)), icon = Icons.Rounded.Update, bg = bg, fg = fg)
        Pill(sourceLabel(src.type), icon = Icons.Rounded.Storefront)
        if (offer.sponsored) Pill(tr("Sponsored"), icon = Icons.Rounded.Campaign, bg = Dr.c.violet.copy(alpha = 0.16f), fg = Dr.c.violet, bold = true)
    }
}

@Composable
fun sourceLabel(t: SourceType): String = when (t) {
    SourceType.MerchantSubmitted -> tr("Submitted by merchant")
    SourceType.PartnerFeed -> tr("Partner price feed")
    SourceType.AffiliateApi -> tr("Affiliate listing")
    SourceType.Editorial -> tr("Checked by our team")
    SourceType.WebPage -> tr("Copied from a web page")
}

// ---------------------------------------------------------------------------------------------------------------
// Cards
// ---------------------------------------------------------------------------------------------------------------

/** Big carousel card: art, discount, score, merchant, distance and a live countdown. */
@Composable
fun HeroDealCard(card: DealCard, now: Instant, onClick: () -> Unit, onSave: () -> Unit, modifier: Modifier = Modifier) {
    val o = card.offer
    ArtBox(o.art, modifier.width(300.dp).height(250.dp).bounceClick(role = null, onClick = onClick), RoundedCornerShape(28.dp), glyphSize = 150.dp, picture = PicturePlace.Top(0.38f)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)), startY = 120f)))
        Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            DiscountBadge(o)
            SaveButton(card.saved, onSave)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            if (o.sponsored || o.cardOffers.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (o.sponsored) Pill(tr("Sponsored"), bg = Color.Black.copy(alpha = 0.4f), fg = Color.White)
                CardChip(o, onDark = true)
            }
            Text(o.title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(card.merchantName, card.area, card.distanceLabel).joinToString(" · "),
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ScorePill(card.score, onDark = true)
                TimeChip(o, now, onDark = true)
                Spacer(Modifier.weight(1f))
                PriceBlock(o, onDark = true)
            }
        }
    }
}

@Composable
fun CompactDealCard(card: DealCard, now: Instant, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 172.dp) {
    val o = card.offer
    DrCard(modifier.width(width), onClick = onClick, shape = RoundedCornerShape(22.dp)) {
        ArtBox(o.art, Modifier.fillMaxWidth().height(96.dp), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp), glyphSize = 80.dp, picture = PicturePlace.Right) {
            Box(Modifier.padding(10.dp)) { DiscountBadge(o) }
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(o.title, color = Dr.c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
            Text(card.merchantName, color = Dr.c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TimeChip(o, now)
            CardChip(o)
        }
    }
}

/** Standard list row used by search, nearby and saved lists. */
@Composable
fun DealRow(card: DealCard, now: Instant, onClick: () -> Unit, onSave: (() -> Unit)?, modifier: Modifier = Modifier, trailingNote: String? = null) {
    val o = card.offer
    DrCard(modifier.fillMaxWidth(), onClick = onClick, shape = RoundedCornerShape(22.dp), padding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(o.art, Modifier.size(88.dp), RoundedCornerShape(18.dp), glyphSize = 64.dp) {}
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiscountBadge(o)
                    if (o.sponsored) Pill(tr("Ad"), bg = Dr.c.violet.copy(alpha = 0.16f), fg = Dr.c.violet)
                    if (card.merchantVerified) Icon(Icons.Rounded.Verified, null, tint = Dr.c.accent, modifier = Modifier.size(15.dp))
                }
                Text(o.title, color = Dr.c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(card.merchantName, card.area).joinToString(" · "),
                    color = Dr.c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                CardChip(o)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimeChip(o, now)
                    card.distanceLabel?.let { Pill(it, icon = Icons.Rounded.NearMe) }
                    trailingNote?.let { Pill(it) }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScorePill(card.score)
                if (onSave != null) SaveButton(card.saved, onSave, onDark = false, size = 34.dp)
            }
        }
    }
}

/** Skeleton for list rows while the first sync runs. */
@Composable
fun DealRowSkeleton(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Skeleton(Modifier.size(88.dp), RoundedCornerShape(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Skeleton(Modifier.width(70.dp).height(16.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.8f).height(14.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.5f).height(12.dp), CircleShape)
        }
    }
}
