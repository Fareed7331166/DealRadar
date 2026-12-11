package com.dealradar

import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.AuthChannels
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.OtpChannel
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.WhatsAppAuth
import com.dealradar.data.remote.WhatsAppSendReply
import com.dealradar.data.remote.WhatsAppTokens
import com.dealradar.data.remote.liveHttpClient
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.data.repo.SessionHolder
import com.dealradar.db.DealRadarDb
import com.dealradar.presentation.AuthStep
import com.dealradar.presentation.AuthViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val JSON = headersOf(HttpHeaders.ContentType, "application/json")
private const val PHONE = "+923001234567"

/** A stand-in for Firebase's own SMS sign-in on the device. */
private class FakeSms : PhoneAuth {
    var sentTo: String? = null
    var token: String? = null
    var failConfirm = false
    var signedOut = 0
    override suspend fun sendCode(phoneE164: String) { sentTo = phoneE164 }
    override suspend fun confirmCode(code: String) { if (failConfirm) throw com.dealradar.data.remote.PhoneAuthException(com.dealradar.data.remote.PhoneAuthException.Kind.InvalidCode, "x"); token = "sms-token" }
    override suspend fun idToken(): String? = token
    override fun signOut() { token = null; signedOut++ }
}

/** The real server's WhatsApp routes, as a mock: say what each answers, and read back what was asked. */
private class WaServer {
    data class Call(val method: HttpMethod, val path: String, val auth: String?, val body: String)
    val calls = mutableListOf<Call>()
    var down = false
    var channels: Pair<Int, String> = 200 to AppJson.encodeToString(AuthChannels(true))
    var send: Pair<Int, String> = 200 to AppJson.encodeToString(WhatsAppSendReply(60, 300))
    var verify: Pair<Int, String> = 200 to AppJson.encodeToString(WhatsAppTokens("id-1", "refresh-1", 3600, newAccount = true))
    var refresh: Pair<Int, String> = 200 to AppJson.encodeToString(WhatsAppTokens("id-2", "refresh-2", 3600))
    var session: Pair<Int, String> = 200 to AppJson.encodeToString(Session("ignored", "consumer"))
    fun count(path: String) = calls.count { it.path == path }
    fun err(status: Int, code: String, message: String) = status to AppJson.encodeToString(ApiError(code, message))

    val engine = MockEngine(MockEngineConfig().apply {
        // Answer on the caller's own thread, so a test that runs a view-model on a test dispatcher sees a whole request finish without
        // waiting for another thread.
        dispatcher = Dispatchers.Unconfined
        addHandler { req ->
            val body = if (req.method == HttpMethod.Get) "" else req.body.toByteArray().decodeToString()
            calls += Call(req.method, req.url.encodedPath, req.headers[HttpHeaders.Authorization], body)
            if (down) throw IOException("no connection")
            val (status, text) = when (req.url.encodedPath) {
                "/v1/auth/channels" -> channels
                "/v1/auth/whatsapp/send" -> send
                "/v1/auth/whatsapp/verify" -> verify
                "/v1/auth/whatsapp/refresh" -> refresh
                "/v1/auth/session" -> session
                else -> 404 to AppJson.encodeToString(ApiError("not_found", "no such route"))
            }
            respond(text, HttpStatusCode.fromValue(status), JSON)
        }
    })
    val client get() = liveHttpClient("https://api.example.test", engine)
}

private class Rig(val server: WaServer = WaServer(), val driver: app.cash.sqldelight.db.SqlDriver = Env.newDriver()) {
    var now = 1_000_000_000L
    val store = LocalStore(DealRadarDb(driver))
    val sms = FakeSms()
    /** A new WhatsAppAuth over the same database: what the app builds each time it starts. */
    fun whatsApp() = WhatsAppAuth(KtorDealRadarApi(server.client, token = { null }), store) { now }
    val wa = whatsApp()
    val api = LiveDealRadarApi(KtorDealRadarApi(server.client, token = { wa.idToken() ?: sms.idToken() }), sms, wa)
    val holder = SessionHolder(store)
    val auth = AuthRepository(api, holder, PrefsRepository(store), sms, wa)
}

class WhatsAppAuthTests {

