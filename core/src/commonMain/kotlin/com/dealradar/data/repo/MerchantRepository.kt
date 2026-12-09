package com.dealradar.data.repo

import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.Session
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReviewDecision

/** Merchant + admin operations. The server re-validates everything; the client validates first for instant feedback. */
class MerchantRepository(private val api: DealRadarApi, private val auth: AuthRepository) {
    val session get() = auth.session

    /** Demo shortcut: signs in as the seeded "Karahi Junction" merchant (OTP is fixed in the mock backend). */
    suspend fun signInDemoMerchant(): Session {
        auth.requestOtp(MockBackend.DEMO_MERCHANT_PHONE)
        return auth.verify(MockBackend.DEMO_MERCHANT_PHONE, MockBackend.DEMO_OTP)
    }

    suspend fun signInDemoAdmin(): Session {
        auth.requestOtp(MockBackend.DEMO_ADMIN_PHONE)
        return auth.verify(MockBackend.DEMO_ADMIN_PHONE, MockBackend.DEMO_OTP)
    }

    suspend fun offers(): List<Offer> = api.merchantOffers()
    suspend fun stats(): MerchantStats = api.merchantStats()
    suspend fun saveDraft(input: OfferDraftInput): Offer = api.saveDraft(input)
    suspend fun submit(id: String): Offer = api.submitOffer(id)
    suspend fun setPaused(id: String, paused: Boolean): Offer = api.setPaused(id, paused)
    suspend fun redeem(code: String): Redemption = api.merchantRedeem(code)

    suspend fun adminQueue(): List<Offer> = api.adminQueue()
    suspend fun review(id: String, decision: ReviewDecision, note: String): Offer = api.adminReview(id, decision, note)
}
