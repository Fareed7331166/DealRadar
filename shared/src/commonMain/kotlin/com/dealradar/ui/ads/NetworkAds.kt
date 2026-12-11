package com.dealradar.ui.ads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dealradar.ui.common.LocalKoin
import com.dealradar.ui.common.Pill
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr

/**
 * The two banner shapes a network can draw. Card is 320x100 and is what every ad position in the app uses (Home's sections, the strips on
 * every other page, and search results), so all pages look alike. Compact is 320x50 and is not used at the moment.
 */
enum class NetworkBannerSize { Compact, Card }

/**
 * An ad network (Google AdMob) that fills ad positions no merchant bought. The app draws and labels the position; the platform
 * supplies the banner itself.
 *
 * On Home's cards and in search results merchant ads come first (`AdPolicy.fill`); on every other page's strips the network banner comes first and a
 * merchant ad is the fallback (`AdPolicy.stripFill`). A build with no network leaves [available] false, so nothing is drawn.
 *
 * UNVERIFIED: the Android and iOS implementations (androidApp's `AdMobNetworkAds`, iosApp's `AdMobBannerBridge`) cannot be compiled
 * in the environment this was written in.
 */
interface NetworkAds {
    /** True only when this build has a working network and an ad unit. Gates every network position. */
    val available: Boolean

    /**
     * True once the network has reported it has nothing for [slot] (no fill, or an error). The labelled frame is then not drawn, so no
     * empty "Ad" label is left behind. Read inside composition, so a platform that backs it with Compose state redraws on a change.
     */
    fun hasFailed(slot: String): Boolean = false

    /**
     * Draws one banner. [slot] identifies the position on the screen ("home-2", "offer-1"): the platform keeps one loaded banner per
     * slot so scrolling a list does not reload it every time it comes back into view.
     */
    @Composable
    fun Banner(slot: String, size: NetworkBannerSize, modifier: Modifier)
}

/** The default: no network. The demo, the desktop build, and any build without an AdMob ad unit use this. */
object NoNetworkAds : NetworkAds {
    override val available: Boolean = false

    @Composable
    override fun Banner(slot: String, size: NetworkBannerSize, modifier: Modifier) {}
}

/** The network this build was given (a Koin override from the platform entry point), or [NoNetworkAds]. */
@Composable
fun rememberNetworkAds(): NetworkAds = LocalKoin.current.let { koin -> remember(koin) { koin.getOrNull<NetworkAds>() ?: NoNetworkAds } }

/**
 * A network banner with the app's own "Ad" label above it, so it can never be mistaken for a deal, and clear space around it so it
 * is not tapped by accident (an ad network's policies require both). Draws nothing when the network is unavailable.
 */
@Composable
fun NetworkAdSlot(slot: String, size: NetworkBannerSize, modifier: Modifier = Modifier) {
    val network = rememberNetworkAds()
    if (!network.available || network.hasFailed(slot)) return
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Pill(tr("Ad"), icon = Icons.Rounded.Campaign, bg = Dr.c.textDim.copy(alpha = 0.14f), fg = Dr.c.textDim, bold = true)
        network.Banner(slot, size, Modifier)
    }
}
