package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.AdFill
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.AdPricing
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignEnd
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.LedgerEntry
import com.dealradar.domain.model.LedgerKind
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.PayMethod
import com.dealradar.presentation.AdWalletViewModel
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.AdminRevenueViewModel
import com.dealradar.ui.ads.NetworkAdSlot
import com.dealradar.ui.ads.NetworkBannerSize
import com.dealradar.ui.ads.rememberNetworkAds
import com.dealradar.presentation.BoostState
import com.dealradar.presentation.BoostViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.ui.common.AdCard
import com.dealradar.ui.common.AnimatedAmount
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DayBars
import com.dealradar.ui.common.Divider
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.ErrorState
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.RupeeField
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.common.shortDate
import com.dealradar.ui.common.shortDateTime
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import kotlinx.datetime.Instant

/** An [AdCard] wired to its view-model and the navigator. Used by Home and Search. */
@Composable
fun AdSlot(ad: AdDecision, now: Instant, vm: AdsViewModel, whyContext: String, modifier: Modifier = Modifier) {
    val nav = koinGet<Navigator>()
    AdCard(
        ad, now, whyContext,
        onShown = { vm.shown(ad) },
        onTap = { vm.tapped(ad); nav.openOffer(ad.offer.id) },
        onHide = { vm.hide(ad) },
        onHowAdsWork = { nav.push(Route.About) },
        modifier = modifier,
    )
}

/**
 * The ad strip for consumer screens (every page except Home's ad cards and the search results). It shows the same Google banner Home
 * shows, at the same size; a merchant ad takes the strip only when Google has nothing for it or this build has no AdMob (see
 * `AdPolicy.stripFill`), and then it is drawn as the same [AdCard] Home uses, so the desktop app and the demo look like the mobile apps. Shows nothing while there is nothing to show (no ads, offline, all hidden or capped).
 * [organic] holds offers the screen already shows: a merchant ad for one of those is skipped, never repeated.
 *
 * A long screen may carry several strips. They must share one [vm] (create it once with `koinVm<AdsViewModel>(AdPlacement.Banner)` and pass it
 * to all of them) and take different [slot]s (0 for the first, 1 for the second): each strip then shows its own ad, so no ad appears twice on a
 * screen, even after one is hidden. [screen] names the page: the Google banner is kept per `screen-slot`, so two pages never fight over one.
 */
@Composable
fun BannerAd(
    modifier: Modifier = Modifier, organic: Set<String> = emptySet(), slot: Int = 0, screen: String = "strip",
    vm: AdsViewModel = koinVm<AdsViewModel>(AdPlacement.Banner),
) {
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val network = rememberNetworkAds()
    val merchantAds = s.visible(organic)
    val key = "$screen-$slot"
    when (AdPolicy.stripFill(slot, merchantAds.size, network.available, network.hasFailed(key))) {
        AdFill.Network -> NetworkAdSlot(key, NetworkBannerSize.Card, modifier)
        AdFill.Merchant -> {
            // The same card Home and search use, so a build with no Google banner (the desktop app, the demo) looks like one that has it.
            val ad = merchantAds[slot]
            val now by rememberNow(1000)
            AdCard(
                ad, now, whyContext = tr("It's a boosted deal in your city."),
                onShown = { vm.shown(ad) },
                onTap = { vm.tapped(ad); nav.openOffer(ad.offer.id) },
                onHide = { vm.hide(ad) },
                onHowAdsWork = { nav.push(Route.About) },
                modifier = modifier.padding(vertical = 4.dp),
            )
        }
        AdFill.None -> {}
    }
}

private val BUDGET_PRESETS = listOf(500L, 1000L, 2000L, 5000L, 10000L)
private val DAY_PRESETS = listOf(1, 3, 7, 14, 30)

/** Whole rupees, rounded up, for suggesting a top-up that covers a shortfall. */
private fun rupeesCeil(m: Money): Long = (m.minor + 99) / 100

