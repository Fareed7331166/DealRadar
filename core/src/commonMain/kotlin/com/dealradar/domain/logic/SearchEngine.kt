package com.dealradar.domain.logic

import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlin.math.ln
import kotlin.math.min
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

object TextUtil {
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(spaces, " ")

    fun tokens(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }

    /** Levenshtein distance with an early exit once the distance is certain to exceed [max]. */
    fun levenshtein(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > max) return max + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Typo tolerance grows with word length: short words must match exactly. */
    fun tolerance(len: Int) = when { len <= 3 -> 0; len <= 6 -> 1; else -> 2 }
}

@Serializable enum class SortOrder(val label: String) {
    Relevance("Best match"), Nearest("Nearest"), EndingSoon("Ending soon"), BiggestDiscount("Biggest discount"),
    PriceLow("Price: low to high"), Popular("Most saved")
}

@Serializable enum class ExpiryFilter(val label: String) { Any("Any time"), Today("Ends today"), ThisWeek("This week") }

@Serializable
data class SearchFilters(
    val categories: Set<Category> = emptySet(),
    val minPrice: Money? = null,
    val maxPrice: Money? = null,
    val maxDistanceKm: Int? = null,
    val expiry: ExpiryFilter = ExpiryFilter.Any,
    val verifiedOnly: Boolean = false,
    val sort: SortOrder = SortOrder.Relevance,
    /** Only offers with a bank-card discount. */
    val cardOffersOnly: Boolean = false,
    /** Only offers with a discount for one of these banks (implies [cardOffersOnly]); empty means any bank. */
    val banks: Set<String> = emptySet(),
) {
    val activeCount: Int
        get() = listOfNotNull(
            categories.takeIf { it.isNotEmpty() }, minPrice, maxPrice, maxDistanceKm,
            expiry.takeIf { it != ExpiryFilter.Any }, verifiedOnly.takeIf { it },
            (cardOffersOnly || banks.isNotEmpty()).takeIf { it },
        ).size
}

@Serializable
data class SearchRequest(
    val text: String = "",
    val filters: SearchFilters = SearchFilters(),
    val location: GeoPoint? = null,
    val page: Int = 0,
    val pageSize: Int = 10,
    val city: String = "lahore",
)

@Serializable data class SearchHit(val offer: Offer, val score: Double, val distanceMeters: Double?)

@Serializable
data class SearchPage(
    val hits: List<SearchHit>,
    val total: Int,
    val page: Int,
    val hasMore: Boolean,
    /** Set when typo tolerance rewrote the query ("pizaa" -> "pizza"). */
    val correctedQuery: String? = null,
    /** True when no result matched every word, so we show results matching some of them. */
    val partial: Boolean = false,
)

data class SearchDoc(val offer: Offer, val merchant: Merchant?, val branches: List<Branch>)

object SearchEngine {
    /** Roman-Urdu / spelling-variant expansion. Each key expands to extra tokens that are ORed with the original. */
    private val synonyms: Map<String, List<String>> = mapOf(
        "khana" to listOf("food", "dinner", "lunch", "restaurant"),
        "kapray" to listOf("fashion", "clothes", "lawn", "kurta"),
        "sasta" to listOf("sale", "deal", "discount"),
        "chai" to listOf("tea", "cafe"),
        "biriyani" to listOf("biryani"), "briyani" to listOf("biryani"),
        "karhai" to listOf("karahi"), "kadai" to listOf("karahi"),
        "pitza" to listOf("pizza"), "burgar" to listOf("burger"),
        "mobile" to listOf("phone", "smartphone"), "phone" to listOf("mobile", "smartphone"),
        "salon" to listOf("beauty", "hair", "spa"), "gym" to listOf("fitness", "workout"),
    )

    fun effectivePrice(o: Offer): Money? = o.offerPrice ?: (o.discount as? Discount.FixedPrice)?.price

