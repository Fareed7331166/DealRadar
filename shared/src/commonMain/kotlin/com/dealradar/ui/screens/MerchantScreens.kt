package com.dealradar.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Weekday
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.data.remote.AppMode
import com.dealradar.presentation.AdminViewModel
import com.dealradar.presentation.MerchantEditorViewModel
import com.dealradar.presentation.MerchantRedeemViewModel
import com.dealradar.presentation.MerchantViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.ui.common.AnimatedAmount
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.BarChart
import com.dealradar.ui.common.CardOffersCard
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrSwitch
import com.dealradar.ui.common.cardKindLabel
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.ErrorState
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PriceBlock
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.TimeChip
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.DiscountBadge
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.common.shortDateTime
import com.dealradar.ui.i18n.tr
import com.dealradar.art.FoodArt
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.FoodPicture
import com.dealradar.ui.theme.PicturePlace
import com.dealradar.ui.theme.ArtPalettes
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon
import com.dealradar.ui.theme.glyphIcon

// ------------------------------------------------------------------------------------------------------------------
// Dashboard
// ------------------------------------------------------------------------------------------------------------------

private enum class Metric { Views, Saves, Redeemed }

@Composable
fun MerchantScreen() {
    val vm = koinVm<MerchantViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    var metric by remember { mutableStateOf(Metric.Views) }
    val merchantReason = tr("Merchants sign in with the Google or Apple email registered for their business.")

    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Merchant"), { nav.back() }) { if (s.signedIn) GhostButton(tr("Sign out"), vm::signOut, tint = Dr.c.textDim) }
        when {
            !s.signedIn -> Gate(
                title = tr("Run your business on DealRadar"),
                body = tr("Post offers, see how many people view and save them, and redeem customers' one-time codes at the counter."),
                busy = s.loading, error = s.error, onDemo = vm::signInDemo, onPhone = { nav.push(Route.SignIn(merchantReason)) },
            )
            s.loading && s.offers.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(200.dp)); Skeleton(Modifier.fillMaxWidth().height(90.dp)); Skeleton(Modifier.fillMaxWidth().height(90.dp)) }
            s.error != null && s.offers.isEmpty() -> ErrorState(s.error!!, vm::reload)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(tr("New offer"), { nav.push(Route.MerchantEditor(null)) }, Modifier.weight(1f), icon = Icons.Rounded.Add)
                    SecondaryButton(tr("Redeem code"), { nav.push(Route.MerchantRedeem) }, Modifier.weight(1f), icon = Icons.Rounded.QrCodeScanner)
                }
                s.stats?.let { st ->
                    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(tr("Last {n} days", "n" to st.days.size), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Stat(Icons.Rounded.Visibility, tr("Views"), st.views, metric == Metric.Views, Dr.c.info, Modifier.weight(1f)) { metric = Metric.Views }
                                Stat(Icons.Rounded.Favorite, tr("Saves"), st.saves, metric == Metric.Saves, Dr.c.hot, Modifier.weight(1f)) { metric = Metric.Saves }
                                Stat(Icons.Rounded.CheckCircle, tr("Redeemed"), st.redemptions, metric == Metric.Redeemed, Dr.c.accent, Modifier.weight(1f)) { metric = Metric.Redeemed }
                            }
                            when (metric) {
                                Metric.Views -> BarChart(st.days, { it.views }, Dr.c.info)
                                Metric.Saves -> BarChart(st.days, { it.saves }, Dr.c.hot)
                                Metric.Redeemed -> BarChart(st.days, { it.redemptions }, Dr.c.accent)
                            }
                        }
                    }
                }
                BoostsSection(s.adBalance, s.runningBoosts, s.endedBoosts, onAddFunds = { nav.push(Route.Wallet()) }, onAction = vm::boostAction, busyId = s.busyId)
                Group(tr("Needs your attention"), s.needsAction, s.busyId, nav, vm, attention = true)
                Group(tr("Live"), s.live, s.busyId, nav, vm, boostable = s.boostable.map { it.id }.toSet())
                Group(tr("In review"), s.inReview, s.busyId, nav, vm)
                Group(tr("Drafts"), s.drafts, s.busyId, nav, vm)
                Group(tr("Paused"), s.paused, s.busyId, nav, vm)
                Group(tr("Ended"), s.ended, s.busyId, nav, vm)
                if (s.offers.isEmpty()) EmptyState(Icons.Rounded.Storefront, tr("No offers yet"), tr("Create your first offer. It goes live after a quick review."), action = tr("New offer"), onAction = { nav.push(Route.MerchantEditor(null)) })
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Stat(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: Int, selected: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (selected) tint.copy(alpha = 0.14f) else Dr.c.surfaceHigh)
            .border(1.dp, if (selected) tint else Color.Transparent, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        AnimatedAmount(value.toLong(), { it.toString() }, MaterialTheme.typography.titleLarge, Dr.c.text)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim)
    }
}

