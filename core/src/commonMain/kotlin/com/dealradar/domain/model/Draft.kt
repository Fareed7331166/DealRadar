package com.dealradar.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

@Serializable
enum class DiscountKind(val label: String) { Percent("% off"), Amount("Rs off"), BuyGet("Buy X get Y"), FixedPrice("Fixed price"), Free("Free item") }

/** The merchant editor's form. Validated by [com.dealradar.domain.logic.OfferValidator] client-side and again server-side. */
@Serializable
data class OfferDraftInput(
    val id: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val category: Category = Category.Food,
    val kind: DiscountKind = DiscountKind.Percent,
    val percent: Int? = null,
    val amountOffRupees: Long? = null,
    val fixedPriceRupees: Long? = null,
    val buy: Int? = null,
    val get: Int? = null,
    val freeItem: String? = null,
    val originalPriceRupees: Long? = null,
    val offerPriceRupees: Long? = null,
    val minSpendRupees: Long? = null,
    val conditions: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val startsAt: Instant,
    val expiresAt: Instant,
    val branchIds: List<String> = emptyList(),
    val art: OfferArt = OfferArt(0, "tag"),
    val cardOffers: List<CardOffer> = emptyList(),
    val cardOnly: Boolean = false,
) {
    fun toDiscount(): Discount? = when (kind) {
        DiscountKind.Percent -> percent?.let { Discount.Percent(it) }
        DiscountKind.Amount -> amountOffRupees?.let { Discount.Amount(Money.rupees(it)) }
        DiscountKind.BuyGet -> if (buy != null && get != null) Discount.BuyGet(buy, get) else null
        DiscountKind.FixedPrice -> fixedPriceRupees?.let { Discount.FixedPrice(Money.rupees(it)) }
        DiscountKind.Free -> freeItem?.takeIf { it.isNotBlank() }?.let { Discount.FreeItem(it.trim()) }
    }
}

/** Re-derives the editor form from a stored offer (editing an existing offer, and server-side re-validation). */
fun Offer.toDraftInput(): OfferDraftInput {
    val d = discount
    return OfferDraftInput(
        id = id, title = title, subtitle = subtitle, category = category,
        kind = when (d) {
            is Discount.Percent -> DiscountKind.Percent; is Discount.Amount -> DiscountKind.Amount; is Discount.BuyGet -> DiscountKind.BuyGet
            is Discount.FixedPrice -> DiscountKind.FixedPrice; is Discount.FreeItem -> DiscountKind.Free
        },
        percent = (d as? Discount.Percent)?.percent, amountOffRupees = (d as? Discount.Amount)?.off?.minor?.div(100),
        fixedPriceRupees = (d as? Discount.FixedPrice)?.price?.minor?.div(100), buy = (d as? Discount.BuyGet)?.buy, get = (d as? Discount.BuyGet)?.get,
        freeItem = (d as? Discount.FreeItem)?.item,
        originalPriceRupees = originalPrice?.minor?.div(100), offerPriceRupees = offerPrice?.minor?.div(100), minSpendRupees = terms.minSpend?.minor?.div(100),
        conditions = terms.conditions, steps = terms.redemptionSteps, startsAt = startsAt, expiresAt = expiresAt, branchIds = branchIds, art = art,
        cardOffers = cardOffers, cardOnly = cardOnly,
    )
}
