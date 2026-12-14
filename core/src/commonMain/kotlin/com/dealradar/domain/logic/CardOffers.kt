package com.dealradar.domain.logic

import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer

/** What a bank-card discount is worth. Pure functions, so the app and the server agree. */
object CardOffers {
    const val MIN_PERCENT = 5
    const val MAX_PERCENT = 50
    const val MAX_PER_OFFER = 4

    /** How many card deals Home and the Trending section show at most. */
    const val SHOWCASE = 10

    /** The network and level of a card, such as "Visa Infinite" or "Platinum"; empty when the offer takes any card of the bank. */
    fun levelName(c: CardOffer): String = listOfNotNull(c.network.takeIf { it != CardNetwork.Any }?.label, c.tier.takeIf { it != CardTier.Any }?.label).joinToString(" ")

    /** True when the offer has anything to do with a bank card. */
    fun hasCard(o: Offer) = o.cardOffers.isNotEmpty()

    /** The offer's card discounts for banks the person holds a card from. */
    fun matching(o: Offer, myBanks: Set<String>): List<CardOffer> = o.cardOffers.filter { it.bank in myBanks }

    /**
     * The offers for Home's "Card discounts": only those with a card discount. Ones that take a card the person holds come first (the
     * biggest of those percentages first), then the biggest card percentage, then the most saved. A sponsored offer is not lifted.
     */
    fun forYou(offers: List<Offer>, myBanks: Set<String>): List<Offer> = offers.filter(::hasCard).sortedWith(
        compareByDescending<Offer> { matching(it, myBanks).isNotEmpty() }
            .thenByDescending { o -> matching(o, myBanks).maxOfOrNull { it.percent } ?: 0 }
            .thenByDescending { bestPercent(it) ?: 0 }
            .thenByDescending { it.saves }
            .thenBy { it.id },
    ).take(SHOWCASE)

    /** The offers for the "Trending card deals" in Explore: those with a card discount that the most people have saved, then the biggest percentage. */
    fun trending(offers: List<Offer>): List<Offer> = offers.filter(::hasCard).sortedWith(
        compareByDescending<Offer> { it.saves }.thenByDescending { bestPercent(it) ?: 0 }.thenBy { it.id },
    ).take(SHOWCASE)

    /** The biggest percentage on the offer, for the card badge. */
    fun bestPercent(o: Offer): Int? = o.cardOffers.maxOfOrNull { it.percent }

    /**
     * What the shopper pays when paying with [card], or null when it can't be worked out: the offer has no price to start from,
     * the bill is below the card's minimum spend, or the card is the whole offer ([Offer.cardOnly]), in which case the offer's own price already is the card price.
     */
    fun priceWith(o: Offer, card: CardOffer): Money? {
        if (o.cardOnly) return null
        val base = SearchEngine.effectivePrice(o) ?: return null
        val saving = savingOn(base, card) ?: return null
        return base - saving
    }

    /** How much [card] takes off a bill of [base]: the percentage, capped at the card's maximum; null if the bill is under its minimum spend. */
    fun savingOn(base: Money, card: CardOffer): Money? {
        if (card.minSpend != null && base < card.minSpend) return null
        val raw = base.minor * card.percent / 100
        val capped = card.maxOff?.let { minOf(raw, it.minor) } ?: raw
        return Money(minOf(capped, base.minor))
    }
}
