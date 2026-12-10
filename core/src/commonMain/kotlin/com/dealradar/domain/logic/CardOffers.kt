package com.dealradar.domain.logic

import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer

/** What a bank-card discount is worth. Pure functions, so the app and the server agree. */
object CardOffers {
    const val MIN_PERCENT = 5
    const val MAX_PERCENT = 50
    const val MAX_PER_OFFER = 4

    /** True when the offer has anything to do with a bank card. */
    fun hasCard(o: Offer) = o.cardOffers.isNotEmpty()

    /** The offer's card discounts for banks the person holds a card from. */
    fun matching(o: Offer, myBanks: Set<String>): List<CardOffer> = o.cardOffers.filter { it.bank in myBanks }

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