    fun search(docs: List<SearchDoc>, req: SearchRequest, now: Instant): SearchPage {
        val f = req.filters
        val loc = req.location
        val candidates = docs.asSequence()
            .filter { OfferRules.isPublic(it.offer, now) }
            .filter { it.offer.city == req.city }
            .filter { f.categories.isEmpty() || it.offer.category in f.categories }
            .filter { !f.verifiedOnly || OfferRules.isVerified(it.offer.source) }
            .filter { d ->
                val wantsCards = f.cardOffersOnly || f.banks.isNotEmpty()
                !wantsCards || d.offer.cardOffers.any { f.banks.isEmpty() || it.bank in f.banks }
            }
            .filter { d ->
                val p = effectivePrice(d.offer)
                (f.minPrice == null || (p != null && p >= f.minPrice)) && (f.maxPrice == null || (p != null && p <= f.maxPrice))
            }
            .filter { d ->
                when (f.expiry) {
                    ExpiryFilter.Any -> true
                    ExpiryFilter.Today -> OfferRules.endingSoon(d.offer, now, 24.hours)
                    ExpiryFilter.ThisWeek -> OfferRules.endingSoon(d.offer, now, 7.days)
                }
            }
            .map { it to nearest(it, loc) }
            .filter { (_, dist) -> f.maxDistanceKm == null || (dist != null && dist <= f.maxDistanceKm * 1000.0) }
            .toList()

        val queryTokens = TextUtil.tokens(req.text)
        var corrected: String? = null
        var partial = false

        val scored: List<SearchHit> = if (queryTokens.isEmpty()) {
            candidates.map { (d, dist) -> SearchHit(d.offer, defaultRank(d.offer, now), dist) }
        } else {
            val vocab = candidates.flatMap { (d, _) -> fields(d).flatMap { it.tokens } }.toSet()
            // Typo correction: a token with no exact/prefix hit anywhere in the vocabulary is replaced by the closest word.
            val fixed = queryTokens.map { qt ->
                if (vocab.any { it == qt || it.startsWith(qt) } || synonyms.containsKey(qt)) qt
                else closest(qt, vocab) ?: qt
            }
            if (fixed != queryTokens) corrected = fixed.joinToString(" ")
            val tokens = fixed
            val all = candidates.mapNotNull { (d, dist) ->
                val s = scoreDoc(d, tokens, requireAll = true)
                if (s > 0) SearchHit(d.offer, s + defaultRank(d.offer, now) * 0.01, dist) else null
            }
            if (all.isNotEmpty() || tokens.size < 2) all else {
                partial = true
                candidates.mapNotNull { (d, dist) ->
                    val s = scoreDoc(d, tokens, requireAll = false)
                    if (s > 0) SearchHit(d.offer, s + defaultRank(d.offer, now) * 0.01, dist) else null
                }
            }
        }

        val sorted = when (f.sort) {
            SortOrder.Relevance -> scored.sortedByDescending { it.score }
            SortOrder.Nearest -> if (loc == null) scored.sortedByDescending { it.score } else scored.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
            SortOrder.EndingSoon -> scored.sortedBy { it.offer.expiresAt }
            SortOrder.BiggestDiscount -> scored.sortedByDescending { OfferRules.headlinePercent(it.offer) ?: -1 }
            SortOrder.PriceLow -> scored.sortedBy { effectivePrice(it.offer)?.minor ?: Long.MAX_VALUE }
            SortOrder.Popular -> scored.sortedByDescending { it.offer.saves }
        }

        val from = req.page * req.pageSize
        val slice = if (from >= sorted.size) emptyList() else sorted.subList(from, min(sorted.size, from + req.pageSize))
        return SearchPage(slice, sorted.size, req.page, hasMore = from + req.pageSize < sorted.size, correctedQuery = corrected, partial = partial)
    }

