package com.dealradar

import com.dealradar.domain.logic.BuyVerdict
import com.dealradar.domain.logic.Nearby
import com.dealradar.domain.logic.PriceInsights
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PriceObservation
import com.dealradar.presentation.MerchantRedeemViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import com.dealradar.presentation.Tab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class InsightTests {
    private fun history(vararg rupees: Long) = rupees.mapIndexed { i, r -> PriceObservation("v", NOW - (rupees.size - i).days, Money.rupees(r)) }

    @Test fun tooLittleHistoryNeverGivesAVerdict() {
        val i = PriceInsights.analyse(history(100, 100, 100), Money.rupees(80))!!
        assertEquals(BuyVerdict.NotEnoughData, i.verdict)
        assertNull(PriceInsights.analyse(emptyList(), Money.rupees(80)))
        assertNull(PriceInsights.analyse(history(100), null))
    }

    @Test fun cheaperThanUsualIsAGoodTime() {
        val h = history(100, 102, 98, 101, 100, 99, 103, 100, 101, 100, 99, 102, 100, 101, 100)
        val i = PriceInsights.analyse(h, Money.rupees(90))!!
        assertEquals(BuyVerdict.GoodTime, i.verdict)
        assertTrue(i.vsAveragePercent < 0)
        assertEquals(Money.rupees(90), i.lowest, "today's price counts as part of the range")
        assertEquals(Money.rupees(85), i.suggestedTarget, "today is already the lowest seen, so the alert asks for 5% less")
        val dipped = PriceInsights.analyse(history(100, 100, 90, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100), Money.rupees(95))!!
        assertEquals(Money.rupees(90), dipped.suggestedTarget, "never below the lowest price seen before today")
    }

    @Test fun pricierThanUsualAndTypical() {
        val h = history(100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100)
        assertEquals(BuyVerdict.PricierThanUsual, PriceInsights.analyse(h, Money.rupees(112))!!.verdict)
        assertEquals(BuyVerdict.Typical, PriceInsights.analyse(h, Money.rupees(101))!!.verdict)
    }

    @Test fun phoneNumbersAreNormalised() {
        assertEquals("+923001234567", com.dealradar.domain.logic.PhoneNumbers.normalizePk("0300 1234567"))
        assertEquals("+923001234567", com.dealradar.domain.logic.PhoneNumbers.normalizePk("+92 300 1234567"))
        assertEquals("+923451234567", com.dealradar.domain.logic.PhoneNumbers.normalizePk("923451234567"))
        assertNull(com.dealradar.domain.logic.PhoneNumbers.normalizePk("0211234567"), "landlines are not accepted")
        assertNull(com.dealradar.domain.logic.PhoneNumbers.normalizePk("12345"))
        assertNull(com.dealradar.domain.logic.PhoneNumbers.normalizePk("+1 415 555 0100"))
    }

    @Test fun redeemCodesAreFormattedAsTheUserTypes() {
        assertEquals("DR-ABCD-1234", MerchantRedeemViewModel.format("drabcd1234"))
        assertEquals("DR-AB", MerchantRedeemViewModel.format("dr ab"))
        assertEquals("DR-ABCD-1234", MerchantRedeemViewModel.format("DR-ABCD-1234-extra"))
        assertEquals("", MerchantRedeemViewModel.format("--"))
    }

    @Test fun compassLabels() {
        assertEquals("N", Nearby.compass(0.0)); assertEquals("N", Nearby.compass(359.0)); assertEquals("E", Nearby.compass(92.0))
        assertEquals("SW", Nearby.compass(225.0)); assertEquals("NW", Nearby.compass(-45.0))
    }

    @Test fun navigatorBackStackAndTabs() {
        val nav = Navigator(startOnboarding = true)
        assertEquals(Route.Onboarding, nav.top)
        nav.finishOnboarding(); assertNull(nav.top); assertEquals(Tab.Home, nav.tab.value)
        nav.selectTab(Tab.Saved)
        nav.openOffer("o1"); nav.openOffer("o1")                       // duplicate pushes are ignored
        assertEquals(1, nav.stack.value.size)
        nav.push(Route.Compare("p")); assertEquals(Route.Compare("p"), nav.top)
        assertTrue(nav.back()); assertTrue(nav.back())
        assertTrue(nav.back(), "from a non-home tab, back first returns to Home")
        assertEquals(Tab.Home, nav.tab.value)
        assertFalse(nav.back(), "at Home with an empty stack the platform may close the app")
    }
}