    @Test fun theTokensTheServerHandsBackAreKeptAndUsedWithoutAskingAgain() = runTest {
        val r = Rig()
        val t = r.wa.verify(PHONE, "123456")
        assertTrue(t.newAccount)
        assertEquals("id-1", r.wa.idToken())
        assertEquals("id-1", r.wa.idToken())
        assertEquals(1, r.server.calls.size, "only the verify call went out")
        assertTrue(r.wa.signedIn)
    }

    @Test fun noneOfTheWhatsAppCallsCarriesAnAuthorizationHeader() = runTest {
        val r = Rig(); r.sms.token = "sms-token"
        r.wa.channels(); r.wa.send(PHONE); r.wa.verify(PHONE, "123456")
        assertTrue(r.server.calls.all { it.auth == null }, "they are how you sign in, so they send no token")
    }

    @Test fun theSignInSurvivesTheAppRestarting() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456")
        val after = r.whatsApp()
        assertTrue(after.signedIn)
        assertEquals("id-1", after.idToken())
        assertEquals(1, r.server.calls.size, "restarting needed no server call")
    }

    @Test fun aTokenAboutToExpireIsRenewedFirstAndTheNewRefreshTokenIsKept() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456")
        r.now += 3_500_000                                      // a hundred seconds left: still good
        assertEquals("id-1", r.wa.idToken()); assertEquals(0, r.server.count("/v1/auth/whatsapp/refresh"))
        r.now += 60_000                                         // forty seconds left: renew
        assertEquals("id-2", r.wa.idToken())
        assertEquals("""{"refreshToken":"refresh-1"}""", r.server.calls.last { it.path == "/v1/auth/whatsapp/refresh" }.body)
        r.now += 3_590_000                                      // the renewed token is nearly expired again
        r.server.refresh = 200 to AppJson.encodeToString(WhatsAppTokens("id-3", "refresh-3", 3600))
        assertEquals("id-3", r.wa.idToken())
        assertEquals("""{"refreshToken":"refresh-2"}""", r.server.calls.last { it.path == "/v1/auth/whatsapp/refresh" }.body, "Firebase may rotate the refresh token, so the newest one is always the one used")
        assertEquals("id-3", r.whatsApp().idToken(), "and the renewed sign-in is what a restart finds")
    }

    @Test fun manyRequestsAtOnceCauseOneRenewal() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456"); r.now += 3_590_000
        val tokens = coroutineScope { (1..8).map { async { r.wa.idToken() } }.awaitAll() }
        assertEquals(List(8) { "id-2" }, tokens)
        assertEquals(1, r.server.count("/v1/auth/whatsapp/refresh"))
    }

    @Test fun ifFirebaseRefusesTheRefreshTokenForGoodThePersonIsSignedOut() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456"); r.now += 3_590_000
        r.server.refresh = r.server.err(401, "refresh_rejected", "Please sign in again.")
        assertNull(r.wa.idToken())
        assertFalse(r.wa.signedIn)
        assertFalse(r.whatsApp().signedIn, "and a restart doesn't bring the dead sign-in back")
    }

    @Test fun anOutageWhileRenewingKeepsTheSignInForLater() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456"); r.now += 3_590_000
        r.server.down = true
        assertEquals("id-1", r.wa.idToken(), "the old token is handed back: the request fails on its own for the same reason")
        r.server.down = false; r.server.refresh = r.server.err(502, "refresh_failed", "try again")
        assertEquals("id-1", r.wa.idToken(), "a server hiccup is not a sign-out either")
        assertTrue(r.wa.signedIn)
        r.server.refresh = 200 to AppJson.encodeToString(WhatsAppTokens("id-2", "refresh-2", 3600))
        assertEquals("id-2", r.wa.idToken(), "and the next try works")
    }

    @Test fun aRefusedCodeKeepsNothing() = runTest {
        val r = Rig()
        r.server.verify = r.server.err(422, "invalid_code", "That code is incorrect. 4 tries left.")
        val e = assertFailsWith<ApiException.Http> { r.wa.verify(PHONE, "000000") }
        assertEquals("invalid_code", e.error.code)
        assertFalse(r.wa.signedIn); assertNull(r.wa.idToken()); assertFalse(r.whatsApp().signedIn)
    }

    @Test fun signingOutForgetsTheTokensEverywhere() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456")
        r.wa.signOut()
        assertNull(r.wa.idToken()); assertFalse(r.wa.signedIn); assertFalse(r.whatsApp().signedIn)
    }
}

