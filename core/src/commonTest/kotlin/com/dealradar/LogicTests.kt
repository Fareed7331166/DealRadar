package com.dealradar

import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.AlertEvaluator
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.ExpiryFilter
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.logic.Freshness
import com.dealradar.domain.logic.FreshnessLevel
import com.dealradar.domain.logic.Geo
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.logic.Pkt
import com.dealradar.domain.logic.ProductMatcher
import com.dealradar.domain.logic.SearchDoc
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.logic.SortOrder
import com.dealradar.domain.logic.TextUtil
import com.dealradar.domain.logic.Visibility
import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.AlertFrequency
import com.dealradar.domain.model.AlertType
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.UserPrefs
import com.dealradar.domain.model.WatchItem
import com.dealradar.domain.model.WatchKind
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

val NOW: Instant = Instant.parse("2026-12-08T10:00:00Z")   // 15:00 PKT

private fun seed() = SeedData.build(NOW)
private fun docs(): List<SearchDoc> = seed().let { s -> s.offers.map { o -> SearchDoc(o, s.merchants.firstOrNull { it.id == o.merchantId }, s.branches.filter { it.id in o.branchIds }) } }
private fun offer(id: String) = seed().offers.first { it.id == id }

class FormatTests {
    @Test fun moneyIsIntegerMinorUnitsAndGrouped() {
        assertEquals("Rs 84,999", Fmt.money(Money.rupees(84_999)))
        assertEquals("Rs 1,249.50", Fmt.money(Money(124_950)))
        assertEquals("Rs 0", Fmt.money(Money.ZERO))
        assertEquals("-Rs 500", Fmt.money(Money(-50_000)))
        assertEquals("Rs 1,000,000", Fmt.money(Money.rupees(1_000_000)))
    }

    @Test fun compactMoney() {
        assertEquals("Rs 85k", Fmt.moneyCompact(Money.rupees(84_999)))
        assertEquals("Rs 950", Fmt.moneyCompact(Money.rupees(950)))
    }

    @Test fun timeLeftShowsSecondsOnlyUnderAnHour() {
        assertEquals("2d 4h", Fmt.timeLeft(2.days + 4.hours + 5.minutes))
        assertEquals("3h 12m", Fmt.timeLeft(3.hours + 12.minutes))
        assertEquals("12m 05s", Fmt.timeLeft(12.minutes + kotlin.time.Duration.parse("5s")))
        assertEquals("Ended", Fmt.timeLeft(kotlin.time.Duration.parse("-1s")))
    }

    @Test fun distanceFormatting() {
        assertEquals("850 m", Geo.formatDistance(851.0))
        assertEquals("2.4 km", Geo.formatDistance(2_400.0))
        assertEquals("12 km", Geo.formatDistance(12_100.0))
    }

    @Test fun haversineIsSane() {
        val a = GeoPoint(31.5106, 74.3437); val b = GeoPoint(31.4697, 74.4093)   // Gulberg III -> DHA Phase 5
        val d = Geo.distanceMeters(a, b)
        assertTrue(d in 6_000.0..9_000.0, "was $d")
        assertEquals(0.0, Geo.distanceMeters(a, a), 0.001)
        val bearing = Geo.bearingDegrees(a, b)
        assertTrue(bearing in 100.0..160.0, "south-east, was $bearing")
    }
}

class OfferRulesTests {
    @Test fun onlyLiveOffersAreEverPublic() {
        val o = offer("o_karahi_family")
        assertEquals(Visibility.Live, OfferRules.visibility(o, NOW))
        for (state in listOf(OfferState.Draft, OfferState.Submitted, OfferState.ChangesRequested, OfferState.Rejected, OfferState.Suspended)) {
            assertFalse(OfferRules.isPublic(o.copy(state = state), NOW), "$state must never be public")
        }
        assertEquals(Visibility.Paused, OfferRules.visibility(o.copy(state = OfferState.Paused), NOW))
    }

    @Test fun expiredAndScheduledAreHidden() {
        val o = offer("o_karahi_family")
        assertEquals(Visibility.Ended, OfferRules.visibility(o, o.expiresAt))
        assertEquals(Visibility.Ended, OfferRules.visibility(o, o.expiresAt + 1.minutes))
        assertEquals(Visibility.Scheduled, OfferRules.visibility(o, o.startsAt - 1.minutes))
    }

