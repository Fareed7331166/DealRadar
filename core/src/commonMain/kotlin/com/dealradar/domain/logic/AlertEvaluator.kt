package com.dealradar.domain.logic

import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.AlertFrequency
import com.dealradar.domain.model.AlertType
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.UserPrefs
import com.dealradar.domain.model.WatchItem
import com.dealradar.domain.model.WatchKind
import kotlinx.datetime.Instant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours

/** An alert plus the watch-item mutation that goes with it (so the same alert is not fired twice). */
data class AlertDecision(val event: AlertEvent, val updatedWatch: WatchItem? = null)

/**
 * Pure alert rules. In production this logic belongs on the server (alerts must fire while the app is closed);
 * the client only registers a device token and preferences. It lives here so it is deterministic and unit-tested,
 * and so the offline mock backend can drive the same behaviour.
 */
object AlertEvaluator {
    const val MAX_PUSHES_PER_DAY = 4
    private const val DROP_THRESHOLD_PERCENT = 5

    fun evaluateWatchlist(
        now: Instant,
        prefs: UserPrefs,
        watch: List<WatchItem>,
        /** variantId -> current lowest total price among in-stock sellers (null if unavailable) */
        variantPrices: Map<String, Money?>,
        offers: Map<String, Offer>,
        recent: List<AlertEvent>,
        newId: () -> String,
    ): List<AlertDecision> {
        val out = mutableListOf<AlertDecision>()
        var pushedToday = recent.count { it.pushed && now - it.createdAt < 24.hours }

        fun decide(type: AlertType, title: String, body: String, item: WatchItem, updated: WatchItem?) {
            val wantPush = canPush(now, prefs) && pushedToday < MAX_PUSHES_PER_DAY
            if (wantPush) pushedToday++
            out += AlertDecision(
                AlertEvent(newId(), type, title, body, item.kind, item.refId, now, read = false, pushed = wantPush),
                updated,
            )
        }

        for (item in watch) {
            when (item.kind) {
                WatchKind.Variant -> {
                    if (!prefs.notifyPriceDrop) continue
                    val p = variantPrices[item.refId] ?: continue
                    val target = item.target
                    val ref = item.lastNotified ?: item.baseline
                    if (target != null && p <= target && (item.lastNotified == null || p < item.lastNotified)) {
                        decide(AlertType.PriceTarget, "Target price reached", "${item.title} is now ${Fmt.money(p)} — at or below your ${Fmt.money(target)} target.", item, item.copy(lastNotified = p))
                    } else if (item.alertOnDrop && ref != null && p.minor * 100 <= ref.minor * (100 - DROP_THRESHOLD_PERCENT)) {
                        val pct = ((ref.minor - p.minor) * 100 / ref.minor).toInt()
                        decide(AlertType.PriceDrop, "Price drop: -$pct%", "${item.title} fell from ${Fmt.money(ref)} to ${Fmt.money(p)}.", item, item.copy(lastNotified = p))
                    }
                }
                WatchKind.Offer -> {
                    if (!prefs.notifyExpiry || !item.alertOnExpiry) continue
                    val offer = offers[item.refId] ?: continue
                    if (!OfferRules.isPublic(offer, now) || !OfferRules.endingSoon(offer, now, 24.hours)) continue
                    val already = recent.any { it.type == AlertType.ExpiringSoon && it.refId == item.refId && now - it.createdAt < 24.hours } ||
                        out.any { it.event.type == AlertType.ExpiringSoon && it.event.refId == item.refId }
                    if (!already) decide(AlertType.ExpiringSoon, "Ending soon", "“${offer.title}” ends in ${Fmt.timeLeft(OfferRules.timeLeft(offer, now))}.", item, null)
                }
            }
        }
        return out
    }

    /** At most one "new nearby" alert per day, summarising everything new within the user's radius and interests. */
    fun evaluateNewNearby(
        now: Instant,
        prefs: UserPrefs,
        newOffers: List<Offer>,
        distanceOf: (Offer) -> Double?,
        recent: List<AlertEvent>,
        newId: () -> String,
    ): AlertEvent? {
        if (!prefs.notifyNearby || newOffers.isEmpty()) return null
        if (recent.any { it.type == AlertType.NewNearby && now - it.createdAt < 24.hours }) return null
        val relevant = newOffers.filter { o ->
            (prefs.interests.isEmpty() || o.category in prefs.interests) &&
                (distanceOf(o)?.let { it <= prefs.radiusKm * 1000.0 } ?: false)
        }
        if (relevant.isEmpty()) return null
        val best = relevant.maxBy { OfferRules.headlinePercent(it) ?: 0 }
        val title = if (relevant.size == 1) "New deal near you" else "${relevant.size} new deals near you"
        val body = if (relevant.size == 1) best.title else "${best.title} and ${relevant.size - 1} more within ${prefs.radiusKm} km."
        val pushed = canPush(now, prefs)
        return AlertEvent(newId(), AlertType.NewNearby, title, body, WatchKind.Offer, best.id, now, read = false, pushed = pushed)
    }

    /** Pushes are suppressed in digest mode and (optionally) during quiet hours 22:00–08:00 PKT. */
    fun canPush(now: Instant, prefs: UserPrefs): Boolean {
        if (prefs.alertFrequency == AlertFrequency.DailyDigest) return false
        if (prefs.quietHours) {
            val h = now.toLocalDateTime(Pkt.zone).hour
            if (h >= 22 || h < 8) return false
        }
        return true
    }
}
