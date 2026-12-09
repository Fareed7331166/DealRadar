package com.dealradar.domain.logic

import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Offer
import kotlinx.datetime.Instant
import kotlin.math.cos
import kotlin.math.sin

/** One offer at one branch, positioned relative to the user. [xMeters] points east, [yMeters] north. */
data class Blip(
    val offer: Offer,
    val branch: Branch,
    val merchant: Merchant?,
    val distanceMeters: Double,
    val bearingDegrees: Double,
    val xMeters: Double,
    val yMeters: Double,
    val score: Int,
)

object Nearby {
    /** Compass label for a bearing, e.g. 92° -> "E". */
    fun compass(bearing: Double): String {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[(((bearing % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
    }

    fun blips(
        docs: List<SearchDoc>,
        origin: GeoPoint,
        radiusMeters: Double,
        now: Instant,
        categories: Set<Category> = emptySet(),
    ): List<Blip> = docs.asSequence()
        .filter { OfferRules.isPublic(it.offer, now) }
        .filter { categories.isEmpty() || it.offer.category in categories }
        .flatMap { doc ->
            doc.branches.asSequence().mapNotNull { b ->
                val d = Geo.distanceMeters(origin, b.geo)
                if (d > radiusMeters) return@mapNotNull null
                val bearing = Geo.bearingDegrees(origin, b.geo)
                val rad = bearing * kotlin.math.PI / 180.0
                Blip(doc.offer, b, doc.merchant, d, bearing, d * sin(rad), d * cos(rad), DealScorer.score(doc.offer, now, d).total)
            }
        }
        .sortedBy { it.distanceMeters }
        .toList()
}

object OfferText {
    /** Plain text for the system share sheet. Never includes personal data. */
    fun share(offer: Offer, merchant: Merchant?, now: Instant): String = buildString {
        append(OfferRules.discountLabel(offer)).append(" · ").append(offer.title)
        merchant?.let { append(" at ").append(it.name) }
        append("\nEnds in ").append(Fmt.timeLeft(OfferRules.timeLeft(offer, now)))
        offer.terms.conditions.firstOrNull()?.let { append("\nTerms: ").append(it) }
        append("\nFound on DealRadar")
    }
}