@Composable
private fun Group(title: String, offers: List<Offer>, busyId: String?, nav: Navigator, vm: MerchantViewModel, attention: Boolean = false, boostable: Set<String> = emptySet()) {
    if (offers.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title, subtitle = null)
        offers.forEach { o -> MerchantOfferRow(o, busyId == o.id, attention, onEdit = { nav.push(Route.MerchantEditor(o.id)) }, onSubmit = { vm.submit(o) }, onPause = { vm.setPaused(o, it) }, onBoost = if (o.id in boostable) ({ nav.push(Route.Boost(o.id)) }) else null) }
    }
}

@Composable
internal fun stateLabel(s: OfferState) = when (s) {
    OfferState.Draft -> tr("Draft"); OfferState.Submitted -> tr("In review"); OfferState.ChangesRequested -> tr("Changes requested")
    OfferState.Approved -> tr("Approved"); OfferState.Active -> tr("Live"); OfferState.Paused -> tr("Paused")
    OfferState.Expired -> tr("Ended"); OfferState.Rejected -> tr("Rejected"); OfferState.Suspended -> tr("Suspended")
}

@Composable
internal fun stateColor(s: OfferState) = when (s) {
    OfferState.Active, OfferState.Approved -> Dr.c.accent
    OfferState.Submitted -> Dr.c.info
    OfferState.ChangesRequested -> Dr.c.warn
    OfferState.Rejected, OfferState.Suspended -> Dr.c.hot
    else -> Dr.c.textDim
}

@Composable
private fun MerchantOfferRow(o: Offer, busy: Boolean, attention: Boolean, onEdit: () -> Unit, onSubmit: () -> Unit, onPause: (Boolean) -> Unit, onBoost: (() -> Unit)? = null) {
    val c = stateColor(o.state)
    DrCard(Modifier.fillMaxWidth(), border = if (attention) Dr.c.warn else Dr.c.border, padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(o.art, Modifier.size(56.dp), RoundedCornerShape(16.dp), glyphSize = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(o.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(stateLabel(o.state), fg = c, bg = c.copy(alpha = 0.14f))
                        if (o.state == OfferState.Active) Text("${o.views} · ${o.saves}", style = MaterialTheme.typography.labelSmall, color = Dr.c.textFaint)
                    }
                }
            }
            if (!o.reviewNote.isNullOrBlank() && (o.state == OfferState.ChangesRequested || o.state == OfferState.Rejected))
                Banner(o.reviewNote!!, tone = if (o.state == OfferState.Rejected) Tone.Error else Tone.Warn)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val canEdit = o.state in setOf(OfferState.Draft, OfferState.ChangesRequested, OfferState.Rejected, OfferState.Paused, OfferState.Active, OfferState.Approved)
                if (canEdit) SecondaryButton(tr("Edit"), onEdit, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Edit)
                when (o.state) {
                    OfferState.Draft, OfferState.ChangesRequested -> PrimaryButton(tr("Submit"), onSubmit, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Send, loading = busy)
                    OfferState.Active, OfferState.Approved -> SecondaryButton(tr("Pause"), { onPause(true) }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Pause, enabled = !busy)
                    OfferState.Paused -> PrimaryButton(tr("Resume"), { onPause(false) }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.PlayArrow, loading = busy)
                    else -> {}
                }
            }
            if (onBoost != null) SecondaryButton(tr("Boost this offer"), onBoost, Modifier.fillMaxWidth().height(44.dp), icon = Icons.Rounded.Campaign, tint = Dr.c.violet)
        }
    }
}

