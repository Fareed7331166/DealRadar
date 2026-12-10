package com.dealradar

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import com.dealradar.ui.ads.NetworkAds
import com.dealradar.ui.ads.NetworkBannerSize
import platform.UIKit.UIView

// UNVERIFIED: Apple targets cannot be compiled on Linux, and UIKitView's exact signature in Compose Multiplatform 1.8.2 was not checked.

/** What the Swift side tells Kotlin about each banner it loads. Both are called on the main thread. */
interface IosBannerEvents {
    fun loaded(slot: String)
    fun failed(slot: String)
}

/**
 * What the Swift side of the iOS app implements with the Google Mobile Ads SDK (iosApp/iosApp/AdMobBannerBridge.swift).
 * Plain callbacks and plain types, because Swift can't reliably implement Kotlin's suspend functions or generic function types.
 */
interface IosBannerBridge {
    /** Called once, before any banner is requested: where to report each banner's result. */
    fun attach(events: IosBannerEvents)

    /**
     * The banner view for [slot] (Swift keeps one per slot, loaded once, so scrolling a list doesn't reload it). [compact] is the
     * 320x50 strip, otherwise the 320x100 block. The view must not still have a parent when it is returned.
     */
    fun banner(slot: String, compact: Boolean): UIView

    /** Drop every banner (app going away, or memory pressure). */
    fun release()
}

/** An ad network backed by the Swift bridge. Created only when the build has an AdMob banner unit, so it is always [available]. */
internal class IosNetworkAds(private val bridge: IosBannerBridge) : NetworkAds {
    override val available: Boolean = true

    /** Slots the network could not fill. Compose-observable, so the labelled frame collapses instead of staying empty. */
    private val failed = mutableStateMapOf<String, Boolean>()

    init {
        bridge.attach(object : IosBannerEvents {
            override fun loaded(slot: String) { failed[slot] = false }
            override fun failed(slot: String) { failed[slot] = true }
        })
    }

    override fun hasFailed(slot: String): Boolean = failed[slot] == true

    @Composable
    override fun Banner(slot: String, size: NetworkBannerSize, modifier: Modifier) {
        val compact = size == NetworkBannerSize.Compact
        UIKitView(
            factory = { bridge.banner(slot, compact) },
            modifier = modifier.size(320.dp, if (compact) 50.dp else 100.dp),
        )
    }
}