class LiveWhatsAppApiTests {

    @Test fun theServerSaysWhetherWhatsAppIsOfferedAndAnOutageJustMeansSmsOnly() = runTest {
        val r = Rig()
        assertTrue(r.api.otpChannels().whatsapp)
        r.server.channels = 200 to AppJson.encodeToString(AuthChannels(false)); assertFalse(r.api.otpChannels().whatsapp)
        r.server.channels = r.server.err(500, "internal", "x"); assertFalse(r.api.otpChannels().whatsapp)
        r.server.down = true; assertFalse(r.api.otpChannels().whatsapp)
        assertFalse(LiveDealRadarApi(KtorDealRadarApi(r.server.client, token = { null }), r.sms).otpChannels().whatsapp, "a build with no WhatsApp support never offers it")
    }

    @Test fun aWhatsAppCodeIsRequestedFromTheServerAndNotFromFirebase() = runTest {
        val r = Rig()
        r.api.requestOtp(PHONE, OtpChannel.WhatsApp)
        assertEquals("""{"phone":"$PHONE"}""", r.server.calls.single { it.path == "/v1/auth/whatsapp/send" }.body)
        assertNull(r.sms.sentTo, "no SMS went out")
        r.api.requestOtp(PHONE, OtpChannel.Sms)
        assertEquals(PHONE, r.sms.sentTo); assertEquals(1, r.server.count("/v1/auth/whatsapp/send"))
    }

    @Test fun signingInWithWhatsAppTellsNewFromReturningAndUsesTheWhatsAppTokenForTheSessionCall() = runTest {
        val r = Rig()
        r.sms.token = "old-sms-session"
        val s = r.api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp)
        assertEquals(true, s.newAccount, "first time on this number")
        assertEquals("consumer", s.role)
        assertEquals("Bearer id-1", r.server.calls.single { it.path == "/v1/auth/session" }.auth, "the Firebase sign-in the server made for the person is what the server checks")
        assertNull(r.sms.token, "the device's own Firebase sign-in was ended: one way in at a time")
        r.server.verify = 200 to AppJson.encodeToString(WhatsAppTokens("id-9", "refresh-9", 3600, newAccount = false))
        assertEquals(false, r.api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp).newAccount, "welcome back")
    }

    @Test fun afterSigningInEveryRequestCarriesTheWhatsAppToken() = runTest {
        val r = Rig(); r.api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp)
        runCatching { r.api.feed("lahore", null, null, 5) }
        assertEquals("Bearer id-1", r.server.calls.last { it.path == "/v1/feed" }.auth)
    }

    @Test fun aSignInThatDoesNotFinishLeavesNothingBehind() = runTest {
        val r = Rig()
        r.server.session = r.server.err(500, "internal", "boom")
        assertFailsWith<ApiException.Http> { r.api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp) }
        assertFalse(r.wa.signedIn, "the tokens were dropped, so the app isn't half signed in")
        r.server.down = true; r.server.session = 200 to AppJson.encodeToString(Session("x", "consumer"))
        assertFailsWith<ApiException> { r.api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp) }
    }

    @Test fun signingInBySmsEndsAWhatsAppSignInButOnlyOnceFirebaseAcceptedTheCode() = runTest {
        val r = Rig(); r.wa.verify(PHONE, "123456")
        r.sms.failConfirm = true
        assertFailsWith<ApiException.Http> { r.api.verifyOtp(PHONE, "000000", OtpChannel.Sms) }
        assertTrue(r.wa.signedIn, "a typo in the SMS code didn't sign anyone out")
        r.sms.failConfirm = false
        r.api.verifyOtp(PHONE, "123456", OtpChannel.Sms)
        assertFalse(r.wa.signedIn)
        runCatching { r.api.feed("lahore", null, null, 5) }
        assertEquals("Bearer sms-token", r.server.calls.last { it.path == "/v1/feed" }.auth, "and requests now carry the Firebase SMS token")
    }

    @Test fun aBuildWithoutWhatsAppRefusesItPlainly() = runTest {
        val r = Rig()
        val api = LiveDealRadarApi(KtorDealRadarApi(r.server.client, token = { null }), r.sms)
        assertEquals("whatsapp_unavailable", assertFailsWith<ApiException.Http> { api.requestOtp(PHONE, OtpChannel.WhatsApp) }.error.code)
        assertEquals("whatsapp_unavailable", assertFailsWith<ApiException.Http> { api.verifyOtp(PHONE, "123456", OtpChannel.WhatsApp) }.error.code)
        assertTrue(r.server.calls.isEmpty())
    }

    @Test fun theDemoServerKnowsOnlyAboutSms() = runTest {
        val env = Env()
        val api = env.get<com.dealradar.data.remote.DealRadarApi>()
        assertFalse(api.otpChannels().whatsapp)
        api.requestOtp(PHONE, OtpChannel.WhatsApp)   // no WhatsApp in the demo: it is the one SMS flow
        assertEquals("consumer", api.verifyOtp(PHONE, com.dealradar.data.remote.MockBackend.DEMO_OTP, OtpChannel.WhatsApp).role)
    }
}