@Composable
private fun Gate(title: String, body: String, busy: Boolean, error: String?, onDemo: () -> Unit, onPhone: (() -> Unit)?) {
    val demo = koinGet<AppMode>().demo
    Column(Modifier.fillMaxSize().padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBubble(Icons.Rounded.Storefront, Dr.c.violet, size = 88.dp)
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Dr.c.text, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (error != null) Banner(error, tone = Tone.Error)
        if (demo) PrimaryButton(tr("Try the demo merchant"), onDemo, Modifier.fillMaxWidth(), loading = busy)
        if (onPhone != null) {
            if (demo) SecondaryButton(tr("Sign in"), onPhone, Modifier.fillMaxWidth())
            else PrimaryButton(tr("Sign in"), onPhone, Modifier.fillMaxWidth(), loading = busy)
        }
        if (demo) Text(tr("The demo account belongs to a made-up café. Nothing you do affects real data."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        else Text(tr("Merchant accounts are set up by DealRadar. If your email isn't recognised yet, contact us."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Editor
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun MerchantEditorScreen(offerId: String?, forMerchantId: String? = null) {
    val vm = koinVm<MerchantEditorViewModel>(offerId, forMerchantId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val now by rememberNow()
    var startIdx by remember { mutableStateOf(0) }
    var durIdx by remember { mutableStateOf(2) }
    val starts = listOf(0, 1, 3); val durations = listOf(1, 3, 7, 14, 30)
    LaunchedEffect(s.done) { if (s.done) nav.back() }
    val i = s.input

    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(if (forMerchantId != null) tr("Post an offer") else if (offerId == null) tr("New offer") else tr("Edit offer"), { nav.back() })
        if (s.loading) { Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(60.dp)); Skeleton(Modifier.fillMaxWidth().height(200.dp)) }; return }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (forMerchantId != null) Banner(tr("You are posting for this merchant. The offer goes live for everyone as soon as you publish it."), tone = Tone.Info)
            s.reviewNote?.takeIf { it.isNotBlank() }?.let { Banner(tr("Reviewer's note: {n}", "n" to it), tone = Tone.Warn) }

            // live preview, exactly what shoppers will see
            s.preview?.let { p ->
                Text(tr("Preview"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                ArtBox(p.art, Modifier.fillMaxWidth().height(150.dp), RoundedCornerShape(24.dp), glyphSize = 110.dp, picture = PicturePlace.Top(0.40f)) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)), startY = 60f)))
                    Box(Modifier.padding(12.dp)) { DiscountBadge(p) }
                    Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                        Text(p.title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeChip(p, now, onDark = true); Spacer(Modifier.weight(1f)); PriceBlock(p, onDark = true)
                        }
                    }
                }
            } ?: Banner(tr("Fill in the discount to see a preview."), tone = Tone.Info)

            Section(tr("Basics")) {
                DrTextField(i.title, { v -> vm.edit { it.copy(title = v.take(80)) } }, tr("Title"), placeholder = tr("e.g. Zinger burger + fries"), error = s.errorsFor(DraftField.Title).firstOrNull())
                DrTextField(i.subtitle, { v -> vm.edit { it.copy(subtitle = v.take(120)) } }, tr("Short description (optional)"))
                Text(tr("Category"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { c -> DrChip(tr(c.label), i.category == c, { vm.edit { it.copy(category = c) } }, icon = categoryIcon(c)) }
                }
            }

            Section(tr("Discount")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiscountKind.entries.forEach { k -> DrChip(tr(k.label), i.kind == k, { vm.edit { it.copy(kind = k) } }) }
                }
                when (i.kind) {
                    DiscountKind.Percent -> NumField(tr("Percent off"), i.percent?.toLong(), { v -> vm.edit { it.copy(percent = v?.toInt()) } }, suffix = "%")
                    DiscountKind.Amount -> NumField(tr("Amount off"), i.amountOffRupees, { v -> vm.edit { it.copy(amountOffRupees = v) } }, prefix = "Rs ")
                    DiscountKind.FixedPrice -> NumField(tr("Fixed price"), i.fixedPriceRupees, { v -> vm.edit { it.copy(fixedPriceRupees = v) } }, prefix = "Rs ")
                    DiscountKind.BuyGet -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { NumField(tr("Buy"), i.buy?.toLong(), { v -> vm.edit { it.copy(buy = v?.toInt()) } }) }
                        Box(Modifier.weight(1f)) { NumField(tr("Get"), i.get?.toLong(), { v -> vm.edit { it.copy(get = v?.toInt()) } }) }
                    }
                    DiscountKind.Free -> DrTextField(i.freeItem ?: "", { v -> vm.edit { it.copy(freeItem = v.take(60)) } }, tr("Free item"), placeholder = tr("e.g. Fries"))
                }
                s.errorsFor(DraftField.Discount).forEach { ErrorText(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { NumField(tr("Usual price"), i.originalPriceRupees, { v -> vm.edit { it.copy(originalPriceRupees = v) } }, prefix = "Rs ") }
                    Box(Modifier.weight(1f)) { NumField(tr("Offer price"), i.offerPriceRupees, { v -> vm.edit { it.copy(offerPriceRupees = v) } }, prefix = "Rs ") }
                }
                s.errorsFor(DraftField.Prices).forEach { ErrorText(it) }
                Text(tr("The usual price must be one you really charged. Inflated prices get offers rejected."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                NumField(tr("Minimum spend (optional)"), i.minSpendRupees, { v -> vm.edit { it.copy(minSpendRupees = v) } }, prefix = "Rs ")
            }

            Section(tr("Bank card discounts (optional)")) {
                Text(tr("Give shoppers who pay with a bank card extra savings. They can filter deals by bank."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                i.cardOffers.forEachIndexed { idx, c ->
                    CardOfferEditor(c, onChange = { n -> vm.edit { d -> d.copy(cardOffers = d.cardOffers.mapIndexed { j, x -> if (j == idx) n else x }) } },
                        onRemove = { vm.edit { d -> d.copy(cardOffers = d.cardOffers.filterIndexed { j, _ -> j != idx }, cardOnly = d.cardOnly && d.cardOffers.size > 1) } })
                }
                if (i.cardOffers.size < CardOffers.MAX_PER_OFFER)
                    GhostButton(tr("Add a bank card"), { vm.edit { d -> d.copy(cardOffers = d.cardOffers + CardOffer(Banks.all.first { b -> d.cardOffers.none { it.bank == b } }, percent = 10)) } }, icon = Icons.Rounded.Add)
                if (i.cardOffers.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Only with these cards"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                        Text(
                            if (i.cardOnly) tr("The discount above applies only when paying with one of these cards.") else tr("The discount above is for everyone; these cards get more off."),
                            style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
                        )
                    }
                    DrSwitch(i.cardOnly) { v -> vm.edit { it.copy(cardOnly = v) } }
                }
                s.errorsFor(DraftField.Cards).forEach { ErrorText(it) }
            }

            Section(tr("When")) {
                Text(tr("Starts"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    starts.forEachIndexed { idx, d -> DrChip(when (d) { 0 -> tr("Right away"); 1 -> tr("Tomorrow"); else -> tr("In {n} days", "n" to d) }, startIdx == idx, { startIdx = idx; vm.setSchedule(d, durations[durIdx]) }) }
                }
                Text(tr("Runs for"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    durations.forEachIndexed { idx, d -> DrChip(if (d == 1) tr("1 day") else tr("{n} days", "n" to d), durIdx == idx, { durIdx = idx; vm.setSchedule(starts[startIdx], d) }) }
                }
                Text(tr("Ends {t}", "t" to shortDateTime(i.expiresAt)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                s.errorsFor(DraftField.Dates).forEach { ErrorText(it) }
            }

            Section(tr("Where it's valid")) {
                if (s.branches.isEmpty()) Text(tr("No branches on this account."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                s.branches.forEach { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.toggleBranch(b.id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(b.id in i.branchIds, { vm.toggleBranch(b.id) }, colors = CheckboxDefaults.colors(checkedColor = Dr.c.accent, uncheckedColor = Dr.c.textFaint, checkmarkColor = Dr.c.onAccent))
                        Column { Text(b.name, style = MaterialTheme.typography.titleSmall, color = Dr.c.text); Text(b.area, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                    }
                }
                s.errorsFor(DraftField.Branches).forEach { ErrorText(it) }
            }

            Section(tr("Terms & how to redeem")) {
                DrTextField(i.conditions.joinToString("\n"), { v -> vm.setConditions(v.split("\n")) }, tr("Conditions (one per line)"), singleLine = false, minLines = 3, error = s.errorsFor(DraftField.Terms).firstOrNull())
                DrTextField(i.steps.joinToString("\n"), { v -> vm.setSteps(v.split("\n")) }, tr("Steps to redeem (one per line)"), singleLine = false, minLines = 3, error = s.errorsFor(DraftField.Steps).firstOrNull())
            }

            Section(tr("Look")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ArtPalettes.list.indices.forEach { p ->
                        Box(Modifier.size(38.dp).clip(CircleShape).background(ArtPalettes.brush(p)).border(if (i.art.palette == p) 3.dp else 0.dp, Dr.c.text, CircleShape).clickable { vm.edit { it.copy(art = it.art.copy(palette = p)) } })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("tag", "pizza", "burger", "fries", "wrap", "plate", "flame", "bread", "icecream", "cake", "coffee", "shirt", "dumbbell", "gamepad", "phone", "laptop", "leaf", "sofa", "sparkle", "bag", "bolt").forEach { g ->
                        val on = i.art.glyph == g
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Dr.c.accent.copy(alpha = 0.18f) else Dr.c.surfaceHigh).border(1.dp, if (on) Dr.c.accent else Color.Transparent, RoundedCornerShape(14.dp)).clickable { vm.edit { it.copy(art = it.art.copy(glyph = g)) } }, contentAlignment = Alignment.Center) {
                            if (FoodArt.has(g)) FoodPicture(g, Modifier.size(36.dp)) else Icon(glyphIcon(g), null, tint = if (on) Dr.c.accent else Dr.c.textDim)
                        }
                    }
                }
            }
            if (s.showErrors && s.errors.isNotEmpty()) Banner(if (forMerchantId != null) tr("Fix the highlighted items to publish this.") else tr("Fix the highlighted items to send this for review."), tone = Tone.Error)
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth().background(Dr.c.bg).padding(Sp.l), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (forMerchantId != null) PrimaryButton(tr("Publish now"), vm::submit, Modifier.weight(1f), icon = Icons.Rounded.Send, loading = s.submitting, enabled = !s.saving)
            else {
                SecondaryButton(tr("Save draft"), { vm.save() }, Modifier.weight(1f), enabled = !s.saving && !s.submitting)
                PrimaryButton(tr("Submit for review"), vm::submit, Modifier.weight(1.4f), icon = Icons.Rounded.Send, loading = s.submitting, enabled = !s.saving)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            content()
        }
    }
}

@Composable
private fun ErrorText(t: String) = Text(tr(t), style = MaterialTheme.typography.bodySmall, color = Dr.c.hot)

/** One bank card on an offer: which bank, credit or debit, how much off, an optional cap and an optional minimum bill. */
@Composable
private fun CardOfferEditor(c: CardOffer, onChange: (CardOffer) -> Unit, onRemove: () -> Unit) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.m)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Bank"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim, modifier = Modifier.weight(1f))
                IconButton(onRemove) { Icon(Icons.Rounded.Close, tr("Remove this card"), tint = Dr.c.textDim) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Banks.all.forEach { b -> DrChip(b, c.bank == b, { onChange(c.copy(bank = b)) }) }
            }
            Segmented(CardKind.entries, c.kind, { cardKindLabel(it) }, { onChange(c.copy(kind = it)) })
            Text(tr("Card network"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardNetwork.entries.forEach { n -> DrChip(if (n == CardNetwork.Any) tr("Any network") else n.label, c.network == n, { onChange(c.copy(network = n)) }) }
            }
            Text(tr("Card level"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardTier.entries.forEach { t -> DrChip(if (t == CardTier.Any) tr("Any level") else t.label, c.tier == t, { onChange(c.copy(tier = t)) }) }
            }
            Text(tr("Valid on"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DrChip(tr("Every day"), c.days.isEmpty(), { onChange(c.copy(days = emptySet())) })
                Weekday.entries.forEach { d -> DrChip(tr(d.short), d in c.days, { onChange(c.copy(days = if (d in c.days) c.days - d else c.days + d)) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { NumField(tr("Percent off"), c.percent.toLong(), { v -> onChange(c.copy(percent = v?.toInt() ?: 0)) }, suffix = "%") }
                Box(Modifier.weight(1f)) { NumField(tr("Most off (optional)"), c.maxOff?.minor?.div(100), { v -> onChange(c.copy(maxOff = v?.let { Money.rupees(it) })) }, prefix = "Rs ") }
            }
            NumField(tr("Minimum bill (optional)"), c.minSpend?.minor?.div(100), { v -> onChange(c.copy(minSpend = v?.let { Money.rupees(it) })) }, prefix = "Rs ")
        }
    }
}

@Composable
private fun NumField(label: String, value: Long?, onChange: (Long?) -> Unit, prefix: String? = null, suffix: String? = null) {
    DrTextField(value?.toString() ?: "", { t -> onChange(t.filter(Char::isDigit).take(9).toLongOrNull()) }, label, keyboardType = KeyboardType.Number, prefix = prefix, suffix = suffix)
}

// ------------------------------------------------------------------------------------------------------------------
// Cashier redeem
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun MerchantRedeemScreen() {
    val vm = koinVm<MerchantRedeemViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Redeem a code"), { nav.back() })
        if (!s.signedIn) {
            val reason = tr("Merchants sign in with the Google or Apple email registered for their business.")
            Gate(tr("Sign in as a merchant"), tr("Only signed-in merchants can redeem customer codes."), false, s.error, vm::signInDemo, { nav.push(Route.SignIn(reason)) })
            return
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(tr("Ask the customer to show their pass, then type the code under the QR."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
            DrTextField(s.code, vm::onCode, tr("Code"), leading = Icons.Rounded.QrCodeScanner, placeholder = "DR-ABCD-1234", error = s.error)
            PrimaryButton(tr("Redeem"), vm::redeem, Modifier.fillMaxWidth(), icon = Icons.Rounded.Done, enabled = s.complete, loading = s.busy)
            AnimatedVisibility(s.result != null) {
                s.result?.let { r ->
                    DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent, padding = PaddingValues(Sp.l)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBubble(Icons.Rounded.CheckCircle, Dr.c.accent, size = 52.dp); Spacer(Modifier.width(14.dp))
                            Column {
                                Text(tr("Redeemed"), style = MaterialTheme.typography.titleMedium, color = Dr.c.accent)
                                Text(r.offerTitle, style = MaterialTheme.typography.bodyMedium, color = Dr.c.text)
                                r.savedAmount?.let { Text(tr("Customer saved {a}", "a" to Fmt.money(it)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                            }
                        }
                    }
                }
            }
            if (s.history.isNotEmpty()) {
                SectionHeader(tr("This session"))
                s.history.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dr.c.surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(r.offerTitle, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(r.code, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                        r.redeemedAt?.let { Text(shortDateTime(it), style = MaterialTheme.typography.labelSmall, color = Dr.c.textFaint) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Admin review queue
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminQueueScreen() {
    val vm = koinVm<AdminViewModel>()
    val nav = koinGet<Navigator>()
    val catalog = koinGet<CatalogRepository>().catalog.collectAsState().value
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Review queue"), { nav.back() }) { if (s.signedIn && s.reviewedCount > 0) Pill(tr("{n} reviewed", "n" to s.reviewedCount), fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f)) }
        when {
            !s.signedIn -> Column(Modifier.fillMaxSize().padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                IconBubble(Icons.Rounded.AdminPanelSettings, Dr.c.violet, size = 88.dp)
                Text(tr("Admin sign-in"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                Text(tr("Offers submitted by merchants are reviewed here before anyone sees them."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
                s.error?.let { Banner(it, tone = Tone.Error) }
                val reason = tr("Only DealRadar's team can open this."); PrimaryButton(tr("Sign in"), { nav.push(Route.SignIn(reason)) }, Modifier.fillMaxWidth())
            }
            s.loading && s.queue.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(60.dp)); Skeleton(Modifier.fillMaxWidth().height(260.dp)) }
            s.error != null && s.queue.isEmpty() -> ErrorState(s.error!!, vm::reload)
            s.queue.isEmpty() -> EmptyState(Icons.Rounded.CheckCircle, tr("Queue is clear"), tr("Nothing is waiting for review. Submitted offers will show up here."), action = tr("Refresh"), onAction = vm::reload)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("{n} waiting", "n" to s.queue.size), style = MaterialTheme.typography.titleSmall, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.queue.forEach { o -> DrChip(o.title.take(26), o.id == s.selected?.id, { vm.select(o) }) }
                }
                s.selected?.let { o ->
                    val merchant = catalog.merchants[o.merchantId]
                    ArtBox(o.art, Modifier.fillMaxWidth().height(130.dp), RoundedCornerShape(24.dp), glyphSize = 100.dp, picture = PicturePlace.Right) {
                        Box(Modifier.padding(12.dp)) { DiscountBadge(o) }
                    }
                    Text(o.title, style = MaterialTheme.typography.titleLarge, color = Dr.c.text)
                    Text(listOfNotNull(merchant?.name ?: o.merchantId, tr(o.category.label), if (o.originalPrice != null && o.offerPrice != null) "${Fmt.money(o.originalPrice!!)} → ${Fmt.money(o.offerPrice!!)}" else null).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                    Text(tr("Runs {a} → {b}", "a" to shortDateTime(o.startsAt), "b" to shortDateTime(o.expiresAt)), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    if (o.flagCount > 0) Banner(tr("Reported {n} times by shoppers.", "n" to o.flagCount), tone = Tone.Warn)
                    CardOffersCard(o)
                    if (o.terms.conditions.isNotEmpty()) { Text(tr("Conditions"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text); com.dealradar.ui.common.BulletList(o.terms.conditions) }
                    if (o.terms.redemptionSteps.isNotEmpty()) { Text(tr("How to redeem"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text); com.dealradar.ui.common.BulletList(o.terms.redemptionSteps, numbered = true) }
                    DrTextField(s.note, vm::onNote, tr("Note to the merchant"), singleLine = false, minLines = 3, placeholder = tr("Required (10+ characters) to reject or request changes"))
                    PrimaryButton(tr("Approve and publish"), { vm.decide(ReviewDecision.Approve) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.CheckCircle, enabled = s.canDecide(ReviewDecision.Approve), loading = s.busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(tr("Request changes"), { vm.decide(ReviewDecision.RequestChanges) }, Modifier.weight(1f), enabled = s.canDecide(ReviewDecision.RequestChanges), tint = Dr.c.warn)
                        SecondaryButton(tr("Reject"), { vm.decide(ReviewDecision.Reject) }, Modifier.weight(1f), enabled = s.canDecide(ReviewDecision.Reject), tint = Dr.c.hot)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
