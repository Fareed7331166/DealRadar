package com.dealradar.data.remote

import com.dealradar.domain.logic.AdBilling
import com.dealradar.domain.logic.AdEngine
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.logic.AdPricing
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.Pkt
import com.dealradar.domain.logic.SearchDoc
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchFilters
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventResult
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.AdResponse
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignEnd
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.LedgerEntry
import com.dealradar.domain.model.LedgerKind
import com.dealradar.domain.model.MILLI
import com.dealradar.domain.model.MerchantRevenue
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.RevenueDay
import com.dealradar.domain.model.RevenueReport
import com.dealradar.domain.model.TopUpRequest
import com.dealradar.domain.model.WalletView
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/**
 * The ad side of the mock server: campaigns, the prepaid wallet ledger, ad selection, event metering and the revenue report.
 * It owns no UI concerns and no authentication; [MockBackend] checks who is calling and delegates here.
 *
 * Money invariant (checked by tests): everything merchants ever paid in is exactly accounted for as
 *   cash collected = free wallet balance + unspent budget of running campaigns + spend (platform revenue).
 */
class AdServer(private val clock: () -> Instant, private val s: SeedState, private val newId: (String) -> String, private val config: EngineConfig = EngineConfig()) {

    private val campaigns = mutableListOf<AdCampaign>()
    private val ledger = mutableMapOf<String, MutableList<LedgerEntry>>()
    private val topUpKeys = mutableMapOf<String, LedgerEntry>()

    private class Decision(val campaignId: String, val issuedAt: Instant, var viewed: Boolean = false, var tapped: Boolean = false)
    private val decisions = mutableMapOf<String, Decision>()
    private val deviceViews = mutableMapOf<String, Int>()
    private val deviceTaps = mutableMapOf<String, Int>()

    private class DayAgg(var milli: Long = 0, var views: Int = 0, var taps: Int = 0)

    /** Everything here that must survive a restart (decisions and per-device counters are short-lived and are not kept). */
    class State(
        val campaigns: List<AdCampaign>,
        val ledger: Map<String, List<LedgerEntry>>,
        val topUpKeys: Map<String, String>,
        val days: Map<String, Triple<Long, Int, Int>>,
    )

    fun exportState() = State(
        campaigns.toList(), ledger.mapValues { it.value.toList() }, topUpKeys.mapValues { it.value.id },
        daily.mapValues { Triple(it.value.milli, it.value.views, it.value.taps) },
    )

    fun importState(st: State) {
        campaigns.clear(); campaigns.addAll(st.campaigns.sortedByDescending { it.createdAt })
        ledger.clear(); st.ledger.forEach { (mid, entries) -> ledger[mid] = entries.toMutableList() }   // already newest first
        val byId = ledger.values.flatten().associateBy { it.id }
        topUpKeys.clear(); st.topUpKeys.forEach { (k, id) -> byId[id]?.let { topUpKeys[k] = it } }
        daily.clear(); st.days.forEach { (d, t) -> daily[d] = DayAgg(t.first, t.second, t.third) }
        decisions.clear(); deviceViews.clear(); deviceTaps.clear()
    }
    private val daily = mutableMapOf<String, DayAgg>()
    private val rnd = Random(77)

    private fun now() = clock()
    private fun offer(id: String) = s.offers.firstOrNull { it.id == id }
    private fun merchant(id: String) = s.merchants.firstOrNull { it.id == id }

    init { if (config.seedDemoCampaigns) seedDemoCampaigns() }

    // ---- wallet --------------------------------------------------------------------------------------------------

    private fun balanceMinor(mid: String): Long = ledger[mid].orEmpty().sumOf {
        when (it.kind) { LedgerKind.TopUp, LedgerKind.Release -> it.amount.minor; LedgerKind.Reserve -> -it.amount.minor }
    }

    private fun add(mid: String, kind: LedgerKind, amount: Money, ref: String?, note: String): LedgerEntry {
        val e = LedgerEntry(newId("led"), kind, amount, now(), ref, note)
        ledger.getOrPut(mid) { mutableListOf() }.add(0, e)
        return e
    }

    /** Any boost or money movement for this merchant, ever. A merchant with a history can't be deleted, because that money must stay on record. */
    fun hasHistory(mid: String): Boolean = campaigns.any { it.merchantId == mid } || ledger[mid].orEmpty().isNotEmpty()

    /** True when a payment with this reference was already credited to this merchant (so crediting it again changes nothing). */
    fun hasTopUpKey(mid: String, key: String): Boolean = "$mid|$key" in topUpKeys

