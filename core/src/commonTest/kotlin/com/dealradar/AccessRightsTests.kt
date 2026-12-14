package com.dealradar

import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiCall
import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiRouter
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.CodeRequest
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.RedemptionRequest
import com.dealradar.data.remote.ReviewRequest
import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.SellerPriceInput
import com.dealradar.domain.model.TopUpRequest
import com.dealradar.domain.model.VariantInput
import kotlinx.datetime.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Who may call what. Every URL in the table below is called four times, as a visitor who is not signed in, as a signed-in shopper, as a
 * merchant and as an admin, and the answer is checked: `401 unauthenticated` for a visitor on a protected route, `403 forbidden` for a
 * signed-in person with the wrong role, and anything else (found, not found, a rule that refuses for another reason) for a role the route
 * is meant for. The bodies are valid, so a refusal can only be the role check and never "that request wasn't understood".
 *
 * The routes are `ApiRouter`'s, the one URL table the app's demo mode and the real server share. If a route is added there, add it here
 * and to docs/PRODUCT_RULES.md section 18: someone has to decide who may call it.
 */
class AccessRightsTests {
    private enum class Who { Visitor, Shopper, Merchant, Admin }

    /** Which callers a route lets through the role check. */
    private enum class Gate(val allowed: Set<Who>) {
        Public(Who.entries.toSet()),
        SignedIn(setOf(Who.Shopper, Who.Merchant, Who.Admin)),
        MerchantOnly(setOf(Who.Merchant)),
        AdminOnly(setOf(Who.Admin)),
    }

    private class R(val method: String, val path: String, val gate: Gate, val body: String = "")

    private val now = Instant.parse("2026-12-10T09:00:00Z")
    private val principals = mapOf(
        Who.Visitor to Principal.ANON,
        Who.Shopper to Principal(Principal.Role.Consumer, "+923001111111"),
        Who.Merchant to Principal(Principal.Role.Merchant, "+923000000001", "m_karahi"),
        Who.Admin to Principal(Principal.Role.Admin, "+923000000000"),
    )

    private val branch = BranchInput("Gulberg", "Gulberg", "Main Boulevard, Gulberg III", 31.5204, 74.3587)
    private val merchantInput = MerchantInput("Chai Wala", Category.Cafe, "Tea", null, "0300 1234567", false, branch)
    private val productInput = ProductInput("Galaxy", "Samsung", Category.Electronics, listOf(VariantInput("256 GB", emptyMap(), listOf(SellerPriceInput("Daraz", priceRupees = 90_000)))))
    private val campaign = CampaignInput("o_none", BidModel.Cpc, Money.rupees(5), Money.rupees(1000), Money.rupees(500), 3)

    private val routes = listOf(
        // ---- anyone, signed in or not
        R("GET", "feed", Gate.Public), R("GET", "directory", Gate.Public),
        R("POST", "search", Gate.Public, AppJson.encodeToString(SearchRequest.serializer(), SearchRequest("pizza"))),
        R("GET", "offers/o_none", Gate.Public), R("GET", "compare/p_none", Gate.Public), R("GET", "redemptions/DR-0000-0000", Gate.Public),
        R("POST", "ads/decide", Gate.Public, AppJson.encodeToString(AdRequest.serializer(), AdRequest(AdPlacement.Home))),
        R("POST", "ads/events", Gate.Public, AppJson.encodeToString(AdEventBatch.serializer(), AdEventBatch("device-1", emptyList()))),
        // ---- anyone signed in (a shopper, a merchant or an admin)
        R("POST", "reports", Gate.SignedIn, AppJson.encodeToString(OfferReport.serializer(), OfferReport("o_none", ReportReason.Closed))),
        R("POST", "redemptions", Gate.SignedIn, AppJson.encodeToString(RedemptionRequest.serializer(), RedemptionRequest("o_none"))),
        R("DELETE", "me", Gate.SignedIn),
        // ---- the merchant that owns the account
        R("GET", "merchant/offers", Gate.MerchantOnly), R("GET", "merchant/stats", Gate.MerchantOnly),
        R("PUT", "merchant/offers", Gate.MerchantOnly, AppJson.encodeToString(OfferDraftInput.serializer(), OfferDraftInput(startsAt = now, expiresAt = now))),
        R("POST", "merchant/offers/o_none/submit", Gate.MerchantOnly), R("POST", "merchant/offers/o_none/pause", Gate.MerchantOnly),
        R("POST", "merchant/offers/o_none/resume", Gate.MerchantOnly),
        R("POST", "merchant/redeem", Gate.MerchantOnly, AppJson.encodeToString(CodeRequest.serializer(), CodeRequest("DR-0000-0000"))),
        R("GET", "merchant/wallet", Gate.MerchantOnly), R("GET", "merchant/campaigns", Gate.MerchantOnly),
        R("POST", "merchant/wallet/topups", Gate.MerchantOnly, AppJson.encodeToString(TopUpRequest.serializer(), TopUpRequest(Money.rupees(1000), PayMethod.Raast, "k1"))),
        R("POST", "merchant/campaigns", Gate.MerchantOnly, AppJson.encodeToString(CampaignInput.serializer(), campaign)),
        R("POST", "merchant/campaigns/c_none/pause", Gate.MerchantOnly),
        // ---- the DealRadar team
        R("GET", "admin/review-queue", Gate.AdminOnly),
        R("POST", "admin/review/o_none", Gate.AdminOnly, AppJson.encodeToString(ReviewRequest.serializer(), ReviewRequest(ReviewDecision.Approve))),
        R("GET", "admin/revenue", Gate.AdminOnly), R("GET", "admin/audit", Gate.AdminOnly),
        R("POST", "admin/wallet/credits", Gate.AdminOnly, AppJson.encodeToString(AdminCreditRequest.serializer(), AdminCreditRequest("m_karahi", Money.rupees(1000), PayMethod.BankTransfer, "ref-1"))),
        R("GET", "admin/merchants", Gate.AdminOnly),
        R("POST", "admin/merchants", Gate.AdminOnly, AppJson.encodeToString(MerchantInput.serializer(), merchantInput)),
        R("PUT", "admin/merchants/m_none", Gate.AdminOnly, AppJson.encodeToString(MerchantUpdate.serializer(), MerchantUpdate("Chai Wala", Category.Cafe, "Tea", null, "", false))),
        R("DELETE", "admin/merchants/m_none", Gate.AdminOnly),
        R("POST", "admin/merchants/m_none/suspend", Gate.AdminOnly), R("POST", "admin/merchants/m_none/reinstate", Gate.AdminOnly),
        R("POST", "admin/merchants/m_none/branches", Gate.AdminOnly, AppJson.encodeToString(BranchInput.serializer(), branch)),
        R("PUT", "admin/branches/b_none", Gate.AdminOnly, AppJson.encodeToString(BranchInput.serializer(), branch)),
        R("DELETE", "admin/branches/b_none", Gate.AdminOnly),
        R("GET", "admin/products", Gate.AdminOnly), R("POST", "admin/products", Gate.AdminOnly, AppJson.encodeToString(ProductInput.serializer(), productInput)),
        R("GET", "admin/products/p_none", Gate.AdminOnly), R("PUT", "admin/products/p_none", Gate.AdminOnly, AppJson.encodeToString(ProductInput.serializer(), productInput)),
        R("DELETE", "admin/products/p_none", Gate.AdminOnly),
        R("GET", "admin/merchants/m_none/offers", Gate.AdminOnly),
        R("POST", "admin/merchants/m_none/offers", Gate.AdminOnly, AppJson.encodeToString(OfferDraftInput.serializer(), OfferDraftInput(startsAt = now, expiresAt = now))),
        R("POST", "admin/merchants/m_none/offers/o_none/pause", Gate.AdminOnly), R("POST", "admin/merchants/m_none/offers/o_none/resume", Gate.AdminOnly),
    )