// ------------------------------------------------------------------------------------------------------------------
// Boost an offer
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun BoostScreen(offerId: String) {
    val vm = koinVm<BoostViewModel>(offerId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Boost this offer"), { nav.back() })
        val offer = s.offer
        val launched = s.launched
        when {
            s.loading && offer == null -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Skeleton(Modifier.fillMaxWidth().height(80.dp)); Skeleton(Modifier.fillMaxWidth().height(60.dp)); Skeleton(Modifier.fillMaxWidth().height(220.dp))
            }
            s.error != null && offer == null -> ErrorState(s.error!!, vm::load)
            offer == null -> EmptyState(Icons.Rounded.Campaign, tr("Offer not found"), tr("Pick one of your own live offers to boost."), action = tr("Back"), onAction = { nav.back() })
            launched != null -> BoostLaunched(launched, onDone = { nav.back() })
            else -> BoostForm(s, offer, vm, nav)
        }
    }
}

@Composable
private fun BoostForm(s: BoostState, offer: Offer, vm: BoostViewModel, nav: Navigator) {
    fun issue(code: String) = s.issues.firstOrNull { it.code == code }?.message
    val inline = setOf("bad_bid", "bad_budget", "bad_daily_cap", "bad_days", "insufficient_funds")
    val general = s.issues.filter { it.code !in inline }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(offer.art, Modifier.size(56.dp), RoundedCornerShape(16.dp), glyphSize = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(offer.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2)
                    Text(tr("Ends {t}", "t" to shortDateTime(offer.expiresAt)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                }
            }
        }
        Banner(
            tr("Your offer will appear in labelled “Ad” spots on Home and in search, only for people in its city. It never changes how deals are ranked or your Radar Score. You pay only for views or taps you actually get, and unused budget returns to your ad balance."),
            tone = Tone.Info, icon = Icons.Rounded.Campaign,
        )
        general.forEach { Banner(it.message, tone = Tone.Warn) }

        SectionHeader(tr("How you pay"))
        Segmented(BidModel.entries, s.model, { tr(it.label) }, vm::setModel)
        RupeeField(
            if (s.model == BidModel.Cpm) tr("Price per 1,000 views") else tr("Price per tap"), s.bid, vm::setBid, error = issue("bad_bid"),
        )
        if (issue("bad_bid") == null) Text(
            tr("Allowed: {lo} to {hi}", "lo" to Fmt.money(AdPricing.minBid(s.model)), "hi" to Fmt.money(AdPricing.maxBid(s.model))),
            style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
        )

        SectionHeader(tr("Total budget"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BUDGET_PRESETS.forEach { r -> DrChip(Fmt.money(Money.rupees(r)), s.budget == Money.rupees(r), { vm.setBudget(Money.rupees(r)) }) }
        }
        RupeeField(tr("Budget"), s.budget, vm::setBudget, error = issue("bad_budget"))

        SectionHeader(tr("How long"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DAY_PRESETS.forEach { d -> DrChip(if (d == 1) tr("1 day") else tr("{n} days", "n" to d), s.days == d, { vm.setDays(d) }) }
        }
        issue("bad_days")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Dr.c.hot) }
        RupeeField(tr("Daily limit"), s.dailyCap, vm::setDailyCap, error = issue("bad_daily_cap"))
        Text(tr("The most this boost can spend in one day. It also keeps your budget from running out in the first hours."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)

        DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("What this budget could buy"), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                Text(
                    tr("About {v} views and {t} taps", "v" to s.estimate.views, "t" to s.estimate.taps),
                    style = MaterialTheme.typography.titleLarge, color = Dr.c.text,
                )
                Text(
                    tr("An estimate that assumes {p}% of people who see the ad tap it. Real results vary, and you are only charged for what is delivered.", "p" to AdPricing.ASSUMED_TAP_RATE_PERCENT),
                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
                )
            }
        }

        DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Rounded.AccountBalanceWallet)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Ad balance"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                    Text(Fmt.money(s.balance), style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                }
                SecondaryButton(tr("Add funds"), { nav.push(Route.Wallet(s.shortfall?.let(::rupeesCeil))) }, Modifier.height(44.dp))
            }
        }
        s.shortfall?.let { Banner(issue("insufficient_funds") ?: "", tone = Tone.Warn) }

        if (s.onlyNeedsFunds) {
            PrimaryButton(tr("Add {a} to your ad balance", "a" to Fmt.money(Money.rupees(rupeesCeil(s.shortfall!!)))), { nav.push(Route.Wallet(rupeesCeil(s.shortfall!!))) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountBalanceWallet)
        } else {
            PrimaryButton(
                tr("Start boost · reserve {a}", "a" to Fmt.money(s.budget)), vm::launch, Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Campaign, enabled = s.canLaunch, loading = s.busy,
            )
        }
        Text(
            tr("Your budget is set aside from your ad balance when the boost starts. You can pause or stop at any time; anything unspent goes back to your balance."),
            style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BoostLaunched(c: AdCampaign, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBubble(Icons.Rounded.CheckCircle, Dr.c.accent, size = 88.dp)
        Text(tr("Your boost is live"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
        Text(
            tr("“{t}” can now appear as an ad until {d}, or until the {b} budget is used.", "t" to c.offerTitle, "d" to shortDateTime(c.endsAt), "b" to Fmt.money(c.budget)),
            style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        PrimaryButton(tr("Done"), onDone, Modifier.fillMaxWidth())
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Ad balance (wallet)
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun WalletScreen(suggestedRupees: Long?) {
    val vm = koinVm<AdWalletViewModel>(suggestedRupees)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Ad balance"), { nav.back() })
        when {
            s.loading && s.entries.isEmpty() && s.balance.isZero -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(110.dp)); Skeleton(Modifier.fillMaxWidth().height(240.dp)) }
            s.error != null && s.entries.isEmpty() && s.balance.isZero -> ErrorState(s.error!!, vm::load)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent.copy(alpha = 0.5f), padding = PaddingValues(Sp.l)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Available to spend"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                        AnimatedAmount(s.balance.minor, { Fmt.money(Money(it)) }, MaterialTheme.typography.displaySmall, Dr.c.text)
                        Text(tr("Money already set aside for running boosts is not included."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                    }
                }

                if (s.manualPayments) {
                    SectionHeader(tr("Add funds"))
                    Banner(
                        tr("To add funds, pay DealRadar by bank transfer, Raast, JazzCash or Easypaisa and send the payment reference to DealRadar support. We add the amount to your balance as soon as the payment is confirmed."),
                        tone = Tone.Info,
                    )
                } else {
                    SectionHeader(tr("Add funds"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BUDGET_PRESETS.forEach { r -> DrChip(Fmt.money(Money.rupees(r)), s.amount == Money.rupees(r), { vm.setAmount(Money.rupees(r)) }) }
                    }
                    RupeeField(
                        tr("Amount"), s.amount, vm::setAmount,
                        error = if (!s.amountOk) tr("Between {lo} and {hi}", "lo" to Fmt.money(AdPricing.TOPUP_MIN), "hi" to Fmt.money(AdPricing.TOPUP_MAX)) else null,
                    )
                    Text(tr("Pay with"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PayMethod.entries.forEach { m -> DrChip(tr(m.label), s.method == m, { vm.setMethod(m) }) }
                    }
                    Banner(
                        tr("Demo build: no real money moves. In the live app this step opens your chosen payment provider's secure page, and your balance is credited only after the provider confirms the payment."),
                        tone = Tone.Warn,
                    )
                    PrimaryButton(tr("Add {a}", "a" to Fmt.money(s.amount)), vm::topUp, Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountBalanceWallet, enabled = s.amountOk, loading = s.busy)


                }

                SectionHeader(tr("History"))
                if (s.entries.isEmpty()) Text(tr("No activity yet. Add funds to start your first boost."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                else DrCard(Modifier.fillMaxWidth()) {
                    s.entries.forEachIndexed { i, e -> if (i > 0) Divider(); LedgerRow(e) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun LedgerRow(e: LedgerEntry) {
    val (label, sign, color) = when (e.kind) {
        LedgerKind.TopUp -> Triple(tr("Funds added"), "+", Dr.c.accent)
        LedgerKind.Reserve -> Triple(tr("Set aside for a boost"), "−", Dr.c.text)
        LedgerKind.Release -> Triple(tr("Returned from a boost"), "+", Dr.c.accent)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Sp.l, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
            val detail = listOf(e.note, shortDateTime(e.at)).filter { it.isNotBlank() }.joinToString(" · ")
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 2)
        }
        Text(sign + Fmt.money(e.amount), style = MaterialTheme.typography.titleSmall, color = color)
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Merchant dashboard pieces
// ------------------------------------------------------------------------------------------------------------------

/** Ad balance and boosts, shown on the merchant dashboard. */
@Composable
fun BoostsSection(
    balance: Money?, running: List<AdCampaign>, ended: List<AdCampaign>,
    onAddFunds: () -> Unit, onAction: (AdCampaign, String) -> Unit, busyId: String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(tr("Advertising"), subtitle = tr("Promote a live offer in labelled ad spots"))
        DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Rounded.AccountBalanceWallet, Dr.c.violet)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Ad balance"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                    Text(balance?.let { Fmt.money(it) } ?: "–", style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                }
                SecondaryButton(tr("Add funds"), onAddFunds, Modifier.height(44.dp))
            }
        }
        if (running.isEmpty() && ended.isEmpty()) Text(
            tr("No boosts yet. Tap “Boost” on a live offer below to reach more people nearby."),
            style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
        )
        running.forEach { BoostCard(it, busyId == it.id, onAction) }
        ended.take(3).forEach { BoostCard(it, false, onAction) }
    }
}

@Composable
private fun endLabel(c: AdCampaign) = when (c.ended) {
    CampaignEnd.ScheduleOver -> tr("Finished")
    CampaignEnd.BudgetUsed -> tr("Budget used")
    CampaignEnd.OfferEnded -> tr("Offer ended")
    CampaignEnd.Stopped -> tr("Stopped")
    null -> tr("Ended")
}

@Composable
private fun BoostCard(c: AdCampaign, busy: Boolean, onAction: (AdCampaign, String) -> Unit) {
    var confirmStop by remember(c.id) { mutableStateOf(false) }
    val (label, color) = when (c.state) {
        CampaignState.Active -> tr("Running") to Dr.c.accent
        CampaignState.Paused -> tr("Paused") to Dr.c.warn
        CampaignState.Ended -> endLabel(c) to Dr.c.textDim
    }
    val fraction = if (c.budgetMilli <= 0) 0f else (c.spentMilli.toFloat() / c.budgetMilli).coerceIn(0f, 1f)
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(c.art, Modifier.size(44.dp), RoundedCornerShape(14.dp), glyphSize = 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(c.offerTitle, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2)
                    Text(
                        "${tr(c.model.label)} · ${Fmt.money(c.bid)}", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                    )
                }
                Pill(label, fg = color, bg = color.copy(alpha = 0.14f))
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Dr.c.surfaceHigh)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(Dr.c.violet))
            }
            Row {
                Text(tr("{a} of {b} spent", "a" to Fmt.money(c.spent), "b" to Fmt.money(c.budget)), style = MaterialTheme.typography.labelMedium, color = Dr.c.text, modifier = Modifier.weight(1f))
                Text(tr("Ends {t}", "t" to shortDate(c.endsAt)), style = MaterialTheme.typography.labelMedium, color = Dr.c.textDim)
            }
            Text(
                listOfNotNull(
                    tr("{n} views", "n" to c.impressions), tr("{n} taps", "n" to c.clicks),
                    c.ctrPercent?.let { tr("{p}% tapped", "p" to (kotlin.math.round(it * 10) / 10.0)) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
            )
            if (c.state != CampaignState.Ended) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (c.state == CampaignState.Active) SecondaryButton(tr("Pause"), { onAction(c, "pause") }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Pause, enabled = !busy)
                else PrimaryButton(tr("Resume"), { onAction(c, "resume") }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.PlayArrow, loading = busy)
                SecondaryButton(tr("Stop"), { confirmStop = true }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Stop, enabled = !busy, tint = Dr.c.hot)
            }
        }
    }
    if (confirmStop) AlertDialog(
        onDismissRequest = { confirmStop = false }, containerColor = Dr.c.surface,
        title = { Text(tr("Stop this boost?"), color = Dr.c.text) },
        text = { Text(tr("It stops showing right away. The {a} you haven't spent returns to your ad balance. A stopped boost can't be restarted, but you can create a new one.", "a" to Fmt.money(c.remaining)), color = Dr.c.textDim) },
        confirmButton = { TextButton({ confirmStop = false; onAction(c, "stop") }) { Text(tr("Stop boost"), color = Dr.c.hot) } },
        dismissButton = { TextButton({ confirmStop = false }) { Text(tr("Keep running"), color = Dr.c.textDim) } },
    )
}

// ------------------------------------------------------------------------------------------------------------------
// Admin: revenue
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminRevenueScreen() {
    val vm = koinVm<AdminRevenueViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Ad revenue"), { nav.back() })
        val r = s.report
        when {
            !s.signedIn -> Column(Modifier.fillMaxSize().padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                IconBubble(Icons.Rounded.AdminPanelSettings, Dr.c.violet, size = 88.dp)
                Text(tr("Admin sign-in"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                Text(tr("Revenue figures are only visible to DealRadar's own team."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
                s.error?.let { Banner(it, tone = Tone.Error) }
                val reason = tr("Only DealRadar's team can open this."); PrimaryButton(tr("Sign in"), { nav.push(Route.SignIn(reason)) }, Modifier.fillMaxWidth())
            }
            s.loading && r == null -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(120.dp)); Skeleton(Modifier.fillMaxWidth().height(180.dp)) }
            s.error != null && r == null -> ErrorState(s.error!!, vm::reload)
            r == null -> EmptyState(Icons.Rounded.Campaign, tr("No data yet"), tr("Revenue appears here once merchants start boosting offers."), action = tr("Refresh"), onAction = vm::reload)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent.copy(alpha = 0.5f), padding = PaddingValues(Sp.l)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Ad revenue earned"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                        AnimatedAmount(r.adRevenue.minor, { Fmt.money(Money(it)) }, MaterialTheme.typography.displaySmall, Dr.c.text)
                        Text(tr("Money for ads that were actually delivered."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Figure(tr("Cash collected"), Fmt.money(r.cashCollected), Modifier.weight(1f))
                    Figure(tr("Held for merchants"), Fmt.money(r.heldForMerchants), Modifier.weight(1f))
                }
                Banner(
                    tr("Cash collected = earned + held. Held money belongs to merchants until their ads are delivered; it is refundable, so it is not revenue yet."),
                    tone = Tone.Info,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Figure(tr("Views"), r.impressions.toString(), Modifier.weight(1f))
                    Figure(tr("Taps"), r.clicks.toString(), Modifier.weight(1f))
                    Figure(tr("Tap rate"), r.ctrPercent?.let { "${kotlin.math.round(it * 10) / 10.0}%" } ?: "–", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Figure(tr("Revenue per 1,000 views"), r.ecpm?.let { Fmt.money(it) } ?: "–", Modifier.weight(1f))
                    Figure(tr("Running boosts"), r.activeCampaigns.toString(), Modifier.weight(1f))
                }

                DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tr("Revenue, last {n} days", "n" to r.days.size), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                        DayBars(r.days.map { it.revenue.minor }, Dr.c.accent)
                    }
                }

                SectionHeader(tr("By merchant"))
                if (r.merchants.isEmpty()) Text(tr("No boosts yet."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                else DrCard(Modifier.fillMaxWidth()) {
                    r.merchants.forEachIndexed { i, m ->
                        if (i > 0) Divider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = Sp.l, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1)
                                Text(
                                    tr("{c} boosts · {v} views · {t} taps", "c" to m.campaigns, "v" to m.impressions, "t" to m.clicks),
                                    style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                                )
                            }
                            Text(Fmt.money(m.spend), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                        }
                    }
                }

                SectionHeader(tr("Record a payment"), subtitle = tr("Add money DealRadar has actually received to a merchant's ad balance"))
                DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DrTextField(s.creditMerchantId, vm::onCreditMerchant, tr("Merchant id"), placeholder = "m_…")
                        RupeeField(tr("Amount received"), s.creditAmount, vm::onCreditAmount,
                            error = if (s.creditAmount < AdPricing.TOPUP_MIN || s.creditAmount > AdPricing.TOPUP_MAX) tr("Between {lo} and {hi}", "lo" to Fmt.money(AdPricing.TOPUP_MIN), "hi" to Fmt.money(AdPricing.TOPUP_MAX)) else null)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PayMethod.entries.forEach { m -> DrChip(tr(m.label), s.creditMethod == m, { vm.onCreditMethod(m) }) }
                        }
                        DrTextField(s.creditReference, vm::onCreditReference, tr("Payment reference"), placeholder = tr("From the bank or wallet receipt"))
                        Text(tr("Entering the same reference twice adds the money once."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                        PrimaryButton(tr("Add to balance"), vm::recordPayment, Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountBalanceWallet, enabled = s.creditOk, loading = s.creditBusy)
                    }
                }

                if (s.demo) {
                    SectionHeader(tr("Demo tools"))
                    Text(tr("Demo build only. Sends made-up views and taps through the real counting and billing rules so you can watch the numbers move."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    SecondaryButton(tr("Simulate some traffic"), vm::simulateTraffic, Modifier.fillMaxWidth(), enabled = !s.busy)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    DrCard(modifier, padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = Dr.c.text, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim, maxLines = 2)
        }
    }
}