    @Test fun communityReportsSuspendAnOffer() {
        val o = offer("o_karahi_family")
        assertTrue(OfferRules.isPublic(o.copy(flagCount = 2), NOW))
        assertFalse(OfferRules.isPublic(o.copy(flagCount = OfferRules.FLAG_SUSPEND_THRESHOLD), NOW))
    }

    @Test fun validUntilMeansEndOfDayInKarachi() {
        val end = Pkt.endOfDay(LocalDate(2026, 12, 31))
        assertEquals(Instant.parse("2026-12-31T19:00:00Z"), end)   // 00:00 on 1 Jan PKT
    }

    @Test fun headlinePercentIsOnlyClaimedWhenDerivable() {
        assertEquals(30, OfferRules.headlinePercent(offer("o_karahi_family")))
        assertEquals(38, OfferRules.headlinePercent(offer("o_slice_combo")))    // Rs 2,400 -> Rs 1,499 derived from real prices
        assertNull(OfferRules.headlinePercent(offer("o_wrap_free")))             // free item: no honest percentage
    }

    @Test fun verifiedRequiresAnActualReview() {
        val o = offer("o_karahi_family")
        assertTrue(OfferRules.isVerified(o.source))
        assertFalse(OfferRules.isVerified(o.source.copy(reviewedAt = null)))
    }

    @Test fun freshnessLevels() {
        assertEquals(FreshnessLevel.Fresh, Freshness.level(NOW - 5.minutes, NOW))
        assertEquals(FreshnessLevel.Aging, Freshness.level(NOW - 8.hours, NOW))
        assertEquals(FreshnessLevel.Stale, Freshness.level(NOW - 30.hours, NOW))
        assertEquals("Checked 12 min ago", Freshness.label(NOW - 12.minutes, NOW))
    }
}

class DealScoreTests {
    @Test fun scoreIsBoundedAndExplained() {
        val s = DealScorer.score(offer("o_karahi_family"), NOW, 800.0)
        assertTrue(s.total in 0..100)
        assertEquals(s.total, s.parts.sumOf { it.points })
        assertEquals(5, s.parts.size)
        assertTrue(s.parts.all { it.points in 0..it.max })
    }

    @Test fun staleUnverifiedFarOffersScoreLower() {
        val good = DealScorer.score(offer("o_karahi_family"), NOW, 500.0).total
        val weak = DealScorer.score(offer("o_loft_cushion"), NOW, 20_000.0).total
        assertTrue(good > weak, "$good vs $weak")
    }
}

class SearchTests {
    private val gulberg = GeoPoint(31.5120, 74.3430)
    private fun run(text: String = "", f: SearchFilters = SearchFilters(), loc: GeoPoint? = null, page: Int = 0, size: Int = 10) =
        SearchEngine.search(docs(), SearchRequest(text, f, loc, page, size), NOW)

    @Test fun neverReturnsNonPublicOffers() {
        val ids = run(size = 100).hits.map { it.offer.id }
        for (hidden in listOf("o_karahi_feast", "o_karahi_lunchbox", "o_karahi_midnight", "o_karahi_paused", "o_karahi_ended", "o_loft_flash", "o_wrap_flagged"))
            assertFalse(hidden in ids, "$hidden must not be searchable")
        assertTrue("o_karahi_family" in ids)
    }

    @Test fun exactAndMerchantMatches() {
        assertEquals("o_karahi_family", run("karahi").hits.first().offer.id)
        assertTrue(run("brew").hits.all { it.offer.merchantId == "m_brew" })
    }

    @Test fun typoToleranceCorrectsTheQuery() {
        val page = run("pizaa")
        assertEquals("pizza", page.correctedQuery)
        assertTrue(page.hits.any { it.offer.id == "o_slice_combo" })
        assertNull(run("pizza").correctedQuery)
    }

    @Test fun shortWordsAreNotFuzzed() {
        assertEquals(0, run("zzq").total)
    }

    @Test fun romanUrduSynonyms() {
        assertTrue(run("kapray").hits.any { it.offer.category == Category.Fashion })
        assertTrue(run("pitza").hits.any { it.offer.id == "o_slice_combo" })
    }