class WhatsAppSignInViewModelTests {

    private fun TestScope.vm(r: Rig) = AuthViewModel(backgroundScope, r.auth).also { runCurrent() }

    @Test fun whatsAppIsPreselectedOnlyWhenTheServerOffersIt() = runTest {
        val on = vm(Rig()).state.value
        assertTrue(on.whatsAppAvailable); assertEquals(OtpChannel.WhatsApp, on.channel)
        val off = Rig().also { it.server.channels = 200 to AppJson.encodeToString(AuthChannels(false)) }
        val offState = vm(off).state.value
        assertFalse(offState.whatsAppAvailable); assertEquals(OtpChannel.Sms, offState.channel)
        val down = Rig().also { it.server.down = true }
        assertEquals(OtpChannel.Sms, vm(down).state.value.channel, "when the server can't be asked, the person gets SMS and can still sign in")
    }

    @Test fun theChoiceCanBeChangedButWhatsAppCannotBeForcedWhereItIsNotOffered() = runTest {
        val v = vm(Rig()); v.onChannel(OtpChannel.Sms); assertEquals(OtpChannel.Sms, v.state.value.channel)
        v.onChannel(OtpChannel.WhatsApp); assertEquals(OtpChannel.WhatsApp, v.state.value.channel)
        val noWa = Rig().also { it.server.down = true }
        val v2 = vm(noWa); v2.onChannel(OtpChannel.WhatsApp); assertEquals(OtpChannel.Sms, v2.state.value.channel)
    }

    @Test fun sendingTheCodeGoesThroughWhatsAppAndTheResendTimerFollowsTheServersCooldown() = runTest {
        val r = Rig(); val v = vm(r)
        v.onPhone("0300 1234567"); v.sendCode(); runCurrent()
        assertEquals(AuthStep.Code, v.state.value.step)
        assertEquals(AuthViewModel.WHATSAPP_RESEND_SECONDS, v.state.value.resendIn)
        assertEquals(1, r.server.count("/v1/auth/whatsapp/send"))
        assertEquals("""{"phone":"$PHONE"}""", r.server.calls.last { it.path == "/v1/auth/whatsapp/send" }.body, "the number is normalised before it is sent")
        assertNull(r.sms.sentTo)
        advanceTimeBy(61_000); runCurrent()
        assertEquals(0, v.state.value.resendIn)
    }

    @Test fun aNumberNotOnWhatsAppGetsTheServersMessageAndAnSmsButton() = runTest {
        val r = Rig(); val v = vm(r)
        r.server.send = r.server.err(422, "not_on_whatsapp", "This number doesn't seem to be on WhatsApp. Use SMS instead.")
        v.onPhone("03001234567"); v.sendCode(); runCurrent()
        val s = v.state.value
        assertEquals(AuthStep.Phone, s.step); assertEquals("This number doesn't seem to be on WhatsApp. Use SMS instead.", s.error)
        assertTrue(s.smsFallback)
        v.useSmsInstead(); runCurrent()
        assertEquals(OtpChannel.Sms, v.state.value.channel); assertEquals(PHONE, r.sms.sentTo)
        assertEquals(AuthStep.Code, v.state.value.step); assertFalse(v.state.value.smsFallback)
    }

