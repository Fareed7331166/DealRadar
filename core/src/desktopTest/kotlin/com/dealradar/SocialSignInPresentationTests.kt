package com.dealradar

import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.SocialAccount
import com.dealradar.data.remote.SocialProvider
import com.dealradar.data.remote.SocialSession
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SessionHolder
import com.dealradar.presentation.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private class SocialPhoneAuth(override val socialProviders: List<SocialProvider>) : PhoneAuth {
    var signedOut = 0
    override suspend fun sendCode(phoneE164: String) {}
    override suspend fun confirmCode(code: String) {}
    override suspend fun idToken(): String? = null
    override fun signOut() { signedOut++ }
}

/** Google / Apple sign-in as the screens see it: who is offered, what is remembered, and what is (not) an error. */
class SocialSignInPresentationTests {
    private val limit = 60.seconds

    /** The demo server for everything else, with the social sign-in answered by [answer]. */
    private fun env(providers: List<SocialProvider>, answer: suspend (SocialProvider) -> SocialSession?, auth: SocialPhoneAuth = SocialPhoneAuth(providers)) = Env(extraModule = module {
        single<PhoneAuth> { auth }
        single<DealRadarApi> {
            val base = KtorDealRadarApi(mockHttpClient(get(), get()), token = { get<SessionHolder>().token() })
            object : DealRadarApi by base {
                override suspend fun signInWithProvider(provider: SocialProvider): SocialSession? = answer(provider)
            }
        }
    })

    private fun ana(provider: SocialProvider) = SocialSession(Session("tok-$provider", "consumer"), SocialAccount("  Ana@Example.com ", "Ana"))

    @Test fun theDemoOffersThePlatformsButtonsAsStandIns() = runTest(timeout = limit) {
        val e = Env()
        val vm = e.vm<AuthViewModel>(backgroundScope)
        // The test platform is the desktop build, which shows both; Android shows Google only and iOS Apple only (platformSocialProviders).
        assertEquals(listOf(SocialProvider.Google, SocialProvider.Apple), vm.state.value.socialProviders)
        assertTrue(e.get<AuthRepository>().isDemoSignIn, "the screen says these open a sample account")
    }

    @Test fun theDemoSignInOpensTheSameSampleShopperWhicheverButtonIsTapped() = runTest(timeout = limit) {
        val e = Env()
        val auth = e.get<AuthRepository>()
        val google = auth.signInWith(SocialProvider.Google)!!
        auth.signOut()
        val apple = auth.signInWith(SocialProvider.Apple)!!
        assertEquals("consumer", google.role); assertEquals("consumer", apple.role)
        val prefs = e.get<PrefsRepository>().prefs.value
        assertEquals(com.dealradar.data.remote.MockBackend.DEMO_SHOPPER_EMAIL, prefs.email)
        assertNull(prefs.phone)
        auth.signOut()
        assertFalse(e.get<PrefsRepository>().prefs.value.signedIn); assertNull(e.get<SessionHolder>().session.value)
    }

    @Test fun aProviderTheBuildDoesNotOfferOpensNothing() = runTest(timeout = limit) {
        val e = Env(extraModule = module { single { AuthRepository(get(), get(), get(), null, listOf(SocialProvider.Google)) } })
        assertNull(e.get<AuthRepository>().signInWith(SocialProvider.Apple), "iOS-only Apple is not a stand-in on an Android-only demo")
        assertFalse(e.get<PrefsRepository>().prefs.value.signedIn)
    }

    @Test fun aLiveBuildWithNoProvidersCannotSignIn() = runTest(timeout = limit) {
        val e = Env(extraModule = module { single { AuthRepository(get(), get(), get(), null, emptyList()) } })
        val auth = e.get<AuthRepository>()
        assertTrue(auth.socialProviders.isEmpty()); assertFalse(auth.isDemoSignIn)
        val vm = e.vm<AuthViewModel>(backgroundScope)
        assertTrue(vm.state.value.socialProviders.isEmpty(), "the screen says signing in is not available here")
    }

    @Test fun aBuildWithFirebaseOffersTheProvidersItSupports() = runTest(timeout = limit) {
        val e = env(listOf(SocialProvider.Google), { ana(it) })
        val vm = e.vm<AuthViewModel>(backgroundScope)
        assertEquals(listOf(SocialProvider.Google), vm.state.value.socialProviders, "an Android build offers Google, not Apple")
        assertFalse(e.get<AuthRepository>().isDemoSignIn, "a real build opens the real Google sheet")
    }

