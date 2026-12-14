package com.dealradar.presentation

import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.MerchantUpdate
import kotlinx.datetime.Instant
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// DealRadar team only: putting merchants and products into the catalogue. The server checks the role and every rule again.

private fun isAdmin(auth: AuthRepository) = auth.session.value?.role == "admin"

/** Signing in happens on another screen; pick it up when it completes (and drop admin screens when it ends). */
private fun watchAdmin(scope: CoroutineScope, auth: AuthRepository, onChange: (Boolean) -> Unit) {
    // The baseline is read now, in step with the state the caller just built from it, not when the coroutine first gets to run:
    // a sign-in that completes in between must still be noticed as a change.
    val initial = isAdmin(auth)
    scope.launch {
        var was = initial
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

}

class AdminMerchantsViewModel(scope: CoroutineScope, repo: MerchantRepository, auth: AuthRepository) :
    AdminListViewModel<AdminMerchant>(scope, repo, auth, { repo.adminMerchants() })

data class SampleDataState(val available: Boolean, val busy: Boolean = false, val added: Int? = null, val error: String? = null, val addedNew: Int? = null, val refreshed: Int? = null)

/**
 * "Put the sample data into Firebase": only offered in no-server mode (docs/NO_SERVER.md), where the admin's phone writes straight to an empty
 * Firestore. Elsewhere [SampleDataState.available] is false and the screens show nothing.
 */
class AdminSampleDataViewModel(scope: CoroutineScope, private val repo: MerchantRepository, mode: com.dealradar.data.remote.AppMode) : ViewModel(scope) {
    private val _state = MutableStateFlow(SampleDataState(available = mode.direct))
    val state: StateFlow<SampleDataState> = _state.asStateFlow()

    fun load() {
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try { val n = repo.loadSampleData(); _state.update { it.copy(busy = false, added = n) } }
            catch (e: Exception) { _state.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    /** For a database that already has data: rewrites every sample document with the current sample, overwriting edits to them (the screen asks first). */
    fun refresh() {
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null, addedNew = null, refreshed = null) }
            try { val n = repo.loadSampleData(refresh = true); _state.update { it.copy(busy = false, refreshed = n) } }
            catch (e: Exception) { _state.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    /** For a database that already has data: writes only the sample documents it does not have yet (new restaurants and offers added to the sample since it was loaded). */
    fun addNew() {
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null, addedNew = null) }
            try { val n = repo.loadSampleData(onlyMissing = true); _state.update { it.copy(busy = false, addedNew = n) } }
            catch (e: Exception) { _state.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }
}

class AdminProductsViewModel(scope: CoroutineScope, repo: MerchantRepository, auth: AuthRepository) :
    AdminListViewModel<AdminProduct>(scope, repo, auth, { repo.adminProducts() })

// ------------------------------------------------------------------------------------------------------------------
// Activity log
// ------------------------------------------------------------------------------------------------------------------

data class AdminAuditState(
    val signedIn: Boolean,
    val demo: Boolean,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    /** Newest first. */
    val entries: List<AuditEntry> = emptyList(),
    val hasMore: Boolean = false,
)

/** Who changed what, newest first, a page at a time. */
class AdminAuditViewModel(scope: CoroutineScope, private val repo: MerchantRepository, private val auth: AuthRepository) : ViewModel(scope) {
    private val _state = MutableStateFlow(AdminAuditState(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual))
    val state: StateFlow<AdminAuditState> = _state.asStateFlow()

    init {
        if (_state.value.signedIn) reload() else _state.update { it.copy(loading = false) }
        watchAdmin(scope, auth) { now ->
            _state.update { it.copy(signedIn = now, entries = if (now) it.entries else emptyList(), hasMore = if (now) it.hasMore else false) }
            if (now) reload()
        }
    }

    /** The request in flight, if any. Starting a new one cancels it, so an older answer can never overwrite a newer one. */
    private var inFlight: Job? = null

    fun reload() {
        inFlight?.cancel()
        inFlight = scope.launch {
            _state.update { it.copy(loading = true, loadingMore = false, error = null) }
            try { val p = repo.adminAudit(PAGE); _state.update { it.copy(loading = false, entries = p.entries, hasMore = p.hasMore) } }
            catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    /** Adds the next page of older entries. Does nothing while one is already loading or when there are no older entries. */
    fun loadMore() {
        val s = _state.value
        val last = s.entries.lastOrNull() ?: return
        if (!s.hasMore || s.loadingMore || s.loading) return
        inFlight = scope.launch {
            _state.update { it.copy(loadingMore = true, error = null) }
            try {
                val p = repo.adminAudit(PAGE, last.seq)
                _state.update { it.copy(loadingMore = false, entries = it.entries + p.entries, hasMore = p.hasMore) }
            } catch (e: Exception) { _state.update { it.copy(loadingMore = false, error = e.userMessage()) } }
        }
    }


    private companion object { const val PAGE = 50 }
}

// ------------------------------------------------------------------------------------------------------------------
// New merchant
// ------------------------------------------------------------------------------------------------------------------

data class MerchantFormState(
    val signedIn: Boolean,
    val demo: Boolean,
    val name: String = "",
    val category: Category = Category.Food,
    val tagline: String = "",
    val ownerEmail: String = "",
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
    fun onOwnerEmail(v: String) = edit { copy(ownerEmail = v.trim().take(254)) }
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
            name = s.name, category = s.category, tagline = s.tagline, contactPhone = s.contactPhone.ifBlank { null }, ownerEmail = s.ownerEmail,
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
    /** Editing: which stored price this is (empty for one just added), and when it was last checked, so stale ones stand out. */
    val id: String? = null,
    val checkedAt: Instant? = null,
)

data class VariantDraft(
    /** Editing: which stored variant this is (empty for one just added). */
    val id: String? = null,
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
    /** Editing a stored product: its id (null when adding a new one). */
    val productId: String? = null,
    /** Editing: the product is still being fetched, or could not be. */
    val loading: Boolean = false,
    val loadError: String? = null,
    /** Editing: "I have just checked every price on this page", which stamps all of them as checked now. */
    val markChecked: Boolean = true,
    /** Editing: the delete button was pressed once; the screen now asks "are you sure?". */
    val confirmDelete: Boolean = false,
    /** Editing: the product was deleted, so the screen should close. */
    val deleted: Boolean = false,
) {
    val editing: Boolean get() = productId != null
}

/** Adds a product ([productId] null), or changes one: its details, variants, and above all its prices, and can delete it. */
class AdminProductFormViewModel(
    scope: CoroutineScope,
    private val productId: String?,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(ProductFormState(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual, productId = productId, loading = productId != null && isAdmin(auth)))
    val state: StateFlow<ProductFormState> = _state.asStateFlow()

    init {
        if (productId != null && _state.value.signedIn) load()
        watchAdmin(scope, auth) { now ->
            _state.update { it.copy(signedIn = now) }
            if (now && productId != null && _state.value.name.isEmpty() && !_state.value.loading) load()
        }
    }

    /** Editing: fetches the stored product and fills the form with it. */
    fun load() {
        val id = productId ?: return
        scope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            try { fill(repo.adminProduct(id)) }
            catch (e: Exception) { _state.update { it.copy(loading = false, loadError = e.userMessage()) } }
        }
    }

    private fun fill(d: AdminProductDetail) = _state.update {
        it.copy(
            loading = false, loadError = null, name = d.product.name, brand = d.product.brand, category = d.product.category, errors = emptyList(), error = null,
            variants = d.product.variants.map { v ->
                VariantDraft(
                    id = v.id, label = v.label, specs = v.attributes.entries.joinToString(", ") { (k, value) -> "$k: $value" },
                    prices = d.prices.filter { p -> p.variantId == v.id }.map { p ->
                        PriceDraft(
                            seller = p.sellerName, kind = p.kind, price = (p.price.minor / 100).toString(), delivery = p.delivery?.let { m -> (m.minor / 100).toString() }.orEmpty(),
                            fees = p.mandatoryFees?.let { m -> (m.minor / 100).toString() }.orEmpty(), condition = p.condition, warranty = p.warranty.orEmpty(),
                            inStock = p.inStock, url = p.url.orEmpty(), id = p.id, checkedAt = p.checkedAt,
                        )
                    }.ifEmpty { listOf(PriceDraft()) },
                )
            }.ifEmpty { listOf(VariantDraft()) },
        )
    }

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
            VariantInput(v.label, specs.orEmpty(), id = v.id, prices = v.prices.mapIndexed { pi, p ->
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
                    condition = p.condition, warranty = p.warranty.ifBlank { null }, inStock = p.inStock, url = p.url.ifBlank { null }, id = p.id,
                )
            })
        }
        val input = ProductInput(s.name, s.brand, s.category, variants, markAllChecked = s.editing && s.markChecked)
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

    fun onMarkChecked(v: Boolean) = _state.update { it.copy(markChecked = v) }

    /** Editing: sends the whole form. Prices and variants that kept their id stay the same ones; new rows are added; removed rows are removed. */
    fun save() {
        val id = productId ?: return
        val s = _state.value
        if (s.busy || s.loading) return
        val (input, problems) = build()
        if (input == null) return _state.update { it.copy(errors = problems, error = null) }
        scope.launch {
            _state.update { it.copy(busy = true, errors = emptyList(), error = null) }
            try {
                val saved = repo.updateProduct(id, input)
                val fresh = repo.adminProduct(id)   // new rows now have ids, and changed prices show their new checked time
                fill(fresh)
                _state.update { it.copy(busy = false) }
                bus.show("${saved.product.brand} ${saved.product.name} saved", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    fun askDelete() = _state.update { if (it.editing) it.copy(confirmDelete = true) else it }
    fun cancelDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete() {
        val id = productId ?: return
        val s = _state.value
        if (s.busy || !s.confirmDelete) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                repo.deleteProduct(id)
                _state.update { it.copy(busy = false, confirmDelete = false, deleted = true) }
                bus.show("${s.brand} ${s.name} deleted", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, confirmDelete = false, error = e.userMessage()) }
            }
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

// ------------------------------------------------------------------------------------------------------------------
// One merchant: details, sign-in, suspension, branches, deletion
// ------------------------------------------------------------------------------------------------------------------

/** A branch as typed. [id] is the stored branch being edited, or null for a new one. */
data class BranchDraft(
    val id: String? = null,
    val name: String = "",
    val area: String = "",
    val address: String = "",
    val lat: String = "",
    val lon: String = "",
    val hours: String = "11:00 – 23:00",
)

/** Something destructive that is waiting for a second press. */
sealed interface PendingAction {
    data object DeleteMerchant : PendingAction
    data class RemoveBranch(val id: String, val name: String) : PendingAction
}

data class MerchantDetailState(
    val signedIn: Boolean,
    val demo: Boolean,
    val loading: Boolean = true,
    val loadError: String? = null,
    /** What the server holds right now. */
    val merchant: AdminMerchant? = null,
    // the details form
    val name: String = "",
    val category: Category = Category.Food,
    val tagline: String = "",
    val contactPhone: String = "",
    /** Empty keeps the sign-in email as it is. */
    val ownerEmail: String = "",
    val verified: Boolean = false,
    val errors: List<String> = emptyList(),
    val error: String? = null,
    val busy: Boolean = false,
    /** The branch being added or edited, if any. */
    val branch: BranchDraft? = null,
    val branchErrors: List<String> = emptyList(),
    val pending: PendingAction? = null,
    /** The merchant's offers, newest first (drafts and paused ones too), for the "Offers" section. */
    val offers: List<com.dealradar.domain.model.Offer> = emptyList(),
    val offersError: String? = null,
    /** The offer whose pause or resume is in flight. */
    val offerBusyId: String? = null,
    /** The merchant was deleted: the screen should close. */
    val deleted: Boolean = false,
)

class AdminMerchantViewModel(
    scope: CoroutineScope,
    private val merchantId: String,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(MerchantDetailState(signedIn = isAdmin(auth), demo = !repo.paymentsAreManual, loading = isAdmin(auth)))
    val state: StateFlow<MerchantDetailState> = _state.asStateFlow()

    init {
        if (_state.value.signedIn) load()
        watchAdmin(scope, auth) { now ->
            _state.update { it.copy(signedIn = now) }
            if (now && _state.value.merchant == null && !_state.value.loading) load()
        }
    }

    fun load() {
        scope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            try {
                val m = repo.adminMerchants().firstOrNull { it.merchant.id == merchantId } ?: throw NoSuchElementException("We couldn't find that merchant. It may have been deleted.")
                _state.update { it.copy(loading = false) }; apply(m)
                loadOffers()
            } catch (e: Exception) { _state.update { it.copy(loading = false, loadError = e.userMessage()) } }
        }
    }

    /** Refreshes the offers list. Also called when the screen comes back from the offer editor. */
    fun loadOffers() {
        scope.launch {
            try { val list = repo.adminMerchantOffers(merchantId); _state.update { it.copy(offers = list, offersError = null) } }
            catch (e: Exception) { _state.update { it.copy(offersError = e.userMessage()) } }
        }
    }

    fun setOfferPaused(offerId: String, paused: Boolean) {
        if (_state.value.offerBusyId != null) return
        scope.launch {
            _state.update { it.copy(offerBusyId = offerId, error = null) }
            try {
                repo.setOfferPausedFor(merchantId, offerId, paused)
                bus.show(if (paused) "Paused: shoppers no longer see it" else "Resumed: it is live again", UiMessage.Kind.Success)
                loadOffers()
            } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
            _state.update { it.copy(offerBusyId = null) }
        }
    }

    /** Shows what the server now holds, and resets the details form to it. */
    private fun apply(a: AdminMerchant) = _state.update {
        it.copy(
            merchant = a, name = a.merchant.name, category = a.merchant.category, tagline = a.merchant.tagline, contactPhone = a.merchant.phone.orEmpty(),
            verified = a.merchant.verified, ownerEmail = "", errors = emptyList(), error = null,
        )
    }

    private fun edit(f: MerchantDetailState.() -> MerchantDetailState) = _state.update { it.f().copy(errors = emptyList(), error = null) }
    fun onName(v: String) = edit { copy(name = v.take(80)) }
    fun onCategory(v: Category) = edit { copy(category = v) }
    fun onTagline(v: String) = edit { copy(tagline = v.take(100)) }
    fun onContactPhone(v: String) = edit { copy(contactPhone = v.take(20)) }
    fun onOwnerEmail(v: String) = edit { copy(ownerEmail = v.trim().take(254)) }
    fun onVerified(v: Boolean) = edit { copy(verified = v) }

    /** What is wrong with the details form, or the request it makes. */
    fun buildUpdate(): Pair<MerchantUpdate?, List<String>> {
        val s = _state.value
        val input = MerchantUpdate(s.name, s.category, s.tagline, s.contactPhone.ifBlank { null }, s.ownerEmail, s.verified)
        val problems = CatalogValidator.merchantUpdate(input).map { it.toString() }
        return (if (problems.isEmpty()) input else null) to problems
    }

    /** Runs a server change that answers with the merchant as it is now, and shows the result (or what the server said). */
    private fun run(done: String? = null, after: (MerchantDetailState) -> MerchantDetailState = { it }, call: suspend () -> AdminMerchant) {
        if (_state.value.busy) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val m = call()
                apply(m)
                _state.update { after(it).copy(busy = false) }
                done?.let { bus.show(it, UiMessage.Kind.Success) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, pending = null, error = e.userMessage()) }
            }
        }
    }

    fun save() {
        val (input, problems) = buildUpdate()
        if (input == null) return _state.update { it.copy(errors = problems, error = null) }
        run("Saved") { repo.updateMerchant(merchantId, input) }
    }

    fun setSuspended(suspended: Boolean) = run(if (suspended) "Suspended: its offers are off the shop window" else "Reinstated") { repo.setMerchantSuspended(merchantId, suspended) }

    // ---- branches ----------------------------------------------------------------------------------------------

    fun addBranch() = _state.update { it.copy(branch = BranchDraft(), branchErrors = emptyList(), error = null) }

    fun editBranch(id: String) {
        val b = _state.value.merchant?.branches?.firstOrNull { it.id == id } ?: return
        _state.update {
            it.copy(
                branch = BranchDraft(b.id, b.name, b.area, b.address, b.geo.lat.toString(), b.geo.lon.toString(), b.hours),
                branchErrors = emptyList(), error = null,
            )
        }
    }

    fun cancelBranch() = _state.update { it.copy(branch = null, branchErrors = emptyList()) }
    private fun editBranchDraft(f: BranchDraft.() -> BranchDraft) = _state.update { s -> s.branch?.let { s.copy(branch = it.f(), branchErrors = emptyList(), error = null) } ?: s }
    fun onBranchName(v: String) = editBranchDraft { copy(name = v.take(60)) }
    fun onBranchArea(v: String) = editBranchDraft { copy(area = v.take(60)) }
    fun onBranchAddress(v: String) = editBranchDraft { copy(address = v.take(140)) }
    fun onBranchLat(v: String) = editBranchDraft { copy(lat = v.take(14)) }
    fun onBranchLon(v: String) = editBranchDraft { copy(lon = v.take(14)) }
    fun onBranchHours(v: String) = editBranchDraft { copy(hours = v.take(50)) }
    fun useCityCentre() = editBranchDraft { copy(lat = Cities.lahore.center.lat.toString(), lon = Cities.lahore.center.lon.toString()) }

    fun buildBranch(): Pair<BranchInput?, List<String>> {
        val d = _state.value.branch ?: return null to emptyList()
        val lat = d.lat.trim().toDoubleOrNull(); val lon = d.lon.trim().toDoubleOrNull()
        val problems = mutableListOf<String>()
        if (lat == null) problems += "Latitude: enter a number such as 31.5204."
        if (lon == null) problems += "Longitude: enter a number such as 74.3587."
        val input = BranchInput(d.name, d.area, d.address, lat ?: 0.0, lon ?: 0.0, d.hours)
        problems += CatalogValidator.branch(input).filterNot { (lat == null || lon == null) && it.where == "Location" }.map { it.toString() }
        return (if (problems.isEmpty()) input else null) to problems
    }

    fun saveBranch() {
        val d = _state.value.branch ?: return
        val (input, problems) = buildBranch()
        if (input == null) return _state.update { it.copy(branchErrors = problems, error = null) }
        run(if (d.id == null) "Branch added" else "Branch saved", after = { it.copy(branch = null, branchErrors = emptyList()) }) {
            if (d.id == null) repo.addBranch(merchantId, input) else repo.updateBranch(d.id, input)
        }
    }

    // ---- the destructive ones ask twice --------------------------------------------------------------------------

    fun askDeleteMerchant() = _state.update { it.copy(pending = PendingAction.DeleteMerchant, error = null) }
    fun askRemoveBranch(id: String) {
        val b = _state.value.merchant?.branches?.firstOrNull { it.id == id } ?: return
        _state.update { it.copy(pending = PendingAction.RemoveBranch(id, b.name), error = null) }
    }
    fun cancelPending() = _state.update { it.copy(pending = null) }

    /** Carries out what [askDeleteMerchant] or [askRemoveBranch] asked about. */
    fun confirm() {
        val s = _state.value
        if (s.busy) return
        when (val p = s.pending ?: return) {
            is PendingAction.RemoveBranch -> run("Branch removed", after = { it.copy(pending = null, branch = null) }) { repo.deleteBranch(p.id) }
            PendingAction.DeleteMerchant -> scope.launch {
                _state.update { it.copy(busy = true, error = null) }
                try {
                    repo.deleteMerchant(merchantId)
                    _state.update { it.copy(busy = false, pending = null, deleted = true) }
                    bus.show("${s.merchant?.merchant?.name ?: "Merchant"} deleted", UiMessage.Kind.Success)
                } catch (e: Exception) {
                    _state.update { it.copy(busy = false, pending = null, error = e.userMessage()) }
                }
            }
        }
    }

}
