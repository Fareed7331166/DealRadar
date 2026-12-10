package com.dealradar

import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.toDraftInput
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.SellerKind
import kotlinx.datetime.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The made-up Lahore catalogue that fills the demo build and, with `seed-demo`, a new Firestore: it must hang together. */
class SampleCatalogueTests {
    private val seed = SeedData.build(Clock.System.now())
    private val variants = seed.products.flatMap { it.variants }

    @Test fun thereAreEnoughDifferentProductsToTryComparisonOn() {
        assertTrue(seed.products.size >= 30, "at least thirty products")
        assertTrue(seed.products.map { it.category }.toSet().size >= 7, "across seven categories")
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
}
