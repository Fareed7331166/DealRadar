package com.dealradar.presentation

import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.CatalogRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.domain.logic.DraftField
import com.dealradar.domain.logic.FieldError
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.logic.Pkt
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.OfferTerms
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.SourceInfo
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.VerificationStatus
import com.dealradar.domain.model.toDraftInput
import com.dealradar.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days

// ------------------------------------------------------------------------------------------------------------------
// Dashboard
// ------------------------------------------------------------------------------------------------------------------

data class MerchantState(
    val loading: Boolean = true,
    val signedIn: Boolean = false,
    val error: String? = null,
    val offers: List<Offer> = emptyList(),
    val stats: MerchantStats? = null,
    val busyId: String? = null,
    val campaigns: List<AdCampaign> = emptyList(),
    /** Free ad balance; null until it has loaded. */
    val adBalance: Money? = null,
) {
    val runningBoosts get() = campaigns.filter { it.state != CampaignState.Ended }
    val endedBoosts get() = campaigns.filter { it.state == CampaignState.Ended }
    /** Live offers that don't already have a running boost. */
    val boostable get() = live.filter { o -> runningBoosts.none { it.offerId == o.id } }

    val needsAction get() = offers.filter { it.state == OfferState.ChangesRequested || it.state == OfferState.Rejected }
    val live get() = offers.filter { it.state == OfferState.Active || it.state == OfferState.Approved }
    val drafts get() = offers.filter { it.state == OfferState.Draft }
    val inReview get() = offers.filter { it.state == OfferState.Submitted }
    val paused get() = offers.filter { it.state == OfferState.Paused }
    val ended get() = offers.filter { it.state == OfferState.Expired || it.state == OfferState.Suspended }
}

