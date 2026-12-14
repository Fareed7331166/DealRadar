package com.dealradar

import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.PhoneAuthException
import com.dealradar.data.remote.SocialAccount
import com.dealradar.data.remote.SocialProvider
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.liveHttpClient
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.PayMethod
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.TopUpRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakePhoneAuth : PhoneAuth {
    var sentTo: String? = null
    var confirmedWith: String? = null
    var token: String? = null
    var failSend: PhoneAuthException? = null
    var failConfirm: PhoneAuthException? = null
    var tokenAsked = 0
    override suspend fun sendCode(phoneE164: String) { failSend?.let { throw it }; sentTo = phoneE164 }
    override suspend fun confirmCode(code: String) { failConfirm?.let { throw it }; confirmedWith = code; token = "id-token-1" }
    override suspend fun idToken(): String? { tokenAsked++; return token }
    override fun signOut() { token = null }

    var providers: List<SocialProvider> = emptyList()
    var failSocial: PhoneAuthException? = null
    val socialAsked = mutableListOf<SocialProvider>()
    override val socialProviders: List<SocialProvider> get() = providers
    override suspend fun signInWith(provider: SocialProvider): SocialAccount {
        failSocial?.let { throw it }
        socialAsked += provider; token = "id-token-social"
        return SocialAccount("ana@example.com", "Ana")
    }
}

private val JSON = headersOf(HttpHeaders.ContentType, "application/json")

/** The client half of the real backend: Firebase signs the person in on the device, the app's HTTP calls carry its token. */
class LiveApiTests {
    private val phone = FakePhoneAuth()
    private val seen = mutableListOf<Triple<HttpMethod, String, String?>>()

    private fun api(base: String = "https://api.example.test", reply: (String) -> String = { "{}" }) = LiveDealRadarApi(
        KtorDealRadarApi(liveHttpClient(base, MockEngine { req ->
            seen += Triple(req.method, req.url.toString(), req.headers[HttpHeaders.Authorization])
            respond(reply(req.url.encodedPath), HttpStatusCode.OK, JSON)
        }), token = { phone.idToken() }),
        phone,
    )

    @Test fun everyPhoneFailureBecomesAMessageAPersonCanAct() = runTest {
        val expected = mapOf(
            PhoneAuthException.Kind.InvalidPhone to 422, PhoneAuthException.Kind.TooManyRequests to 429, PhoneAuthException.Kind.InvalidCode to 422,
            PhoneAuthException.Kind.ExpiredCode to 422, PhoneAuthException.Kind.NotConfigured to 503, PhoneAuthException.Kind.Failed to 502,
        )
        for ((kind, status) in expected) {
            phone.failSend = PhoneAuthException(kind, "raw SDK text that must not reach the screen")
            val e = assertFailsWith<ApiException.Http> { api().requestOtp("+923001234567") }
            assertEquals(status, e.status, "$kind")
            assertTrue("raw SDK" !in e.message.orEmpty(), "$kind shows our wording, not the SDK's")
        }
        phone.failSend = PhoneAuthException(PhoneAuthException.Kind.Network, "x")
        assertTrue(assertFailsWith<ApiException>{ api().requestOtp("+923001234567") }.isOffline, "no connection reads as offline")
        phone.failSend = null; phone.failConfirm = PhoneAuthException(PhoneAuthException.Kind.InvalidCode, "x")
        assertEquals("invalid_code", assertFailsWith<ApiException.Http> { api().verifyOtp("+923001234567", "000000") }.error.code)
        assertTrue(seen.isEmpty(), "a failed sign-in never reaches the server")
    }

    @Test fun afterFirebaseConfirmsTheServerIsAskedWhoYouAre() = runTest {
        val a = api(reply = { AppJson.encodeToString(Session("id-token-1", "merchant", "m_karahi")) })
        a.requestOtp("+923001234567")
        assertEquals("+923001234567", phone.sentTo)
        val s = a.verifyOtp("+923001234567", "123456")
        assertEquals("123456", phone.confirmedWith)
        assertEquals("merchant", s.role); assertEquals("m_karahi", s.merchantId)
        val (method, url, auth) = seen.single()
        assertEquals(HttpMethod.Post, method)
        assertEquals("https://api.example.test/v1/auth/session", url)
        assertEquals("Bearer id-token-1", auth, "the ID token Firebase issued is what the server checks")
    }

