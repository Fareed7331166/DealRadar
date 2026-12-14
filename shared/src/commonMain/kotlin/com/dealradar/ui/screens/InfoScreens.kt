package com.dealradar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.City
import com.dealradar.data.remote.AppMode
import com.dealradar.presentation.DevToolsViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.SettingsViewModel
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrSwitch
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.SettingRow
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.ads.rememberNetworkAds
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp

@Composable
fun CityPickerScreen() {
    val vm = koinVm<SettingsViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("City"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("DealRadar launches city by city so offers can be verified locally."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
            Cities.all.forEach { c -> CityRow(c, c.id == s.city.id, c.id in s.prefs.waitlistCities) { if (vm.selectCity(c)) nav.back() } }
        }
    }
}

@Composable
private fun CityRow(c: City, selected: Boolean, waitlisted: Boolean, onClick: () -> Unit) {
    DrCard(Modifier.fillMaxWidth(), onClick = onClick, border = if (selected) Dr.c.accent else Dr.c.border, padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                Text(if (c.launched) tr("Live now") else tr("Coming soon"), style = MaterialTheme.typography.bodySmall, color = if (c.launched) Dr.c.accent else Dr.c.textDim)
            }
            when {
                selected -> Pill(tr("Current"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
                !c.launched && waitlisted -> Pill(tr("On the waitlist"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
                !c.launched -> Pill(tr("Notify me"), fg = Dr.c.text, bg = Dr.c.surfaceHigh)
            }
        }
    }
}

@Composable
fun DevToolsScreen() {
    val vm = koinVm<DevToolsViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Developer tools"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Banner(tr("These controls drive the built-in mock server so every state of the app can be demonstrated. They don't exist in a production build."), tone = Tone.Info)

            DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                SettingRow(tr("Go offline"), subtitle = tr("Every request fails; the app falls back to its cache"), icon = Icons.Rounded.CloudOff) { DrSwitch(s.offline, vm::setOffline) }
            }
            DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { IconBubble(Icons.Rounded.FastForward); Spacer(Modifier.width(12.dp))
                        Column { Text(tr("Move the server clock"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text); Text(tr("Offers expire, alerts fire, caches go stale"), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) } }
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 3, 12, 24, 72).forEach { h -> DrChip(if (h == 0) tr("Now") else "+${h}h", s.skewHours == h, { vm.skewHours(h) }) }
                    }
                }
            }
            DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { IconBubble(Icons.Rounded.ShowChart); Spacer(Modifier.width(12.dp))
                        Column { Text(tr("Simulate the market"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text); Text(tr("Prices move; a flash deal may appear. Watchlist alerts follow."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) } }
                    PrimaryButton(tr("Tick the market"), vm::marketTick, Modifier.fillMaxWidth(), loading = s.busy)
                }
            }
            DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(tr("Replay onboarding"), { vm.replayOnboarding() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Replay)
                    SecondaryButton(tr("Wipe local data"), vm::resetEverything, Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete, tint = Dr.c.hot)
                }
            }
            if (s.log.isNotEmpty()) DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { androidx.compose.material3.Icon(Icons.Rounded.History, null, tint = Dr.c.textDim); Spacer(Modifier.width(8.dp)); Text(tr("Recent"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text) }
                    s.log.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
                }
            }
        }
    }
}

@Composable
fun AboutScreen() {
    val nav = koinGet<Navigator>()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("How DealRadar works"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Fact(Icons.Rounded.Radar, tr("The Radar Score"), tr("Every deal gets a 0–100 score you can inspect. It adds up five visible parts: how deep the discount is (up to 40 points), how well it is verified (20), how fresh it is (20), how close it is (15) and how many people saved it (5). Tap the score on any deal to see the parts. Sponsored placements never change the score."))
            Fact(Icons.Rounded.Verified, tr("Honest discounts"), tr("A big '% off' is only shown when it can be worked out from a stated original price. Merchants must give that price for discounts of 50% or more, and a person reviews every merchant offer before it goes live. Countdowns show real end times, never invented urgency."))
            Fact(Icons.Rounded.ShowChart, tr("Price history and 'Good time to buy'"), tr("We say 'Not enough history' until an item has at least a week of price points spread over two weeks. Then we compare today's price with the range we've seen. It's guidance, not a promise."))
            Fact(Icons.Rounded.CheckCircle, tr("Where offers come from"), tr("Each offer shows its source: submitted by the merchant, a partner price feed, an affiliate listing, copied from a public web page (always marked unverified), or checked by our team, plus when it was last checked. Merchant-submitted offers are reviewed by a person before they go live. Anyone can report an offer that's wrong."))
            Fact(Icons.Rounded.Campaign, tr("Ads"), tr("Merchants can pay to promote a live offer. These appear in their own spots (cards on Home and in search, and a strip on most other screens), marked “Ad”, with the name of the merchant who paid. Ads never change how other deals are ranked, and they never change a Radar Score. To choose them we use only your city, the words you search and the categories you filter by, plus a random number made for this install that limits how often you see the same ad. We don't use your name, contacts, browsing history or precise location. Tap ⋮ on an ad to see why you're seeing it or to hide it."))
            // Only on a build that actually has Google's ad software: the privacy policy says the same (server setting ADMOB_ENABLED).
            if (rememberNetworkAds().available) Fact(Icons.Rounded.Campaign, tr("Ads from Google"), tr("The app may show ads from Google AdMob, marked “Ad”, in its ad spots on most screens. Google's ad software runs on your phone and can collect device information such as your network address and, on Android, your advertising ID. We ask for non-personalised ads, so they aren't tailored to your interests. We never receive that information; the privacy policy has the details."))
            Fact(Icons.Rounded.Visibility, tr("Comparing products"), tr("We only match listings we're confident are the same product and variant. Totals include delivery, so the cheapest sticker price isn't always the cheapest buy."))
            Fact(Icons.Rounded.Shield, tr("Your privacy"), tr("Location is optional and stays on your device. You can browse without an account. Everything the app stores about you can be deleted from Me → Delete my data."))
            if (koinGet<AppMode>().demo) Fact(Icons.Rounded.Storage, tr("About this build"), tr("This is a demonstration build running against a built-in mock server with sample Lahore data. No real merchants, prices or SMS messages are involved."))
            else Fact(Icons.Rounded.Storage, tr("Your account"), if (koinGet<com.dealradar.data.repo.AuthRepository>().socialProviders.isEmpty())
                tr("You sign in with your mobile number: we text you a one-time code. Your number is used to recognise you and to keep your redemption codes yours.")
            else tr("You sign in with a one-time code we text to your mobile number, or with your Google or Apple account. Your number or email address is used to recognise you and to keep your redemption codes yours. A number and a Google or Apple account are separate accounts."))
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, title: String, body: String) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Row(verticalAlignment = Alignment.Top) {
            IconBubble(icon); Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
            }
        }
    }
}
