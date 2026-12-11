package com.dealradar.server

import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.AuthChannels
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.WhatsAppRefreshRequest
import com.dealradar.data.remote.WhatsAppSendReply
import com.dealradar.data.remote.WhatsAppSendRequest
import com.dealradar.data.remote.WhatsAppTokens
import com.dealradar.data.remote.WhatsAppVerifyRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A stand-in for the Firebase users: remembers who exists, and can be told to fail. */
private class FakeAccounts : FirebaseAccounts {
    val uidOf = mutableMapOf<String, String>()      // phone -> uid
    var failNext = false
    fun phoneOf(uid: String) = uidOf.entries.first { it.value == uid }.key
    override suspend fun findOrCreate(phone: String): FirebaseAccount {
        if (failNext) { failNext = false; throw IOException("simulated Firebase outage") }
        uidOf[phone]?.let { return FirebaseAccount(it, created = false) }
        return FirebaseAccount("uid-${uidOf.size + 1}", created = true).also { uidOf[phone] = it.uid }
    }
    override suspend fun customToken(uid: String) = "custom:$uid"
}

/** Hands out "tok:<phone>" ID tokens, which is what the fake verifier accepts, so the whole path through /v1/auth/session is exercised. */
private class FakeExchange(private val accounts: FakeAccounts) : TokenExchange {
    val revoked = mutableSetOf<String>()
    var failRefresh = false
    var issued = 0
    override suspend fun fromCustomToken(customToken: String): IssuedTokens {
        val phone = accounts.phoneOf(customToken.removePrefix("custom:"))
        issued++
        return IssuedTokens("tok:$phone", "refresh-$phone-$issued", 3600)
    }
    override suspend fun refresh(refreshToken: String): IssuedTokens? {
        if (failRefresh) throw IOException("simulated outage")
        if (refreshToken in revoked || !refreshToken.startsWith("refresh-")) return null
        val phone = refreshToken.removePrefix("refresh-").substringBeforeLast('-')
        issued++
        return IssuedTokens("tok:$phone", "refresh-$phone-$issued", 3600)
    }
}

private class Rig(limits: CodeLimits = CodeLimits(), val sender: CapturingSender = CapturingSender(), configured: Boolean = true, seed: Boolean = false) {
    val h = Harness(seed = seed)
    val accounts = FakeAccounts()
    val exchange = FakeExchange(accounts)
    var nowMs = 1_000_000_000_000L
    fun advance(seconds: Long) { nowMs += seconds * 1000 }
    val signIn = if (configured) WhatsAppSignIn(WhatsAppCodes(sender, limits, { nowMs }, SecureRandom()), accounts, exchange, h.users) else null
    val deps get() = ServerDeps(h.persistent, h.verifier, h.users, h.eraser, whatsApp = signIn)
}

private fun ApplicationTestBuilder.serve(rig: Rig) { application { dealRadarModule(rig.deps) } }

private suspend fun HttpClient.postJson(path: String, body: String): HttpResponse = post(path) { contentType(ContentType.Application.Json); setBody(body) }
private suspend fun HttpClient.send(phone: String) = postJson("/v1/auth/whatsapp/send", AppJson.encodeToString(WhatsAppSendRequest(phone)))
private suspend fun HttpClient.verify(phone: String, code: String) = postJson("/v1/auth/whatsapp/verify", AppJson.encodeToString(WhatsAppVerifyRequest(phone, code)))
private suspend fun HttpClient.refresh(token: String) = postJson("/v1/auth/whatsapp/refresh", AppJson.encodeToString(WhatsAppRefreshRequest(token)))
private suspend fun HttpClient.session(idToken: String): Session =
    AppJson.decodeFromString(post("/v1/auth/session") { header(HttpHeaders.Authorization, "Bearer $idToken"); contentType(ContentType.Application.Json); setBody("{}") }.bodyAsText())

private fun HttpResponse.errorCode(text: String) = Json.parseToJsonElement(text).jsonObject["code"]!!.jsonPrimitive.content
private suspend fun HttpResponse.code(): String = errorCode(bodyAsText())

private const val NUMBER = "0300 1234567"          // the way a person types it
private const val E164 = "+923001234567"

class WhatsAppSignInRouteTests {

    @Test fun theServerSaysWhetherItCanSendCodesThroughWhatsApp() = testApplication {
        serve(Rig(configured = false))
        assertEquals(AuthChannels(whatsapp = false), AppJson.decodeFromString(client.get("/v1/auth/channels").bodyAsText()))
    }