    /** Autocomplete: unique titles / merchants / tags where any word starts with the prefix. */
    fun suggest(docs: List<SearchDoc>, prefix: String, now: Instant, limit: Int = 6): List<String> {
        val p = TextUtil.normalize(prefix)
        if (p.length < 2) return emptyList()
        val pool = docs.filter { OfferRules.isPublic(it.offer, now) }
        val out = LinkedHashSet<String>()
        for (d in pool) {
            val names = listOfNotNull(d.merchant?.name) + d.offer.tags.map { it.replaceFirstChar { c -> c.uppercase() } } + d.offer.title
            for (n in names) if (TextUtil.tokens(n).any { it.startsWith(p) } || TextUtil.normalize(n).startsWith(p)) out += n
            if (out.size >= limit * 3) break
        }
        return out.sortedBy { it.length }.take(limit)
    }

    // ---- internals -------------------------------------------------------------------------------------------

    private class Field(val tokens: List<String>, val exact: Double, val prefix: Double, val fuzzy: Double)

    private fun fields(d: SearchDoc): List<Field> = listOf(
        Field(TextUtil.tokens(d.offer.title), 10.0, 8.0, 5.0),
        Field(TextUtil.tokens(d.merchant?.name.orEmpty()), 8.0, 6.0, 4.0),
        Field(d.offer.tags.flatMap { TextUtil.tokens(it) } + TextUtil.tokens(d.offer.category.label), 6.0, 5.0, 3.0),
        Field(TextUtil.tokens(d.offer.subtitle) + d.branches.flatMap { TextUtil.tokens(it.area) }, 3.0, 2.0, 1.0),
        // "hbl", "meezan" and "card" find the offers that take that bank's card
        Field(d.offer.cardOffers.flatMap { TextUtil.tokens(it.bank) } + (if (d.offer.cardOffers.isEmpty()) emptyList() else listOf("card", "cards")), 6.0, 5.0, 3.0),
    )

    private fun scoreToken(qt: String, fs: List<Field>): Double {
        var best = 0.0
        val tol = TextUtil.tolerance(qt.length)
        for (f in fs) for (t in f.tokens) {
            val s = when {
                t == qt -> f.exact
                qt.length >= 2 && t.startsWith(qt) -> f.prefix
                tol > 0 && TextUtil.levenshtein(qt, t, tol) <= tol -> f.fuzzy
                else -> 0.0
            }
            if (s > best) best = s
        }
        return best
    }

    private fun scoreDoc(d: SearchDoc, tokens: List<String>, requireAll: Boolean): Double {
        val fs = fields(d)
        var total = 0.0
        var matched = 0
        for (qt in tokens) {
            val expansions = listOf(qt) + synonyms[qt].orEmpty()
            val s = expansions.maxOf { scoreToken(it, fs) }
            if (s > 0) { total += s; matched++ } else if (requireAll) return 0.0
        }
        return if (matched == 0) 0.0 else total
    }

    private fun closest(qt: String, vocab: Set<String>): String? {
        val tol = TextUtil.tolerance(qt.length)
        if (tol == 0) return null
        var best: String? = null
        var bestD = tol + 1
        for (w in vocab) {
            if (w.length < 3) continue
            val dist = TextUtil.levenshtein(qt, w, tol)
            if (dist < bestD) { bestD = dist; best = w }
        }
        return if (bestD <= tol) best else null
    }

    private fun nearest(d: SearchDoc, loc: GeoPoint?): Double? =
        if (loc == null) null else d.branches.minOfOrNull { Geo.distanceMeters(loc, it.geo) }

    /** Query-less ranking: saved a lot, fresh, verified. Log-scaled so a single viral offer cannot dominate. */
    private fun defaultRank(o: Offer, now: Instant): Double {
        val fresh = when (Freshness.level(o.source.checkedAt, now)) { FreshnessLevel.Fresh -> 3.0; FreshnessLevel.Aging -> 1.5; FreshnessLevel.Stale -> 0.0 }
        val verified = if (OfferRules.isVerified(o.source)) 2.0 else 0.0
        return ln(1.0 + o.saves) + fresh + verified + (OfferRules.headlinePercent(o)?.let { min(it, 60) / 20.0 } ?: 0.0)
    }
}
