package com.dealradar.domain.logic

import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.Money
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.Duration

object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private fun rad(d: Double) = d * PI / 180.0

    /** Great-circle distance in metres (haversine). */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = rad(b.lat - a.lat)
        val dLon = rad(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    /** Initial bearing from [a] to [b] in degrees, 0 = north, clockwise. */
    fun bearingDegrees(a: GeoPoint, b: GeoPoint): Double {
        val y = sin(rad(b.lon - a.lon)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) - sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lon - a.lon))
        val deg = atan2(y, x) * 180.0 / PI
        return (deg + 360.0) % 360.0
    }

    fun formatDistance(meters: Double): String = when {
        meters < 100 -> "${max(10, (round(meters / 10) * 10).toInt())} m"
        meters < 1000 -> "${(round(meters / 50) * 50).toInt()} m"
        meters < 10_000 -> "${round(meters / 100) / 10.0} km"
        else -> "${round(meters / 1000).toInt()} km"
    }
}

object Fmt {
    /** "Rs 84,999" / "Rs 1,249.50". Grouping is international (1,000,000); swap here for lakh/crore grouping if wanted. */
    fun money(m: Money): String {
        val negative = m.minor < 0
        val abs = kotlin.math.abs(m.minor)
        val whole = abs / 100
        val paisa = (abs % 100).toInt()
        val grouped = whole.toString().reversed().chunked(3).joinToString(",").reversed()
        val prefix = when (m.currency) { "PKR" -> "Rs "; "USD" -> "$"; else -> m.currency + " " }
        val tail = if (paisa == 0) "" else "." + paisa.toString().padStart(2, '0')
        return (if (negative) "-" else "") + prefix + grouped + tail
    }

    /** Compact: 84999 -> "Rs 85k" (used in tight chart axes). */
    fun moneyCompact(m: Money): String {
        val r = m.minor / 100
        return when {
            r >= 1_000_000 -> "Rs ${round(r / 100_000.0) / 10.0}M"
            r >= 10_000 -> "Rs ${round(r / 1000.0).toInt()}k"
            r >= 1_000 -> "Rs ${round(r / 100.0) / 10.0}k"
            else -> "Rs $r"
        }
    }

    /** "2d 4h", "3h 12m", "12m 05s", "45s". Seconds only appear under an hour so countdowns tick visibly. */
    fun timeLeft(d: Duration): String {
        if (d.isNegative() || d == Duration.ZERO) return "Ended"
        val totalSec = d.inWholeSeconds
        val days = totalSec / 86_400
        val hours = (totalSec % 86_400) / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${mins.toString().padStart(2, '0')}m"
            mins > 0 -> "${mins}m ${secs.toString().padStart(2, '0')}s"
            else -> "${secs}s"
        }
    }

    /** "just now", "12 min ago", "3 h ago", "2 d ago". */
    fun timeAgo(d: Duration): String {
        val mins = d.inWholeMinutes
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            mins < 60 * 24 -> "${mins / 60} h ago"
            else -> "${mins / (60 * 24)} d ago"
        }
    }

    fun percent(p: Int) = "$p%"
}