    @Test fun signingInWithGoogleRemembersTheEmailAndDropsTheOldPhone() = runTest(timeout = limit) {
        val e = env(listOf(SocialProvider.Google, SocialProvider.Apple), { ana(it) })
        e.get<PrefsRepository>().update { it.copy(phone = "+923001234567") }
        val vm = e.vm<AuthViewModel>(backgroundScope)
        vm.signInWith(SocialProvider.Google)
        val s = vm.state.first { it.done != null }
        assertEquals("tok-Google", s.done?.token); assertFalse(s.busy); assertNull(s.error)
        val prefs = e.get<PrefsRepository>().prefs.value
        assertEquals("Ana@Example.com", prefs.email, "trimmed, as the provider reported it")
        assertNull(prefs.phone, "one account at a time")
        assertTrue(prefs.signedIn)
        assertEquals("tok-Google", e.get<SessionHolder>().session.value?.token)
    }

    @Test fun aPhoneSignInAfterwardsForgetsTheEmail() = runTest(timeout = limit) {
        val e = env(listOf(SocialProvider.Google), { ana(it) })
        val auth = e.get<AuthRepository>()
        auth.signInWith(SocialProvider.Google)
        auth.requestOtp("+923001234567"); auth.verify("+923001234567", com.dealradar.data.remote.MockBackend.DEMO_OTP)
        val prefs = e.get<PrefsRepository>().prefs.value
        assertNull(prefs.email); assertEquals("+923001234567", prefs.phone)
    }

    @Test fun closingTheSheetChangesNothingAndShowsNoError() = runTest(timeout = limit) {
        val asked = AtomicInteger()
        val e = env(listOf(SocialProvider.Google), { asked.incrementAndGet(); null })
        val vm = e.vm<AuthViewModel>(backgroundScope)
        vm.signInWith(SocialProvider.Google)
        // The finished state equals the starting one, so a state flow never announces it: wait (in real time) until the sheet was asked for
        // and the screen is free again. busy is switched on before the call, so "asked and not busy" can only mean the end of it.
        withContext(Dispatchers.Default) {
            val until = System.currentTimeMillis() + 20_000
            while (!(asked.get() > 0 && !vm.state.value.busy)) { check(System.currentTimeMillis() < until) { "the sign-in never finished" }; Thread.sleep(5) }
        }
        val s = vm.state.value
        assertNull(s.done); assertNull(s.error)
        assertFalse(e.get<PrefsRepository>().prefs.value.signedIn)
        assertNull(e.get<SessionHolder>().session.value)
    }

    @Test fun theRepositoryReturnsNullWhenTheSheetIsClosedAndStoresNothing() = runTest(timeout = limit) {
        val e = env(listOf(SocialProvider.Google), { null })
        e.get<PrefsRepository>().update { it.copy(phone = "+923001234567") }
        assertNull(e.get<AuthRepository>().signInWith(SocialProvider.Google))
        assertEquals("+923001234567", e.get<PrefsRepository>().prefs.value.phone, "an earlier phone sign-in is untouched")
        assertNull(e.get<PrefsRepository>().prefs.value.email)
    }

    @Test fun aFailureShowsAMessageAndLeavesThePersonSignedOut() = runTest(timeout = limit) {
        val e = env(listOf(SocialProvider.Google), { error("raw SDK text") })
        val vm = e.vm<AuthViewModel>(backgroundScope)
        vm.signInWith(SocialProvider.Google)
        val s = vm.state.first { it.error != null }
        assertNull(s.done); assertNotNull(s.error); assertFalse(s.busy)
        assertFalse(e.get<PrefsRepository>().prefs.value.signedIn)
    }

    @Test fun signingOutClearsTheEmailAndEndsTheFirebaseSession() = runTest(timeout = limit) {
        val phoneAuth = SocialPhoneAuth(listOf(SocialProvider.Google))
        val e = env(listOf(SocialProvider.Google), { ana(it) }, phoneAuth)
        val auth = e.get<AuthRepository>()
        auth.signInWith(SocialProvider.Google)
        auth.signOut()
        assertEquals(1, phoneAuth.signedOut)
        assertNull(e.get<PrefsRepository>().prefs.value.email)
        assertNull(e.get<SessionHolder>().session.value)
        assertFalse(e.get<PrefsRepository>().prefs.value.signedIn)
    }
}