    @Test fun andSaysYesWhenItIsSetUp() = testApplication {
        serve(Rig())
        assertEquals(AuthChannels(whatsapp = true), AppJson.decodeFromString(client.get("/v1/auth/channels").bodyAsText()))
    }

    @Test fun withoutWhatsAppSetUpEveryRouteSaysSoAndSendsNothing() = testApplication {
        val rig = Rig(configured = false); serve(rig)
        for (r in listOf(client.send(NUMBER), client.verify(NUMBER, "123456"), client.refresh("refresh-x"))) {
            assertEquals(HttpStatusCode.ServiceUnavailable, r.status)
            assertEquals("whatsapp_unavailable", r.code())
        }
        assertTrue(rig.sender.sent.isEmpty())
    }

    @Test fun askingForACodeSendsItToTheNormalisedNumberAndSaysWhenToAskAgain() = testApplication {
        val rig = Rig(); serve(rig)
        val r = client.send(NUMBER)
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals("no-store", r.headers[HttpHeaders.CacheControl], "nothing about a sign-in may be cached")
        val body = r.bodyAsText()
        assertEquals(WhatsAppSendReply(60, 300), AppJson.decodeFromString(body))
        assertEquals(E164, rig.sender.sent.single().first)
        assertFalse(rig.sender.lastCode(E164) in body, "the code is never sent back to whoever asked")
    }

    @Test fun anInvalidNumberOrAJunkBodyIsRefusedWithoutSendingAnything() = testApplication {
        val rig = Rig(); serve(rig)
        for (bad in listOf("12345", "+14155550123", "", "abc")) {
            val r = client.send(bad)
            assertEquals(HttpStatusCode.UnprocessableEntity, r.status, bad); assertEquals("invalid_phone", r.code())
        }
        assertEquals("invalid_phone", client.postJson("/v1/auth/whatsapp/send", "not json").code())
        assertEquals("invalid_phone", client.postJson("/v1/auth/whatsapp/send", """{"phone":"${"9".repeat(10_000)}"}""").code(), "an oversized body is refused, not read")
        assertTrue(rig.sender.sent.isEmpty())
    }

