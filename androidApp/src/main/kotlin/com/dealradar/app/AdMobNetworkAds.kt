package com.dealradar.app

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dealradar.ui.ads.NetworkAds
import com.dealradar.ui.ads.NetworkBannerSize
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

/**
 * Google AdMob banners for the ad positions no merchant bought.
 *
 * UNVERIFIED: written without an Android SDK and without access to Google Maven, so it has never been compiled or run. Open the project in
 * Android Studio, sync, and expect small fixes. Compose's `AndroidView` comes from `androidx.compose.ui:ui`, which `activity-compose` brings
 * in; if Android Studio cannot resolve it, add `implementation("androidx.compose.ui:ui")` with the version it suggests.
 *
 * One [AdView] is kept per slot, so scrolling a list does not reload (and re-bill the network for) a banner each time it returns to view.
 * Requests ask for NON-personalised ads (`npa=1`), in line with the app's promise not to profile shoppers. That earns less than personalised
 * ads. In the EEA, UK and Switzerland Google also requires a consent message (its UMP SDK): see docs/MONETIZATION.md section 8.
 *
 * [unitId] blank means no network: [available] is false and nothing is drawn.
 */
class AdMobNetworkAds(private val unitId: String) : NetworkAds {
    override val available: Boolean get() = unitId.isNotBlank()

    private val views = HashMap<String, AdView>()

    /** Slots the network could not fill (no fill, error). Compose-observable, so the labelled frame collapses instead of staying empty. */
    private val failed = mutableStateMapOf<String, Boolean>()

    override fun hasFailed(slot: String): Boolean = failed[slot] == true

    @Composable
    override fun Banner(slot: String, size: NetworkBannerSize, modifier: Modifier) {
        val adSize = when (size) { NetworkBannerSize.Compact -> AdSize.BANNER; NetworkBannerSize.Card -> AdSize.LARGE_BANNER } // 320x50, 320x100
        AndroidView(
            factory = { context -> viewFor(context, slot, adSize) },
            modifier = modifier.size(adSize.width.dp, adSize.height.dp),
            onRelease = { view -> detach(view) },
        )
    }

    private fun viewFor(context: Context, slot: String, adSize: AdSize): AdView {
        val existing = views[slot]
        if (existing != null) { detach(existing); return existing } // a view can have only one parent at a time
        return AdView(context).apply {
            setAdSize(adSize)
            adUnitId = unitId
            adListener = object : AdListener() {
                override fun onAdLoaded() { failed[slot] = false }
                override fun onAdFailedToLoad(error: LoadAdError) { failed[slot] = true }
            }
            views[slot] = this
            loadAd(
                AdRequest.Builder()
                    .addNetworkExtrasBundle(AdMobAdapter::class.java, Bundle().apply { putString("npa", "1") })
                    .build(),
            )
        }
    }

    private fun detach(view: AdView) { (view.parent as? ViewGroup)?.removeView(view) }

    /** Call from the Activity's onDestroy: banners hold the Activity as their context, so they must not outlive it. */
    fun release() {
        views.values.forEach { it.destroy() }
        views.clear()
        failed.clear()
    }
}