    fun wallet(mid: String): WalletView = WalletView(Money(balanceMinor(mid)), ledger[mid].orEmpty().take(60))

    /**
     * Credits the wallet. In production this runs only after the payment provider confirms the payment (webhook); the
     * [TopUpRequest.idempotencyKey] makes a retry or a duplicate webhook credit the money once.
     */
    fun topUp(mid: String, req: TopUpRequest, note: String? = null): WalletView {
        if (req.idempotencyKey.isBlank() || req.idempotencyKey.length > 128) throw BackendError(422, "bad_request", "Missing or invalid payment reference.")
        val key = "$mid|${req.idempotencyKey}"
        if (key in topUpKeys) return wallet(mid)
        if (req.amount < AdPricing.TOPUP_MIN || req.amount > AdPricing.TOPUP_MAX)
            throw BackendError(422, "bad_amount", "You can add between ${com.dealradar.domain.logic.Fmt.money(AdPricing.TOPUP_MIN)} and ${com.dealradar.domain.logic.Fmt.money(AdPricing.TOPUP_MAX)} at a time.")
        topUpKeys[key] = add(mid, LedgerKind.TopUp, req.amount, newId("pay"), note ?: "Added with ${req.method.label}")
        return wallet(mid)
    }

    // ---- campaigns (merchant) ---------------------------------------------------------------------------------------

    fun campaignsOf(mid: String): List<AdCampaign> {
        reconcile()
        return campaigns.filter { it.merchantId == mid }.sortedByDescending { it.createdAt }
    }

    fun create(mid: String, input: CampaignInput): AdCampaign {
        reconcile()
        val offer = offer(input.offerId)
        val mine = campaigns.filter { it.merchantId == mid && it.state != CampaignState.Ended }
        val issues = AdPricing.validate(input, offer, mid, Money(balanceMinor(mid)), now(), mine.any { it.offerId == input.offerId }, mine.size)
        issues.firstOrNull()?.let { i ->
            val status = when (i.code) { "insufficient_funds" -> 402; "already_boosted", "too_many_campaigns" -> 409; "offer_not_yours" -> 404; else -> 422 }
            throw BackendError(status, i.code, i.message)
        }
        offer!!
        val t = now()
        val id = newId("cmp")
        add(mid, LedgerKind.Reserve, input.budget, id, "Boost: ${offer.title}")
        val c = AdCampaign(
            id = id, merchantId = mid, offerId = offer.id, offerTitle = offer.title, art = offer.art, city = offer.city, category = offer.category,
            model = input.model, bid = input.bid, budget = input.budget, dailyCap = input.dailyCap,
            startsAt = t, endsAt = minOf(t + input.days.days, offer.expiresAt), state = CampaignState.Active, createdAt = t,
        )
        campaigns.add(0, c)
        return c
    }

    private fun mineIndex(mid: String, id: String): Int {
        val i = campaigns.indexOfFirst { it.id == id && it.merchantId == mid }
        if (i < 0) throw BackendError(404, "not_found", "Boost not found.")
        return i
    }

    fun setPaused(mid: String, id: String, paused: Boolean): AdCampaign {
        reconcile()
        val i = mineIndex(mid, id)
        val c = campaigns[i]
        val next = when {
            paused && c.state == CampaignState.Active -> CampaignState.Paused
            !paused && c.state == CampaignState.Paused -> CampaignState.Active
            else -> throw BackendError(409, "invalid_state", "That boost can't be ${if (paused) "paused" else "resumed"} right now.")
        }
        return c.copy(state = next).also { campaigns[i] = it }
    }

    /** Ends a boost now and returns whatever was not spent to the wallet. */
    fun stop(mid: String, id: String): AdCampaign {
        reconcile()
        val i = mineIndex(mid, id)
        if (campaigns[i].state == CampaignState.Ended) throw BackendError(409, "invalid_state", "That boost has already ended.")
        end(i, CampaignEnd.Stopped)
        return campaigns[i]
    }

    // ---- delivery ------------------------------------------------------------------------------------------------------

    fun decide(req: AdRequest): AdResponse {
        reconcile()
        val t = now()
        decisions.entries.removeAll { t - it.value.issuedAt > AdPolicy.DECISION_TTL_MINUTES.minutes }
        val relevant = if (req.placement == AdPlacement.Search) relevantOfferIds(req, t) else null
        val ads = AdEngine.select(campaigns, ::offer, relevant, req, t).map { cand ->
            val id = newId("ad")
            decisions[id] = Decision(cand.campaign.id, t)
            val m = merchant(cand.offer.merchantId)
            AdDecision(id, cand.campaign.id, req.placement, cand.offer, m?.name ?: "Merchant", m?.verified == true)
        }
        return AdResponse(ads, t)
    }

