package com.dealradar.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.Money
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant

/**
 * A paid placement. It is always labelled "Ad", always names the merchant who paid, can be hidden, and explains itself.
 *
 * [onShown] fires once the card has been on screen for [AdPolicy.VIEW_DWELL_MS]; that is the only thing that is billed for views.
 * The card is composed only while it is (about to be) visible inside a lazy list, so scrolled-past ads are not counted.
 */
@Composable
fun AdCard(
    ad: AdDecision, now: Instant, whyContext: String,
    onShown: () -> Unit, onTap: () -> Unit, onHide: () -> Unit, onHowAdsWork: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val o = ad.offer
    var why by remember(ad.id) { mutableStateOf(false) }
    LaunchedEffect(ad.id) { delay(AdPolicy.VIEW_DWELL_MS); onShown() }
    // Same score every other deal gets: an ad buys visibility, never a better score.
    val score = remember(ad.id) { DealScorer.score(o, now, null) }

    DrCard(modifier.fillMaxWidth(), onClick = onTap, shape = RoundedCornerShape(22.dp), border = Dr.c.violet.copy(alpha = 0.45f), padding = PaddingValues(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(tr("Ad"), icon = Icons.Rounded.Campaign, bg = Dr.c.violet.copy(alpha = 0.16f), fg = Dr.c.violet, bold = true)
                Spacer(Modifier.width(8.dp))
                Text(
                    tr("Sponsored by {m}", "m" to ad.merchantName), style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                CircleIconButton(Icons.Rounded.MoreVert, tr("Why this ad?"), { why = true }, tint = Dr.c.textDim, bg = Color.Transparent)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(o.art, Modifier.size(80.dp), RoundedCornerShape(18.dp), glyphSize = 58.dp) {}
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DiscountBadge(o)
                        if (ad.merchantVerified) Icon(Icons.Rounded.Verified, tr("Verified merchant"), tint = Dr.c.accent, modifier = Modifier.size(15.dp))
                    }
                    Text(o.title, color = Dr.c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TimeChip(o, now)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) { ScorePill(score) }
            }
        }
    }
    if (why) WhyThisAdSheet(ad, whyContext, onHide = { why = false; onHide() }, onHowAdsWork = { why = false; onHowAdsWork() }, onDismiss = { why = false })
}

/**
 * The small one: a single labelled line for screens that have no room for a full [AdCard]. Same rules: always marked "Ad" with the
 * merchant's name, counted only after [AdPolicy.VIEW_DWELL_MS] on screen, hideable, and it explains itself.
 */
@Composable
fun AdBanner(
    ad: AdDecision, whyContext: String,
    onShown: () -> Unit, onTap: () -> Unit, onHide: () -> Unit, onHowAdsWork: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val o = ad.offer
    var why by remember(ad.id) { mutableStateOf(false) }
    LaunchedEffect(ad.id) { delay(AdPolicy.VIEW_DWELL_MS); onShown() }
    DrCard(
        modifier.fillMaxWidth(), onClick = onTap, shape = RoundedCornerShape(16.dp), border = Dr.c.violet.copy(alpha = 0.45f),
        padding = PaddingValues(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(o.art, Modifier.size(44.dp), RoundedCornerShape(12.dp), glyphSize = 32.dp) {}
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(tr("Ad"), icon = Icons.Rounded.Campaign, bg = Dr.c.violet.copy(alpha = 0.16f), fg = Dr.c.violet, bold = true)
                    Spacer(Modifier.width(6.dp))
                    Text(ad.merchantName, style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                Text(o.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            DiscountBadge(o)
            CircleIconButton(Icons.Rounded.MoreVert, tr("Why this ad?"), { why = true }, tint = Dr.c.textDim, bg = Color.Transparent, size = 40.dp)
        }
    }
    if (why) WhyThisAdSheet(ad, whyContext, onHide = { why = false; onHide() }, onHowAdsWork = { why = false; onHowAdsWork() }, onDismiss = { why = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhyThisAdSheet(ad: AdDecision, whyContext: String, onHide: () -> Unit, onHowAdsWork: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Dr.c.surface) {
        Column(Modifier.padding(horizontal = Sp.l).padding(bottom = Sp.l).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Rounded.Info, Dr.c.violet); Spacer(Modifier.width(12.dp))
                Text(tr("Why you're seeing this ad"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            }
            Text(tr("{m} paid to promote this deal.", "m" to ad.merchantName), style = MaterialTheme.typography.bodyLarge, color = Dr.c.text)
            BulletList(
                listOf(
                    whyContext,
                    tr("We don't use your name, contacts, browsing history or precise location to pick ads."),
                    tr("Ads sit in their own labelled spots. They never change how other deals are ranked, or any Radar Score."),
                    tr("Every ad is a real, live offer that was reviewed like any other."),
                ),
            )
            PrimaryButton(tr("Hide this ad"), onHide, Modifier.fillMaxWidth(), icon = Icons.Rounded.VisibilityOff)
            SecondaryButton(tr("How ads work"), onHowAdsWork, Modifier.fillMaxWidth())
        }
    }
}

/** Whole-rupee amount field. An empty box means 0 (which the form then reports as invalid). */
@Composable
fun RupeeField(label: String, value: Money, onChange: (Money) -> Unit, modifier: Modifier = Modifier, error: String? = null) {
    DrTextField(
        value = if (value.minor <= 0L) "" else (value.minor / 100).toString(),
        onValueChange = { t -> onChange(Money.rupees(t.filter(Char::isDigit).take(7).toLongOrNull() ?: 0L)) },
        label = label, modifier = modifier, keyboardType = KeyboardType.Number, prefix = "Rs ", error = error,
    )
}
