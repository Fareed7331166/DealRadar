package com.dealradar.presentation

import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Cities
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.SellerKind
import com.dealradar.domain.model.SellerPriceInput
import com.dealradar.domain.model.VariantInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// DealRadar team only: putting merchants and products into the catalogue. The server checks the role and every rule again.

private fun isAdmin(auth: AuthRepository) = auth.session.value?.role == "admin"

/** Signing in happens on another screen; pick it up when it completes (and drop admin screens when it ends). */
private fun watchAdmin(scope: CoroutineScope, auth: AuthRepository, onChange: (Boolean) -> Unit) {
    scope.launch {
        var was = isAdmin(auth)
        auth.session.collect { s ->
            val now = s?.role == "admin"
            if (now != was) { was = now; onChange(now) }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Lists
// ------------------------------------------------------------------------------------------------------------------

data class AdminListState<T>(
    val signedIn: Boolean,
    /** Demo build: the admin can be signed in with one tap. */
    val demo: Boolean,
    val loading: Boolean = true,
    val error: String? = null,
    val items: List<T> = emptyList(),
)

abstract class AdminListViewModel<T>(
    scope: CoroutineScope,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val load: suspend () -> List<T>,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(AdminListState<T>(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual))
    val state: StateFlow<AdminListState<T>> = _state.asStateFlow()

    init {
        if (_state.value.signedIn) reload() else _state.update { it.copy(loading = false) }
        watchAdmin(scope, auth) { now ->
            _state.update { it.copy(signedIn = now, items = if (now) it.items else emptyList()) }
            if (now) reload()
        }
    }

    fun reload() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try { val items = load(); _state.update { it.copy(loading = false, items = items) } }
            catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun signInDemo() {
        scope.launch {
            try { repo.signInDemoAdmin(); _state.update { it.copy(signedIn = true) }; reload() }
            catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
        }
    }
}

class AdminMerchantsViewModel(scope: CoroutineScope, repo: MerchantRepository, auth: AuthRepository) :
    AdminListViewModel<AdminMerchant>(scope, repo, auth, { repo.adminMerchants() })

class AdminProductsViewModel(scope: CoroutineScope, repo: MerchantRepository, auth: AuthRepository) :
    AdminListViewModel<AdminProduct>(scope, repo, auth, { repo.adminProducts() })

// ------------------------------------------------------------------------------------------------------------------
// New merchant
// ------------------------------------------------------------------------------------------------------------------

data class MerchantFormState(
    val signedIn: Boolean,
    val demo: Boolean,
    val name: String = "",
    val category: Category = Category.Food,
    val tagline: String = "",
    val ownerPhone: String = "",
    val contactPhone: String = "",
    val verified: Boolean = false,
    val branchName: String = "",
    val area: String = "",
    val address: String = "",
    val lat: String = "",
    val lon: String = "",
    val hours: String = "11:00 – 23:00",
    /** What is wrong with the form, shown after a failed attempt. */
    val errors: List<String> = emptyList(),
    /** What the server said, when it refused. */
    val error: String? = null,
    val busy: Boolean = false,
    /** Set once the server has created it: the screen then shows what happens next instead of the form. */
    val created: AdminMerchant? = null,
)

class AdminMerchantFormViewModel(
    scope: CoroutineScope,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(MerchantFormState(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual))
    val state: StateFlow<MerchantFormState> = _state.asStateFlow()

    init { watchAdmin(scope, auth) { now -> _state.update { it.copy(signedIn = now) } } }

    private fun edit(f: MerchantFormState.() -> MerchantFormState) = _state.update { it.f().copy(errors = emptyList(), error = null) }
    fun onName(v: String) = edit { copy(name = v.take(80)) }
    fun onCategory(v: Category) = edit { copy(category = v) }
    fun onTagline(v: String) = edit { copy(tagline = v.take(100)) }
    fun onOwnerPhone(v: String) = edit { copy(ownerPhone = v.take(20)) }
    fun onContactPhone(v: String) = edit { copy(contactPhone = v.take(20)) }
    fun onVerified(v: Boolean) = edit { copy(verified = v) }
    fun onBranchName(v: String) = edit { copy(branchName = v.take(60)) }
    fun onArea(v: String) = edit { copy(area = v.take(60)) }
    fun onAddress(v: String) = edit { copy(address = v.take(140)) }
    fun onLat(v: String) = edit { copy(lat = v.take(14)) }
    fun onLon(v: String) = edit { copy(lon = v.take(14)) }
    fun onHours(v: String) = edit { copy(hours = v.take(50)) }

    /** A starting point: the city centre. The admin then adjusts it from a map. */
    fun useCityCentre() = edit { copy(lat = Cities.lahore.center.lat.toString(), lon = Cities.lahore.center.lon.toString()) }

    /** The form as an API request, or what is wrong with it. */
    fun build(): Pair<MerchantInput?, List<String>> {
        val s = _state.value
        val lat = s.lat.trim().toDoubleOrNull()
        val lon = s.lon.trim().toDoubleOrNull()
        val problems = mutableListOf<String>()
        if (lat == null) problems += "Latitude: enter a number such as 31.5204."
        if (lon == null) problems += "Longitude: enter a number such as 74.3587."
        val input = MerchantInput(
            name = s.name, category = s.category, tagline = s.tagline, contactPhone = s.contactPhone.ifBlank { null }, ownerPhone = s.ownerPhone,
            verified = s.verified, branch = BranchInput(s.branchName, s.area, s.address, lat ?: 0.0, lon ?: 0.0, s.hours),
        )
        // The location rule can't be judged until both coordinates are numbers, so don't pile a second message on top of the first.
        problems += CatalogValidator.merchant(input).filterNot { (lat == null || lon == null) && it.where == "Location" }.map { it.toString() }
        return (if (problems.isEmpty()) input else null) to problems
    }

    fun create() {
        val s = _state.value
        if (s.busy || s.created != null) return
        val (input, problems) = build()
        if (input == null) return _state.update { it.copy(errors = problems, error = null) }
        scope.launch {
            _state.update { it.copy(busy = true, errors = emptyList(), error = null) }
            try {
                val made = repo.createMerchant(input)
                _state.update { it.copy(busy = false, created = made) }
                bus.show("${made.merchant.name} added", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    /** Clears the form for the next merchant. */
    fun another() = _state.update { MerchantFormState(signedIn = it.signedIn, demo = it.demo) }

    fun signInDemo() {
        scope.launch {
            try { repo.signInDemoAdmin(); _state.update { it.copy(signedIn = true) } }
            catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// New product
// ------------------------------------------------------------------------------------------------------------------

/** One seller's price, as typed: everything is text until [AdminProductFormViewModel.build] reads it. */
data class PriceDraft(
    val seller: String = "",
    val kind: SellerKind = SellerKind.OnlineStore,
    val price: String = "",
    val delivery: String = "",
    val fees: String = "",
    val condition: ItemCondition = ItemCondition.New,
    val warranty: String = "",
    val inStock: Boolean = true,
    val url: String = "",
)

data class VariantDraft(
    val label: String = "",
    /** "RAM: 8 GB, Storage: 128 GB" (commas or new lines between specs). */
    val specs: String = "",
    val prices: List<PriceDraft> = listOf(PriceDraft()),
)

data class ProductFormState(
    val signedIn: Boolean,
    val demo: Boolean,
    val name: String = "",
    val brand: String = "",
    val category: Category = Category.Electronics,
    val variants: List<VariantDraft> = listOf(VariantDraft()),
    val errors: List<String> = emptyList(),
    val error: String? = null,
    val busy: Boolean = false,
    val created: AdminProduct? = null,
)

class AdminProductFormViewModel(
    scope: CoroutineScope,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(ProductFormState(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual))
    val state: StateFlow<ProductFormState> = _state.asStateFlow()

    init { watchAdmin(scope, auth) { now -> _state.update { it.copy(signedIn = now) } } }

    private fun edit(f: ProductFormState.() -> ProductFormState) = _state.update { it.f().copy(errors = emptyList(), error = null) }
    fun onName(v: String) = edit { copy(name = v.take(100)) }
    fun onBrand(v: String) = edit { copy(brand = v.take(60)) }
    fun onCategory(v: Category) = edit { copy(category = v) }

    fun addVariant() = edit { if (variants.size >= CatalogValidator.MAX_VARIANTS) this else copy(variants = variants + VariantDraft()) }
    fun removeVariant(i: Int) = edit { if (variants.size <= 1) this else copy(variants = variants.filterIndexed { n, _ -> n != i }) }
    fun updateVariant(i: Int, f: VariantDraft.() -> VariantDraft) = edit { copy(variants = variants.mapIndexed { n, v -> if (n == i) v.f() else v }) }

    fun addPrice(variant: Int) = updateVariant(variant) { if (prices.size >= CatalogValidator.MAX_PRICES_PER_VARIANT) this else copy(prices = prices + PriceDraft()) }
    fun removePrice(variant: Int, i: Int) = updateVariant(variant) { if (prices.size <= 1) this else copy(prices = prices.filterIndexed { n, _ -> n != i }) }
    fun updatePrice(variant: Int, i: Int, f: PriceDraft.() -> PriceDraft) = updateVariant(variant) { copy(prices = prices.mapIndexed { n, p -> if (n == i) p.f() else p }) }

    /** The form as an API request, or what is wrong with it. */
    fun build(): Pair<ProductInput?, List<String>> {
        val s = _state.value
        val problems = mutableListOf<String>()
        val variants = s.variants.mapIndexed { vi, v ->
            val vw = "Variant ${vi + 1}"
            val specs = parseSpecs(v.specs)
            if (specs == null) problems += "$vw specs: write each one as name: value, separated by commas."
            VariantInput(v.label, specs.orEmpty(), v.prices.mapIndexed { pi, p ->
                val pw = "$vw, price ${pi + 1}"
                // An empty price is left for the rules to report ("must be between ..."); text that isn't a number is reported here.
                val price = if (p.price.isBlank()) 0L else p.price.trim().toLongOrNull()
                if (price == null) problems += "$pw price: enter whole rupees, for example 89999."
                fun extra(text: String, what: String): Long? {
                    if (text.isBlank()) return null
                    return text.trim().toLongOrNull().also { if (it == null) problems += "$pw $what: enter whole rupees, or leave it empty." }
                }
                SellerPriceInput(
                    sellerName = p.seller, kind = p.kind, priceRupees = price ?: 0, deliveryRupees = extra(p.delivery, "delivery"), feesRupees = extra(p.fees, "fees"),
                    condition = p.condition, warranty = p.warranty.ifBlank { null }, inStock = p.inStock, url = p.url.ifBlank { null },
                )
            })
        }
        val input = ProductInput(s.name, s.brand, s.category, variants)
        // Text that isn't a number is reported first; the rules about the numbers can't be judged until it is fixed.
        if (problems.isNotEmpty()) return null to problems
        problems += CatalogValidator.product(input).map { it.toString() }
        return (if (problems.isEmpty()) input else null) to problems
    }

    fun create() {
        val s = _state.value
        if (s.busy || s.created != null) return
        val (input, problems) = build()
        if (input == null) return _state.update { it.copy(errors = problems, error = null) }
        scope.launch {
            _state.update { it.copy(busy = true, errors = emptyList(), error = null) }
            try {
                val made = repo.createProduct(input)
                _state.update { it.copy(busy = false, created = made) }
                bus.show("${made.product.brand} ${made.product.name} added", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    fun another() = _state.update { ProductFormState(signedIn = it.signedIn, demo = it.demo) }

    fun signInDemo() {
        scope.launch {
            try { repo.signInDemoAdmin(); _state.update { it.copy(signedIn = true) } }
            catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
        }
    }

    companion object {
        /** "RAM: 8 GB, Storage: 128 GB" -> {RAM=8 GB, Storage=128 GB}. Null when a piece has no name or no value. Empty text is no specs. */
        fun parseSpecs(text: String): Map<String, String>? {
            if (text.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (piece in text.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
                val at = piece.indexOfFirst { it == ':' || it == '=' }
                if (at <= 0) return null
                val k = piece.substring(0, at).trim(); val v = piece.substring(at + 1).trim()
                if (k.isEmpty() || v.isEmpty()) return null
                out[k] = v
            }
            return out
        }
    }
}
