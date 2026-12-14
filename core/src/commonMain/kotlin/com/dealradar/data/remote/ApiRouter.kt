package com.dealradar.data.remote

import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.TopUpRequest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** One request as the router sees it, independent of whether it came from the in-app MockEngine or a real HTTP server. */
class ApiCall(
    val method: String,
    /** Path segments after `/v1`. */
    val path: List<String>,
    val query: Map<String, String>,
    val body: String,
    val principal: Principal,
    /** Identifies the caller for rate limiting when [principal] is anonymous (the server passes the network address). */
    val callerKey: String = "",
)

/** [body] is null for 204. */
class ApiReply(val status: Int, val body: String?) {
    companion object {
        fun error(e: BackendError) = ApiReply(e.status, AppJson.encodeToString(ApiError(e.code, e.message ?: "Error")))
    }
}

/**
 * The `/v1` URL table, written once and used by both hosts of [BackendEngine], so the app's demo mode and the real server
 * cannot drift apart. Sign-in (the `auth` routes) and the `dev` simulation hooks are NOT here: they differ per host.
 */
object ApiRouter {
    /** Returns null when no common route matches. Never throws for bad input: that becomes a 4xx [ApiReply]. */
    fun route(engine: BackendEngine, call: ApiCall): ApiReply? = try {
        dispatch(engine, call)
    } catch (e: BackendError) {
        ApiReply.error(e)
    } catch (e: SerializationException) {
        ApiReply.error(BackendError(400, "bad_request", "That request wasn't understood."))
    } catch (e: IllegalArgumentException) {
        ApiReply.error(BackendError(400, "bad_request", "That request wasn't understood."))
    }

    private inline fun <reified T> ok(v: T) = ApiReply(200, AppJson.encodeToString(v))
    private val none get() = ApiReply(204, null)

