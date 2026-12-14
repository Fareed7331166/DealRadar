package com.dealradar.data.remote

import com.dealradar.domain.logic.SearchPage
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventResult
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.AdResponse
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AccountErasure
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.AuditPage
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.RevenueReport
import com.dealradar.domain.model.TopUpRequest
import com.dealradar.domain.model.WalletView
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.ProductComparison
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReviewDecision
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/**
 * The backend contract, versioned under /v1. The app is built contract-first: today it talks to [MockBackend]
 * through a Ktor MockEngine; pointing [KtorDealRadarApi] at a real base URL requires no UI/domain change.
 *
 * Endpoints (all JSON, `Authorization: Bearer <token>` where noted):
 *   GET  /v1/feed?city&category&cursor&limit        -> FeedPage        (public offers only, paginated)
 *   GET  /v1/directory?city                          -> Directory       (merchants, branches, products)
 *   POST /v1/search            SearchRequest         -> SearchPage      (filters, sort, typo tolerance, pagination)
 *   GET  /v1/offers/{id}                             -> Offer
 *   GET  /v1/compare/{productId}?variant             -> ProductComparison
 *   POST /v1/reports           OfferReport           -> 204             (rate limited: 429 after 3/min)
 *   POST /v1/redemptions       RedemptionRequest     -> Redemption      (auth)
 *   GET  /v1/redemptions/{code}                      -> Redemption      (auth)
 *   POST /v1/auth/otp          OtpRequest            -> 204
 *   POST /v1/auth/verify       OtpVerify             -> Session          (demo server only)
 *   POST /v1/auth/session      (Bearer Firebase ID token) -> Session     (real server: the app signs in with Firebase Auth, then asks who it is)
 *   merchant (role=merchant):
 *   GET  /v1/merchant/offers | GET /v1/merchant/stats
 *   PUT  /v1/merchant/offers   OfferDraftInput       -> Offer
 *   POST /v1/merchant/offers/{id}/submit | /pause | /resume
 *   POST /v1/merchant/redeem   {code}                -> Redemption
 *   admin (role=admin):
 *   GET  /v1/admin/review-queue | POST /v1/admin/review/{id} {decision,note}
 *   GET  /v1/admin/revenue                           -> RevenueReport
 *   POST /v1/admin/wallet/credits  AdminCreditRequest -> WalletView     (a received payment; idempotent on reference)
 *   GET  /v1/admin/merchants | POST /v1/admin/merchants MerchantInput -> AdminMerchant   (a merchant, its first branch and the phone that signs in as it)
 *   GET  /v1/admin/products  | POST /v1/admin/products  ProductInput  -> AdminProduct    (a product with its variants and first seller prices)
 *   ads (consumer, anonymous allowed, contextual only):
 *   POST /v1/ads/decide        AdRequest             -> AdResponse
 *   POST /v1/ads/events        AdEventBatch          -> AdEventResult   (impressions and taps; this is what is billed)
 *   merchant ads (role=merchant):
 *   GET  /v1/merchant/wallet                         -> WalletView
 *   POST /v1/merchant/wallet/topups  TopUpRequest    -> WalletView      (idempotent on idempotencyKey; 402 never, 422 on bad amount)
 *   GET  /v1/merchant/campaigns | POST /v1/merchant/campaigns CampaignInput -> AdCampaign  (402 insufficient_funds)
 *   POST /v1/merchant/campaigns/{id}/pause | /resume | /stop
 *   GET  /v1/admin/audit?limit&before                -> AuditPage        (who changed what, newest first)
 *   DELETE /v1/me                                    -> AccountErasure   (any signed-in role: erases the caller's data on the server)
 *   dev: POST /v1/dev/tick   (mock only: simulates market price movement)
 *        POST /v1/dev/ad-traffic (mock only: simulated impressions and taps through the real metering path)
 */
interface DealRadarApi {
    suspend fun feed(city: String, category: Category?, cursor: String?, limit: Int): FeedPage
    suspend fun directory(city: String): Directory
    suspend fun search(req: SearchRequest): SearchPage
    suspend fun offer(id: String): Offer
    suspend fun compare(productId: String, variantId: String?): ProductComparison
    suspend fun report(report: OfferReport)
    suspend fun requestRedemption(offerId: String, branchId: String?): Redemption
    suspend fun redemptionStatus(code: String): Redemption
    suspend fun requestOtp(phone: String)
    suspend fun verifyOtp(phone: String, code: String): Session

    /**
     * Real backend only: signs in with Google or Apple (the platform's own sheet, then Firebase) and asks the server who that is. Null when the
     * person closed the sheet without choosing. The demo server has no such sign-in, so it answers 503.
     */
    suspend fun signInWithProvider(provider: SocialProvider): SocialSession? =
        throw ApiException.Http(503, ApiError("auth_unavailable", "Sign-in with ${provider.name} isn't available in this build."))