    @Test fun partialMatchWhenNoOfferHasEveryWord() {
        val page = run("karahi laptop")
        assertTrue(page.partial)
        assertTrue(page.total > 0)
    }

    @Test fun categoryAndPriceAndVerifiedFilters() {
        assertTrue(run(f = SearchFilters(categories = setOf(Category.Cafe)), size = 50).hits.all { it.offer.category == Category.Cafe })
        val cheap = run(f = SearchFilters(maxPrice = Money.rupees(1_500)), size = 50).hits
        assertTrue(cheap.isNotEmpty() && cheap.all { (SearchEngine.effectivePrice(it.offer)?.minor ?: Long.MAX_VALUE) <= 150_000 })
        assertTrue(run(f = SearchFilters(verifiedOnly = true), size = 50).hits.all { OfferRules.isVerified(it.offer.source) })
    }

    @Test fun distanceFilterAndNearestSort() {
        val near = run(f = SearchFilters(maxDistanceKm = 2, sort = SortOrder.Nearest), loc = gulberg, size = 50).hits
        assertTrue(near.isNotEmpty())
        assertTrue(near.all { it.distanceMeters!! <= 2_000.0 })
        assertEquals(near.map { it.distanceMeters }, near.map { it.distanceMeters }.sortedBy { it })
    }

    @Test fun expiryFilter() {
        val today = run(f = SearchFilters(expiry = ExpiryFilter.Today), size = 50).hits
        assertTrue(today.isNotEmpty() && today.all { OfferRules.endingSoon(it.offer, NOW) })
    }

    @Test fun sortsAndPagination() {
        val byEnd = run(f = SearchFilters(sort = SortOrder.EndingSoon), size = 100).hits.map { it.offer.expiresAt }
        assertEquals(byEnd, byEnd.sorted())
        val all = run(size = 100)
        val p0 = run(size = 7, page = 0); val p1 = run(size = 7, page = 1)
        assertEquals(all.total, p0.total)
        assertTrue(p0.hasMore)
        assertEquals(all.hits.take(7).map { it.offer.id }, p0.hits.map { it.offer.id })
        assertTrue(p0.hits.map { it.offer.id }.intersect(p1.hits.map { it.offer.id }.toSet()).isEmpty())
        assertTrue(run(size = 7, page = 99).hits.isEmpty())
    }

    @Test fun suggestions() {
        assertTrue(SearchEngine.suggest(docs(), "kar", NOW).any { it.contains("Karahi", ignoreCase = true) })
        assertTrue(SearchEngine.suggest(docs(), "k", NOW).isEmpty())
    }

    @Test fun levenshteinBoundedExit() {
        assertEquals(1, TextUtil.levenshtein("pizza", "pizaa", 2))
        assertTrue(TextUtil.levenshtein("abcdef", "uvwxyz", 2) > 2)
    }
}

class ProductMatcherTests {
    private val base = "Nova X5 128GB Black"

    @Test fun sameProductWithMarketingNoise() {
        assertEquals(ProductMatcher.Match.Same, ProductMatcher.match(base, "NOVA X5 (128 GB) Black — Official warranty, PTA approved"))
    }

    @Test fun differentStorageIsADifferentVariantNotAMerge() {
        assertEquals(ProductMatcher.Match.DifferentVariant, ProductMatcher.match(base, "Nova X5 256GB Black"))
        assertEquals(ProductMatcher.Match.DifferentVariant, ProductMatcher.match(base, "Nova X5 128GB Blue"))
    }

    @Test fun nearIdenticalModelsAreNeverMerged() {
        assertEquals(ProductMatcher.Match.DifferentModel, ProductMatcher.match(base, "Nova X5 Pro 128GB Black"))
        assertEquals(ProductMatcher.Match.DifferentModel, ProductMatcher.match(base, "Nova X6 128GB Black"))
        assertEquals(ProductMatcher.Match.DifferentModel, ProductMatcher.match("SoundPods Pro 2", "SoundPods Pro"))
    }

    @Test fun missingAttributeIsNotAssumedEqual() {
        assertEquals(ProductMatcher.Match.DifferentVariant, ProductMatcher.match(base, "Nova X5 Black"))
    }

