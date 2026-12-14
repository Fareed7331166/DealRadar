package com.dealradar.presentation

import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.domain.logic.CardBrowseFilter
import com.dealradar.domain.logic.CardBrowseSummary
import com.dealradar.domain.logic.CardBrowser
import com.dealradar.domain.logic.CardDeal
import com.dealradar.domain.logic.CardOffers
import com.dealradar.domain.logic.CardSort
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Weekday
import com.dealradar.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.datetime.Instant

data class CardOffersState(
    val loading: Boolean = true,
    val filter: CardBrowseFilter = CardBrowseFilter(),
    /** The deals that pass the filter, in order. */
    val deals: List<CardDeal> = emptyList(),
    /** What there is before any filter but the place, so the screen can tell "nothing here" from "nothing matches". */
    val totalDeals: Int = 0,
    val summary: CardBrowseSummary = CardBrowseSummary(0, 0, 0, null),
    /** Chips to offer: only banks and levels that appear in the list. */
    val banks: List<String> = emptyList(),
    val tiers: List<CardTier> = emptyList(),
    val networks: List<CardNetwork> = emptyList(),
    /** Today's weekday in Pakistan, so the day chips can mark it. */
    val today: Weekday = Weekday.Mon,
    val myBanks: Set<String> = emptySet(),
    /** The place's name when the list is for one merchant. */
    val placeName: String? = null,
    /** Merchant id to name, for the rows of a city-wide list. */
    val merchants: Map<String, String> = emptyMap(),
    val now: Instant = Instant.fromEpochMilliseconds(0),
)

/** The city-wide list of card discounts, or the card discounts at one place when [merchantId] is given. */
class CardOffersViewModel(
    scope: CoroutineScope,
    private val merchantId: String?,
    catalog: CatalogRepository,
    prefs: PrefsRepository,
    private val clock: AppClock,
) : ViewModel(scope) {
    private val filter = MutableStateFlow(CardBrowseFilter(merchantId = merchantId))

    val state: StateFlow<CardOffersState> = combine(catalog.catalog, prefs.prefs, filter, ticker(30_000)) { cat, p, f, _ ->
        val now = clock.now()
        val inPlace = CardBrowser.deals(cat.offers, now).filter { merchantId == null || it.offer.merchantId == merchantId }
        val shown = CardBrowser.filter(inPlace, f, p.myBanks)
        CardOffersState(
            loading = cat.offers.isEmpty(), filter = f, deals = shown, totalDeals = inPlace.size, summary = CardBrowser.summary(shown),
            banks = CardBrowser.banksIn(inPlace), tiers = CardBrowser.tiersIn(inPlace), networks = CardBrowser.networksIn(inPlace), today = CardOffers.weekdayOf(now), myBanks = p.myBanks,
            placeName = merchantId?.let { cat.merchants[it]?.name }, merchants = cat.merchants.mapValues { it.value.name }, now = now,
        )
    }.asState(CardOffersState())

    fun toggleBank(bank: String) = filter.update { it.copy(banks = if (bank in it.banks) it.banks - bank else it.banks + bank) }
    fun clearBanks() = filter.update { it.copy(banks = emptySet()) }
    fun setKind(kind: CardKind) = filter.update { it.copy(kind = kind) }
    fun toggleTier(tier: CardTier) = filter.update { it.copy(tiers = if (tier in it.tiers) it.tiers - tier else it.tiers + tier) }
    /** Picks a network; picking the one already chosen turns it off, like the level chips. */
    fun setNetwork(network: CardNetwork) = filter.update { it.copy(network = if (network == it.network) CardNetwork.Any else network) }
    /** Picks a day (or null for any day); picking the day already chosen turns it off. */
    fun setDay(day: Weekday?) = filter.update { it.copy(day = if (day == it.day) null else day) }
    fun setSort(sort: CardSort) = filter.update { it.copy(sort = sort) }
    fun clear() = filter.update { CardBrowseFilter(merchantId = merchantId, sort = it.sort) }
}