    /**
     * Real backend only: asks again who the signed-in person is, so a role given or taken away after sign-in (an admin document created in the
     * Firebase console, say) shows up without signing in again. Null on the demo server, which has one fixed sample shopper.
     */
    suspend fun currentSession(): Session? = null

    suspend fun merchantOffers(): List<Offer>
    suspend fun merchantStats(): MerchantStats
    suspend fun saveDraft(input: OfferDraftInput): Offer
    suspend fun submitOffer(id: String): Offer
    suspend fun setPaused(id: String, paused: Boolean): Offer
    suspend fun merchantRedeem(code: String): Redemption

    suspend fun adminQueue(): List<Offer>
    suspend fun adminReview(id: String, decision: ReviewDecision, note: String): Offer

    // ---- ads ----
    suspend fun decideAds(req: AdRequest): AdResponse
    suspend fun recordAdEvents(batch: AdEventBatch): AdEventResult
    suspend fun merchantWallet(): WalletView
    suspend fun topUp(req: TopUpRequest): WalletView
    suspend fun merchantCampaigns(): List<AdCampaign>
    suspend fun createCampaign(input: CampaignInput): AdCampaign
    suspend fun campaignAction(id: String, action: String): AdCampaign
    suspend fun adminRevenue(): RevenueReport
    suspend fun adminCredit(req: AdminCreditRequest): WalletView
    suspend fun adminMerchants(): List<AdminMerchant>
    suspend fun adminCreateMerchant(input: MerchantInput): AdminMerchant
    suspend fun adminProducts(): List<AdminProduct>
    suspend fun adminCreateProduct(input: ProductInput): AdminProduct
    suspend fun adminUpdateMerchant(id: String, input: MerchantUpdate): AdminMerchant
    suspend fun adminSuspendMerchant(id: String, suspended: Boolean): AdminMerchant
    suspend fun adminDeleteMerchant(id: String)
    suspend fun adminAddBranch(merchantId: String, input: BranchInput): AdminMerchant
    suspend fun adminUpdateBranch(id: String, input: BranchInput): AdminMerchant
    suspend fun adminDeleteBranch(id: String): AdminMerchant
    suspend fun adminProduct(id: String): AdminProductDetail
    suspend fun adminUpdateProduct(id: String, input: ProductInput): AdminProduct
    suspend fun adminDeleteProduct(id: String)
    /**
     * No-server mode only: an admin puts the built-in sample catalogue into an empty Firestore. A server answers 404. [onlyMissing] adds just the sample
     * documents that are not there yet; [refresh] rewrites every sample document with the current sample, overwriting edits to them.
     */
    suspend fun adminLoadSampleData(onlyMissing: Boolean = false, refresh: Boolean = false): SampleDataResult
    /** Every offer of one merchant, drafts and paused ones included. */
    suspend fun adminMerchantOffers(merchantId: String): List<Offer>
    /** Posts a new offer for a merchant (or edits one when `input.id` is set) and makes it live in one step. */
    suspend fun adminPostOffer(merchantId: String, input: OfferDraftInput): Offer
    suspend fun adminSetOfferPaused(merchantId: String, offerId: String, paused: Boolean): Offer
    /** Newest first; pass the last entry's `seq` as [before] for the next page. */
    suspend fun adminAudit(limit: Int = 100, before: Long? = null): AuditPage

    /** Signed in: erases what the server holds about the caller (the real server also deletes their Firebase sign-in). */
    suspend fun deleteMyAccount(): AccountErasure

    suspend fun devTick()
    suspend fun devAdTraffic()
}

@Serializable data class FeedPage(val offers: List<Offer>, val nextCursor: String?, val serverTime: Instant)
@Serializable data class Directory(val merchants: List<Merchant>, val branches: List<Branch>, val products: List<Product>)
@Serializable data class RedemptionRequest(val offerId: String, val branchId: String? = null)
@Serializable data class OtpRequest(val phone: String)
@Serializable data class OtpVerify(val phone: String, val code: String)
/** What putting the sample data into Firestore wrote (no-server mode only). */
@Serializable data class SampleDataResult(val documents: Int)
@Serializable data class Session(val token: String, val role: String, val merchantId: String? = null)
@Serializable data class ReviewRequest(val decision: ReviewDecision, val note: String = "")
@Serializable data class CodeRequest(val code: String)
/** Admin records a payment DealRadar actually received. [reference] is the bank/Raast/wallet reference; repeating it credits nothing more. */
@Serializable data class AdminCreditRequest(val merchantId: String, val amount: com.dealradar.domain.model.Money, val method: com.dealradar.domain.model.PayMethod = com.dealradar.domain.model.PayMethod.BankTransfer, val reference: String)
@Serializable data class ApiError(val code: String, val message: String)

/** Typed API failures so the UI can distinguish "offline" from "your request was invalid". */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: Throwable? = null) : ApiException("No connection", cause)
    class Http(val status: Int, val error: ApiError) : ApiException(error.message)
    val isOffline get() = this is Network
}