    /** An ad may appear in search only if the same search engine would have matched its offer to this query and these filters. */
    private fun relevantOfferIds(req: AdRequest, t: Instant): Set<String> {
        val docs = campaigns.mapNotNull { offer(it.offerId) }.distinctBy { it.id }
            .map { o -> SearchDoc(o, merchant(o.merchantId), s.branches.filter { it.id in o.branchIds }) }
        val page = SearchEngine.search(docs, SearchRequest(req.query, SearchFilters(categories = req.categories), null, 0, 100, req.city), t)
        return page.hits.map { it.offer.id }.toSet()
    }

    /**
     * Meters impressions and taps. Nothing is billed unless the decision token is valid, was issued for a running campaign, is
     * not a repeat, the device is under its daily caps, and (for a tap) the ad was first seen. [viewerMerchantId] is the signed-in
     * merchant, if any: merchants are never billed for their own traffic.
     */
    fun record(batch: AdEventBatch, viewerMerchantId: String?): AdEventResult {
        reconcile()
        var accepted = 0; var ignored = 0
        val t = now(); val day = AdPolicy.dayKey(t)
        for (e in batch.events) {
            val d = decisions[e.decisionId]
            val idx = d?.let { dd -> campaigns.indexOfFirst { it.id == dd.campaignId } } ?: -1
            val ok = d != null && idx >= 0 && t - d.issuedAt <= AdPolicy.DECISION_TTL_MINUTES.minutes &&
                campaigns[idx].state == CampaignState.Active && campaigns[idx].merchantId != viewerMerchantId
            if (!ok) { ignored++; continue }
            d!!
            val key = "${batch.deviceId}|${d.campaignId}|$day"
            when (e.type) {
                AdEventType.Impression -> {
                    if (d.viewed || (deviceViews[key] ?: 0) >= AdPolicy.SERVER_VIEWS_PER_DEVICE_CAMPAIGN_DAY) { ignored++; continue }
                    d.viewed = true; deviceViews[key] = (deviceViews[key] ?: 0) + 1
                }
                AdEventType.Click -> {
                    if (!d.viewed || d.tapped || (deviceTaps[key] ?: 0) >= AdPolicy.SERVER_TAPS_PER_DEVICE_CAMPAIGN_DAY) { ignored++; continue }
                    d.tapped = true; deviceTaps[key] = (deviceTaps[key] ?: 0) + 1
                }
            }
            apply(idx, e.type)
            accepted++
        }
        return AdEventResult(accepted, ignored)
    }

    // ---- metering and lifecycle ---------------------------------------------------------------------------------

    private fun apply(i: Int, type: AdEventType) {
        val c = campaigns[i]
        val day = AdPolicy.dayKey(now())
        val cost = minOf(AdBilling.costMilli(c, type), c.remainingMilli)
        val todayBase = if (c.spentDay == day) c.spentTodayMilli else 0L
        campaigns[i] = c.copy(
            spentMilli = c.spentMilli + cost, spentTodayMilli = todayBase + cost, spentDay = day,
            impressions = c.impressions + if (type == AdEventType.Impression) 1 else 0,
            clicks = c.clicks + if (type == AdEventType.Click) 1 else 0,
        )
        daily.getOrPut(day) { DayAgg() }.also { it.milli += cost; if (type == AdEventType.Impression) it.views++ else it.taps++ }
        if (campaigns[i].remainingMilli < AdBilling.unitMilli(campaigns[i])) end(i, CampaignEnd.BudgetUsed)
    }

    private fun end(i: Int, reason: CampaignEnd) {
        val c = campaigns[i]
        if (c.state == CampaignState.Ended) return
        val release = c.remainingMilli / MILLI
        if (release > 0) add(c.merchantId, LedgerKind.Release, Money(release), c.id, "Unused budget returned")
        // Any sub-paisa remainder stays with the platform, so spend + released budget always equals the reserved budget.
        campaigns[i] = c.copy(state = CampaignState.Ended, ended = reason, spentMilli = c.budgetMilli - release * MILLI)
    }

