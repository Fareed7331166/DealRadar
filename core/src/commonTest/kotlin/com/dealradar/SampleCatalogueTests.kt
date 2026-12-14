package com.dealradar

import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.VerificationStatus
import com.dealradar.domain.model.toDraftInput
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.SellerKind
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The made-up Lahore catalogue that fills the demo build and, with `seed-demo`, a new Firestore: it must hang together. */
/** What one bank-page offer must say: percent, most off in rupees, the last live day, and the card kind. */
private data class Ex(val percent: Int, val cap: Long, val ends: String, val kind: CardKind)

class SampleCatalogueTests {
    private val seed = SeedData.build(Clock.System.now())
    private val variants = seed.products.flatMap { it.variants }

    @Test fun thereAreEnoughDifferentProductsToTryComparisonOn() {
        assertTrue(seed.products.size >= 60, "at least sixty products")
        assertTrue(seed.products.map { it.category }.toSet().size >= 7, "across seven categories")
        for (c in seed.products.map { it.category }.toSet()) assertTrue(seed.products.count { it.category == c } >= 4, "at least four products in $c, so a category is worth browsing")
        assertEquals(seed.products.size, seed.products.map { it.id }.toSet().size, "product ids are unique")
        assertEquals(variants.size, variants.map { it.id }.toSet().size, "variant ids are unique")
        assertTrue(seed.products.all { p -> p.variants.isNotEmpty() && p.variants.all { it.productId == p.id } }, "every variant belongs to its product")
    }

    @Test fun everyVariantHasPricesFromSeveralSellersAndAPriceHistory() {
        for (v in variants) {
            val prices = seed.sellerPrices.filter { it.variantId == v.id }
            assertTrue(prices.size >= 2, "${v.id} has at least two sellers to compare")
            assertTrue(prices.any { it.inStock && it.condition == ItemCondition.New }, "${v.id} can be bought new somewhere")
            assertTrue((seed.history[v.id]?.size ?: 0) >= 30, "${v.id} has a price history")
        }
    }

    @Test fun noPriceRefersToAVariantOrABranchThatDoesNotExist() {
        val variantIds = variants.map { it.id }.toSet(); val branchIds = seed.branches.map { it.id }.toSet()
        assertTrue(seed.sellerPrices.all { it.variantId in variantIds }, "every price belongs to a variant")
        assertTrue(seed.sellerPrices.filter { it.branchId != null }.all { it.branchId in branchIds }, "every shop price points at a real branch")
        assertTrue(seed.sellerPrices.filter { it.kind == SellerKind.LocalShop }.all { it.branchId != null }, "and every local shop has one, so distance can be shown")
        assertEquals(seed.sellerPrices.size, seed.sellerPrices.map { it.id }.toSet().size, "price ids are unique")
        assertTrue(seed.sellerPrices.all { it.price.minor > 0 }, "no free or negative prices")
    }

    /** Compare opens only from an offer that names its product, so a product with no such offer can never be seen in the app. */
    @Test fun everyProductCanBeReachedFromALiveOffer() {
        val linked = seed.offers.filter { it.productId != null && it.state == com.dealradar.domain.model.OfferState.Active }.map { it.productId }.toSet()
        for (p in seed.products) assertTrue(p.id in linked, "${p.id} has an offer that opens its comparison")
        assertTrue(seed.offers.mapNotNull { it.productId }.all { id -> seed.products.any { it.id == id } }, "no offer points at an unknown product")
        assertEquals(seed.offers.size, seed.offers.map { it.id }.toSet().size, "offer ids are unique")
    }

    @Test fun aLinkedOffersPriceMatchesWhatTheShopCharges() {
        val shops = seed.sellerPrices.filter { it.kind == SellerKind.LocalShop && it.inStock }
        for (o in seed.offers.filter { it.productId != null && it.offerPrice != null }) {
            val product = seed.products.first { it.id == o.productId }
            val shopPrices = shops.filter { sp -> sp.branchId in o.branchIds && product.variants.any { it.id == sp.variantId } }.map { it.price.minor }
            assertTrue(o.offerPrice!!.minor in shopPrices, "${o.id}: the offer price is a price one of its own branches charges for the product")
        }
    }

    @Test fun everyOfferBelongsToARealMerchantAndItsOwnBranches() {
        for (o in seed.offers) {
            assertTrue(seed.merchants.any { it.id == o.merchantId }, "${o.id} has a merchant")
            assertTrue(o.branchIds.all { b -> seed.branches.any { it.id == b && it.merchantId == o.merchantId } }, "${o.id} lists only its merchant's branches")
        }
    }

