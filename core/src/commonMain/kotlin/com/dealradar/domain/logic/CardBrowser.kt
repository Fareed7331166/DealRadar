package com.dealradar.domain.logic

import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Weekday
import kotlinx.datetime.Instant

/** One card discount on one offer: a row in the card-offers list. An offer with three cards is three deals. */
data class CardDeal(val offer: Offer, val card: CardOffer)

enum class CardSort(val label: String) { Biggest("Biggest discount"), EndingSoon("Ending soon"), YourCards("Your cards first") }

/**
 * What the card-offers list is narrowed to. Empty sets mean "anything". A deal that takes any kind, level or network of card also matches a
 * narrower choice, because it applies to those cards too. [merchantId] limits the list to one place.
 */
data class CardBrowseFilter(
    val banks: Set<String> = emptySet(),
    val kind: CardKind = CardKind.Any,
    val tiers: Set<CardTier> = emptySet(),
    val network: CardNetwork = CardNetwork.Any,
    val day: Weekday? = null,
    val merchantId: String? = null,
    val sort: CardSort = CardSort.Biggest,
) {
    /** True when any filter other than the sort is on (the screen offers "Clear filters" then). */
    val narrowed: Boolean get() = banks.isNotEmpty() || kind != CardKind.Any || tiers.isNotEmpty() || network != CardNetwork.Any || day != null
}

/** The headline over the list: "Up to 50% off · 12 deals · 4 banks". [topPercent] is null when the list is empty. */
data class CardBrowseSummary(val deals: Int, val places: Int, val banks: Int, val topPercent: Int?)

/** Pure rules behind the Card offers screen, so the app and the tests agree. */
object CardBrowser {
    /** Every card discount on a live offer, one entry each. */
    fun deals(offers: List<Offer>, now: Instant): List<CardDeal> =
        offers.filter { OfferRules.isPublic(it, now) }.flatMap { o -> o.cardOffers.map { CardDeal(o, it) } }

    /** The deals that pass [f], in the order of [f]'s sort. [myBanks] is only used by [CardSort.YourCards]. */
    fun filter(deals: List<CardDeal>, f: CardBrowseFilter, myBanks: Set<String>): List<CardDeal> {
        val kept = deals.filter { d ->
            val c = d.card
            (f.merchantId == null || d.offer.merchantId == f.merchantId) &&
                (f.banks.isEmpty() || c.bank in f.banks) &&
                (f.kind == CardKind.Any || c.kind == CardKind.Any || c.kind == f.kind) &&
                (f.tiers.isEmpty() || c.tier == CardTier.Any || c.tier in f.tiers) &&
                (f.network == CardNetwork.Any || c.network == CardNetwork.Any || c.network == f.network) &&
                (f.day == null || CardOffers.appliesOn(c, f.day))
        }
        val order: Comparator<CardDeal> = when (f.sort) {
            CardSort.Biggest -> compareByDescending<CardDeal> { it.card.percent }.thenBy { it.offer.expiresAt }
            CardSort.EndingSoon -> compareBy<CardDeal> { it.offer.expiresAt }.thenByDescending { it.card.percent }
            CardSort.YourCards -> compareByDescending<CardDeal> { it.card.bank in myBanks }.thenByDescending { it.card.percent }.thenBy { it.offer.expiresAt }
        }
        return kept.sortedWith(order.thenBy { it.offer.id }.thenBy { it.card.bank })
    }

    fun summary(deals: List<CardDeal>) = CardBrowseSummary(
        deals = deals.size, places = deals.map { it.offer.merchantId }.distinct().size,
        banks = deals.map { it.card.bank }.distinct().size, topPercent = deals.maxOfOrNull { it.card.percent },
    )

    /** The banks that appear in [deals], the ones with the most deals first, so the filter chips lead with what there is. */
    fun banksIn(deals: List<CardDeal>): List<String> =
        deals.groupingBy { it.card.bank }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }

    /** The networks that appear in [deals] (not "any"), in the order they are declared, so the chips do not jump around. */
    fun networksIn(deals: List<CardDeal>): List<CardNetwork> = deals.map { it.card.network }.filter { it != CardNetwork.Any }.distinct().sortedBy { it.ordinal }

    /** The levels that appear in [deals] (not "any"), lowest first. */
    fun tiersIn(deals: List<CardDeal>): List<CardTier> = deals.map { it.card.tier }.filter { it != CardTier.Any }.distinct().sortedBy { it.ordinal }
}