    @Test fun askingAgainTooSoonIsTurnedAwayWithRetryAfter() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        val r = client.send(NUMBER)
        assertEquals(HttpStatusCode.TooManyRequests, r.status)
        assertEquals("rate_limited", r.code())
        assertEquals("60", r.headers[HttpHeaders.RetryAfter])
        assertEquals(1, rig.sender.sent.size, "only the first went out")
    }

    @Test fun aNumberNotOnWhatsAppIsToldToUseSms() = testApplication {
        val rig = Rig(sender = CapturingSender(SendOutcome.NotOnWhatsApp)); serve(rig)
        val r = client.send(NUMBER)
        assertEquals(HttpStatusCode.UnprocessableEntity, r.status); assertEquals("not_on_whatsapp", r.code())
    }

    @Test fun whenWhatsAppIsDownOrTheDailyCapIsReachedTheAppIsToldToUseSms() = testApplication {
        val down = Rig(sender = CapturingSender(SendOutcome.Failed("down"))); serve(down)
        client.send(NUMBER).also { assertEquals(HttpStatusCode.BadGateway, it.status); assertEquals("whatsapp_failed", it.code()) }
    }

    @Test fun theDailyCapStopsASurgeOfCodes() = testApplication {
        val rig = Rig(limits = CodeLimits(dailyCap = 1)); serve(rig)
        assertEquals(HttpStatusCode.OK, client.send("0300 1111111").status)
        val r = client.send("0300 2222222")
        assertEquals(HttpStatusCode.ServiceUnavailable, r.status); assertEquals("whatsapp_unavailable", r.code())
        assertEquals(1, rig.sender.sent.size)
    }

    @Test fun theRightCodeSignsANewNumberInAndSaysItIsNew() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        val r = client.verify(NUMBER, rig.sender.lastCode(E164))
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals("no-store", r.headers[HttpHeaders.CacheControl])
        val tokens = AppJson.decodeFromString<WhatsAppTokens>(r.bodyAsText())
        assertTrue(tokens.newAccount, "a number with no Firebase user and no role is a new account")
        assertEquals(3600, tokens.expiresInSeconds)
        // the ID token is accepted by the same /v1/auth/session every other sign-in uses
        val session = client.session(tokens.idToken)
        assertEquals("consumer", session.role)
        assertNotNull(rig.accounts.uidOf[E164])
    }

    @Test fun theSameNumberLaterIsAReturningUserWithTheSameAccount() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        assertTrue(AppJson.decodeFromString<WhatsAppTokens>(client.verify(NUMBER, rig.sender.lastCode(E164)).bodyAsText()).newAccount)
        val uid = rig.accounts.uidOf[E164]
        rig.advance(61)
        client.send(NUMBER)
        val again = AppJson.decodeFromString<WhatsAppTokens>(client.verify(NUMBER, rig.sender.lastCode(E164)).bodyAsText())
        assertFalse(again.newAccount, "welcome back")
        assertEquals(uid, rig.accounts.uidOf[E164], "no second account was made")
    }

    @Test fun aMerchantOrAdminNumberIsNeverShownAsNewEvenWithNoFirebaseUserYet() = testApplication {
        val rig = Rig(seed = true); rig.h.start(); serve(rig)   // seeded, so the merchant behind MERCHANT really exists
        try {
            for ((phone, role) in listOf(MERCHANT to "merchant", ADMIN to "admin")) {
                client.send(phone)
                val t = AppJson.decodeFromString<WhatsAppTokens>(client.verify(phone, rig.sender.lastCode(phone)).bodyAsText())
                assertFalse(t.newAccount, "$role is already known to us")
                assertEquals(role, client.session(t.idToken).role)
                rig.advance(61)
            }
        } finally { rig.h.stop() }
    }

    @Test fun aNumberListedAsAMerchantWhoDoesNotExistYetIsJustANewShopper() = testApplication {
        val rig = Rig(); serve(rig)   // empty engine: no merchant m_karahi
        client.send(MERCHANT)
        val t = AppJson.decodeFromString<WhatsAppTokens>(client.verify(MERCHANT, rig.sender.lastCode(MERCHANT)).bodyAsText())
        assertTrue(t.newAccount)
        assertEquals("consumer", client.session(t.idToken).role)
    }

    @Test fun aWrongCodeCountsDownAndTheFifthWrongOneMeansAskingForANewCode() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        val right = rig.sender.lastCode(E164)
        val wrong = "%06d".format((right.toInt() + 1) % 1_000_000)
        val first = client.verify(NUMBER, wrong)
        assertEquals(HttpStatusCode.UnprocessableEntity, first.status)
        val firstBody = first.bodyAsText()
        assertEquals("invalid_code", first.errorCode(firstBody)); assertTrue("4 tries left" in firstBody, firstBody)
        repeat(3) { client.verify(NUMBER, wrong) }
        val last = client.verify(NUMBER, wrong)
        assertEquals(HttpStatusCode.TooManyRequests, last.status); assertEquals("too_many_attempts", last.code())
        // the code is gone: even the right one no longer works
        val after = client.verify(NUMBER, right)
        assertEquals("code_expired", after.code())
        assertEquals(0, rig.accounts.uidOf.size, "nobody was signed in")
    }

    @Test fun aCodeThatWasNeverAskedForOrHasExpiredIsTurnedAway() = testApplication {
        val rig = Rig(); serve(rig)
        assertEquals("code_expired", client.verify(NUMBER, "123456").code(), "no code was asked for")
        client.send(NUMBER); val code = rig.sender.lastCode(E164)
        rig.advance(301)
        val r = client.verify(NUMBER, code)
        assertEquals(HttpStatusCode.UnprocessableEntity, r.status); assertEquals("code_expired", r.code())
    }

    @Test fun malformedCodesAreRefusedWithoutUsingUpTries() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER); val right = rig.sender.lastCode(E164)
        for (junk in listOf("", "12345", "1234567", "12ab56", "      ")) assertEquals("invalid_code", client.verify(NUMBER, junk).code(), "'$junk'")
        assertEquals("invalid_code", client.postJson("/v1/auth/whatsapp/verify", "{").code())
        assertEquals(HttpStatusCode.OK, client.verify(NUMBER, right).status, "those did not count against the five tries")
    }

    @Test fun aCodeWorksOnlyForTheNumberItWasSentTo() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER); val mine = rig.sender.lastCode(E164)
        val r = client.verify("0300 7654321", mine)
        assertEquals("code_expired", r.code(), "the other number never asked for a code")
        assertEquals(0, rig.accounts.uidOf.size)
    }

    @Test fun ifFirebaseFailsAfterTheRightCodeThePersonIsToldToAskAgainAndTheCodeIsUsedUp() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER); val code = rig.sender.lastCode(E164)
        rig.accounts.failNext = true
        val r = client.verify(NUMBER, code)
        assertEquals(HttpStatusCode.BadGateway, r.status); assertEquals("sign_in_failed", r.code())
        assertEquals("code_expired", client.verify(NUMBER, code).code(), "a code that was right once can't be tried again")
        rig.advance(61); client.send(NUMBER)
        assertEquals(HttpStatusCode.OK, client.verify(NUMBER, rig.sender.lastCode(E164)).status, "a new code works")
    }

    @Test fun noReplyEverContainsTheCodeThatWasJustSent() = testApplication {
        val rig = Rig(); serve(rig)
        val send = client.send(NUMBER).bodyAsText(); val code = rig.sender.lastCode(E164)
        val wrong = "%06d".format((code.toInt() + 1) % 1_000_000)
        val failed = client.verify(NUMBER, wrong).bodyAsText()
        val tooSoon = client.send(NUMBER).bodyAsText()
        for (body in listOf(send, failed, tooSoon)) assertFalse(code in body, body)
    }

    @Test fun theSessionRefreshesAndTheNewTokenStillSignsIn() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        val first = AppJson.decodeFromString<WhatsAppTokens>(client.verify(NUMBER, rig.sender.lastCode(E164)).bodyAsText())
        val r = client.refresh(first.refreshToken)
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals("no-store", r.headers[HttpHeaders.CacheControl])
        val next = AppJson.decodeFromString<WhatsAppTokens>(r.bodyAsText())
        assertNotEquals(first.refreshToken, next.refreshToken, "Firebase may rotate the refresh token, so the app must keep the new one")
        assertEquals("consumer", client.session(next.idToken).role)
    }

    @Test fun aRefreshFirebaseRefusesMeansSignInAgainAndAnOutageMeansTryAgain() = testApplication {
        val rig = Rig(); serve(rig)
        client.send(NUMBER)
        val t = AppJson.decodeFromString<WhatsAppTokens>(client.verify(NUMBER, rig.sender.lastCode(E164)).bodyAsText())
        rig.exchange.revoked += t.refreshToken
        client.refresh(t.refreshToken).also { assertEquals(HttpStatusCode.Unauthorized, it.status); assertEquals("refresh_rejected", it.code()) }
        for (junk in listOf("", "   ", "x".repeat(5000))) assertEquals(HttpStatusCode.Unauthorized, client.refresh(junk).status)
        rig.exchange.failRefresh = true
        client.refresh("refresh-whatever").also { assertEquals(HttpStatusCode.BadGateway, it.status); assertEquals("refresh_failed", it.code(), "the app keeps its tokens and tries again, it does not sign the person out") }
    }

    @Test fun thesePublicRoutesNeverRequireOrAcceptAnExistingSignIn() = testApplication {
        val rig = Rig(); serve(rig)
        // a forged token in the header changes nothing: these routes ignore it, and every other route still refuses it
        val r = client.post("/v1/auth/whatsapp/send") { header(HttpHeaders.Authorization, "Bearer forged"); contentType(ContentType.Application.Json); setBody(AppJson.encodeToString(WhatsAppSendRequest(NUMBER))) }
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/merchant/wallet") { header(HttpHeaders.Authorization, "Bearer forged") }.status)
    }
}

