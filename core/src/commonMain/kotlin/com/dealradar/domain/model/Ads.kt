package com.dealradar.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/*
 * Advertising ("Boost") model.
 *
 * Design rules (they are product rules, enforced in code and covered by tests):
 *  - An ad is a paid promotion of ONE live offer. There is no free-form creative, so every claim an ad makes is a claim the
 *    offer already made and had reviewed. If the offer stops being live, the ad stops.
 *  - Ads sit in dedicated, labelled slots. They never change organic order or the Radar Score.
 *  - Targeting is contextual only (city, the search words, the category filter). No personal data is used.
 *  - Money moves through a prepaid wallet. Spend is metered in milli-paisa so per-view prices stay exact.
 */

/** Milli-paisa per paisa. Money.minor is paisa; 1 PKR = 100 paisa = 100_000 milli-paisa. */
const val MILLI = 1000L

/** [Banner] is the small one-line strip on other consumer screens (offer detail, radar, saved, alerts, compare, me). */
@Serializable enum class AdPlacement { Home, Search, Banner }

/** How a campaign pays: per 1,000 views (CPM) or per tap (CPC). */
@Serializable enum class BidModel(val label: String) { Cpm("Per 1,000 views"), Cpc("Per tap") }

@Serializable enum class CampaignState { Active, Paused, Ended }

@Serializable enum class CampaignEnd { ScheduleOver, BudgetUsed, OfferEnded, Stopped }

@Serializable
data class AdCampaign(
    val id: String,
    val merchantId: String,
    val offerId: String,
    /** Denormalised so a merchant's campaign list needs no offer lookup. */
    val offerTitle: String,
    val art: OfferArt,
    val city: String,
    val category: Category,
    val model: BidModel,
    /** CPM: price per 1,000 views. CPC: price per tap. Paisa. */
    val bid: Money,
    /** Total reserved from the wallet when the campaign was created. */
    val budget: Money,
    val dailyCap: Money,
    val startsAt: Instant,
    val endsAt: Instant,
    val state: CampaignState,
    val ended: CampaignEnd? = null,
    val spentMilli: Long = 0,
    val spentTodayMilli: Long = 0,
    /** PKT date (yyyy-mm-dd) that [spentTodayMilli] belongs to. */
    val spentDay: String = "",
    val impressions: Int = 0,
    val clicks: Int = 0,
    val createdAt: Instant,
) {
    val budgetMilli get() = budget.minor * MILLI
    val remainingMilli get() = budgetMilli - spentMilli
    val spent: Money get() = Money(spentMilli / MILLI)
    val remaining: Money get() = Money(remainingMilli / MILLI)
    val ctrPercent: Double? get() = if (impressions == 0) null else clicks * 100.0 / impressions
    val isRunning get() = state == CampaignState.Active
}

// ---- delivery -------------------------------------------------------------------------------------------------

/** Contextual request: nothing here identifies a person. [exclude] holds campaigns the device hid or already showed enough today. */
@Serializable
data class AdRequest(
    val placement: AdPlacement,
    val city: String = "lahore",
    val query: String = "",
    val categories: Set<Category> = emptySet(),
    val exclude: Set<String> = emptySet(),
    val max: Int = 2,
)

@Serializable
data class AdDecision(
    /** Opaque token; impression and tap events refer to it. Valid for [AdPolicy.DECISION_TTL_MINUTES] minutes. */
    val id: String,
    val campaignId: String,
    val placement: AdPlacement,
    val offer: Offer,
    val merchantName: String,
    val merchantVerified: Boolean,
)

@Serializable data class AdResponse(val ads: List<AdDecision>, val serverTime: Instant)

@Serializable enum class AdEventType { Impression, Click }

@Serializable data class AdEventIn(val decisionId: String, val type: AdEventType)

@Serializable data class AdEventBatch(val deviceId: String, val events: List<AdEventIn>)

/** [ignored] events were duplicates, expired, over a cap, or the merchant's own traffic. They are never billed. */
@Serializable data class AdEventResult(val accepted: Int, val ignored: Int)

// ---- merchant money ---------------------------------------------------------------------------------------------

@Serializable enum class LedgerKind { TopUp, Reserve, Release }

/** How a merchant pays in. In the mock every method succeeds instantly; see docs/MONETIZATION.md for the real flow. */
@Serializable enum class PayMethod(val label: String) {
    Raast("Raast QR"), JazzCash("JazzCash"), Easypaisa("Easypaisa"), Card("Debit / credit card"), BankTransfer("Bank transfer")
}

@Serializable
data class LedgerEntry(
    val id: String,
    val kind: LedgerKind,
    /** Always positive; [kind] says which way the money moved. */
    val amount: Money,
    val at: Instant,
    /** Campaign id for Reserve/Release, payment reference for TopUp. */
    val ref: String? = null,
    val note: String = "",
)

@Serializable data class WalletView(val balance: Money, val entries: List<LedgerEntry>)

@Serializable data class TopUpRequest(val amount: Money, val method: PayMethod, val idempotencyKey: String)

@Serializable
data class CampaignInput(
    val offerId: String,
    val model: BidModel,
    val bid: Money,
    val budget: Money,
    val dailyCap: Money,
    val days: Int,
)

// ---- platform revenue (admin) ------------------------------------------------------------------------------------

@Serializable data class RevenueDay(val dayOffset: Int, val revenue: Money, val impressions: Int, val clicks: Int)

@Serializable
data class MerchantRevenue(val merchantId: String, val name: String, val spend: Money, val impressions: Int, val clicks: Int, val campaigns: Int)

/**
 * [cashCollected] is money received from merchants; [adRevenue] is the part already earned by delivering ads;
 * [heldForMerchants] is the rest (wallet balances + unspent campaign budgets), which is a liability until it is spent or refunded.
 */
@Serializable
data class RevenueReport(
    val cashCollected: Money,
    val adRevenue: Money,
    val heldForMerchants: Money,
    val impressions: Int,
    val clicks: Int,
    val activeCampaigns: Int,
    val days: List<RevenueDay>,
    val merchants: List<MerchantRevenue>,
) {
    val ctrPercent: Double? get() = if (impressions == 0) null else clicks * 100.0 / impressions
    /** Effective revenue per 1,000 views, in paisa. */
    val ecpm: Money? get() = if (impressions == 0) null else Money(adRevenue.minor * 1000 / impressions)
}