    @Test fun theSampleHasBankCardDiscountsOfBothKindsThatPassAMerchantsOwnRules() {
        val now = Clock.System.now()
        val withCards = seed.offers.filter { it.cardOffers.isNotEmpty() }
        assertTrue(withCards.size >= 12, "enough card offers to try the filter and the card chips")
        assertTrue(withCards.any { it.cardOnly } && withCards.any { !it.cardOnly }, "both extras on top of an offer and card-only offers")
        assertTrue(withCards.map { c -> c.cardOffers.map { it.bank } }.flatten().toSet().size >= 8, "from several banks")
        for (o in withCards) {
            val errors = OfferValidator.validate(o.toDraftInput(), now).filter { it.field == DraftField.Cards }
            assertTrue(errors.isEmpty(), "${o.id}: ${errors.map { it.message }}")
            if (o.cardOnly) assertEquals((o.discount as Discount.Percent).percent, o.cardOffers.maxOf { it.percent }, "${o.id}: a card-only offer's headline is its card discount")
        }
    }

    @Test fun theFoodPicturesMatchTheOffersTheyAreOn() {
        val food = com.dealradar.art.FoodArt
        val onPictures = seed.offers.filter { food.has(it.art.glyph) }
        // a picture of a dish only goes on food, cafés and groceries (the tea): never on a kettle, a laptop or a dinner set
        val allowed = setOf(com.dealradar.domain.model.Category.Food, com.dealradar.domain.model.Category.Cafe, com.dealradar.domain.model.Category.Grocery)
        assertTrue(onPictures.all { it.category in allowed }, "wrong picture on: " + onPictures.filter { it.category !in allowed }.map { it.id })
        // and the sample shows every kind (a pizza, a burger, a coffee ...) so they can all be seen
        val shown = seed.offers.filter { it.state == com.dealradar.domain.model.OfferState.Active }.map { it.art.glyph }.toSet()
        assertTrue(shown.containsAll(food.names), "pictures no live sample offer uses: " + (food.names - shown))
        // a food offer whose own words name a different dish than its picture says would be wrong on screen
        for (o in seed.offers.filter { it.category == com.dealradar.domain.model.Category.Food && food.has(it.art.glyph) }) {
            val named = food.suggest(o.title)
            if (named != null) assertEquals(named, o.art.glyph, "${o.id}: “${o.title}” shows a ${o.art.glyph}")
        }
        assertTrue(seed.offers.any { it.art.glyph == "burger" && it.title.lowercase().contains("burger") }, "a burger offer with a burger")
        assertTrue(seed.offers.any { it.art.glyph == "pizza" && it.title.lowercase().contains("pizza") }, "a pizza offer with a pizza")
    }

    /**
     * The real restaurants copied from Bank AL Habib's own pages (read through web-search results that quote them). They must say where they came from, claim nothing the page
     * did not (no rating, no branches, no saves), link to that page, and stop being live on the date the bank printed. The clock is
     * fixed so this does not turn into a time bomb once those dates pass.
     */
    @Test fun theBankSiteRestaurantsAreDatedUnverifiedAndLinkToTheBanksOwnPage() {
        val december = Instant.parse("2026-12-15T10:00:00Z")
        val s = SeedData.build(december)
        val web = s.offers.filter { it.source.reference.startsWith("web:") }
        // id to (percent, most off in rupees, last live day, card kind). The MM Alam Road ones are the Signature and Platinum credit pages too.
        val platinum = "https://www.bankalhabib.com/discounts-platinum/"
        val expected = mapOf(
            "o_bank_jade" to Ex(30, 3_000L, "2027-02-28T18:59:00Z", CardKind.Debit), "o_bank_chinatown" to Ex(30, 3_000L, "2027-02-28T18:59:00Z", CardKind.Debit),
            "o_bank_barbq" to Ex(15, 1_500L, "2027-01-31T18:59:00Z", CardKind.Debit), "o_bank_marcopolo" to Ex(30, 3_000L, "2027-05-31T18:59:00Z", CardKind.Debit),
            "o_bank_pfchangs_signature" to Ex(30, 3_000L, "2027-03-30T18:59:00Z", CardKind.Any), "o_bank_pfchangs_credit" to Ex(20, 2_000L, "2027-05-31T18:59:00Z", CardKind.Credit),
            "o_bank_aylanto_platinum" to Ex(35, 5_000L, "2027-06-30T18:59:00Z", CardKind.Debit), "o_bank_aylanto_signature" to Ex(50, 7_000L, "2027-06-30T18:59:00Z", CardKind.Any),
            "o_bank_spicebazaar" to Ex(15, 1_500L, "2027-02-28T18:59:00Z", CardKind.Debit),
            // read on 14 December 2026: four Signature pages (kind not stated) and two Platinum debit pages
            "o_bank_mandarin" to Ex(30, 3_000L, "2027-02-28T18:59:00Z", CardKind.Any), "o_bank_tayto" to Ex(30, 3_000L, "2027-02-28T18:59:00Z", CardKind.Any),
            "o_bank_kitchencuisine" to Ex(30, 1_500L, "2027-04-30T18:59:00Z", CardKind.Any), "o_bank_carnivore" to Ex(30, 3_000L, "2027-03-31T18:59:00Z", CardKind.Any),
            "o_bank_asianwok" to Ex(20, 2_000L, "2027-02-28T18:59:00Z", CardKind.Debit), "o_bank_eggspectation" to Ex(20, 2_000L, "2027-02-28T18:59:00Z", CardKind.Debit),
            // read on 14 December 2026 in a second search: Loafology and Monal's Platinum debit pages, Monal's Signature page (kind not stated)
            "o_bank_loafology" to Ex(20, 2_000L, "2027-05-31T18:59:00Z", CardKind.Debit), "o_bank_monal_platinum" to Ex(20, 2_000L, "2027-02-28T18:59:00Z", CardKind.Debit),
            "o_bank_monal_signature" to Ex(30, 3_000L, "2027-02-28T18:59:00Z", CardKind.Any),
        )
        assertEquals(expected.keys, web.map { it.id }.toSet())
        for (o in web) {
            val (percent, cap, ends, kind) = expected.getValue(o.id)
            val url = o.source.reference.removePrefix("web:")
            assertTrue(url.startsWith("https://www.bankalhabib.com/"), "${o.id}: the source is the bank's own page")
            assertTrue(o.id !in setOf("o_bank_jade", "o_bank_chinatown", "o_bank_barbq", "o_bank_marcopolo") || url.startsWith(platinum), "${o.id}: the first four are Platinum debit pages")
            assertEquals(url, o.affiliateUrl, "${o.id}: “Open offer” goes to that page")
            assertEquals(SourceType.WebPage, o.source.type); assertEquals(VerificationStatus.Unverified, o.source.verification)
            assertTrue(o.source.checkedAt <= december, "${o.id}: never checked in the future")
            assertTrue(o.branchIds.isEmpty() && o.saves == 0 && o.views == 0, "${o.id}: no branches, saves or views were invented")
            assertTrue(o.cardOnly && o.cardOffers.size == 1)
            val card = o.cardOffers.single()
            assertEquals("Bank Al Habib", card.bank); assertEquals(kind, card.kind)
            assertEquals(percent, card.percent); assertEquals(Money.rupees(cap), card.maxOff); assertEquals(percent, (o.discount as Discount.Percent).percent)
            assertEquals(Instant.parse(ends), o.expiresAt)
            assertTrue(OfferRules.isPublic(o, december), "${o.id}: live in December")
            assertFalse(OfferRules.isPublic(o, Instant.parse(ends) + kotlin.time.Duration.parse("1m")), "${o.id}: over after the bank's end date")
            assertTrue(o.terms.conditions.any { it.startsWith("Valid until") } && o.terms.conditions.any { it.contains("DealRadar has not checked") })
            val m = s.merchants.single { it.id == o.merchantId }
            assertTrue(m.ratingTenths == null && m.phone == null && !m.verified, "${o.id}: the restaurant has no invented rating, phone or tick")
        }
        // and a clock earlier than the day the page was read still shows a sensible "checked" time
        val early = Instant.parse("2026-12-08T10:00:00Z")
        assertTrue(SeedData.build(early).offers.filter { it.source.reference.startsWith("web:") }.all { it.source.checkedAt < early })
    }