    @Test fun afterGoogleOrAppleSignsInTheServerIsAskedWhoYouAre() = runTest {
        val a = api(reply = { AppJson.encodeToString(Session("id-token-social", "consumer", null)) })
        val r = a.signInWithProvider(SocialProvider.Google)!!
        assertEquals(listOf(SocialProvider.Google), phone.socialAsked)
        assertEquals("consumer", r.session.role); assertEquals("ana@example.com", r.account.email)
        val (method, url, auth) = seen.single()
        assertEquals(HttpMethod.Post, method)
        assertEquals("https://api.example.test/v1/auth/session", url)
        assertEquals("Bearer id-token-social", auth, "the Firebase token from the Google or Apple sign-in is what the server checks")
    }

    @Test fun closingTheGoogleSheetIsNotAnErrorAndAsksTheServerNothing() = runTest {
        phone.failSocial = PhoneAuthException(PhoneAuthException.Kind.Cancelled, "closed")
        assertNull(api().signInWithProvider(SocialProvider.Google))
        assertTrue(seen.isEmpty(), "the server was not called")
    }

    @Test fun everySocialFailureBecomesAMessageAPersonCanAct() = runTest {
        for ((kind, status) in listOf(
            PhoneAuthException.Kind.NoAccount to 422, PhoneAuthException.Kind.NotConfigured to 503, PhoneAuthException.Kind.Failed to 502,
            PhoneAuthException.Kind.TooManyRequests to 429,
        )) {
            phone.failSocial = PhoneAuthException(kind, "raw SDK text that must not reach the screen")
            val e = assertFailsWith<ApiException.Http> { api().signInWithProvider(SocialProvider.Apple) }
            assertEquals(status, e.status, "$kind")
            assertTrue("raw SDK" !in e.message.orEmpty(), "$kind")
        }
        phone.failSocial = PhoneAuthException(PhoneAuthException.Kind.Network, "x")
        assertFailsWith<ApiException.Network> { api().signInWithProvider(SocialProvider.Google) }
        assertTrue(seen.isEmpty())
    }

    @Test fun theDemoServerHasNoGoogleOrAppleSignIn() = runTest {
        val demo = KtorDealRadarApi(liveHttpClient("https://api.example.test", MockEngine { respond("{}", HttpStatusCode.OK, JSON) }), token = { null })
        assertEquals(503, assertFailsWith<ApiException.Http> { demo.signInWithProvider(SocialProvider.Google) }.status)
    }

    @Test fun theTokenIsFetchedPerRequestSoRefreshedOnesAreUsedAndSignedOutSendsNone() = runTest {
        val a = api()
        runCatching { a.feed("lahore", null, null, 5) }
        assertNull(seen.last().third, "signed out: no Authorization header")
        phone.token = "first"; runCatching { a.feed("lahore", null, null, 5) }
        phone.token = "refreshed"; runCatching { a.feed("lahore", null, null, 5) }
        assertEquals(listOf(null, "Bearer first", "Bearer refreshed"), seen.map { it.third })
        phone.signOut(); runCatching { a.feed("lahore", null, null, 5) }
        assertNull(seen.last().third)
    }

    @Test fun baseUrlIsJoinedCleanlyWithOrWithoutATrailingSlash() = runTest {
        for (base in listOf("https://app.web.app", "https://app.web.app/")) {
            seen.clear(); runCatching { api(base).feed("lahore", null, null, 5) }
            assertTrue(seen.single().second.startsWith("https://app.web.app/v1/feed?"), seen.single().second)
        }
    }

    @Test fun theSimulationHooksDoNothingAgainstARealServer() = runTest {
        api().devTick(); api().devAdTraffic()
        assertTrue(seen.isEmpty())
    }
}

/** The state a real server keeps in its database: lossless, stable, and safe by construction. */
class SnapshotAndProductionRulesTests {
    private val merchant = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
    private val admin = Principal(Principal.Role.Admin, "+923000000000")
    private val shopper = Principal(Principal.Role.Consumer, "+923001111111")
    private fun rs(n: Long) = Money.rupees(n)
    private var n = 0
    private fun prod() = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_${++n}" }, rnd = Random(5))

