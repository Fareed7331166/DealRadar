package com.dealradar

import com.dealradar.data.remote.AppMode
import com.dealradar.data.remote.BackendConfig
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.LegalLinks
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.data.remote.Session
import com.dealradar.data.repo.SessionHolder
import com.dealradar.domain.model.Money
import com.dealradar.presentation.AdWalletViewModel
import com.dealradar.presentation.AdminRevenueViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private class RecordingPhoneAuth : PhoneAuth {
    var signedOut = 0
    override suspend fun sendCode(phoneE164: String) {}
    override suspend fun confirmCode(code: String) {}
    override suspend fun idToken(): String? = null
    override fun signOut() { signedOut++ }
}

/** The app wired to the real backend (without a network): the right pieces are chosen, and demo-only behaviour is off. */
class LiveModeTests {
    private val limit = 60.seconds
    private fun liveEnv(auth: PhoneAuth = RecordingPhoneAuth()) = Env(extraModule = module {
        single { BackendConfig("https://dealradar-test.web.app") }
        single<PhoneAuth> { auth }
    })

    @Test fun withoutABackendConfigTheAppIsInDemoMode() {
        val env = Env()
        assertTrue(env.get<AppMode>().demo)
        assertFalse(env.get<MerchantRepository>().paymentsAreManual)
        assertFalse(env.get<DealRadarApi>() is LiveDealRadarApi)
    }

    @Test fun thePrivacyPolicyAndDeletionPagesAreOnTheSameSiteAsTheApiAndAbsentFromTheDemo() {
        val live = liveEnv().get<LegalLinks>()
        assertEquals("https://dealradar-test.web.app/privacy", live.privacyPolicy)
        assertEquals("https://dealradar-test.web.app/delete-account", live.deleteAccount)
        assertEquals("https://x.example/privacy", LegalLinks(" https://x.example/// ").privacyPolicy, "stray spaces and slashes don't double up")
        val demo = Env().get<LegalLinks>()
        assertNull(demo.privacyPolicy); assertNull(demo.deleteAccount)
        assertNull(LegalLinks("").privacyPolicy, "an empty address is no address")
    }

    @Test fun withAConfigTheAppUsesTheRealApiAndManualPayments() = runTest(timeout = limit) {
        val env = liveEnv()
        assertTrue(env.get<AppMode>().live)
        assertTrue(env.get<DealRadarApi>() is LiveDealRadarApi)
        assertTrue(env.get<MerchantRepository>().paymentsAreManual)
        val wallet = env.vm<AdWalletViewModel>(backgroundScope, null)
        assertTrue(wallet.state.value.manualPayments, "no pay-now button against a real server")
        assertTrue(env.vm<AdminRevenueViewModel>(backgroundScope).state.value.demo.not())
    }

    @Test fun signingOutAlsoEndsTheFirebaseSession() {
        val phoneAuth = RecordingPhoneAuth()
        val env = liveEnv(phoneAuth)
        env.get<SessionHolder>().set(Session("t", "consumer"))
        env.get<AuthRepository>().signOut()
        assertEquals(1, phoneAuth.signedOut)
        assertEquals(null, env.get<SessionHolder>().session.value)
    }

    @Test fun anAdminCanRecordAPaymentFromTheDashboard() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminRevenueViewModel>(backgroundScope)
        env.signInAsAdmin()
        val before = vm.state.first { it.signedIn && it.report != null && !it.loading }.report!!.cashCollected
        assertFalse(vm.state.value.creditOk, "needs a merchant and a reference first")
        vm.onCreditMerchant("m_karahi"); vm.onCreditAmount(Money.rupees(1500)); vm.onCreditReference("BANK-77")
        assertTrue(vm.state.value.creditOk)
        vm.recordPayment()
        val after = vm.state.first { it.report != null && it.report!!.cashCollected > before && !it.creditBusy }
        assertEquals(before + Money.rupees(1500), after.report!!.cashCollected)
        assertEquals("", after.creditReference, "the reference is cleared so it isn't reused by accident")
    }

    @Test fun anUnknownMerchantIsRefusedWithAReadableMessage() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminRevenueViewModel>(backgroundScope)
        env.signInAsAdmin(); vm.state.first { it.signedIn && it.report != null }
        vm.onCreditMerchant("m_nobody"); vm.onCreditReference("X"); vm.recordPayment()
        val msg = env.get<com.dealradar.data.repo.MessageBus>().messages.first()
        assertEquals(com.dealradar.data.repo.UiMessage.Kind.Error, msg.kind)
    }
}