class MerchantViewModel(
    scope: CoroutineScope,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val data = MutableStateFlow(MerchantState())

    val state: StateFlow<MerchantState> = combine(data, auth.session) { d, s -> d.copy(signedIn = s?.role == "merchant") }.asState(MerchantState())

    init {
        if (auth.session.value?.role == "merchant") reload() else data.update { it.copy(loading = false) }
        // Signing in with a phone number happens on another screen; load the dashboard when it completes.
        scope.launch {
            var was = auth.session.value?.role == "merchant"
            auth.session.collect { sess -> val now = sess?.role == "merchant"; if (now && !was) reload(); was = now }
        }
    }

    fun reload() {
        scope.launch {
            data.update { it.copy(loading = true, error = null) }
            try {
                val offers = repo.offers(); val stats = repo.stats()
                val campaigns = runCatching { repo.campaigns() }.getOrDefault(emptyList())
                val balance = runCatching { repo.wallet().balance }.getOrNull()
                data.update { it.copy(loading = false, offers = offers.sortedByDescending { o -> o.createdAt }, stats = stats, campaigns = campaigns, adBalance = balance) }
            } catch (e: Exception) { data.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun signInDemo() {
        scope.launch {
            data.update { it.copy(loading = true, error = null) }
            try { repo.signInDemoMerchant(); reload() } catch (e: Exception) { data.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun submit(o: Offer) = act(o.id, "Sent for review") { repo.submit(o.id) }
    fun setPaused(o: Offer, paused: Boolean) = act(o.id, if (paused) "Offer paused" else "Offer is live again") { repo.setPaused(o.id, paused) }

    private fun act(id: String, ok: String, block: suspend () -> Offer) {
        scope.launch {
            data.update { it.copy(busyId = id) }
            try { block(); bus.show(ok, UiMessage.Kind.Success); reload() } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            data.update { it.copy(busyId = null) }
        }
    }

    fun boostAction(c: AdCampaign, action: String) {
        scope.launch {
            data.update { it.copy(busyId = c.id) }
            try {
                repo.campaignAction(c.id, action)
                bus.show(when (action) { "pause" -> "Boost paused"; "resume" -> "Boost resumed"; else -> "Boost stopped. Unused budget is back in your ad balance." }, UiMessage.Kind.Success)
                reload()
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            data.update { it.copy(busyId = null) }
        }
    }

    fun signOut() { auth.signOut(); data.value = MerchantState(loading = false) }
}

// ------------------------------------------------------------------------------------------------------------------
// Offer editor
// ------------------------------------------------------------------------------------------------------------------

data class EditorState(
    val loading: Boolean = false,
    val input: OfferDraftInput,
    val errors: List<FieldError> = emptyList(),
    val showErrors: Boolean = false,
    val branches: List<Branch> = emptyList(),
    val saving: Boolean = false,
    val submitting: Boolean = false,
    val savedOffer: Offer? = null,
    val reviewNote: String? = null,
    val preview: Offer? = null,
    val done: Boolean = false,
) {
    fun errorsFor(f: DraftField) = if (showErrors) errors.filter { it.field == f }.map { it.message } else emptyList()
    val readyToSubmit get() = errors.isEmpty()
}

class MerchantEditorViewModel(
    scope: CoroutineScope,
    private val offerId: String?,
    private val repo: MerchantRepository,
    private val auth: AuthRepository,
    private val catalog: CatalogRepository,
    private val clock: AppClock,
    private val bus: MessageBus,
    /** An admin posting for this merchant (the offer goes live at once). Null: the signed-in merchant's own editor. */
    private val forMerchantId: String? = null,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(EditorState(input = blank(), branches = branchOptions()))
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private fun merchantId() = forMerchantId ?: auth.session.value?.merchantId
    private fun branchOptions() = catalog.catalog.value.branches.values.filter { it.merchantId == merchantId() }.sortedBy { it.name }

    private fun blank(): OfferDraftInput {
        val now = clock.now()
        return OfferDraftInput(startsAt = now, expiresAt = endOfDayIn(now, 7))
    }

    init {
        // An admin posting for a merchant picks from that merchant's branches as the database holds them now, not from this phone's cached
        // catalogue, which does not have a merchant (or branch) added a moment ago.
        if (forMerchantId != null) scope.launch {
            try {
                repo.adminMerchants().firstOrNull { it.merchant.id == forMerchantId }?.let { m ->
                    _state.update { it.copy(branches = m.branches.sortedBy { b -> b.name }) }
                }
            } catch (_: Exception) { /* the cached branches stay; saving reports the real problem */ }
        }
        if (offerId != null) scope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val o = (if (forMerchantId != null) repo.adminMerchantOffers(forMerchantId) else repo.offers()).firstOrNull { it.id == offerId }
                if (o != null) apply(o.toDraftInput(), o) else bus.show("Couldn't find that offer.", UiMessage.Kind.Error)
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            _state.update { it.copy(loading = false) }
        } else recompute()
    }

    private fun apply(input: OfferDraftInput, saved: Offer? = _state.value.savedOffer) {
        _state.update { it.copy(input = input, savedOffer = saved, reviewNote = saved?.reviewNote) }
        recompute()
    }

    private fun recompute() = _state.update { s ->
        s.copy(errors = OfferValidator.validate(s.input, clock.now()), preview = buildPreview(s.input))
    }

    fun edit(block: (OfferDraftInput) -> OfferDraftInput) = apply(block(_state.value.input))

    fun toggleBranch(id: String) = edit { it.copy(branchIds = if (id in it.branchIds) it.branchIds - id else it.branchIds + id) }

    fun setConditions(list: List<String>) = edit { it.copy(conditions = list) }
    fun setSteps(list: List<String>) = edit { it.copy(steps = list) }

    /** Start [startInDays] from now (0 = immediately); runs through the end of the day [durationDays] later (Pakistan time). */
    fun setSchedule(startInDays: Int, durationDays: Int) {
        val now = clock.now()
        val start = if (startInDays == 0) now else Pkt.startOfDay((now + startInDays.days).toLocalDateTime(Pkt.zone).date)
        edit { it.copy(startsAt = start, expiresAt = endOfDayIn(start, durationDays)) }
    }

    fun save(thenSubmit: Boolean = false) {
        val s = _state.value
        if (thenSubmit && s.errors.isNotEmpty()) { _state.update { it.copy(showErrors = true) }; return }
        // Drafts may be incomplete: the server accepts them. Only the title is required to keep something recognisable.
        if (s.input.title.isBlank()) { _state.update { it.copy(showErrors = true) }; bus.show("Give the offer a title first.", UiMessage.Kind.Error); return }
        scope.launch {
            _state.update { it.copy(saving = !thenSubmit, submitting = thenSubmit) }
            try {
                if (forMerchantId != null) {
                    // An admin's post is saved, checked and approved in one step by the backend.
                    val live = repo.postOfferFor(forMerchantId, s.input)
                    _state.update { it.copy(input = it.input.copy(id = live.id), savedOffer = live, done = true) }
                    bus.show("Posted. It's live now.", UiMessage.Kind.Success)
                    return@launch
                }
                val draft = repo.saveDraft(s.input)
                val final = if (thenSubmit) repo.submit(draft.id) else draft
                _state.update { it.copy(input = it.input.copy(id = final.id), savedOffer = final) }
                bus.show(if (thenSubmit) "Sent for review. You'll be notified of the decision." else "Draft saved", UiMessage.Kind.Success)
                _state.update { it.copy(done = thenSubmit) }
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error); _state.update { it.copy(showErrors = true) } }
            _state.update { it.copy(saving = false, submitting = false) }
        }
    }

    fun submit() = save(thenSubmit = true)

    private fun buildPreview(i: OfferDraftInput): Offer? {
        val discount = i.toDiscount() ?: return null
        val now = clock.now()
        return Offer(
            id = i.id ?: "preview", title = i.title.ifBlank { "Your offer title" }, subtitle = i.subtitle,
            merchantId = merchantId() ?: "me", branchIds = i.branchIds, category = i.category, discount = discount,
            originalPrice = i.originalPriceRupees?.let { Money.rupees(it) }, offerPrice = i.offerPriceRupees?.let { Money.rupees(it) },
            terms = OfferTerms(i.conditions.filter { it.isNotBlank() }, i.steps.filter { it.isNotBlank() }, i.minSpendRupees?.let { Money.rupees(it) }),
            source = SourceInfo(SourceType.MerchantSubmitted, "Preview", now, now, VerificationStatus.Unverified),
            startsAt = i.startsAt, expiresAt = i.expiresAt, state = OfferState.Draft, art = i.art,
        )
    }

    companion object {
        fun endOfDayIn(from: Instant, days: Int): Instant = Pkt.endOfDay((from + (days - 1).days).toLocalDateTime(Pkt.zone).date)
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Cashier: redeem a customer's code
// ------------------------------------------------------------------------------------------------------------------

data class RedeemState(
    val code: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val result: Redemption? = null,
    val history: List<Redemption> = emptyList(),
    val signedIn: Boolean = false,
) { val complete get() = code.length == 12 }

class MerchantRedeemViewModel(scope: CoroutineScope, private val repo: MerchantRepository, private val auth: AuthRepository, private val bus: MessageBus) : ViewModel(scope) {
    private val _state = MutableStateFlow(RedeemState(signedIn = auth.session.value?.role == "merchant"))
    val state: StateFlow<RedeemState> = _state.asStateFlow()

    init { scope.launch { auth.session.collect { sess -> _state.update { it.copy(signedIn = sess?.role == "merchant") } } } }

    fun onCode(raw: String) = _state.update { it.copy(code = format(raw), error = null, result = null) }

    fun signInDemo() { scope.launch { try { repo.signInDemoMerchant(); _state.update { it.copy(signedIn = true) } } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } } } }

    fun redeem() {
        val code = _state.value.code
        if (code.length != 12) return
        scope.launch {
            _state.update { it.copy(busy = true, error = null, result = null) }
            try {
                val r = repo.redeem(code)
                _state.update { it.copy(busy = false, result = r, code = "", history = listOf(r) + it.history) }
                bus.show("Redeemed ${r.offerTitle}", UiMessage.Kind.Success)
            } catch (e: Exception) { _state.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    companion object {
        /** "drabcd1234" -> "DR-ABCD-1234". Anything that is not a letter or digit is dropped. */
        fun format(raw: String): String {
            val c = raw.uppercase().filter { it.isLetterOrDigit() }.take(10)
            return buildString {
                c.forEachIndexed { i, ch -> if (i == 2 || i == 6) append('-'); append(ch) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Admin review queue
// ------------------------------------------------------------------------------------------------------------------

data class AdminState(
    val loading: Boolean = true,
    val signedIn: Boolean = false,
    val queue: List<Offer> = emptyList(),
    val selected: Offer? = null,
    val note: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val reviewedCount: Int = 0,
) {
    fun noteRequired(d: ReviewDecision) = d != ReviewDecision.Approve
    fun canDecide(d: ReviewDecision) = selected != null && !busy && (!noteRequired(d) || note.trim().length >= 10)
}

class AdminViewModel(scope: CoroutineScope, private val repo: MerchantRepository, private val auth: AuthRepository, private val bus: MessageBus) : ViewModel(scope) {
    private val _state = MutableStateFlow(AdminState(signedIn = auth.session.value?.role == "admin"))
    val state: StateFlow<AdminState> = _state.asStateFlow()

    init {
        if (_state.value.signedIn) reload() else _state.update { it.copy(loading = false) }
        scope.launch {
            var was = _state.value.signedIn
            auth.session.collect { sess ->
                val now = sess?.role == "admin"
                if (now != was) { was = now; _state.update { it.copy(signedIn = now) }; if (now) reload() }
            }
        }
    }


    fun reload() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val q = repo.adminQueue()
                _state.update { s -> s.copy(loading = false, queue = q, selected = q.firstOrNull { it.id == s.selected?.id } ?: q.firstOrNull()) }
            } catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun select(o: Offer) = _state.update { it.copy(selected = o, note = "") }
    fun onNote(n: String) = _state.update { it.copy(note = n.take(400)) }

    fun decide(d: ReviewDecision) {
        val s = _state.value
        val o = s.selected ?: return
        if (!s.canDecide(d)) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                repo.review(o.id, d, s.note.trim())
                bus.show(when (d) { ReviewDecision.Approve -> "Approved and published"; ReviewDecision.Reject -> "Rejected"; ReviewDecision.RequestChanges -> "Changes requested" }, UiMessage.Kind.Success)
                _state.update { it.copy(note = "", reviewedCount = it.reviewedCount + 1) }
                reload()
            } catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            _state.update { it.copy(busy = false) }
        }
    }
}
