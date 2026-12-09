package com.dealradar.presentation

import com.dealradar.data.repo.AdsRepository
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.IdGen
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.repo.MessageBus
import com.dealradar.data.repo.UiMessage
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.AdPricing
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.LedgerEntry
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.RevenueReport
import com.dealradar.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ------------------------------------------------------------------------------------------------------------------
// Consumer: ads in a feed or in search results
// ------------------------------------------------------------------------------------------------------------------

data class AdsState(val ads: List<AdDecision> = emptyList(), val loaded: Boolean = false) {
    /** Ads to show beside [organic] offers: an ad is dropped if its offer already appears organically on the same screen. */
    fun visible(organic: Set<String>): List<AdDecision> = ads.filter { it.offer.id !in organic }
}

class AdsViewModel(
    scope: CoroutineScope,
    private val placement: AdPlacement,
    private val repo: AdsRepository,
    private val bus: MessageBus,
    private val debounceMs: Long = 450,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(AdsState())
    val state: StateFlow<AdsState> = _state.asStateFlow()
    private var job: Job? = null
    private var query = ""
    private var categories: Set<Category> = emptySet()
    private val shown = mutableSetOf<String>()
    private val tapped = mutableSetOf<String>()

    init { load(immediate = true) }

    /** Search context changed: fetch ads for the new words / filters (debounced, like the search itself). */
    fun setContext(query: String, categories: Set<Category>) {
        if (query.trim() == this.query && categories == this.categories) return
        this.query = query.trim(); this.categories = categories
        if (placement == AdPlacement.Search) _state.update { it.copy(ads = emptyList()) }
        load(immediate = false)
    }

    fun reload() = load(immediate = true)

    private fun load(immediate: Boolean) {
        job?.cancel()
        job = scope.launch {
            if (!immediate) delay(debounceMs)
            val ads = repo.decide(placement, query, categories)
            _state.update { it.copy(ads = ads, loaded = true) }
        }
    }

    /** The ad has been on screen long enough to count. Safe to call repeatedly: each ad is reported once. */
    fun shown(d: AdDecision) { if (shown.add(d.id)) scope.launch { repo.recordView(d) } }

    fun tapped(d: AdDecision) { if (tapped.add(d.id)) scope.launch { repo.recordTap(d) } }

    fun hide(d: AdDecision) {
        repo.hide(d.campaignId)
        _state.update { s -> s.copy(ads = s.ads.filterNot { it.campaignId == d.campaignId }) }
        bus.show("Ad hidden. You won't see it again.", UiMessage.Kind.Info)
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Merchant: boost an offer
// ------------------------------------------------------------------------------------------------------------------

data class BoostState(
    val loading: Boolean = true,
    val error: String? = null,
    val offer: Offer? = null,
    val balance: Money = Money.ZERO,
    val model: BidModel = BidModel.Cpm,
    val bid: Money = AdPricing.CPM_DEFAULT,
    val budget: Money = AdPricing.BUDGET_DEFAULT,
    val dailyCap: Money = AdPricing.DAILY_MIN,
    val days: Int = AdPricing.DEFAULT_DAYS,
    val issues: List<AdPricing.Issue> = emptyList(),
    val estimate: AdPricing.Estimate = AdPricing.Estimate(0, 0),
    val busy: Boolean = false,
    val launched: AdCampaign? = null,
) {
    val canLaunch get() = !loading && !busy && offer != null && issues.isEmpty() && launched == null
    val shortfall: Money? get() = if (issues.any { it.code == "insufficient_funds" }) budget - balance else null
    /** Everything except money is fine: the one remaining step is to add funds. */
    val onlyNeedsFunds get() = shortfall != null && issues.size == 1
}

class BoostViewModel(
    scope: CoroutineScope,
    private val offerId: String,
    private val repo: MerchantRepository,
    private val clock: AppClock,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(BoostState())
    val state: StateFlow<BoostState> = _state.asStateFlow()
    private var running: List<AdCampaign> = emptyList()
    private var merchantId: String = ""

    init { load() }

    fun load() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val offer = repo.offers().firstOrNull { it.id == offerId }
                val wallet = repo.wallet()
                running = repo.campaigns().filter { it.state != CampaignState.Ended }
                merchantId = offer?.merchantId.orEmpty()
                _state.update { revalidate(it.copy(loading = false, offer = offer, balance = wallet.balance, dailyCap = defaultDaily(it.budget, it.days))) }
            } catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    private fun defaultDaily(budget: Money, days: Int): Money {
        val perDay = (budget.minor / days / 100 + if (budget.minor / days % 100 > 0) 1 else 0) * 100   // whole rupees, rounded up
        return Money(perDay.coerceIn(AdPricing.DAILY_MIN.minor, budget.minor))
    }

    private fun revalidate(s: BoostState): BoostState {
        val input = CampaignInput(offerId, s.model, s.bid, s.budget, s.dailyCap, s.days)
        val issues = AdPricing.validate(input, s.offer, merchantId, s.balance, clock.now(), running.any { it.offerId == offerId }, running.size)
        return s.copy(issues = issues, estimate = AdPricing.estimate(s.model, s.bid, s.budget))
    }

    private fun edit(block: (BoostState) -> BoostState) = _state.update { revalidate(block(it)) }

    fun setModel(m: BidModel) = edit { if (it.model == m) it else it.copy(model = m, bid = AdPricing.defaultBid(m)) }
    fun setBid(b: Money) = edit { it.copy(bid = b) }
    fun setBudget(b: Money) = edit { it.copy(budget = b, dailyCap = defaultDaily(b, it.days)) }
    fun setDailyCap(c: Money) = edit { it.copy(dailyCap = c) }
    fun setDays(d: Int) = edit { it.copy(days = d, dailyCap = defaultDaily(it.budget, d.coerceAtLeast(1))) }

    fun launch() {
        val s = _state.value
        if (!s.canLaunch) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val c = repo.createCampaign(CampaignInput(offerId, s.model, s.bid, s.budget, s.dailyCap, s.days))
                _state.update { it.copy(busy = false, launched = c) }
                bus.show("Your boost is live", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false) }
                bus.show(e.userMessage(), UiMessage.Kind.Error)
                load()
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Merchant: ad balance
// ------------------------------------------------------------------------------------------------------------------

data class AdWalletState(
    val loading: Boolean = true,
    val error: String? = null,
    val balance: Money = Money.ZERO,
    val entries: List<LedgerEntry> = emptyList(),
    val amount: Money = Money.rupees(2000),
    val method: PayMethod = PayMethod.Raast,
    val busy: Boolean = false,
    /** True against a real backend: there is no pay-now button, funds are added after DealRadar confirms a payment. */
    val manualPayments: Boolean = false,
) {
    val amountOk get() = amount >= AdPricing.TOPUP_MIN && amount <= AdPricing.TOPUP_MAX
}

class AdWalletViewModel(
    scope: CoroutineScope,
    suggestedRupees: Long?,
    private val repo: MerchantRepository,
    private val ids: IdGen,
    private val bus: MessageBus,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(
        AdWalletState(
            amount = suggestedRupees?.let { Money.rupees(it.coerceIn(AdPricing.TOPUP_MIN.minor / 100, AdPricing.TOPUP_MAX.minor / 100)) } ?: Money.rupees(2000),
            manualPayments = repo.paymentsAreManual,
        )
    )
    val state: StateFlow<AdWalletState> = _state.asStateFlow()

    /**
     * One payment attempt keeps one reference until it succeeds, so retrying after a dropped connection can never charge or credit
     * twice. Changing the amount or method starts a new payment.
     */
    private var pendingRef: String? = null

    init { load() }

    fun load() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try { val w = repo.wallet(); _state.update { it.copy(loading = false, balance = w.balance, entries = w.entries) } }
            catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun setAmount(a: Money) { pendingRef = null; _state.update { it.copy(amount = a) } }
    fun setMethod(m: PayMethod) { pendingRef = null; _state.update { it.copy(method = m) } }

    fun topUp() {
        val s = _state.value
        if (s.busy || !s.amountOk) return
        val ref = pendingRef ?: ids.next("topup").also { pendingRef = it }
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val w = repo.topUp(s.amount, s.method, ref)
                pendingRef = null
                _state.update { it.copy(busy = false, balance = w.balance, entries = w.entries) }
                bus.show("Added ${com.dealradar.domain.logic.Fmt.money(s.amount)} to your ad balance", UiMessage.Kind.Success)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false) }
                bus.show(e.userMessage(), UiMessage.Kind.Error)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Admin: revenue
// ------------------------------------------------------------------------------------------------------------------

data class RevenueState(
    val loading: Boolean = true,
    val signedIn: Boolean = false,
    val report: RevenueReport? = null,
    val error: String? = null,
    val busy: Boolean = false,
    /** "Record a payment" form (admin). */
    val creditMerchantId: String = "",
    val creditAmount: Money = Money.rupees(1000),
    val creditMethod: PayMethod = PayMethod.BankTransfer,
    val creditReference: String = "",
    val creditBusy: Boolean = false,
    val demo: Boolean = true,
) {
    val creditOk get() = creditMerchantId.isNotBlank() && creditReference.isNotBlank() && creditAmount >= AdPricing.TOPUP_MIN && creditAmount <= AdPricing.TOPUP_MAX
}

class AdminRevenueViewModel(scope: CoroutineScope, private val repo: MerchantRepository, private val auth: AuthRepository, private val bus: MessageBus) : ViewModel(scope) {
    private val _state = MutableStateFlow(RevenueState(signedIn = auth.session.value?.role == "admin", demo = !repo.paymentsAreManual))
    val state: StateFlow<RevenueState> = _state.asStateFlow()

    init {
        if (_state.value.signedIn) reload() else _state.update { it.copy(loading = false) }
        // Signing in with a phone number happens on another screen; pick it up when it completes.
        scope.launch {
            var was = _state.value.signedIn
            auth.session.collect { sess ->
                val now = sess?.role == "admin"
                if (now != was) { was = now; _state.update { it.copy(signedIn = now, report = if (now) it.report else null) }; if (now) reload() }
            }
        }
    }

    fun onCreditMerchant(v: String) = _state.update { it.copy(creditMerchantId = v.take(64)) }
    fun onCreditAmount(a: Money) = _state.update { it.copy(creditAmount = a) }
    fun onCreditMethod(m: PayMethod) = _state.update { it.copy(creditMethod = m) }
    fun onCreditReference(v: String) = _state.update { it.copy(creditReference = v.take(100)) }

    /** Records a payment that really arrived. The reference makes a double click or a retry credit once. */
    fun recordPayment() {
        val s = _state.value
        if (!s.creditOk || s.creditBusy) return
        scope.launch {
            _state.update { it.copy(creditBusy = true) }
            try {
                repo.recordPayment(s.creditMerchantId, s.creditAmount, s.creditMethod, s.creditReference)
                bus.show("Recorded ${com.dealradar.domain.logic.Fmt.money(s.creditAmount)} for ${s.creditMerchantId.trim()}", UiMessage.Kind.Success)
                _state.update { it.copy(creditBusy = false, creditReference = "") }
                reload()
            } catch (e: Exception) {
                _state.update { it.copy(creditBusy = false) }
                bus.show(e.userMessage(), UiMessage.Kind.Error)
            }
        }
    }

    fun signInDemo() {
        scope.launch {
            try { repo.signInDemoAdmin(); _state.update { it.copy(signedIn = true) }; reload() }
            catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
        }
    }

    fun reload() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try { val r = repo.revenue(); _state.update { it.copy(loading = false, report = r) } }
            catch (e: Exception) { _state.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    /** Demo only: pushes simulated impressions and taps through the real metering rules. */
    fun simulateTraffic() {
        scope.launch {
            _state.update { it.copy(busy = true) }
            try { repo.simulateAdTraffic(); bus.show("Simulated traffic added (demo only)", UiMessage.Kind.Info); reload() }
            catch (e: Exception) { bus.show(e.userMessage(), UiMessage.Kind.Error) }
            _state.update { it.copy(busy = false) }
        }
    }
}
