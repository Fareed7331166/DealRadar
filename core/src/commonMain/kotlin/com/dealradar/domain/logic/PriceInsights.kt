package com.dealradar.domain.logic

import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PriceObservation
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class BuyVerdict(val label: String, val hint: String) {
    GoodTime("Good time to buy", "Cheaper than usual, or close to the lowest price we have seen."),
    Typical("Typical price", "About what this usually costs."),
    PricierThanUsual("Pricier than usual", "It has been cheaper. Consider setting a price alert."),
    NotEnoughData("Not enough history", "We need about two weeks of prices before we say anything."),
}

data class PriceInsight(
    val current: Money,
    val lowest: Money,
    val highest: Money,
    val average: Money,
    /** current vs average, in whole percent. Negative = cheaper than average. */
    val vsAveragePercent: Int,
    val daysCovered: Int,
    val verdict: BuyVerdict,
    /** A realistic alert price: 5% under today's price, but not below the lowest price seen before today. Always < current. */
    val suggestedTarget: Money,
)

/**
 * Honest price-history summary. It only describes what happened (lowest / average / highest) and compares today with
 * it. It is deliberately *not* a forecast: the label says "Good time to buy", never "will drop".
 */
object PriceInsights {
    const val MIN_POINTS = 7
    const val MIN_DAYS = 14

    fun analyse(history: List<PriceObservation>, current: Money?): PriceInsight? {
        if (current == null || history.isEmpty()) return null
        val sorted = history.sortedBy { it.at }
        val days = (sorted.last().at - sorted.first().at).inWholeDays.toInt()
        val prices = sorted.map { it.lowest.minor }
        val historicLow = prices.min()
        val lowest = minOf(historicLow, current.minor)
        val highest = maxOf(prices.max(), current.minor)
        // "Near the lowest price" only means something when the price has actually moved around (>= 5% spread).
        val spreadPercent = if (lowest == 0L) 0L else (highest - lowest) * 100 / lowest
        val avg = prices.average().roundToLong()
        val vs = if (avg == 0L) 0 else (((current.minor - avg) * 100.0) / avg).roundToInt()
        val enough = sorted.size >= MIN_POINTS && days >= MIN_DAYS
        val verdict = when {
            !enough -> BuyVerdict.NotEnoughData
            (spreadPercent >= 5 && current.minor <= lowest * 102 / 100) || vs <= -5 -> BuyVerdict.GoodTime
            vs >= 5 -> BuyVerdict.PricierThanUsual
            else -> BuyVerdict.Typical
        }
        // 5% under today (whole rupees). If it was cheaper before, never ask for less than that all-time low.
        val fivePercentOff = (current.minor * 95 / 100) / 100 * 100
        val target = if (historicLow < current.minor) maxOf(historicLow, fivePercentOff) else fivePercentOff
        return PriceInsight(current, Money(lowest), Money(highest), Money(avg), vs, days, verdict, Money(target))
    }
}
