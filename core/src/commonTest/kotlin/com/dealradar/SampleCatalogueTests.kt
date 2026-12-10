package com.dealradar

import com.dealradar.data.remote.SeedData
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
        assertTrue(seed.products.size >= 12, "at least a dozen products")
        assertTrue(seed.products.map { it.category }.toSet().size >= 5, "across several categories")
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
}
