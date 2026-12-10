package com.dealradar

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.di.createAppKoin
import com.dealradar.domain.model.AppLanguage
import com.dealradar.domain.model.ThemeMode
import com.dealradar.platform.DevClock
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.presentation.Tab
import com.dealradar.ui.DealRadarApp
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.koin.dsl.module
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the real app (real Compose, real view-models, in-memory mock server) offscreen and writes PNGs.
 * It proves the UI composes and lays out without exceptions on the desktop target and gives a visual record;
 * it does not prove Android/iOS behaviour.
 *
 * NOT YET EXECUTED: it was written in a sandbox that could not resolve Compose's desktop runtime dependencies
 * (androidx.collection / androidx.arch.core live on Google Maven only), so it has only been compiled, never run.
 * Expect to tune the settle times on first run.
 */
@OptIn(ExperimentalComposeUiApi::class)
class RenderSmokeTest {
    private val outDir = File(System.getProperty("dealradar.shots") ?: "build/shots").also { it.mkdirs() }

    private fun shot(scene: ImageComposeScene, name: String, settleMs: Long = 1200) {
        val start = System.nanoTime()
        var img: Image? = null
        while ((System.nanoTime() - start) / 1_000_000 < settleMs) {
            img = scene.render(System.nanoTime() - start)
            Thread.sleep(30)
        }
        val bytes = img!!.encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(outDir, "$name.png").writeBytes(bytes)
        // not a blank frame: a PNG of a flat colour is tiny
        assertTrue(bytes.size > 6_000, "$name rendered an (almost) empty frame: ${bytes.size} bytes")
        println("rendered $name (${bytes.size / 1024} KB)")
    }

    @Test
    fun rendersEveryScreen() {
        // Opt-in: ./gradlew :shared:desktopTest -Pdealradar.render=true   (writes PNGs to shared/build/shots)
        org.junit.Assume.assumeTrue("render smoke test is opt-in (-Pdealradar.render=true)", System.getProperty("dealradar.render") == "true")
        // The app's demo has no admin account. To photograph the admin screens, this test (and only this test) gives its own demo server one.
        val adminPhone = "+92 300 0000000"
        val koin = createAppKoin(listOf(module {
            single { MockBackend(clock = { get<DevClock>().now() }, config = EngineConfig(demoAdminPhones = setOf("923000000000"))) }
        }))
        val nav = koin.get<Navigator>()
        val prefs = koin.get<PrefsRepository>()
        prefs.update { it.copy(theme = ThemeMode.Dark) }
        val scene = ImageComposeScene(824, 1720, Density(2f)) { DealRadarApp(koin) }
        try {
            shot(scene, "00-onboarding-welcome", 900)
            nav.finishOnboarding()
            prefs.update { it.copy(onboardingDone = true) }

            // wait for the first sync (mock server latency) before looking at data screens
            val catalog = koin.get<CatalogRepository>()
            val t0 = System.nanoTime()
            while (catalog.catalog.value.offers.isEmpty() && (System.nanoTime() - t0) < 20_000_000_000) { scene.render(System.nanoTime() - t0); Thread.sleep(50) }
            assertTrue(catalog.catalog.value.offers.isNotEmpty(), "catalogue never loaded")

            shot(scene, "01-home", 2200)
            nav.selectTab(Tab.Explore); shot(scene, "02-explore")
            nav.selectTab(Tab.Radar); shot(scene, "03-radar", 1800)
            nav.selectTab(Tab.Saved); shot(scene, "04-saved")
            nav.selectTab(Tab.Me); shot(scene, "05-me")
            nav.selectTab(Tab.Home)

            val offer = catalog.catalog.value.offers.first()
            nav.push(Route.OfferDetail(offer.id)); shot(scene, "06-offer-detail", 1800); nav.back()
            catalog.catalog.value.products.firstOrNull()?.let { nav.push(Route.Compare(it.id)); shot(scene, "07-compare", 1800); nav.back() }
            nav.push(Route.Deck); shot(scene, "08-deck"); nav.back()
            nav.push(Route.Alerts); shot(scene, "09-alerts"); nav.back()
            nav.push(Route.SignIn(null)); shot(scene, "10-signin"); nav.back()
            nav.push(Route.CityPicker); shot(scene, "11-city"); nav.back()
            nav.push(Route.About); shot(scene, "12-about"); nav.back()
            nav.push(Route.DevTools); shot(scene, "13-devtools"); nav.back()

            val merchants = koin.get<MerchantRepository>()
            runBlocking { merchants.signInDemoMerchant() }
            nav.push(Route.Merchant); shot(scene, "14-merchant", 2000)
            nav.push(Route.MerchantEditor(null)); shot(scene, "15-editor"); nav.back()
            nav.push(Route.MerchantRedeem); shot(scene, "16-redeem"); nav.back()
            // ads: the boost form (first live offer without a running boost), the ad balance, and a search page that carries ad slots
            val boostable = runBlocking { val running = merchants.campaigns().filter { it.state != com.dealradar.domain.model.CampaignState.Ended }.map { it.offerId }.toSet(); merchants.offers().firstOrNull { it.state == com.dealradar.domain.model.OfferState.Active && it.id !in running } }
            boostable?.let { nav.push(Route.Boost(it.id)); shot(scene, "16a-boost", 1800); nav.back() }
            nav.push(Route.Wallet()); shot(scene, "16b-ad-balance", 1800); nav.back()
            nav.back()
            nav.push(Route.Search("", null)); shot(scene, "16c-search-with-ads", 2200); nav.back()
            runBlocking { val auth = koin.get<AuthRepository>(); auth.requestOtp(adminPhone); auth.verify(adminPhone, MockBackend.DEMO_OTP) }
            nav.push(Route.AdminQueue); shot(scene, "17-admin", 2000); nav.back()
            runBlocking { merchants.simulateAdTraffic() }
            nav.push(Route.AdminRevenue); shot(scene, "17a-admin-revenue", 2000); nav.back()

            prefs.update { it.copy(language = AppLanguage.Urdu) }
            shot(scene, "18-home-urdu", 1500)
            prefs.update { it.copy(language = AppLanguage.English, theme = ThemeMode.Light) }
            shot(scene, "19-home-light", 1500)
        } finally { scene.close() }
    }
}