    @Test fun assignReturnsTheUniqueVariantOrNull() {
        val variants = seed().products.first { it.id == "p_nova" }.variants
        assertEquals("v_nova_128_black", ProductMatcher.assign(variants, "Nova X5 128 GB black PTA approved")?.id)
        assertNull(ProductMatcher.assign(variants, "Nova X5 Pro 128GB Black"))
        assertNull(ProductMatcher.assign(variants, "Nova X5"))
    }

    @Test fun connectorTypeIsPartOfTheModel() {
        val pods = seed().products.first { it.id == "p_pods" }.variants
        assertEquals("v_pods_usbc", ProductMatcher.assign(pods, "SoundPods Pro 2 USB-C case")?.id)
        assertEquals("v_pods_lightning", ProductMatcher.assign(pods, "SoundPods Pro 2 Lightning case")?.id)
    }
}

class AlertEvaluatorTests {
    private var n = 0
    private fun id() = "a${n++}"
    private val prefs = UserPrefs(quietHours = false)
    private fun variantWatch(target: Long? = null, baseline: Long = 100_000, last: Long? = null) = WatchItem(
        "w1", WatchKind.Variant, "v1", "p1", "Nova X5 128GB", "", target?.let(Money::rupees), true, true, NOW - 5.days,
        Money.rupees(baseline), last?.let(Money::rupees),
    )

    private fun eval(w: WatchItem, price: Long?, p: UserPrefs = prefs, recent: List<AlertEvent> = emptyList(), now: Instant = NOW) =
        AlertEvaluator.evaluateWatchlist(now, p, listOf(w), mapOf("v1" to price?.let(Money::rupees)), emptyMap(), recent, ::id)

    @Test fun targetHitFiresOnceAndRemembersThePrice() {
        val d = eval(variantWatch(target = 90_000), 89_000).single()
        assertEquals(AlertType.PriceTarget, d.event.type)
        assertEquals(Money.rupees(89_000), d.updatedWatch!!.lastNotified)
        // same price again: no repeat
        assertTrue(eval(d.updatedWatch!!, 89_000).isEmpty())
        // lower price again: alert again
        assertEquals(1, eval(d.updatedWatch!!, 85_000).size)
    }

    @Test fun dropOfFivePercentOrMoreFires_smallerDoesNot() {
        assertEquals(AlertType.PriceDrop, eval(variantWatch(), 94_000).single().event.type)
        assertTrue(eval(variantWatch(), 96_000).isEmpty())
        assertTrue(eval(variantWatch(), null).isEmpty())
    }

    @Test fun priceAlertsRespectPreferences() {
        assertTrue(eval(variantWatch(target = 90_000), 80_000, prefs.copy(notifyPriceDrop = false)).isEmpty())
    }

    @Test fun expiryReminderOncePerDay() {
        val o = offer("o_slice_combo")   // ends in ~2.4h
        val w = WatchItem("w2", WatchKind.Offer, o.id, null, o.title, "", null, true, true, NOW)
        val first = AlertEvaluator.evaluateWatchlist(NOW, prefs, listOf(w), emptyMap(), mapOf(o.id to o), emptyList(), ::id)
        assertEquals(AlertType.ExpiringSoon, first.single().event.type)
        val again = AlertEvaluator.evaluateWatchlist(NOW + 1.hours, prefs, listOf(w), emptyMap(), mapOf(o.id to o), first.map { it.event }, ::id)
        assertTrue(again.isEmpty())
        val far = offer("o_loft_dinner").let { AlertEvaluator.evaluateWatchlist(NOW, prefs, listOf(w.copy(refId = it.id)), emptyMap(), mapOf(it.id to it), emptyList(), ::id) }
        assertTrue(far.isEmpty(), "offers not ending within 24h don't trigger")
    }

    @Test fun quietHoursAndDigestSuppressPushButKeepTheInboxEntry() {
        val night = Instant.parse("2026-12-08T18:30:00Z")   // 23:30 PKT
        val quiet = eval(variantWatch(target = 90_000), 80_000, UserPrefs(quietHours = true), now = night).single()
        assertFalse(quiet.event.pushed)
        val digest = eval(variantWatch(target = 90_000), 80_000, prefs.copy(alertFrequency = AlertFrequency.DailyDigest)).single()
        assertFalse(digest.event.pushed)
        assertTrue(eval(variantWatch(target = 90_000), 80_000).single().event.pushed)
    }