    private fun dispatch(b: BackendEngine, c: ApiCall): ApiReply? {
        val p = c.path
        val q = c.query
        val who = c.principal
        val get = c.method == "GET"
        val post = c.method == "POST"
        val put = c.method == "PUT"
        val delete = c.method == "DELETE"
        return when {
            get && p == listOf("feed") ->
                ok(b.feed(q["city"] ?: "lahore", q["category"]?.let { Category.valueOf(it) }, q["cursor"], q["limit"]?.toIntOrNull() ?: 20))
            get && p == listOf("directory") -> ok(b.directory(q["city"] ?: "lahore"))
            post && p == listOf("search") -> ok(b.search(AppJson.decodeFromString<SearchRequest>(c.body)))
            get && p.size == 2 && p[0] == "offers" -> ok(b.offer(p[1]))
            get && p.size == 2 && p[0] == "compare" -> ok(b.compare(p[1], q["variant"]))
            post && p == listOf("reports") -> { b.report(who, AppJson.decodeFromString<OfferReport>(c.body), c.callerKey); none }
            post && p == listOf("redemptions") -> {
                val r = AppJson.decodeFromString<RedemptionRequest>(c.body)
                ok(b.requestRedemption(who, r.offerId, r.branchId))
            }
            get && p.size == 2 && p[0] == "redemptions" -> ok(b.redemptionStatus(p[1]))

            // merchant
            get && p == listOf("merchant", "offers") -> ok(b.merchantOffers(who))
            get && p == listOf("merchant", "stats") -> ok(b.merchantStats(who))
            put && p == listOf("merchant", "offers") -> ok(b.saveDraft(who, AppJson.decodeFromString<OfferDraftInput>(c.body)))
            post && p.size == 4 && p[0] == "merchant" && p[1] == "offers" -> when (p[3]) {
                "submit" -> ok(b.submitOffer(who, p[2]))
                "pause" -> ok(b.setPaused(who, p[2], true))
                "resume" -> ok(b.setPaused(who, p[2], false))
                else -> throw BackendError(404, "not_found", "Unknown action.")
            }
            post && p == listOf("merchant", "redeem") -> ok(b.merchantRedeem(who, AppJson.decodeFromString<CodeRequest>(c.body).code))

            // ads
            post && p == listOf("ads", "decide") -> ok(b.decideAds(AppJson.decodeFromString<AdRequest>(c.body)))
            post && p == listOf("ads", "events") -> ok(b.recordAdEvents(who, AppJson.decodeFromString<AdEventBatch>(c.body)))
            get && p == listOf("merchant", "wallet") -> ok(b.merchantWallet(who))
            post && p == listOf("merchant", "wallet", "topups") -> ok(b.topUp(who, AppJson.decodeFromString<TopUpRequest>(c.body)))
            get && p == listOf("merchant", "campaigns") -> ok(b.merchantCampaigns(who))
            post && p == listOf("merchant", "campaigns") -> ok(b.createCampaign(who, AppJson.decodeFromString<CampaignInput>(c.body)))
            post && p.size == 4 && p[0] == "merchant" && p[1] == "campaigns" -> ok(b.campaignAction(who, p[2], p[3]))

            // admin
            get && p == listOf("admin", "review-queue") -> ok(b.adminQueue(who))
            post && p.size == 3 && p[0] == "admin" && p[1] == "review" -> {
                val r = AppJson.decodeFromString<ReviewRequest>(c.body)
                ok(b.adminReview(who, p[2], r.decision, r.note))
            }
            get && p == listOf("admin", "revenue") -> ok(b.adminRevenue(who))
            get && p == listOf("admin", "merchants") -> ok(b.adminMerchants(who))
            post && p == listOf("admin", "merchants") -> ok(b.adminCreateMerchant(who, AppJson.decodeFromString<MerchantInput>(c.body)))
            get && p == listOf("admin", "products") -> ok(b.adminProducts(who))
            post && p == listOf("admin", "products") -> ok(b.adminCreateProduct(who, AppJson.decodeFromString<ProductInput>(c.body)))
            put && p.size == 3 && p[0] == "admin" && p[1] == "merchants" -> ok(b.adminUpdateMerchant(who, p[2], AppJson.decodeFromString<MerchantUpdate>(c.body)))
            delete && p.size == 3 && p[0] == "admin" && p[1] == "merchants" -> { b.adminDeleteMerchant(who, p[2]); none }
            post && p.size == 4 && p[0] == "admin" && p[1] == "merchants" && (p[3] == "suspend" || p[3] == "reinstate") ->
                ok(b.adminSuspendMerchant(who, p[2], p[3] == "suspend"))
            post && p.size == 4 && p[0] == "admin" && p[1] == "merchants" && p[3] == "branches" -> ok(b.adminAddBranch(who, p[2], AppJson.decodeFromString<BranchInput>(c.body)))
            put && p.size == 3 && p[0] == "admin" && p[1] == "branches" -> ok(b.adminUpdateBranch(who, p[2], AppJson.decodeFromString<BranchInput>(c.body)))
            delete && p.size == 3 && p[0] == "admin" && p[1] == "branches" -> ok(b.adminDeleteBranch(who, p[2]))
            get && p.size == 3 && p[0] == "admin" && p[1] == "products" -> ok(b.adminProduct(who, p[2]))
            put && p.size == 3 && p[0] == "admin" && p[1] == "products" -> ok(b.adminUpdateProduct(who, p[2], AppJson.decodeFromString<ProductInput>(c.body)))
            delete && p.size == 3 && p[0] == "admin" && p[1] == "products" -> { b.adminDeleteProduct(who, p[2]); none }
            // an admin posting and pausing offers for a merchant (the merchant itself can't, in "no server" mode: see docs/NO_SERVER.md)
            get && p.size == 4 && p[0] == "admin" && p[1] == "merchants" && p[3] == "offers" -> ok(b.adminMerchantOffers(who, p[2]))
            post && p.size == 4 && p[0] == "admin" && p[1] == "merchants" && p[3] == "offers" ->
                ok(b.adminPostOffer(who, p[2], AppJson.decodeFromString<OfferDraftInput>(c.body)))
            post && p.size == 6 && p[0] == "admin" && p[1] == "merchants" && p[3] == "offers" && (p[5] == "pause" || p[5] == "resume") ->
                ok(b.adminSetOfferPaused(who, p[2], p[4], p[5] == "pause"))
            get && p == listOf("admin", "audit") -> ok(b.adminAudit(who, q["limit"]?.toIntOrNull() ?: 100, q["before"]?.toLongOrNull()))
            delete && p == listOf("me") -> ok(b.deleteAccount(who))
            post && p == listOf("admin", "wallet", "credits") -> ok(b.adminCredit(who, AppJson.decodeFromString<AdminCreditRequest>(c.body)))
            else -> null
        }
    }
}
