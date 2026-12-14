package com.dealradar.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dealradar.data.repo.SavedRepository
import com.dealradar.data.repo.UiMessage
import com.dealradar.presentation.AppViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.presentation.Tab
import com.dealradar.ui.common.PlatformBackHandler
import com.dealradar.ui.common.LocalKoin
import com.dealradar.ui.common.LocalMyBanks
import com.dealradar.ui.common.bounceClick
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.LanguageProvider
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.screens.AboutScreen
import com.dealradar.ui.screens.AdminQueueScreen
import com.dealradar.ui.screens.AdminRevenueScreen
import com.dealradar.ui.screens.AdminAuditScreen
import com.dealradar.ui.screens.CardOffersScreen
import com.dealradar.ui.screens.AdminMerchantsScreen
import com.dealradar.ui.screens.AdminEditProductScreen
import com.dealradar.ui.screens.AdminMerchantDetailScreen
import com.dealradar.ui.screens.AdminNewMerchantScreen
import com.dealradar.ui.screens.AdminNewProductScreen
import com.dealradar.ui.screens.AdminProductsScreen
import com.dealradar.ui.screens.AlertsScreen
import com.dealradar.ui.screens.BoostScreen
import com.dealradar.ui.screens.CityPickerScreen
import com.dealradar.ui.screens.CompareScreen
import com.dealradar.ui.screens.DeckScreen
import com.dealradar.ui.screens.DevToolsScreen
import com.dealradar.ui.screens.ExploreScreen
import com.dealradar.ui.screens.HomeScreen
import com.dealradar.ui.screens.MeScreen
import com.dealradar.ui.screens.MerchantEditorScreen
import com.dealradar.ui.screens.MerchantRedeemScreen
import com.dealradar.ui.screens.MerchantScreen
import com.dealradar.ui.screens.OfferDetailScreen
import com.dealradar.ui.screens.OnboardingScreen
import com.dealradar.ui.screens.PassScreen
import com.dealradar.ui.screens.RadarScreen
import com.dealradar.ui.screens.SavedScreen
import com.dealradar.ui.screens.SignInScreen
import com.dealradar.ui.screens.WalletScreen
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.DealRadarTheme
import kotlinx.coroutines.delay
import org.koin.core.Koin

/** Entry point shared by Android, iOS and desktop. Start Koin with `appModules(...)` first and pass it in. */
@Composable
fun DealRadarApp(koin: Koin) {
    CompositionLocalProvider(LocalKoin provides koin) { AppRoot() }
}

