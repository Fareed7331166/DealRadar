package com.dealradar.data.remote

import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.logic.PhoneNumbers
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.PriceObservation
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.ProductVariant
import com.dealradar.domain.model.SellerPrice
import com.dealradar.domain.model.SourceType
import kotlinx.datetime.Instant

/**
 * Putting merchants and products into the catalogue. Admin only (the engine checks the role before calling in here).
 *
 * [owners] maps a merchant's sign-in phone (+92 form) to its merchant id. It is how a freshly created merchant can sign in
 * with no hand-edited database: the host consults it when deciding someone's role.
 */
internal class CatalogAdmin(
    private val s: SeedState,
    private val owners: MutableMap<String, String>,
    private val now: () -> Instant,
    private val nextId: (String) -> String,
    /** Phones that already mean something else (the demo accounts), so they can't be given to a new merchant. */
    private val reservedPhones: Set<String>,
) {
    // Listed by name: a stable order that survives a restart (the database does not remember the order things were added in).
    fun merchants(): List<AdminMerchant> = s.merchants.sortedBy { it.name.lowercase() }.map { m ->
        val offers = s.offers.filter { it.merchantId == m.id }
        AdminMerchant(
            m, s.branches.filter { it.merchantId == m.id }.sortedBy { it.name.lowercase() }, owners.filterValues { it == m.id }.keys.sorted(),
            offers = offers.size, liveOffers = offers.count { it.state == OfferState.Active || it.state == OfferState.Approved },
        )
    }

    fun products(): List<AdminProduct> = s.products.sortedWith(compareBy({ it.brand.lowercase() }, { it.name.lowercase() })).map { p ->
        val variantIds = p.variants.map { it.id }.toSet()
        AdminProduct(p, s.sellerPrices.count { it.variantId in variantIds })
    }

    fun createMerchant(input: MerchantInput): AdminMerchant {
        val errors = CatalogValidator.merchant(input)
        if (errors.isNotEmpty()) throw BackendError(422, "validation_failed", errors.joinToString(" "))
        val name = CatalogValidator.tidy(input.name)
        if (s.merchants.any { CatalogValidator.sameName(it.name, name) })
            throw BackendError(409, "duplicate_merchant", "A merchant called “$name” already exists.")
        val owner = PhoneNumbers.normalizePk(input.ownerPhone)!!   // validated above
        if (owner in owners || owner.filter { it.isDigit() } in reservedPhones)
            throw BackendError(409, "owner_in_use", "That mobile number already signs in as another merchant (or is reserved). Use a different number.")

        val m = Merchant(
            id = nextId("m"), name = name, category = input.category, tagline = CatalogValidator.tidy(input.tagline),
            verified = input.verified, palette = s.merchants.size % PALETTES, ratingTenths = null,
            phone = input.contactPhone?.trim()?.takeIf { it.isNotEmpty() },
        )
        val b = input.branch
        val branch = Branch(
            id = nextId("b"), merchantId = m.id, name = CatalogValidator.tidy(b.name), area = CatalogValidator.tidy(b.area),
            address = CatalogValidator.tidy(b.address), geo = GeoPoint(b.lat, b.lon), hours = CatalogValidator.tidy(b.hours).ifEmpty { "11:00 – 23:00" },
        )
        s.merchants = s.merchants + m
        s.branches = s.branches + branch
        owners[owner] = m.id
        return AdminMerchant(m, listOf(branch), listOf(owner), offers = 0, liveOffers = 0)
    }

    fun createProduct(input: ProductInput): AdminProduct {
        val errors = CatalogValidator.product(input)
        if (errors.isNotEmpty()) throw BackendError(422, "validation_failed", errors.joinToString(" "))
        val name = CatalogValidator.tidy(input.name)
        val brand = CatalogValidator.tidy(input.brand)
        if (s.products.any { CatalogValidator.sameName(it.name, name) && CatalogValidator.sameName(it.brand, brand) })
            throw BackendError(409, "duplicate_product", "$brand $name is already in the catalogue.")

        val t = now()
        val productId = nextId("p")
        val prices = mutableListOf<SellerPrice>()
        val variants = input.variants.map { v ->
            val variant = ProductVariant(
                id = nextId("v"), productId = productId, label = CatalogValidator.tidy(v.label),
                attributes = v.specs.entries.associate { CatalogValidator.tidy(it.key) to CatalogValidator.tidy(it.value) },
            )
            v.prices.forEach { p ->
                prices += SellerPrice(
                    id = nextId("sp"), variantId = variant.id, sellerName = CatalogValidator.tidy(p.sellerName), kind = p.kind,
                    price = Money.rupees(p.priceRupees), delivery = p.deliveryRupees?.let(Money::rupees), mandatoryFees = p.feesRupees?.let(Money::rupees),
                    condition = p.condition, warranty = p.warranty?.let { CatalogValidator.tidy(it) }?.takeIf { it.isNotEmpty() },
                    inStock = p.inStock, checkedAt = t, source = SourceType.Editorial, url = p.url?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            variant
        }
        val product = Product(productId, name, brand, input.category, variants, OfferArt(s.products.size % PALETTES, glyphFor(input.category)))
        s.products = s.products + product
        s.sellerPrices.addAll(prices)
        // The price history starts with today's lowest delivered price, so the chart and "good time to buy" have a first point.
        for (v in variants) {
            val low = prices.filter { it.variantId == v.id && it.inStock && it.condition == ItemCondition.New }.minOfOrNull { it.total } ?: continue
            s.history[v.id] = mutableListOf(PriceObservation(v.id, t, low))
        }
        return AdminProduct(product, prices.size)
    }

    private fun glyphFor(c: Category) = when (c) {
        Category.Electronics -> "phone"; Category.Fashion -> "shirt"; Category.Home -> "sofa"; Category.Beauty -> "sparkle"
        Category.Grocery -> "bag"; Category.Fitness -> "dumbbell"; Category.Entertainment -> "gamepad"; Category.Food -> "plate"; Category.Cafe -> "coffee"
    }

    private companion object { const val PALETTES = 12 }
}