    @Test fun dailyPushCap() {
        val recent = (1..AlertEvaluator.MAX_PUSHES_PER_DAY).map { AlertEvent("r$it", AlertType.Info, "t", "b", createdAt = NOW - 1.hours, pushed = true) }
        assertFalse(eval(variantWatch(target = 90_000), 80_000, recent = recent).single().event.pushed)
    }

    @Test fun newNearbyIsSummarisedAndCappedToOnePerDay() {
        val offers = listOf(offer("o_brew_bogo"), offer("o_karahi_family"))
        val ev = AlertEvaluator.evaluateNewNearby(NOW, prefs, offers, { 900.0 }, emptyList(), ::id)
        assertNotNull(ev); assertEquals(AlertType.NewNearby, ev.type); assertTrue(ev.title.startsWith("2 new deals"))
        assertNull(AlertEvaluator.evaluateNewNearby(NOW + 1.hours, prefs, offers, { 900.0 }, listOf(ev), ::id))
        assertNull(AlertEvaluator.evaluateNewNearby(NOW, prefs, offers, { 30_000.0 }, emptyList(), ::id), "outside radius")
        assertNull(AlertEvaluator.evaluateNewNearby(NOW, prefs.copy(notifyNearby = false), offers, { 900.0 }, emptyList(), ::id))
        assertNull(AlertEvaluator.evaluateNewNearby(NOW, prefs.copy(interests = setOf(Category.Beauty)), offers, { 900.0 }, emptyList(), ::id))
    }
}

class ValidatorTests {
    private fun draft(block: OfferDraftInput.() -> OfferDraftInput = { this }) = OfferDraftInput(
        title = "Flat 30% off Family Karahi", kind = DiscountKind.Percent, percent = 30, originalPriceRupees = 3200, offerPriceRupees = 2240,
        conditions = listOf("Dine-in only"), steps = listOf("Show the code"), startsAt = NOW, expiresAt = NOW + 14.days, branchIds = listOf("b1"),
    ).block()

    private fun fields(d: OfferDraftInput) = OfferValidator.validate(d, NOW).map { it.field }.toSet()

    @Test fun aGoodDraftPasses() = assertTrue(OfferValidator.validate(draft(), NOW).isEmpty())

    @Test fun titleRules() {
        assertTrue(DraftField.Title in fields(draft { copy(title = "Sale") }))
        assertTrue(DraftField.Title in fields(draft { copy(title = "FLAT THIRTY PERCENT OFF EVERYTHING") }))
        assertTrue(DraftField.Title in fields(draft { copy(title = "Guaranteed lowest price in Lahore") }))
    }

    @Test fun bigDiscountsNeedAReferencePrice() {
        assertTrue(DraftField.Prices in fields(draft { copy(percent = 70, originalPriceRupees = null, offerPriceRupees = null) }))
        assertTrue(OfferValidator.validate(draft { copy(percent = 70, originalPriceRupees = 5000, offerPriceRupees = 1500) }, NOW).isEmpty())
        assertTrue(DraftField.Discount in fields(draft { copy(percent = 95) }))
    }

    @Test fun inflatedOrBackwardsPricesAreRejected() {
        assertTrue(DraftField.Prices in fields(draft { copy(offerPriceRupees = 4000) }))
        assertTrue(DraftField.Prices in fields(draft { copy(kind = DiscountKind.FixedPrice, fixedPriceRupees = 3000, originalPriceRupees = 2000) }))
    }

    @Test fun dateRules() {
        assertTrue(DraftField.Dates in fields(draft { copy(expiresAt = NOW + 10.minutes) }))
        assertTrue(DraftField.Dates in fields(draft { copy(expiresAt = NOW + 200.days) }))
        assertTrue(DraftField.Dates in fields(draft { copy(startsAt = NOW - 5.days, expiresAt = NOW + 3.days) }))
    }

    @Test fun termsStepsAndBranchesAreMandatory() {
        val f = fields(draft { copy(conditions = emptyList(), steps = listOf(" "), branchIds = emptyList()) })
        assertTrue(DraftField.Terms in f && DraftField.Steps in f && DraftField.Branches in f)
    }
}