@Composable
private fun AppRoot() {
    val vm = koinVm<AppViewModel>()
    val s by vm.state.collectAsState()
    DealRadarTheme(s.prefs.theme) {
        LanguageProvider(s.prefs.language) {
            CompositionLocalProvider(LocalMyBanks provides s.prefs.myBanks) {
                Box(Modifier.fillMaxSize().background(Dr.c.bg)) {
                    Shell(unread = s.unreadAlerts)
                    ToastHost(vm)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Navigation host
// ------------------------------------------------------------------------------------------------------------------

@Composable
private fun Shell(unread: Int) {
    val nav = koinGet<Navigator>()
    val tab by nav.tab.collectAsState()
    val stack by nav.stack.collectAsState()

    PlatformBackHandler(enabled = stack.isNotEmpty() || tab != Tab.Home) { nav.back() }

    Box(Modifier.fillMaxSize()) {
        // Tabs live underneath; routes slide over them so the tab keeps its place.
        Box(Modifier.fillMaxSize()) {
            Crossfade(tab, animationSpec = tween(180), label = "tab") { t ->
                when (t) {
                    Tab.Home -> HomeScreen()
                    Tab.Explore -> ExploreScreen()
                    Tab.Radar -> RadarScreen()
                    Tab.Saved -> SavedScreen()
                    Tab.Me -> MeScreen()
                }
            }
            FloatingNav(tab, unread, Modifier.align(Alignment.BottomCenter)) { nav.selectTab(it) }
        }

        AnimatedContent(
            targetState = stack,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (targetState.size >= initialState.size) (slideInHorizontally(tween(280)) { it / 3 } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
                else fadeIn(tween(120)) togetherWith (slideOutHorizontally(tween(240)) { it / 3 } + fadeOut(tween(200)))
            },
            label = "routes",
        ) { st ->
            val route = st.lastOrNull()
            if (route != null) Box(Modifier.fillMaxSize().background(Dr.c.bg)) {
                RouteContent(route)
                if (route != Route.Onboarding) EdgeSwipeBack { nav.back() }
            }
        }
    }
}

@Composable
private fun RouteContent(route: Route) {
    val nav = koinGet<Navigator>()
    when (route) {
        Route.Onboarding -> OnboardingScreen()
        is Route.OfferDetail -> OfferDetailScreen(route.offerId)
        is Route.Compare -> CompareScreen(route.productId, route.variantId)
        is Route.Search -> ExploreScreen(route.query, route.category, route.cardsOnly, onBack = { nav.back() })
        Route.Alerts -> AlertsScreen()
        Route.Deck -> DeckScreen()
        is Route.Pass -> PassScreen(route.redemptionId)
        is Route.SignIn -> SignInScreen(route.reason)
        Route.CityPicker -> CityPickerScreen()
        Route.DevTools -> DevToolsScreen()
        Route.About -> AboutScreen()
        Route.Merchant -> MerchantScreen()
        is Route.MerchantEditor -> MerchantEditorScreen(route.offerId, route.forMerchantId)
        Route.MerchantRedeem -> MerchantRedeemScreen()
        Route.AdminQueue -> AdminQueueScreen()
        is Route.Boost -> BoostScreen(route.offerId)
        is Route.Wallet -> WalletScreen(route.suggestedRupees)
        Route.AdminRevenue -> AdminRevenueScreen()
        Route.AdminMerchants -> AdminMerchantsScreen()
        Route.AdminNewMerchant -> AdminNewMerchantScreen()
        Route.AdminProducts -> AdminProductsScreen()
        Route.AdminAudit -> AdminAuditScreen()
        is Route.CardOffers -> CardOffersScreen(route.merchantId)
        Route.AdminNewProduct -> AdminNewProductScreen()
        is Route.AdminMerchantDetail -> AdminMerchantDetailScreen(route.merchantId)
        is Route.AdminProductEdit -> AdminEditProductScreen(route.productId)
    }
}

/** iOS has no system back button: a swipe in from the left edge does it. Harmless elsewhere (Android's own gesture wins). */
@Composable
private fun EdgeSwipeBack(onBack: () -> Unit) {
    Box(
        Modifier.fillMaxHeight().width(16.dp).pointerInput(Unit) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (total > 72.dp.toPx()) onBack() },
                onDragCancel = { total = 0f },
            ) { _, dx -> total += dx }
        },
    )
}

// ------------------------------------------------------------------------------------------------------------------
// Floating pill navigation
// ------------------------------------------------------------------------------------------------------------------

private data class TabSpec(val tab: Tab, val icon: ImageVector)

private val TABS = listOf(
    TabSpec(Tab.Home, Icons.Rounded.Home), TabSpec(Tab.Explore, Icons.Rounded.Explore), TabSpec(Tab.Radar, Icons.Rounded.Radar),
    TabSpec(Tab.Saved, Icons.Rounded.Favorite), TabSpec(Tab.Me, Icons.Rounded.Person),
)

@Composable
private fun tabLabel(t: Tab) = when (t) { Tab.Home -> tr("Home"); Tab.Explore -> tr("Explore"); Tab.Radar -> tr("Radar"); Tab.Saved -> tr("Saved"); Tab.Me -> tr("Me") }

@Composable
private fun FloatingNav(selected: Tab, unread: Int, modifier: Modifier, onSelect: (Tab) -> Unit) {
    Box(modifier.navigationBarsPadding().padding(bottom = 14.dp, start = 16.dp, end = 16.dp)) {
        Row(
            Modifier.shadow(20.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(CircleShape).background(Dr.c.surface.copy(alpha = 0.96f)).border(1.dp, Dr.c.border, CircleShape)
                .padding(6.dp).animateContentSize(tween(220)),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEach { spec ->
                val on = spec.tab == selected
                val label = tabLabel(spec.tab)
                Row(
                    Modifier.height(48.dp).clip(CircleShape)
                        .background(if (on) Dr.c.accent else Color.Transparent)
                        .bounceClick(role = Role.Tab) { onSelect(spec.tab) }
                        .semantics { contentDescription = label }
                        .padding(horizontal = if (on) 18.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Icon(spec.icon, null, tint = if (on) Dr.c.onAccent else Dr.c.textDim, modifier = Modifier.size(24.dp))
                        if (spec.tab == Tab.Me && unread > 0) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(Dr.c.hot).border(1.5.dp, Dr.c.surface, CircleShape))
                    }
                    AnimatedVisibility(on) {
                        Text(label, color = Dr.c.onAccent, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Toasts
// ------------------------------------------------------------------------------------------------------------------

@Composable
private fun ToastHost(vm: AppViewModel) {
    val nav = koinGet<Navigator>()
    val saved = koinGet<SavedRepository>()
    var current by remember { mutableStateOf<UiMessage?>(null) }
    var last by remember { mutableStateOf<UiMessage?>(null) }   // keeps the text on screen while the exit animation plays
    var serial by remember { mutableStateOf(0) }

    LaunchedEffect(vm) { vm.bus.messages.collect { current = it; last = it; serial++ } }
    LaunchedEffect(serial) { if (current != null) { delay(if (current?.actionId != null) 5000 else 3200); current = null } }

    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(current != null, enter = slideInVertically(tween(260)) { -it } + fadeIn(), exit = slideOutVertically(tween(200)) { -it } + fadeOut()) {
            val m = current ?: last ?: return@AnimatedVisibility
            val (icon, tint) = when (m.kind) {
                UiMessage.Kind.Success -> Icons.Rounded.CheckCircle to Dr.c.accent
                UiMessage.Kind.Error -> Icons.Rounded.ErrorOutline to Dr.c.hot
                UiMessage.Kind.Info -> Icons.Rounded.Info to Dr.c.info
            }
            Row(
                Modifier.fillMaxWidth().widthIn(max = 520.dp).shadow(16.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(Dr.c.surfaceHigh)
                    .border(1.dp, Dr.c.border, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
                Text(tr(m.text), color = Dr.c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 3)
                if (m.actionLabel != null && m.actionId != null) Text(
                    tr(m.actionLabel!!), color = Dr.c.accent, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).bounceClick(role = Role.Button) {
                        when (m.actionId) { "alerts" -> nav.push(Route.Alerts); "undo-save" -> saved.undoLastRemoval() }
                        current = null
                    }.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