    @Test fun aPlainRateLimitOrATypoedNumberDoesNotOfferSms() = runTest {
        val r = Rig(); val v = vm(r)
        r.server.send = r.server.err(429, "rate_limited", "Please wait 40 seconds before asking for another code.")
        v.onPhone("03001234567"); v.sendCode(); runCurrent()
        assertFalse(v.state.value.smsFallback); assertNotNull(v.state.value.error)
        r.server.send = r.server.err(502, "whatsapp_failed", "We couldn't send a WhatsApp message just now. Use SMS instead.")
        v.sendCode(); runCurrent()
        assertTrue(v.state.value.smsFallback, "WhatsApp being down does")
        v.onPhone("03001234568"); assertFalse(v.state.value.smsFallback, "editing the number clears the offer")
    }

    @Test fun smsIsOneTapAwayFromTheCodeStepToo() = runTest {
        val r = Rig(); val v = vm(r)
        v.onPhone("03001234567"); v.sendCode(); runCurrent()
        v.useSmsInstead(); runCurrent()
        assertEquals(PHONE, r.sms.sentTo); assertEquals(OtpChannel.Sms, v.state.value.channel); assertEquals(AuthStep.Code, v.state.value.step)
        assertEquals(30, v.state.value.resendIn, "SMS has its own, shorter wait")
    }

    @Test fun aNewNumberIsToldItsAccountIsNewAndTheStoredSessionNeverRemembersThat() = runTest {
        val r = Rig(); val v = vm(r)
        v.onPhone("03001234567"); v.sendCode(); runCurrent(); v.onCode("123456"); v.verify(); runCurrent()
        val done = assertNotNull(v.state.value.done)
        assertEquals(true, done.newAccount)
        assertNull(r.holder.session.value?.newAccount, "what is stored says nothing about new or returning")
        assertEquals("consumer", r.holder.session.value?.role)
        assertEquals(PHONE, PrefsRepository(r.store).value.phone, "the number is remembered for next time")
    }

    @Test fun aReturningNumberIsToldWelcomeBack() = runTest {
        val r = Rig(); val v = vm(r)
        r.server.verify = 200 to AppJson.encodeToString(WhatsAppTokens("id-1", "refresh-1", 3600, newAccount = false))
        v.onPhone("03001234567"); v.sendCode(); runCurrent(); v.onCode("123456"); v.verify(); runCurrent()
        assertEquals(false, v.state.value.done?.newAccount)
    }

    @Test fun wrongCodesShowTheServersCountdownAndTheLockoutWording() = runTest {
        val r = Rig(); val v = vm(r)
        v.onPhone("03001234567"); v.sendCode(); runCurrent(); v.onCode("000000")
        r.server.verify = r.server.err(422, "invalid_code", "That code is incorrect. 4 tries left.")
        v.verify(); runCurrent()
        assertEquals("That code is incorrect. 4 tries left.", v.state.value.error); assertNull(v.state.value.done)
        r.server.verify = r.server.err(429, "too_many_attempts", "Too many wrong tries. Go back and ask for a new code.")
        v.verify(); runCurrent()
        assertEquals("Too many wrong tries. Go back and ask for a new code.", v.state.value.error, "not the generic 'wait a minute'")
        r.server.send = r.server.err(429, "rate_limited", "Please wait 40 seconds before asking for another code.")
        v.editPhone(); v.sendCode(); runCurrent()
        assertEquals("Too many tries. Please wait a minute.", v.state.value.error, "a plain rate limit keeps the generic wording")
    }

    @Test fun signingOutEndsEverySignIn() = runTest {
        val r = Rig(); val v = vm(r)
        v.onPhone("03001234567"); v.sendCode(); runCurrent(); v.onCode("123456"); v.verify(); runCurrent()
        assertTrue(r.wa.signedIn)
        val firebaseSignOutsBefore = r.sms.signedOut
        r.auth.signOut()
        assertFalse(r.wa.signedIn, "the WhatsApp tokens are forgotten")
        assertNull(r.holder.session.value, "and so is the session")
        assertTrue(r.sms.signedOut > firebaseSignOutsBefore, "Firebase's own session is ended as well")
        assertNull(PrefsRepository(r.store).value.phone, "and the remembered number")
    }
}
