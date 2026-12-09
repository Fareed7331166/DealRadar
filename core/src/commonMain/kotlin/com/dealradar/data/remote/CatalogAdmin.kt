package com.dealradar.data.remote

import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.logic.PhoneNumbers
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.MerchantUpdate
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
    /** Why a merchant must not be deleted (codes customers hold, ad money), or null when nothing needs keeping. [offerIds] are its offers. */
    private val historyOf: (merchantId: String, offerIds: Set<String>) -> String? = { _, _ -> null },
    /** Told when offers are deleted along with their merchant, so the engine can drop what it keeps about them. */
    private val offersRemoved: (Set<String>) -> Unit = {},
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
        val branch = newBranch(m.id, input.branch)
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

    // ---- merchants: change ---------------------------------------------------------------------------------------------

    private fun merchant(id: String) = s.merchants.firstOrNull { it.id == id } ?: throw BackendError(404, "not_found", "We couldn't find that merchant.")
    private fun view(id: String): AdminMerchant = merchants().first { it.merchant.id == id }
    private fun fail(errors: List<com.dealradar.domain.logic.CatalogError>): Nothing =
        throw BackendError(422, "validation_failed", errors.joinToString(" "))

    private fun newBranch(merchantId: String, b: BranchInput, id: String = nextId("b")) = Branch(
        id = id, merchantId = merchantId, name = CatalogValidator.tidy(b.name), area = CatalogValidator.tidy(b.area),
        address = CatalogValidator.tidy(b.address), geo = GeoPoint(b.lat, b.lon), hours = CatalogValidator.tidy(b.hours).ifEmpty { "11:00 – 23:00" },
    )

    fun updateMerchant(id: String, input: MerchantUpdate): AdminMerchant {
        val old = merchant(id)
        val errors = CatalogValidator.merchantUpdate(input)
        if (errors.isNotEmpty()) fail(errors)
        val name = CatalogValidator.tidy(input.name)
        if (s.merchants.any { it.id != id && CatalogValidator.sameName(it.name, name) })
            throw BackendError(409, "duplicate_merchant", "A merchant called “$name” already exists.")
        val owner = input.ownerPhone.takeIf { it.isNotBlank() }?.let { PhoneNumbers.normalizePk(it)!! }   // validated above
        val current = owners.filterValues { it == id }.keys
        val changesOwner = owner != null && owner !in current
        if (owner != null && changesOwner && (owner in owners || owner.filter { it.isDigit() } in reservedPhones))
            throw BackendError(409, "owner_in_use", "That mobile number already signs in as another merchant (or is reserved). Use a different number.")
        s.merchants = s.merchants.map {
            if (it.id != id) it else old.copy(
                name = name, category = input.category, tagline = CatalogValidator.tidy(input.tagline), verified = input.verified,
                phone = input.contactPhone?.trim()?.takeIf { p -> p.isNotEmpty() },
            )
        }
        // A different number replaces every sign-in number this merchant had. Keeping the number it already has changes nothing.
        if (owner != null && changesOwner) { owners.keys.removeAll(current); owners[owner] = id }
        return view(id)
    }

    /**
     * Takes every public offer of this merchant off the shop window and stops it from publishing more, until [reinstate]. Boosts of those
     * offers end by themselves (the unspent budget goes back to the merchant's balance). Offers a merchant paused are left paused.
     */
    fun suspend(id: String): AdminMerchant {
        val m = merchant(id)
        if (m.suspended) return view(id)
        s.merchants = s.merchants.map { if (it.id == id) it.copy(suspended = true) else it }
        for (i in s.offers.indices) {
            val o = s.offers[i]
            if (o.merchantId == id && (o.state == OfferState.Active || o.state == OfferState.Approved)) s.offers[i] = o.copy(state = OfferState.Suspended)
        }
        return view(id)
    }

    /** Puts back what [suspend] took down. Nothing else in the system sets an offer to Suspended, so these are exactly the ones it took. */
    fun reinstate(id: String): AdminMerchant {
        val m = merchant(id)
        if (!m.suspended) return view(id)
        s.merchants = s.merchants.map { if (it.id == id) it.copy(suspended = false) else it }
        for (i in s.offers.indices) {
            val o = s.offers[i]
            if (o.merchantId == id && o.state == OfferState.Suspended) s.offers[i] = o.copy(state = OfferState.Approved)
        }
        return view(id)
    }

    /**
     * Removes a merchant that was added by mistake or never traded: its branches, offers and sign-in go with it. A merchant whose offers
     * customers have claimed codes for, or that has ad money history, is kept (suspend it instead): those records must not vanish.
     */
    fun deleteMerchant(id: String) {
        merchant(id)
        val offerIds = s.offers.filter { it.merchantId == id }.map { it.id }.toSet()
        historyOf(id, offerIds)?.let {
            throw BackendError(409, "merchant_has_history", "This merchant can't be deleted because $it. Suspend it instead: its offers disappear for shoppers and nothing is lost.")
        }
        s.merchants = s.merchants.filter { it.id != id }
        s.branches = s.branches.filter { it.merchantId != id }
        s.offers.removeAll { it.id in offerIds }
        owners.values.removeAll { it == id }
        if (offerIds.isNotEmpty()) offersRemoved(offerIds)
    }

    // ---- branches ------------------------------------------------------------------------------------------------------

    private fun checkBranch(merchantId: String, input: BranchInput, selfId: String?) {
        val errors = CatalogValidator.branch(input)
        if (errors.isNotEmpty()) fail(errors)
        val name = CatalogValidator.tidy(input.name)
        if (s.branches.any { it.merchantId == merchantId && it.id != selfId && CatalogValidator.sameName(it.name, name) })
            throw BackendError(409, "duplicate_branch", "This merchant already has a branch called “$name”.")
    }

    fun addBranch(merchantId: String, input: BranchInput): AdminMerchant {
        merchant(merchantId)
        if (s.branches.count { it.merchantId == merchantId } >= CatalogValidator.MAX_BRANCHES)
            throw BackendError(422, "validation_failed", "Branches: at most ${CatalogValidator.MAX_BRANCHES} per merchant.")
        checkBranch(merchantId, input, null)
        s.branches = s.branches + newBranch(merchantId, input)
        return view(merchantId)
    }

    private fun branch(id: String) = s.branches.firstOrNull { it.id == id } ?: throw BackendError(404, "not_found", "We couldn't find that branch.")

    fun updateBranch(branchId: String, input: BranchInput): AdminMerchant {
        val old = branch(branchId)
        checkBranch(old.merchantId, input, branchId)
        s.branches = s.branches.map { if (it.id == branchId) newBranch(old.merchantId, input, branchId) else it }
        return view(old.merchantId)
    }

    /**
     * Offers say where they are valid, so a merchant keeps at least one branch, and a branch that is the only place a live or pending
     * offer can be used stays until that offer is dealt with. Offers valid at several branches simply lose this one.
     */
    fun deleteBranch(branchId: String): AdminMerchant {
        val b = branch(branchId)
        if (s.branches.count { it.merchantId == b.merchantId } <= 1)
            throw BackendError(409, "last_branch", "A merchant needs at least one branch. Add the new branch first, then remove this one.")
        val pending = setOf(OfferState.Submitted, OfferState.Approved, OfferState.Active, OfferState.Paused)
        s.offers.firstOrNull { it.merchantId == b.merchantId && it.state in pending && it.branchIds == listOf(branchId) }?.let {
            throw BackendError(409, "branch_in_use", "The offer “${it.title}” can only be used at this branch. Add another branch to it, or end it, first.")
        }
        for (i in s.offers.indices) {
            val o = s.offers[i]
            if (branchId in o.branchIds) s.offers[i] = o.copy(branchIds = o.branchIds - branchId)
        }
        s.branches = s.branches.filter { it.id != branchId }
        return view(b.merchantId)
    }

    // ---- products: change ----------------------------------------------------------------------------------------------

    private fun product(id: String) = s.products.firstOrNull { it.id == id } ?: throw BackendError(404, "not_found", "We couldn't find that product.")

    fun productDetail(id: String): AdminProductDetail {
        val p = product(id)
        val variantIds = p.variants.map { it.id }.toSet()
        val order = p.variants.withIndex().associate { it.value.id to it.index }
        return AdminProductDetail(p, s.sellerPrices.filter { it.variantId in variantIds }.sortedBy { order[it.variantId] })
    }

    /**
     * Replaces the product with what the admin sent. Ids tie each variant and price to what already exists, so watchers of a variant keep
     * following it; anything without an id is new, and anything left out is removed. A price that changed (or every price, when the admin
     * says they just checked them all) is stamped as checked now, and a variant whose lowest delivered price moved gets a new history point.
     */
    fun updateProduct(id: String, input: ProductInput): AdminProduct {
        val old = product(id)
        val errors = CatalogValidator.product(input)
        if (errors.isNotEmpty()) fail(errors)
        val name = CatalogValidator.tidy(input.name)
        val brand = CatalogValidator.tidy(input.brand)
        if (s.products.any { it.id != id && CatalogValidator.sameName(it.name, name) && CatalogValidator.sameName(it.brand, brand) })
            throw BackendError(409, "duplicate_product", "$brand $name is already in the catalogue.")

        val oldVariants = old.variants.associateBy { it.id }
        val oldPrices = s.sellerPrices.filter { it.variantId in oldVariants }.associateBy { it.id }
        val seenVariants = mutableSetOf<String>(); val seenPrices = mutableSetOf<String>()
        val t = now()
        val prices = mutableListOf<SellerPrice>()
        val variants = input.variants.map { v ->
            v.id?.let {
                if (it !in oldVariants) throw BackendError(422, "unknown_variant", "A variant in this request doesn't belong to this product. Reload the product and try again.")
                if (!seenVariants.add(it)) throw BackendError(422, "validation_failed", "The same variant appears twice.")
            }
            val variantId = v.id ?: nextId("v")
            v.prices.forEach { p ->
                p.id?.let {
                    if (oldPrices[it]?.variantId != variantId) throw BackendError(422, "unknown_price", "A price in this request doesn't belong to that variant. Reload the product and try again.")
                    if (!seenPrices.add(it)) throw BackendError(422, "validation_failed", "The same price appears twice.")
                }
                val before = p.id?.let(oldPrices::get)
                val fresh = SellerPrice(
                    id = p.id ?: nextId("sp"), variantId = variantId, sellerName = CatalogValidator.tidy(p.sellerName), kind = p.kind,
                    price = Money.rupees(p.priceRupees), delivery = p.deliveryRupees?.let(Money::rupees), mandatoryFees = p.feesRupees?.let(Money::rupees),
                    condition = p.condition, warranty = p.warranty?.let { CatalogValidator.tidy(it) }?.takeIf { it.isNotEmpty() },
                    inStock = p.inStock, checkedAt = t, source = SourceType.Editorial, url = p.url?.trim()?.takeIf { it.isNotEmpty() },
                    sponsored = before?.sponsored ?: false, branchId = before?.branchId,
                )
                // Untouched prices keep their old "checked" time, unless the admin says they re-checked everything.
                prices += if (before != null && !input.markAllChecked && fresh.copy(checkedAt = before.checkedAt, source = before.source) == before) before else fresh
            }
            ProductVariant(variantId, id, CatalogValidator.tidy(v.label), v.specs.entries.associate { CatalogValidator.tidy(it.key) to CatalogValidator.tidy(it.value) })
        }

        s.sellerPrices.removeAll { it.variantId in oldVariants }
        s.sellerPrices.addAll(prices)
        for (gone in oldVariants.keys - variants.map { it.id }.toSet()) s.history.remove(gone)
        for (v in variants) {
            val low = prices.filter { it.variantId == v.id && it.inStock && it.condition == ItemCondition.New }.minOfOrNull { it.total } ?: continue
            val points = s.history.getOrPut(v.id) { mutableListOf() }
            if (points.isEmpty() || points.maxByOrNull { it.at }!!.lowest != low) points += PriceObservation(v.id, t, low)
        }
        val art = if (old.category == input.category) old.art else old.art.copy(glyph = glyphFor(input.category))
        val product = old.copy(name = name, brand = brand, category = input.category, variants = variants, art = art)
        s.products = s.products.map { if (it.id == id) product else it }
        return AdminProduct(product, prices.size)
    }

    /** Removes the product, its prices and its price history. Offers that pointed at it stay, just without the link. */
    fun deleteProduct(id: String) {
        val p = product(id)
        val variantIds = p.variants.map { it.id }.toSet()
        s.products = s.products.filter { it.id != id }
        s.sellerPrices.removeAll { it.variantId in variantIds }
        variantIds.forEach { s.history.remove(it) }
        for (i in s.offers.indices) if (s.offers[i].productId == id) s.offers[i] = s.offers[i].copy(productId = null)
    }

    private fun glyphFor(c: Category) = when (c) {
        Category.Electronics -> "phone"; Category.Fashion -> "shirt"; Category.Home -> "sofa"; Category.Beauty -> "sparkle"
        Category.Grocery -> "bag"; Category.Fitness -> "dumbbell"; Category.Entertainment -> "gamepad"; Category.Food -> "plate"; Category.Cafe -> "coffee"
    }

    private companion object { const val PALETTES = 12 }
}
