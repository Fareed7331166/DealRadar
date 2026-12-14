package com.dealradar.domain.logic

import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.ProductInput

/** One thing wrong with a form: [where] names the field in the words the screen uses. */
data class CatalogError(val where: String, val message: String) {
    override fun toString() = "$where: $message"
}

/**
 * The rules for putting merchants and products into the catalogue. They run on the device for instant feedback and again on the
 * server, which is the one that counts. Names that look the same after [tidy] are the same name.
 */
object CatalogValidator {
    /** A branch must be this close to a launched city's centre: it catches swapped or mistyped coordinates. */
    const val MAX_KM_FROM_CITY = 60.0
    const val MAX_PRICE_RUPEES = 10_000_000L
    const val MAX_EXTRA_RUPEES = 100_000L
    const val MAX_VARIANTS = 8
    const val MAX_PRICES_PER_VARIANT = 10
    const val MAX_SPECS = 8
    const val MAX_BRANCHES = 20

    /** Trims and collapses runs of spaces, so "Karahi  Junction " and "karahi junction" are recognised as one name. */
    fun tidy(s: String): String = s.trim().replace(Regex("\\s+"), " ")
    fun sameName(a: String, b: String) = tidy(a).equals(tidy(b), ignoreCase = true)

    fun nearLaunchedCity(lat: Double, lon: Double): Boolean {
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        val p = GeoPoint(lat, lon)
        return Cities.all.filter { it.launched }.any { Geo.distanceMeters(p, it.center) <= MAX_KM_FROM_CITY * 1000 }
    }

    private fun lengthRule(e: MutableList<CatalogError>, where: String, v: String, min: Int, max: Int) {
        val n = tidy(v).length
        if (n < min) e += CatalogError(where, if (min == 1) "is required." else "needs at least $min characters.")
        else if (n > max) e += CatalogError(where, "must be $max characters or fewer.")
    }

    fun merchant(i: MerchantInput): List<CatalogError> =
        details(i.name, i.tagline, i.ownerEmail, i.contactPhone) + branch(i.branch)

    /** Changing an existing merchant: the same rules for its details as when it was created. */
    fun merchantUpdate(i: MerchantUpdate): List<CatalogError> = details(i.name, i.tagline, i.ownerEmail.takeIf { it.isNotBlank() }, i.contactPhone)

    private fun details(name: String, tagline: String, ownerEmail: String?, contactPhone: String?): List<CatalogError> {
        val e = mutableListOf<CatalogError>()
        lengthRule(e, "Merchant name", name, 2, 60)
        if (tidy(tagline).length > 80) e += CatalogError("Tagline", "must be 80 characters or fewer.")
        if (ownerEmail != null && Emails.normalize(ownerEmail) == null) e += CatalogError("Owner's email", "must be the Google or Apple email address they will sign in with, such as name@gmail.com.")
        contactPhone?.takeIf { it.isNotBlank() }?.let {
            val digits = it.count { c -> c.isDigit() }
            if (digits !in 7..13 || it.any { c -> !(c.isDigit() || c in "+ -()") }) e += CatalogError("Contact number", "doesn't look like a phone number.")
        }
        return e
    }

    /** A branch, on its own: when adding one to an existing merchant, or editing one. */
    fun branch(b: BranchInput): List<CatalogError> {
        val e = mutableListOf<CatalogError>()
        fun len(where: String, v: String, min: Int, max: Int) = lengthRule(e, where, v, min, max)
        len("Branch name", b.name, 2, 40)
        len("Area", b.area, 2, 40)
        len("Address", b.address, 5, 120)
        if (tidy(b.hours).length > 40) e += CatalogError("Opening hours", "must be 40 characters or fewer.")
        if (!nearLaunchedCity(b.lat, b.lon)) e += CatalogError("Location", "must be within ${MAX_KM_FROM_CITY.toInt()} km of Lahore. Check that latitude and longitude are not swapped (Lahore is about 31.52, 74.36).")
        return e
    }

    fun product(i: ProductInput): List<CatalogError> {
        val e = mutableListOf<CatalogError>()
        fun len(where: String, v: String, min: Int, max: Int) {
            val n = tidy(v).length
            if (n < min) e += CatalogError(where, if (min == 1) "is required." else "needs at least $min characters.")
            else if (n > max) e += CatalogError(where, "must be $max characters or fewer.")
        }
        len("Product name", i.name, 2, 80)
        len("Brand", i.brand, 1, 40)
        if (i.variants.isEmpty()) e += CatalogError("Variants", "add at least one (for example “128 GB, Black”).")
        if (i.variants.size > MAX_VARIANTS) e += CatalogError("Variants", "at most $MAX_VARIANTS.")
        val labels = mutableSetOf<String>()
        i.variants.take(MAX_VARIANTS).forEachIndexed { vi, v ->
            val vw = "Variant ${vi + 1}"
            len("$vw label", v.label, 1, 40)
            if (!labels.add(tidy(v.label).lowercase()) && tidy(v.label).isNotEmpty()) e += CatalogError("$vw label", "is the same as another variant.")
            if (v.specs.size > MAX_SPECS) e += CatalogError("$vw specs", "at most $MAX_SPECS.")
            v.specs.forEach { (k, value) ->
                if (tidy(k).isEmpty() || tidy(k).length > 30) e += CatalogError("$vw specs", "a spec name must be 1 to 30 characters.")
                if (tidy(value).isEmpty() || tidy(value).length > 60) e += CatalogError("$vw specs", "“$k” needs a value of 1 to 60 characters.")
            }
            if (v.prices.isEmpty()) e += CatalogError("$vw prices", "add at least one seller price, or shoppers have nothing to compare.")
            if (v.prices.size > MAX_PRICES_PER_VARIANT) e += CatalogError("$vw prices", "at most $MAX_PRICES_PER_VARIANT.")
            val sellers = mutableSetOf<String>()
            v.prices.take(MAX_PRICES_PER_VARIANT).forEachIndexed { pi, p ->
                val pw = "$vw, price ${pi + 1}"
                len("$pw seller", p.sellerName, 2, 40)
                if (!sellers.add(tidy(p.sellerName).lowercase()) && tidy(p.sellerName).isNotEmpty()) e += CatalogError("$pw seller", "already has a price for this variant.")
                if (p.priceRupees < 1 || p.priceRupees > MAX_PRICE_RUPEES) e += CatalogError("$pw price", "must be between Rs 1 and Rs ${MAX_PRICE_RUPEES}.")
                p.deliveryRupees?.let { if (it < 0 || it > MAX_EXTRA_RUPEES) e += CatalogError("$pw delivery", "must be between Rs 0 and Rs $MAX_EXTRA_RUPEES.") }
                p.feesRupees?.let { if (it < 0 || it > MAX_EXTRA_RUPEES) e += CatalogError("$pw fees", "must be between Rs 0 and Rs $MAX_EXTRA_RUPEES.") }
                p.warranty?.let { if (tidy(it).length > 60) e += CatalogError("$pw warranty", "must be 60 characters or fewer.") }
                p.url?.takeIf { it.isNotBlank() }?.let {
                    val u = it.trim()
                    if (!(u.startsWith("http://") || u.startsWith("https://")) || u.length > 300 || u.any { c -> c.isWhitespace() }) e += CatalogError("$pw link", "must be a web address starting with http:// or https://.")
                }
            }
        }
        return e
    }
}