    private fun newEngine() = BackendEngine({ now }, SeedData.build(now), EngineConfig.Production, idGen = { "${it}_new" }, rnd = Random(4))

    private fun call(r: R, who: Who): Pair<Int, String?> {
        // a fresh engine for every call: some of these routes change things, and none may affect the next answer
        val reply = ApiRouter.route(newEngine(), ApiCall(r.method, r.path.split('/'), emptyMap(), r.body, principals.getValue(who), "test-client"))
            ?: error("no route for ${r.method} /v1/${r.path}")
        val code = reply.body?.let { runCatching { AppJson.decodeFromString<ApiError>(it).code }.getOrNull() }
        return reply.status to code
    }

    @Test fun everyRouteLetsInExactlyTheRolesItIsMeantFor() {
        val wrong = mutableListOf<String>()
        for (r in routes) for (who in Who.entries) {
            val (status, code) = call(r, who)
            val denied = status == 401 || (status == 403 && code == "forbidden")
            val expectDenied = who !in r.gate.allowed
            if (denied != expectDenied) wrong += "${r.method} /v1/${r.path} as $who: got $status ${code ?: ""}, expected ${if (expectDenied) "denied" else "allowed"}"
            if (expectDenied && denied) {
                val want = if (who == Who.Visitor) 401 to "unauthenticated" else 403 to "forbidden"
                if (status to code != want) wrong += "${r.method} /v1/${r.path} as $who: refused with $status $code, expected ${want.first} ${want.second}"
            }
        }
        assertTrue(wrong.isEmpty(), "access differs from the table:\n" + wrong.joinToString("\n"))
    }

    @Test fun rolesDoNotStack() {
        // the DealRadar team cannot use a merchant's wallet or offers, and a merchant cannot use the team's tools
        for (r in routes.filter { it.gate == Gate.MerchantOnly }) assertEquals(403, call(r, Who.Admin).first, "admin on /v1/${r.path}")
        for (r in routes.filter { it.gate == Gate.AdminOnly }) assertEquals(403, call(r, Who.Merchant).first, "merchant on /v1/${r.path}")
    }

    @Test fun aMerchantOnlyReachesItsOwnOffers() {
        // the role gets a merchant in; which merchant it is comes from the account, never from the request
        val engine = newEngine()
        val karahi = principals.getValue(Who.Merchant)
        val mine = engine.merchantOffers(karahi)
        assertTrue(mine.isNotEmpty() && mine.all { it.merchantId == "m_karahi" }, "only its own offers are listed")
        val other = engine.merchantOffers(Principal(Principal.Role.Merchant, "+923009990000", "m_brew"))
        assertTrue(other.isNotEmpty() && other.none { o -> mine.any { it.id == o.id } }, "another merchant sees different offers")
        val denied = runCatching { engine.submitOffer(karahi, other.first().id) }.exceptionOrNull() as? BackendError
        assertTrue(denied != null && denied.status in setOf(403, 404), "a merchant cannot act on another merchant's offer (got ${denied?.status})")
    }

    @Test fun theTableCoversEveryKindOfRoute() {
        assertEquals(Gate.entries.toSet(), routes.map { it.gate }.toSet(), "a route of every kind is checked")
        assertTrue(routes.size >= 40, "${routes.size} routes are checked")
    }
}