    /** What the MM Alam Road restaurants claim, and what they must not: only the outlet and card terms the bank printed, and an honest note where the page was silent. */
    @Test fun theMmAlamRoadRestaurantsClaimOnlyWhatTheBankPrinted() {
        val s = SeedData.build(Instant.parse("2026-12-11T10:00:00Z"))
        val mmr = mapOf("m_web_pfchangs" to "17 C1", "m_web_aylanto" to "12/C-1", "m_web_spicebazaar" to "T Block")
        for ((id, address) in mmr) {
            val m = s.merchants.single { it.id == id }
            assertTrue("MM Alam Road" in m.name, "$id is named with its road")
            val offers = s.offers.filter { it.merchantId == id }
            assertTrue(offers.isNotEmpty(), "$id has a card offer")
            for (o in offers) {
                assertTrue(o.terms.conditions.any { address in it && "MM Alam Road" in it }, "${o.id}: the outlet is the address the bank printed")
                assertTrue(o.branchIds.isEmpty(), "${o.id}: no branch or coordinates were invented")
            }
        }
        val signature = s.offers.filter { "signature" in it.tags }
        assertEquals(
            setOf("o_bank_pfchangs_signature", "o_bank_aylanto_signature", "o_bank_mandarin", "o_bank_tayto", "o_bank_kitchencuisine", "o_bank_carnivore", "o_bank_monal_signature"),
            signature.map { it.id }.toSet(),
        )
        assertTrue(signature.all { o -> o.terms.conditions.any { "does not say whether that means credit, debit or both" in it } }, "a Signature card is not guessed to be credit or debit")
        assertTrue(signature.all { it.cardOffers.single().kind == CardKind.Any })
        // the two Café Aylanto and P.F. Chang's offers do not replace each other: a shopper holding either card finds the right one
        assertEquals(setOf(30, 20), s.offers.filter { it.merchantId == "m_web_pfchangs" }.map { (it.discount as Discount.Percent).percent }.toSet())
        assertEquals(setOf(35, 50), s.offers.filter { it.merchantId == "m_web_aylanto" }.map { (it.discount as Discount.Percent).percent }.toSet())
        assertEquals(setOf(30, 20), s.offers.filter { it.merchantId == "m_web_monal" }.map { (it.discount as Discount.Percent).percent }.toSet())
    }
}