/** The privacy policy only talks about WhatsApp on a server that really sends codes that way, so it never claims something that isn't happening. */
class WhatsAppPolicyTests {
    private val site = SiteConfig(operatorName = "Acme Deals", contactEmail = "privacy@acme.example", firebaseWebApiKey = "AIzaSyTestKey", authDomain = "a.firebaseapp.com", projectId = "acme")

    private fun ApplicationTestBuilder.pages(site: SiteConfig) {
        application { dealRadarModule(ServerDeps(Harness(seed = false).persistent, FakeVerifier, StaticUserDirectory(emptyMap()), site = site)) }
    }

    @Test fun thePolicyNamesWhatsAppOnlyWhenCodesAreReallySentThatWay() = testApplication {
        pages(site.copy(whatsAppCodes = true))
        val on = client.get("/privacy").bodyAsText()
        assertTrue("WhatsApp (Meta)" in on, "it names Meta as the one who handles the message")
        assertTrue("by WhatsApp" in on)
        assertFalse("<!--if-whatsapp-->" in on || "<!--end-if-->" in on, "no template markers leak")
    }

    @Test fun andIsSilentAboutItOtherwise() = testApplication {
        pages(site.copy(whatsAppCodes = false))
        val off = client.get("/privacy").bodyAsText()
        assertFalse("WhatsApp" in off, "no mention of WhatsApp when it isn't used")
        assertFalse("<!--if-whatsapp-->" in off || "<!--end-if-->" in off)
    }
}
