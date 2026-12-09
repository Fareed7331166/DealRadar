package com.dealradar.domain.logic

import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.VerificationStatus
import kotlinx.datetime.Instant
import kotlin.math.min
import kotlin.math.roundToInt

data class ScorePart(val label: String, val points: Int, val max: Int, val note: String)

/**
 * The "Radar Score": a transparent 0–100 heuristic, NOT a machine-learning model and not a price guarantee.
 * Every point is explained to the user (see [parts]), which is the whole point of the trust-first positioning.
 */
data class DealScore(val total: Int, val parts: List<ScorePart>) {
    val tier: Tier get() = when { total >= 80 -> Tier.Great; total >= 60 -> Tier.Good; else -> Tier.Fair }
    enum class Tier(val label: String) { Great("Great deal"), Good("Good deal"), Fair("Fair deal") }
}

object DealScorer {
    fun score(offer: Offer, now: Instant, distanceMeters: Double?): DealScore {
        val parts = mutableListOf<ScorePart>()

        val pct = OfferRules.headlinePercent(offer)
        val depth = if (pct == null) 12 else (min(pct, 60) / 60.0 * 40).roundToInt()
        parts += ScorePart("Discount depth", depth, 40, pct?.let { "$it% off" } ?: "Value stated without a % (e.g. freebie)")

        val trust = when (offer.source.verification) {
            VerificationStatus.Verified -> if (OfferRules.isVerified(offer.source)) 20 else 8
            VerificationStatus.Pending -> 8
            VerificationStatus.Unverified -> 0
        }
        parts += ScorePart("Verification", trust, 20, when (offer.source.verification) {
            VerificationStatus.Verified -> "Reviewed by DealRadar"
            VerificationStatus.Pending -> "Review pending"
            VerificationStatus.Unverified -> "Not reviewed yet"
        })

        val fresh = when (Freshness.level(offer.source.checkedAt, now)) {
            FreshnessLevel.Fresh -> 20
            FreshnessLevel.Aging -> 10
            FreshnessLevel.Stale -> 0
        }
        parts += ScorePart("Freshness", fresh, 20, Freshness.label(offer.source.checkedAt, now))

        val prox = when {
            distanceMeters == null -> 5
            distanceMeters <= 1_000 -> 15
            distanceMeters <= 3_000 -> 10
            distanceMeters <= 5_000 -> 6
            else -> 2
        }
        parts += ScorePart("Closeness", prox, 15, distanceMeters?.let { Geo.formatDistance(it) + " away" } ?: "Location off — neutral")

        val pop = min(5, offer.saves / 40)
        parts += ScorePart("Popularity", pop, 5, "${offer.saves} saves")

        return DealScore(parts.sumOf { it.points }.coerceIn(0, 100), parts)
    }
}
