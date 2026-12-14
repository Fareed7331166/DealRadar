package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.AdFill
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AlertFrequency
import com.dealradar.domain.model.AppLanguage
import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.LocationConsent
import com.dealradar.domain.model.ThemeMode
import com.dealradar.platform.LocationPermission
import com.dealradar.presentation.AdsViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.presentation.SettingsViewModel
import com.dealradar.ui.ads.rememberNetworkAds
import com.dealradar.ui.common.AnimatedAmount
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrSwitch
import com.dealradar.ui.common.Divider
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.Segmented
import com.dealradar.ui.common.SettingRow
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon

@Composable
fun MeScreen() {
    val vm = koinVm<SettingsViewModel>()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshRole() }
    // Two strips share one view-model so they never show the same ad.
    val bannerVm = koinVm<AdsViewModel>(AdPlacement.Banner)
    val bannerAds by bannerVm.state.collectAsState()
    val network = rememberNetworkAds()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val unread = koinGet<com.dealradar.data.repo.AlertsRepository>().events.collectAsState().value.count { !it.read }
    var locationDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    val demoMode = koinGet<com.dealradar.data.remote.AppMode>().demo
    val privacyUrl = koinGet<com.dealradar.data.remote.LegalLinks>().privacyPolicy
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val p = s.prefs
    val locationOn = p.locationConsent == LocationConsent.Granted && s.locationPermission == LocationPermission.Granted

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavInset), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // An ad strip follows every second settings card (the account header, the two quick tiles and "Run a business?" aren't cards).
        // Nothing is added when there is no ad to show, so an empty page leaves no gap.
        var sections = 0
        fun cardShown() {
            sections++
            AdPolicy.adIndexAfterSection(sections, AdPolicy.BANNER_MAX)?.let { i ->
                // a strip is added only if Google's banner or a merchant fallback will fill it, so a page with neither leaves no gap
                if (AdPolicy.stripFill(i, bannerAds.visible(emptySet()).size, network.available, network.hasFailed("me-$i")) != AdFill.None) {
                    item(key = "banner-ad-$i") { BannerAd(Modifier.padding(horizontal = Sp.l), slot = i, screen = "me", vm = bannerVm) }
                }
            }
        }
        item {
            Column(Modifier.statusBarsPadding().padding(horizontal = Sp.l).padding(top = Sp.s), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Me"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
                DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp).clip(CircleShape).background(Dr.c.heroGradient), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Person, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(p.phone?.let { maskPhone(it) } ?: p.email?.let { maskEmail(it) } ?: tr("Guest"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                            Text(if (p.signedIn) tr("Signed in · {role}", "role" to (s.role ?: "consumer")) else tr("Browse freely. Sign in only to get codes."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                        }
                        if (p.signedIn) SecondaryButton(tr("Sign out"), vm::signOut, Modifier.height(44.dp)) else PrimaryButton(tr("Sign in"), { nav.push(Route.SignIn(null)) }, Modifier.height(44.dp))
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = Sp.l), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuickTile(Icons.Rounded.Notifications, tr("Alerts"), if (unread > 0) tr("{n} new", "n" to unread) else tr("All caught up"), Modifier.weight(1f)) { nav.push(Route.Alerts) }
                QuickTile(Icons.Rounded.Style, tr("Deal Deck"), tr("Swipe to save"), Modifier.weight(1f)) { nav.push(Route.Deck) }
            }
        }
        item {
            DrCard(Modifier.padding(horizontal = Sp.l).fillMaxWidth(), onClick = { nav.push(Route.Merchant) }, padding = PaddingValues(Sp.l)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Rounded.Storefront, Dr.c.violet, size = 46.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("Run a business?"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                        Text(tr("Post offers, track views and redeem codes."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint)
                }
            }
        }

        item { SettingsCard(tr("Location")) {
            SettingRow(tr("Use my location"), subtitle = when {
                locationOn -> tr("On. Distances are exact.")
                p.locationConsent == LocationConsent.Denied || s.locationPermission == LocationPermission.Denied -> tr("Off. We use the city centre.")
                else -> tr("Off until you choose.")
            }, icon = Icons.Rounded.MyLocation) { DrSwitch(locationOn) { if (it) locationDialog = true else vm.disableLocation() } }
            Divider()
            SettingRow(tr("City"), subtitle = s.city.name, icon = Icons.Rounded.LocationCity, onClick = { nav.push(Route.CityPicker) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
            Divider()
            Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Nearby radius"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 3, 5, 10).forEach { km -> DrChip("$km km", p.radiusKm == km, { vm.setRadius(km) }) } }
            }
        } }
        cardShown()

        item { SettingsCard(tr("Interests")) {
            Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Deals in these categories rank higher for you."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { c -> DrChip(tr(c.label), c in p.interests, { vm.toggleInterest(c) }, icon = categoryIcon(c)) }
                }
            }
        } }
        cardShown()

        item { SettingsCard(tr("My bank cards")) {
            Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Tick the banks you hold a card from. Their offers are marked “Your card”. The list stays on this device."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Banks.all.forEach { b -> DrChip(b, b in p.myBanks, { vm.toggleBank(b) }) }
                }
                SecondaryButton(tr("Browse card offers"), { nav.push(Route.CardOffers()) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.CreditCard)
            }
        } }
        cardShown()

        item { SettingsCard(tr("Notifications")) {
            SettingRow(tr("Price drops"), subtitle = tr("When something you watch gets cheaper"), icon = Icons.Rounded.TrendingDown) { DrSwitch(p.notifyPriceDrop, vm::setNotifyPriceDrop) }
            Divider()
            SettingRow(tr("New deals nearby"), subtitle = tr("Only strong deals, never spam"), icon = Icons.Rounded.NearMe) { DrSwitch(p.notifyNearby, vm::setNotifyNearby) }
            Divider()
            SettingRow(tr("Ending soon"), subtitle = tr("Reminders for deals you saved or watch"), icon = Icons.Rounded.Schedule) { DrSwitch(p.notifyExpiry, vm::setNotifyExpiry) }
            Divider()
            SettingRow(tr("Quiet hours"), subtitle = tr("No pushes 10 pm – 8 am (they wait in your inbox)"), icon = Icons.Rounded.DarkMode) { DrSwitch(p.quietHours, vm::setQuietHours) }
            Divider()
            SettingRow(tr("Daily digest"), subtitle = tr("One summary instead of individual pushes"), icon = Icons.Rounded.NotificationsActive) {
                DrSwitch(p.alertFrequency == AlertFrequency.DailyDigest) { vm.setFrequency(if (it) AlertFrequency.DailyDigest else AlertFrequency.Instant) }
            }
            Text(tr("We send at most 4 pushes a day."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint, modifier = Modifier.padding(horizontal = Sp.l).padding(bottom = Sp.m))
        } }
        cardShown()

        item { SettingsCard(tr("Appearance")) {
            Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Theme"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                Segmented(ThemeMode.entries, p.theme, { tr(it.name) }, vm::setTheme)
                Text(tr("Language"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                Segmented(AppLanguage.entries, p.language, { it.label }, vm::setLanguage)
                if (p.language == AppLanguage.Urdu) Text("اردو ترجمہ ابھی ابتدائی ہے اور نظرثانی کا منتظر ہے۔", style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            }
        } }
        cardShown()

        item { SettingsCard(tr("About & privacy")) {
            SettingRow(tr("How DealRadar works"), subtitle = tr("Ranking, verification and data sources"), icon = Icons.Rounded.Info, onClick = { nav.push(Route.About) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
            Divider()
            // Against a real backend the policy is a web page on the same site as the API (the demo build has no website).
            if (privacyUrl != null) {
                SettingRow(tr("Privacy policy"), subtitle = tr("Opens in your browser"), icon = Icons.Rounded.Shield, onClick = { uriHandler.openUri(privacyUrl) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                Divider()
            }
            SettingRow(tr("Delete my data"), subtitle = tr("Your account, and your saved deals, watchlist, codes and settings"), icon = Icons.Rounded.Delete, onClick = { deleteDialog = true }) {}
        } }
        cardShown()

        // The last strip, if there is one, comes right after the last card and before the team's corner.
        // Admin screens are listed only for a signed-in admin, in every build: nobody becomes an admin by tapping, only by signing in with an admin number.
        // The demo build adds its developer tools for everyone; they change nothing on any server.
        val isAdmin = s.role == "admin"
        if (demoMode || isAdmin) item { SettingsCard(if (isAdmin) tr("DealRadar team") else tr("Demo tools")) {
            if (demoMode) {
                SettingRow(tr("Developer tools"), subtitle = tr("Go offline, move the clock, simulate price changes"), icon = Icons.Rounded.Build, onClick = { nav.push(Route.DevTools) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                if (isAdmin) Divider()
            }
            if (isAdmin) {
                SettingRow(tr("Admin review queue"), subtitle = tr("Approve or reject submitted offers"), icon = Icons.Rounded.AdminPanelSettings, onClick = { nav.push(Route.AdminQueue) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                Divider()
                SettingRow(tr("Merchants"), subtitle = tr("Add, edit, suspend or delete merchants and their branches"), icon = Icons.Rounded.Storefront, onClick = { nav.push(Route.AdminMerchants) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                Divider()
                SettingRow(tr("Products"), subtitle = tr("Add and edit products, and update what sellers charge"), icon = Icons.Rounded.Inventory2, onClick = { nav.push(Route.AdminProducts) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                Divider()
                SettingRow(tr("Ad revenue"), subtitle = if (demoMode) tr("Money earned from boosted offers") else tr("Money earned from boosted offers, and recording payments"), icon = Icons.Rounded.Campaign, onClick = { nav.push(Route.AdminRevenue) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
                Divider()
                SettingRow(tr("Activity log"), subtitle = tr("Who changed what, and when"), icon = Icons.Rounded.History, onClick = { nav.push(Route.AdminAudit) }) { Icon(Icons.Rounded.ChevronRight, null, tint = Dr.c.textFaint) }
            }
        } }
    }

    if (locationDialog) AlertDialog(
        onDismissRequest = { locationDialog = false }, containerColor = Dr.c.surface,
        icon = { Icon(Icons.Rounded.MyLocation, null, tint = Dr.c.accent) },
        title = { Text(tr("Use your location?"), color = Dr.c.text) },
        text = { Text(tr("DealRadar uses it to show exact distances and what's near you. It stays on this device and you can turn it off any time. Without it we use the city centre."), color = Dr.c.textDim) },
        confirmButton = { TextButton({ locationDialog = false; vm.enableLocation() }) { Text(tr("Allow"), color = Dr.c.accent) } },
        dismissButton = { TextButton({ locationDialog = false }) { Text(tr("Not now"), color = Dr.c.textDim) } },
    )
    if (deleteDialog) AlertDialog(
        onDismissRequest = { deleteDialog = false }, containerColor = Dr.c.surface,
        title = { Text(tr("Delete your data?"), color = Dr.c.text) },
        text = { Text(
            if (s.role == null) tr("This removes your saved deals, watchlist, codes, alerts and settings from this device and signs you out. It can't be undone.")
            else if (s.role == "merchant") tr("This deletes your account on our servers and everything on this device. Your business stays on DealRadar but is suspended, because it will have no sign-in email: contact DealRadar to hand it to someone else. It can't be undone.")
            else tr("This deletes your account on our servers (your codes and reports) and your saved deals, watchlist, alerts and settings on this device. Codes you already used at a shop stay in the shop's records without your name. It can't be undone."),
            color = Dr.c.textDim,
        ) },
        confirmButton = { TextButton({ deleteDialog = false; vm.deleteAccount { nav.resetTo(com.dealradar.presentation.Tab.Home); nav.push(Route.Onboarding) } }) { Text(tr("Delete"), color = Dr.c.hot) } },
        dismissButton = { TextButton({ deleteDialog = false }) { Text(tr("Cancel"), color = Dr.c.textDim) } },
    )
}

private fun maskPhone(p: String): String { val d = p.filter(Char::isDigit); return if (d.length >= 4) "+92 ••• ••• " + d.takeLast(4) else p }

/** "freed@gmail.com" -> "f••••@gmail.com": enough to recognise your own account on a shared screen. */
private fun maskEmail(e: String): String {
    val at = e.indexOf('@')
    return if (at <= 0) "••••" else e.first() + "••••" + e.substring(at)
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Sp.l), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = Dr.c.textDim, modifier = Modifier.padding(start = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Dr.c.surface).border(1.dp, Dr.c.border, RoundedCornerShape(24.dp))) { content() }
    }
}

@Composable
private fun QuickTile(icon: ImageVector, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    DrCard(modifier, onClick = onClick, padding = PaddingValues(Sp.l)) {
        IconBubble(icon)
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
    }
}
