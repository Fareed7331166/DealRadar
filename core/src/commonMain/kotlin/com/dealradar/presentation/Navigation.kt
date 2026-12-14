package com.dealradar.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Tab { Home, Explore, Radar, Saved, Me }

/** Full-screen destinations pushed above the tab bar. */
sealed interface Route {
    data object Onboarding : Route
    data class OfferDetail(val offerId: String) : Route
    data class Compare(val productId: String, val variantId: String? = null) : Route
    data class Search(val query: String = "", val category: com.dealradar.domain.model.Category? = null, val cardsOnly: Boolean = false) : Route
    data object Alerts : Route
    data object Deck : Route
    data class Pass(val redemptionId: String) : Route
    data class SignIn(val reason: String? = null) : Route
    data object CityPicker : Route
    data object DevTools : Route
    data object About : Route
    data object Merchant : Route
    /** [forMerchantId] set: an admin posting (or editing) an offer for that merchant; it goes live at once. */
    data class MerchantEditor(val offerId: String?, val forMerchantId: String? = null) : Route
    data object MerchantRedeem : Route
    data object AdminQueue : Route
    data class Boost(val offerId: String) : Route
    /** [suggestedRupees] pre-fills the amount, e.g. the shortfall for a boost that needs more funds. */
    data class Wallet(val suggestedRupees: Long? = null) : Route
    data object AdminRevenue : Route
    data object AdminMerchants : Route
    data object AdminNewMerchant : Route
    data object AdminProducts : Route
    /** Every live card discount in the city, or only those at one place when [merchantId] is set. */
    data class CardOffers(val merchantId: String? = null) : Route
    data object AdminAudit : Route
    data object AdminNewProduct : Route
    /** One merchant: edit, suspend, branches, delete. */
    data class AdminMerchantDetail(val merchantId: String) : Route
    /** One product: edit, update prices, delete. */
    data class AdminProductEdit(val productId: String) : Route
}

/**
 * Tiny back-stack navigator. Plain state, so it works the same on Android, iOS and desktop and is trivially testable.
 * Android's system back and iOS's edge-swipe both call [back].
 */
class Navigator(startOnboarding: Boolean) {
    private val _tab = MutableStateFlow(Tab.Home)
    val tab: StateFlow<Tab> = _tab.asStateFlow()

    private val _stack = MutableStateFlow<List<Route>>(if (startOnboarding) listOf(Route.Onboarding) else emptyList())
    val stack: StateFlow<List<Route>> = _stack.asStateFlow()

    val top: Route? get() = _stack.value.lastOrNull()

    fun selectTab(t: Tab) { _tab.value = t; _stack.update { s -> s.filterNot { it is Route.Search } } }
    fun push(r: Route) { if (top != r) _stack.update { it + r } }
    fun replaceTop(r: Route) { _stack.update { it.dropLast(1) + r } }

    /** @return true when something was popped (so the platform should not close the app). */
    fun back(): Boolean {
        if (_stack.value.isEmpty()) {
            if (_tab.value != Tab.Home) { _tab.value = Tab.Home; return true }
            return false
        }
        _stack.update { it.dropLast(1) }
        return true
    }

    /** Leaves onboarding and lands on Home. */
    fun finishOnboarding() { _stack.value = emptyList(); _tab.value = Tab.Home }
    fun resetTo(t: Tab) { _stack.value = emptyList(); _tab.value = t }

    fun openOffer(id: String) = push(Route.OfferDetail(id))
}