    /** Ends campaigns that ran out of time, budget, or offer. A campaign whose offer is merely in review or paused just stops serving. */
    private fun reconcile() {
        val t = now()
        for (i in campaigns.indices) {
            val c = campaigns[i]
            if (c.state == CampaignState.Ended) continue
            val o = offer(c.offerId)
            when {
                t >= c.endsAt -> end(i, CampaignEnd.ScheduleOver)
                o == null || o.state == OfferState.Expired || o.state == OfferState.Rejected || o.state == OfferState.Suspended || t >= o.expiresAt ->
                    end(i, CampaignEnd.OfferEnded)
                c.remainingMilli < AdBilling.unitMilli(c) -> end(i, CampaignEnd.BudgetUsed)
            }
        }
    }

    // ---- reporting (admin) ----------------------------------------------------------------------------------------------

    fun report(): RevenueReport {
        reconcile()
        val cash = ledger.values.sumOf { l -> l.filter { it.kind == LedgerKind.TopUp }.sumOf { it.amount.minor } }
        val spentMilli = campaigns.sumOf { it.spentMilli }
        val today = now().toLocalDateTime(Pkt.zone).date
        val days = (13 downTo 0).map { off ->
            val a = daily[today.minus(DatePeriod(days = off)).toString()]
            RevenueDay(off, Money((a?.milli ?: 0L) / MILLI), a?.views ?: 0, a?.taps ?: 0)
        }
        val merchants = campaigns.groupBy { it.merchantId }.map { (mid, list) ->
            MerchantRevenue(mid, merchant(mid)?.name ?: mid, Money(list.sumOf { it.spentMilli } / MILLI), list.sumOf { it.impressions }, list.sumOf { it.clicks }, list.size)
        }.sortedWith(compareByDescending<MerchantRevenue> { it.spend }.thenBy { it.name }.thenBy { it.merchantId })
        return RevenueReport(
            cashCollected = Money(cash), adRevenue = Money(spentMilli / MILLI),
            heldForMerchants = Money((cash * MILLI - spentMilli) / MILLI),
            impressions = campaigns.sumOf { it.impressions }, clicks = campaigns.sumOf { it.clicks },
            activeCampaigns = campaigns.count { it.state == CampaignState.Active }, days = days, merchants = merchants,
        )
    }

    /** Demo only: pushes plausible traffic through the real metering path so the dashboards have something to show. */
    fun simulateTraffic() {
        reconcile()
        for (i in campaigns.indices) {
            if (campaigns[i].state != CampaignState.Active) continue
            repeat(40 + rnd.nextInt(120)) {
                if (campaigns[i].state != CampaignState.Active) return@repeat
                apply(i, AdEventType.Impression)
                if (campaigns[i].state == CampaignState.Active && rnd.nextInt(100) < 3) apply(i, AdEventType.Click)
            }
        }
    }

    // ---- seed ----------------------------------------------------------------------------------------------------------------

    /** A few funded campaigns from fictional merchants so ads are visible on first launch. */
    private fun seedDemoCampaigns() {
        val t = now()
        listOf(
            Triple("o_brew_bogo", BidModel.Cpm, Money.rupees(260)),
            Triple("o_tech_pods", BidModel.Cpc, Money.rupees(18)),
            Triple("o_kulfa_falooda", BidModel.Cpm, Money.rupees(180)),
            Triple("o_arcade_tokens", BidModel.Cpc, Money.rupees(12)),
            Triple("o_slice_combo", BidModel.Cpm, Money.rupees(220)),
            Triple("o_smash_double", BidModel.Cpc, Money.rupees(15)),
            Triple("o_threads_lawn", BidModel.Cpm, Money.rupees(200)),
            Triple("o_fit_month", BidModel.Cpc, Money.rupees(14)),
        ).forEach { (offerId, model, bid) ->
            val o: Offer = offer(offerId) ?: return@forEach
            val budget = Money.rupees(2500)
            val id = newId("cmp")
            add(o.merchantId, LedgerKind.TopUp, Money.rupees(5000), "seed", "Opening balance")
            add(o.merchantId, LedgerKind.Reserve, budget, id, "Boost: ${o.title}")
            campaigns += AdCampaign(
                id = id, merchantId = o.merchantId, offerId = o.id, offerTitle = o.title, art = o.art, city = o.city, category = o.category,
                model = model, bid = bid, budget = budget, dailyCap = Money.rupees(500),
                startsAt = t - 1.days, endsAt = minOf(t + 14.days, o.expiresAt), state = CampaignState.Active, createdAt = t - 1.days,
            )
        }
    }
}
