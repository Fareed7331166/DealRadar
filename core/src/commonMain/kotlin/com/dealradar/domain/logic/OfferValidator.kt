package com.dealradar.domain.logic

import com.dealradar.domain.model.Banks
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.OfferDraftInput
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

enum class DraftField { Title, Discount, Prices, Dates, Terms, Steps, Branches, Cards }

data class FieldError(val field: DraftField, val message: String)

/**
 * Guards the merchant -> public pipeline. These are the "honest discount" rules from the product spec:
 * no inflated reference prices, no absurd discounts without evidence, always terms + redemption steps + an expiry.
 */
object OfferValidator {
    const val MIN_PERCENT = 5
    const val MAX_PERCENT = 90
    /** At or above this, the merchant must state the reference ("was") price so the claim can be checked. */
    const val EVIDENCE_PERCENT = 50
    val MAX_DURATION = 90.days
    private val bannedPhrases = listOf("guaranteed", "100% free", "risk free", "lowest price in pakistan", "no terms")

    private fun validateCards(d: OfferDraftInput, e: MutableList<FieldError>) {
        val cards = d.cardOffers
        if (cards.isEmpty()) {
            if (d.cardOnly) e += FieldError(DraftField.Cards, "Pick at least one bank card, or turn off “only with a card”.")
            return
        }
        if (cards.size > CardOffers.MAX_PER_OFFER) e += FieldError(DraftField.Cards, "Add at most ${CardOffers.MAX_PER_OFFER} bank cards to one offer.")
        if (cards.any { it.bank !in Banks.all }) e += FieldError(DraftField.Cards, "Pick each bank from the list.")
        if (cards.map { listOf(it.bank, it.kind, it.network, it.tier, it.days) }.toSet().size != cards.size) e += FieldError(DraftField.Cards, "Each bank, card type, network, level and set of days can be added only once.")
        if (cards.any { it.percent < CardOffers.MIN_PERCENT || it.percent > CardOffers.MAX_PERCENT })
            e += FieldError(DraftField.Cards, "A card discount must be between ${CardOffers.MIN_PERCENT}% and ${CardOffers.MAX_PERCENT}%.")
        if (cards.any { (it.maxOff?.minor ?: 1) <= 0 || (it.minSpend?.minor ?: 0) < 0 }) e += FieldError(DraftField.Cards, "The most off and the minimum bill must be amounts above zero.")
    }

    fun validate(d: OfferDraftInput, now: Instant): List<FieldError> {
        val e = mutableListOf<FieldError>()
        val title = d.title.trim()

        if (title.length < 8) e += FieldError(DraftField.Title, "Title needs at least 8 characters.")
        else if (title.length > 60) e += FieldError(DraftField.Title, "Keep the title under 60 characters.")
        else if (title.length >= 10 && title == title.uppercase() && title.any { it.isLetter() }) e += FieldError(DraftField.Title, "Please avoid ALL CAPS titles.")
        bannedPhrases.firstOrNull { title.lowercase().contains(it) || d.subtitle.lowercase().contains(it) }
            ?.let { e += FieldError(DraftField.Title, "“$it” is a misleading claim and isn't allowed.") }

        when (d.kind) {
            DiscountKind.Percent -> {
                val p = d.percent
                if (p == null || p < MIN_PERCENT || p > MAX_PERCENT) e += FieldError(DraftField.Discount, "Percent must be between $MIN_PERCENT and $MAX_PERCENT.")
                else if (p >= EVIDENCE_PERCENT && (d.originalPriceRupees == null || d.originalPriceRupees <= 0))
                    e += FieldError(DraftField.Prices, "Discounts of $EVIDENCE_PERCENT% or more need a reference (original) price.")
            }
            DiscountKind.Amount -> if ((d.amountOffRupees ?: 0) <= 0) e += FieldError(DraftField.Discount, "Enter the amount off in rupees.")
            DiscountKind.BuyGet -> if ((d.buy ?: 0) < 1 || (d.get ?: 0) < 1) e += FieldError(DraftField.Discount, "Enter how many to buy and how many you get.")
            DiscountKind.FixedPrice -> {
                if ((d.fixedPriceRupees ?: 0) <= 0) e += FieldError(DraftField.Discount, "Enter the deal price.")
                else if (d.originalPriceRupees != null && d.originalPriceRupees <= d.fixedPriceRupees!!)
                    e += FieldError(DraftField.Prices, "The original price must be higher than the deal price.")
            }
            DiscountKind.Free -> if (d.freeItem.isNullOrBlank()) e += FieldError(DraftField.Discount, "Say what is free.")
        }
        if (d.originalPriceRupees != null && d.offerPriceRupees != null && d.offerPriceRupees >= d.originalPriceRupees)
            e += FieldError(DraftField.Prices, "The offer price must be lower than the original price.")

        if (d.expiresAt <= now + 1.hours) e += FieldError(DraftField.Dates, "The offer must run for at least one more hour.")
        else if (d.expiresAt <= d.startsAt) e += FieldError(DraftField.Dates, "The end must be after the start.")
        else if (d.expiresAt - d.startsAt > MAX_DURATION) e += FieldError(DraftField.Dates, "Offers can run for at most ${MAX_DURATION.inWholeDays} days.")
        if (d.startsAt < now - 1.days) e += FieldError(DraftField.Dates, "The start date can't be in the past.")

        if (d.conditions.none { it.isNotBlank() }) e += FieldError(DraftField.Terms, "Add at least one term (for example “Dine-in only”).")
        if (d.conditions.any { it.length > 140 }) e += FieldError(DraftField.Terms, "Each term must be 140 characters or fewer.")
        if (d.steps.none { it.isNotBlank() }) e += FieldError(DraftField.Steps, "Explain how the customer redeems this offer.")
        if (d.branchIds.isEmpty()) e += FieldError(DraftField.Branches, "Pick at least one branch where this is valid.")
        validateCards(d, e)
        return e
    }
}