    @Test fun everythingSurvivesASnapshotRoundTripAndTheDocumentsAreStable() {
        val a = BackendEngine({ NOW }, idGen = { "${it}_${++n}" }, rnd = Random(9))   // demo engine: has funded campaigns already
        a.topUp(merchant, TopUpRequest(rs(3000), PayMethod.Raast, "k1"))
        a.createCampaign(merchant, CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        val red = a.requestRedemption(shopper, "o_brew_bogo", null)
        a.merchantRedeem(Principal(Principal.Role.Merchant, "x", "m_brew"), red.code)
        val docs = EngineDocs.encode(a.snapshot())
        assertTrue(docs.keys.all { '/' in it && it.substringAfter('/').isNotEmpty() })
        val b = BackendEngine({ NOW }, SeedData.empty(), EngineConfig(), idGen = { "${it}_${++n}" }, rnd = Random(1))
        b.restore(EngineDocs.decode(docs))

        assertEquals(docs, EngineDocs.encode(b.snapshot()), "writing what was read back changes nothing, so nothing is rewritten needlessly")
        assertEquals(a.merchantWallet(merchant), b.merchantWallet(merchant))
        assertEquals(a.merchantCampaigns(merchant), b.merchantCampaigns(merchant))
        assertEquals(RedemptionStatus.Redeemed, b.redemptionStatus(red.code).status)
        assertEquals(a.adminRevenue(admin), b.adminRevenue(admin))
        // the payment reference is remembered, so replaying it can't credit twice
        val before = b.merchantWallet(merchant).balance
        b.topUp(merchant, TopUpRequest(rs(3000), PayMethod.Raast, "k1"))
        assertEquals(before, b.merchantWallet(merchant).balance)
    }

    @Test fun aPersonWhoAlreadyReportedAnOfferStillCountsOnceAfterARestart() {
        val a = prod()
        a.report(shopper, OfferReport("o_tech_pods", ReportReason.Misleading))
        val flags = a.offer("o_tech_pods").flagCount
        val b = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production, idGen = { "${it}_${++n}" })
        b.restore(EngineDocs.decode(EngineDocs.encode(a.snapshot())))
        b.report(shopper, OfferReport("o_tech_pods", ReportReason.Misleading))
        assertEquals(flags, b.offer("o_tech_pods").flagCount)
        b.report(Principal(Principal.Role.Consumer, "+923002222222"), OfferReport("o_tech_pods", ReportReason.Misleading))
        assertEquals(flags + 1, b.offer("o_tech_pods").flagCount)
    }

    @Test fun productionHasNoFreeMoneyNoFakeCampaignsAndNoAnonymousReports() {
        val e = prod()
        assertEquals(0, e.merchantCampaigns(merchant).size)
        assertEquals(Money.ZERO, e.merchantWallet(merchant).balance)
        val refused = assertFailsWith<BackendError> { e.topUp(merchant, TopUpRequest(rs(5000), PayMethod.Raast, "x")) }
        assertEquals(403, refused.status); assertEquals("payments_manual", refused.code)
        assertEquals(401, assertFailsWith<BackendError> { e.report(Principal.ANON, OfferReport("o_brew_bogo", ReportReason.Expired), "1.2.3.4") }.status)
    }

    @Test fun onlyAnAdminCanRecordAPaymentAndTheSameReferenceCountsOnce() {
        val e = prod()
        val req = AdminCreditRequest("m_karahi", rs(4000), PayMethod.BankTransfer, "HBL-1")
        for (p in listOf(Principal.ANON, shopper, merchant)) assertTrue(assertFailsWith<BackendError> { e.adminCredit(p, req) }.status in listOf(401, 403))
        assertEquals(rs(4000), e.adminCredit(admin, req).balance)
        assertEquals(rs(4000), e.adminCredit(admin, req).balance)
        assertEquals(404, assertFailsWith<BackendError> { e.adminCredit(admin, req.copy(merchantId = "m_ghost", reference = "Z")) }.status)
        assertEquals(422, assertFailsWith<BackendError> { e.adminCredit(admin, req.copy(reference = "r".repeat(200))) }.status)
        assertEquals(422, assertFailsWith<BackendError> { e.adminCredit(admin, req.copy(amount = rs(1), reference = "tiny")) }.status)
    }

    @Test fun reportsAreRateLimitedPerPersonNotForEveryone() {
        val e = prod()
        val other = Principal(Principal.Role.Consumer, "+923002222222")
        repeat(3) { e.report(shopper, OfferReport("o_brew_bogo", ReportReason.Expired)) }
        assertEquals(429, assertFailsWith<BackendError> { e.report(shopper, OfferReport("o_brew_bogo", ReportReason.Expired)) }.status)
        e.report(other, OfferReport("o_brew_bogo", ReportReason.Expired))   // a different person is unaffected
    }

    @Test fun redemptionCodesNeverRepeatEvenWithTheSameSeedAfterARestartThatKeepsState() {
        val a = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_${++n}" }, rnd = Random(3))
        val codes = (0 until 20).map { i -> a.requestRedemption(Principal(Principal.Role.Consumer, "+9230011100$i"), "o_brew_bogo", null).code }
        val b = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production, idGen = { "${it}_${++n}" }, rnd = Random(3))   // same seed: would repeat the sequence
        b.restore(a.snapshot())
        val more = (0 until 20).map { i -> b.requestRedemption(Principal(Principal.Role.Consumer, "+9230022200$i"), "o_brew_bogo", null).code }
        assertEquals(40, (codes + more).toSet().size, "a repeated random sequence can't overwrite anyone's code")
    }
}
