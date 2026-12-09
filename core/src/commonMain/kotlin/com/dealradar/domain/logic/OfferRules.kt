package com.dealradar.domain.logic

import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.SourceInfo
import com.dealradar.domain.model.VerificationStatus
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/** What a consumer is allowed to see, derived from lifecycle state + time (never from a UI flag). */
enum class Visibility { Live, Scheduled, Ended, Paused, Hidden }

object Pkt {
    /** Pakistan Standard Time (UTC+5, no DST). Offer expiry text like "valid till 31 Dec" is interpreted here. */
    val zone: TimeZone = TimeZone.of("Asia/Karachi")

    /** "Valid until 31 Dec" means end of that day in PKT: the instant the *next* day starts. */
    fun endOfDay(date: LocalDate): Instant = date.plus(DatePeriod(days = 1)).atStartOfDayIn(zone)
    fun startOfDay(date: LocalDate): Instant = date.atStartOfDayIn(zone)
}

object OfferRules {
    /** Offers with this many open reports are pulled from public lists pending review. */
    const val FLAG_SUSPEND_THRESHOLD = 3

    fun visibility(offer: Offer, now: Instant): Visibility = when {
        offer.state == OfferState.Paused -> Visibility.Paused
        offer.state != OfferState.Approved && offer.state != OfferState.Active -> Visibility.Hidden
        offer.flagCount >= FLAG_SUSPEND_THRESHOLD -> Visibility.Hidden
        now >= offer.expiresAt -> Visibility.Ended
        now < offer.startsAt -> Visibility.Scheduled
        else -> Visibility.Live
    }

    /** The only gate for public lists: unapproved / paused / expired / scheduled / suspended offers never pass. */
    fun isPublic(offer: Offer, now: Instant): Boolean = visibility(offer, now) == Visibility.Live

    fun timeLeft(offer: Offer, now: Instant): Duration = offer.expiresAt - now

    fun endingSoon(offer: Offer, now: Instant, window: Duration = 24.hours): Boolean {
        val left = timeLeft(offer, now)
        return left > Duration.ZERO && left <= window
    }

    /** Headline "percent off" used for badges and the score. Null when it cannot be stated honestly. */
    fun headlinePercent(offer: Offer): Int? = when (val d = offer.discount) {
        is Discount.Percent -> d.percent
        is Discount.Amount -> offer.originalPrice?.takeIf { it.minor > 0 }?.let { ((d.off.minor * 100.0) / it.minor).roundToInt() }
        is Discount.FixedPrice -> offer.originalPrice?.takeIf { it.minor > d.price.minor }
            ?.let { (((it.minor - d.price.minor) * 100.0) / it.minor).roundToInt() }
        is Discount.BuyGet -> if (d.buy + d.get > 0) ((d.get * 100.0) / (d.buy + d.get)).roundToInt() else null
        is Discount.FreeItem -> null
    }

    fun discountLabel(offer: Offer): String = when (val d = offer.discount) {
        is Discount.Percent -> "${d.percent}% OFF"
        is Discount.Amount -> "${Fmt.money(d.off)} OFF"
        is Discount.BuyGet -> "Buy ${d.buy} Get ${d.get}"
        is Discount.FixedPrice -> Fmt.money(d.price)
        is Discount.FreeItem -> "FREE ${d.item}".uppercase()
    }

    /** Only claim "verified" when an explicit review has actually happened. */
    fun isVerified(source: SourceInfo): Boolean = source.verification == VerificationStatus.Verified && source.reviewedAt != null
}

enum class FreshnessLevel { Fresh, Aging, Stale }

object Freshness {
    val FRESH_WITHIN = 6.hours
    val AGING_WITHIN = 24.hours

    fun level(checkedAt: Instant, now: Instant): FreshnessLevel {
        val age = now - checkedAt
        return when {
            age <= FRESH_WITHIN -> FreshnessLevel.Fresh
            age <= AGING_WITHIN -> FreshnessLevel.Aging
            else -> FreshnessLevel.Stale
        }
    }

    fun label(checkedAt: Instant, now: Instant): String = "Checked ${Fmt.timeAgo(now - checkedAt)}"
}
