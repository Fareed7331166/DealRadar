package com.dealradar.data.repo

import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.Session
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.RevenueReport
import com.dealradar.domain.model.TopUpRequest
import com.dealradar.domain.model.WalletView
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReviewDecision

/** Merchant + admin operations. The server re-validates everything; the client validates first for instant feedback. */
class MerchantRepository(private val api: DealRadarApi, private val auth: AuthRepository, mode: com.dealradar.data.remote.AppMode = com.dealradar.data.remote.AppMode(live = false)) {
    val session get() = auth.session

    /** Against a real backend nobody can credit their own wallet: DealRadar adds money once a payment has actually arrived. */
    val paymentsAreManual: Boolean = mode.live

    /** Demo shortcut: signs in as the seeded "Karahi Junction" merchant (OTP is fixed in the mock backend). */
    suspend fun signInDemoMerchant(): Session {
        auth.requestOtp(MockBackend.DEMO_MERCHANT_PHONE)
        return auth.verify(MockBackend.DEMO_MERCHANT_PHONE, MockBackend.DEMO_OTP)
    }

    suspend fun offers(): List<Offer> = api.merchantOffers()
    suspend fun stats(): MerchantStats = api.merchantStats()
    suspend fun saveDraft(input: OfferDraftInput): Offer = api.saveDraft(input)
    suspend fun submit(id: String): Offer = api.submitOffer(id)
    suspend fun setPaused(id: String, paused: Boolean): Offer = api.setPaused(id, paused)
    suspend fun redeem(code: String): Redemption = api.merchantRedeem(code)

    // ---- ads: wallet, boosts, revenue ----
    suspend fun wallet(): WalletView = api.merchantWallet()
    suspend fun topUp(amount: Money, method: PayMethod, idempotencyKey: String): WalletView = api.topUp(TopUpRequest(amount, method, idempotencyKey))
    suspend fun campaigns(): List<AdCampaign> = api.merchantCampaigns()
    suspend fun createCampaign(input: CampaignInput): AdCampaign = api.createCampaign(input)
    suspend fun campaignAction(id: String, action: String): AdCampaign = api.campaignAction(id, action)
    suspend fun revenue(): RevenueReport = api.adminRevenue()
    suspend fun recordPayment(merchantId: String, amount: Money, method: PayMethod, reference: String): WalletView =
        api.adminCredit(com.dealradar.data.remote.AdminCreditRequest(merchantId.trim(), amount, method, reference.trim()))
    suspend fun simulateAdTraffic() = api.devAdTraffic()

    // ---- admin: catalogue ----
    suspend fun adminMerchants(): List<AdminMerchant> = api.adminMerchants()
    suspend fun createMerchant(input: MerchantInput): AdminMerchant = api.adminCreateMerchant(input)
    suspend fun adminProducts(): List<AdminProduct> = api.adminProducts()
    suspend fun createProduct(input: ProductInput): AdminProduct = api.adminCreateProduct(input)
    suspend fun updateMerchant(id: String, input: MerchantUpdate): AdminMerchant = api.adminUpdateMerchant(id, input)
    suspend fun setMerchantSuspended(id: String, suspended: Boolean): AdminMerchant = api.adminSuspendMerchant(id, suspended)
    suspend fun deleteMerchant(id: String) = api.adminDeleteMerchant(id)
    suspend fun addBranch(merchantId: String, input: BranchInput): AdminMerchant = api.adminAddBranch(merchantId, input)
    suspend fun updateBranch(id: String, input: BranchInput): AdminMerchant = api.adminUpdateBranch(id, input)
    suspend fun deleteBranch(id: String): AdminMerchant = api.adminDeleteBranch(id)
    suspend fun adminProduct(id: String): AdminProductDetail = api.adminProduct(id)
    suspend fun updateProduct(id: String, input: ProductInput): AdminProduct = api.adminUpdateProduct(id, input)
    suspend fun deleteProduct(id: String) = api.adminDeleteProduct(id)
    suspend fun loadSampleData(onlyMissing: Boolean = false, refresh: Boolean = false): Int = api.adminLoadSampleData(onlyMissing, refresh).documents
    suspend fun adminMerchantOffers(merchantId: String): List<Offer> = api.adminMerchantOffers(merchantId)
    suspend fun postOfferFor(merchantId: String, input: OfferDraftInput): Offer = api.adminPostOffer(merchantId, input)
    suspend fun setOfferPausedFor(merchantId: String, offerId: String, paused: Boolean): Offer = api.adminSetOfferPaused(merchantId, offerId, paused)
    suspend fun adminAudit(limit: Int, before: Long? = null): com.dealradar.domain.model.AuditPage = api.adminAudit(limit, before)

    suspend fun adminQueue(): List<Offer> = api.adminQueue()
    suspend fun review(id: String, decision: ReviewDecision, note: String): Offer = api.adminReview(id, decision, note)
}
