package com.dealradar.server

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val PHONE = "+923001234567"
private const val OTHER = "+923007654321"

/** Remembers every code it was asked to send, and can be told how the next ones go. */
class CapturingSender(var outcome: SendOutcome = SendOutcome.Sent) : WhatsAppSender {
    val sent = mutableListOf<Pair<String, String>>()
    override suspend fun sendCode(phoneE164: String, code: String): SendOutcome { sent += phoneE164 to code; return outcome }
    fun lastCode(phone: String) = sent.last { it.first == phone }.second
}

private class Clock(var ms: Long = 1_000_000_000_000L) { fun now() = ms; fun advance(seconds: Long) { ms += seconds * 1000 } }

private fun service(sender: WhatsAppSender, clock: Clock, limits: CodeLimits = CodeLimits(), random: SecureRandom = SecureRandom()) =
    WhatsAppCodes(sender, limits, clock::now, random)

class WhatsAppCodesTests {

    @Test fun aCodeIsSixDigitsAndIsSentToTheNumberThatAskedForIt() = runBlocking<Unit> {
        val sender = CapturingSender()
        val codes = service(sender, Clock())
        val r = assertIs<CodeSend.Sent>(codes.send(PHONE))
        assertEquals(60, r.resendInSeconds); assertEquals(300, r.expiresInSeconds)
        val (to, code) = sender.sent.single()
        assertEquals(PHONE, to)
        assertTrue(code.length == 6 && code.all { it.isDigit() }, "six digits: $code")
        assertEquals(CodeCheck.Ok, codes.check(PHONE, code))
    }

    @Test fun leadingZerosAreKept() = runBlocking<Unit> {
        val sender = CapturingSender()
        val codes = service(sender, Clock(), random = object : SecureRandom() { override fun nextInt(bound: Int) = 7 })
        codes.send(PHONE)
        assertEquals("000007", sender.lastCode(PHONE))
        assertEquals(CodeCheck.Ok, codes.check(PHONE, "000007"))
    }

    @Test fun aCodeWorksOnceAndOnlyForTheNumberItWasSentTo() = runBlocking<Unit> {
        val sender = CapturingSender(); val codes = service(sender, Clock())
        codes.send(PHONE); codes.send(OTHER)
        val mine = sender.lastCode(PHONE)
        // someone else's number can't use my code (unless the two codes happen to match, so use a wrong one for them)
        val theirs = sender.lastCode(OTHER)
        val notTheirs = if (mine == theirs) "%06d".format((mine.toInt() + 1) % 1_000_000) else mine
        assertIs<CodeCheck.Wrong>(codes.check(OTHER, notTheirs))
        assertEquals(CodeCheck.Ok, codes.check(PHONE, mine))
        assertEquals(CodeCheck.NoCode, codes.check(PHONE, mine), "a used code can't be used again")
    }

    @Test fun aWrongCodeCountsDownAndTheFifthBurnsTheCode() = runBlocking<Unit> {
        val sender = CapturingSender(); val codes = service(sender, Clock())
        codes.send(PHONE)
        val right = sender.lastCode(PHONE)
        val wrong = "%06d".format((right.toInt() + 1) % 1_000_000)
        assertEquals(listOf(4, 3, 2, 1, 0), (1..5).map { assertIs<CodeCheck.Wrong>(codes.check(PHONE, wrong)).attemptsLeft })
        assertEquals(CodeCheck.NoCode, codes.check(PHONE, right), "after five wrong tries even the right code is dead; the person asks for a new one")
    }

    @Test fun aCodeExpiresAfterFiveMinutes() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender(); val codes = service(sender, clock)
        codes.send(PHONE)
        val first = sender.lastCode(PHONE)
        clock.advance(299)
        assertEquals(CodeCheck.Ok, codes.check(PHONE, first), "still good just inside five minutes")

        clock.advance(61); codes.send(PHONE)
        val second = sender.lastCode(PHONE)
        clock.advance(301)
        assertEquals(CodeCheck.Expired, codes.check(PHONE, second), "dead just past five minutes")
    }

    @Test fun aNewCodeReplacesTheOldOne() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender(); val codes = service(sender, clock)
        codes.send(PHONE); val first = sender.lastCode(PHONE)
        clock.advance(61); codes.send(PHONE); val second = sender.lastCode(PHONE)
        if (first != second) assertIs<CodeCheck.Wrong>(codes.check(PHONE, first), "the first code stopped working when the second was sent")
        assertEquals(CodeCheck.Ok, codes.check(PHONE, second))
    }

    @Test fun anotherCodeCannotBeAskedForStraightAway() = runBlocking<Unit> {
        val clock = Clock(); val codes = service(CapturingSender(), clock)
        assertIs<CodeSend.Sent>(codes.send(PHONE))
        clock.advance(20)
        assertEquals(CodeSend.Wait(40), codes.send(PHONE))
        clock.advance(40)
        assertIs<CodeSend.Sent>(codes.send(PHONE))
        assertIs<CodeSend.Sent>(codes.send(OTHER), "another number is not held up by this one's wait")
    }

    @Test fun aNumberGetsAtMostFiveCodesAnHour() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender(); val codes = service(sender, clock)
        repeat(5) { assertIs<CodeSend.Sent>(codes.send(PHONE)); clock.advance(61) }
        val wait = assertIs<CodeSend.Wait>(codes.send(PHONE))
        assertTrue(wait.retryAfterSeconds in 1..3600, "told to wait ${wait.retryAfterSeconds}s")
        assertEquals(5, sender.sent.size, "nothing went out for the sixth")
        clock.advance(3600)
        assertIs<CodeSend.Sent>(codes.send(PHONE), "an hour later it works again")
    }

    @Test fun theWholeServerHasADailyCapSoAnAbuserCannotRunUpTheBill() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender()
        val codes = service(sender, clock, CodeLimits(dailyCap = 3))
        repeat(3) { i -> assertIs<CodeSend.Sent>(codes.send("+92300000000$i")) }
        assertEquals(CodeSend.DailyCapReached, codes.send("+923000000009"))
        assertEquals(3, sender.sent.size)
        clock.advance(24 * 3600)
        assertIs<CodeSend.Sent>(codes.send("+923000000009"), "the cap starts again the next day")
    }

    @Test fun slowGuessingAcrossManyCodesIsStoppedToo() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender(); val codes = service(sender, clock)
        var wrongTries = 0
        var locked: CodeCheck.Locked? = null
        while (locked == null && wrongTries < 40) {
            if (codes.send(PHONE) is CodeSend.Sent) {
                val right = sender.lastCode(PHONE)
                val wrong = "%06d".format((right.toInt() + 1) % 1_000_000)
                repeat(5) { if (locked == null) { val r = codes.check(PHONE, wrong); wrongTries++; if (r is CodeCheck.Locked) locked = r } }
            }
            clock.advance(61)
        }
        assertTrue(locked != null && wrongTries <= 11, "locked after ${CodeLimits().wrongAttemptsPerHourPerPhone} wrong guesses in an hour, not $wrongTries")
        // while locked, even the newest code is refused
        assertIs<CodeCheck.Locked>(codes.check(PHONE, sender.lastCode(PHONE)))
    }

    @Test fun aSendThatFailsDoesNotCostThePersonTheirAllowanceOrTheDailyCap() = runBlocking<Unit> {
        val clock = Clock(); val sender = CapturingSender(SendOutcome.Failed("WhatsApp is down"))
        val logged = mutableListOf<String>()
        val codes = WhatsAppCodes(sender, CodeLimits(dailyCap = 1), clock::now, SecureRandom(), logged::add)
        assertEquals(CodeSend.Unavailable, codes.send(PHONE))
        assertTrue(logged.single().contains("WhatsApp is down"))
        sender.outcome = SendOutcome.Sent
        assertIs<CodeSend.Sent>(codes.send(PHONE), "no cooldown and no cap used for the one that never went out")
    }

    @Test fun aNumberNotOnWhatsAppIsReportedAndAlsoRefunded() = runBlocking<Unit> {
        val sender = CapturingSender(SendOutcome.NotOnWhatsApp); val codes = service(sender, Clock())
        assertEquals(CodeSend.NotOnWhatsApp, codes.send(PHONE))
        sender.outcome = SendOutcome.Sent
        assertIs<CodeSend.Sent>(codes.send(PHONE))
        assertEquals(CodeCheck.NoCode, codes.check(OTHER, "123456"), "checking a number that never asked is just 'no code'")
    }

    @Test fun aSenderThatThrowsIsAFailureNotACrash() = runBlocking<Unit> {
        val codes = service({ _, _ -> throw IllegalStateException("boom") }, Clock())
        assertEquals(CodeSend.Unavailable, codes.send(PHONE))
    }
}

/** What Meta is sent, and how its answers are read. The request shape is from Meta's docs via a web search and was never sent to Meta. */
class MetaCloudSenderTests {
    private class Fake(var status: Int = 200, var body: String = """{"messages":[{"id":"wamid.X"}]}""", var fail: Boolean = false) : HttpPoster {
        var url = ""; var headers = emptyMap<String, String>(); var sent = ""
        override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult {
            this.url = url; this.headers = headers; sent = body
            if (fail) throw IOException("no route to host")
            return HttpResult(status, this.body)
        }
    }

    private val config = MetaConfig(phoneNumberId = "1234567890", accessToken = "EAAB-secret-token", templateName = "dealradar_login_code")

    @Test fun theAuthenticationTemplateIsSentWithTheCodeInTheBodyAndTheButton() = runBlocking<Unit> {
        val http = Fake()
        assertEquals(SendOutcome.Sent, MetaCloudSender(http, config).sendCode("+923001234567", "482913"))
        assertEquals("https://graph.facebook.com/v23.0/1234567890/messages", http.url)
        assertEquals("Bearer EAAB-secret-token", http.headers["Authorization"])
        val j = Json.parseToJsonElement(http.sent).jsonObject
        assertEquals("whatsapp", j["messaging_product"]!!.jsonPrimitive.content)
        assertEquals("923001234567", j["to"]!!.jsonPrimitive.content, "digits only, no plus sign")
        assertEquals("template", j["type"]!!.jsonPrimitive.content)
        val t = j["template"]!!.jsonObject
        assertEquals("dealradar_login_code", t["name"]!!.jsonPrimitive.content)
        assertEquals("en_US", t["language"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        val parts: JsonArray = t["components"]!!.jsonArray
        val body = parts.map { it.jsonObject }.single { it["type"]!!.jsonPrimitive.content == "body" }
        assertEquals("482913", body["parameters"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)
        val button = parts.map { it.jsonObject }.single { it["type"]!!.jsonPrimitive.content == "button" }
        assertEquals("url", button["sub_type"]!!.jsonPrimitive.content)
        assertEquals("0", button["index"]!!.jsonPrimitive.content)
        assertEquals("482913", button["parameters"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content, "Meta wants the code twice")
    }

    @Test fun languageVersionAndBaseUrlComeFromTheConfig() = runBlocking<Unit> {
        val http = Fake()
        MetaCloudSender(http, config.copy(templateLanguage = "ur", graphVersion = "v99.0", baseUrl = "http://localhost:9/")).sendCode("+923001234567", "111111")
        assertEquals("http://localhost:9/v99.0/1234567890/messages", http.url)
        assertEquals("ur", Json.parseToJsonElement(http.sent).jsonObject["template"]!!.jsonObject["language"]!!.jsonObject["code"]!!.jsonPrimitive.content)
    }

    @Test fun aNumberWithoutWhatsAppIsToldApart() = runBlocking<Unit> {
        val http = Fake(400, """{"error":{"message":"Message undeliverable","code":131026}}""")
        assertEquals(SendOutcome.NotOnWhatsApp, MetaCloudSender(http, config).sendCode("+923001234567", "482913"))
    }

    @Test fun otherRefusalsAreFailuresAndNeverCarryTheTokenOrTheCode() = runBlocking<Unit> {
        for ((status, body) in listOf(401 to """{"error":{"message":"Invalid OAuth access token","code":190}}""", 500 to "<html>oops</html>", 400 to """{"error":{"code":132001,"message":"Template name does not exist"}}""")) {
            val r = assertIs<SendOutcome.Failed>(MetaCloudSender(Fake(status, body), config).sendCode("+923001234567", "482913"))
            assertFalse("EAAB" in r.reason || "482913" in r.reason, "the reason is safe to log: ${r.reason}")
        }
    }

    @Test fun aNetworkFailureIsAFailure() = runBlocking<Unit> {
        val r = assertIs<SendOutcome.Failed>(MetaCloudSender(Fake(fail = true), config).sendCode("+923001234567", "482913"))
        assertFalse("no route" in r.reason, "no raw exception text")
    }

    @Test fun theConfigNeverPrintsItsToken() {
        assertFalse("EAAB" in config.toString())
    }

    @Test fun thereIsNoLoggingSenderUnlessTheEmulatorsAreInUse() {
        val env = mapOf("WHATSAPP_DEV_LOG_CODES" to "true")
        assertFalse(WhatsAppConfig.fromEnv(env).enabled, "on a real project the log-only mode is ignored")
        assertTrue(WhatsAppConfig.fromEnv(env + ("FIREBASE_AUTH_EMULATOR_HOST" to "127.0.0.1:9099")).devLogCodes)
        val full = mapOf("WHATSAPP_PHONE_NUMBER_ID" to "1", "WHATSAPP_ACCESS_TOKEN" to "t", "WHATSAPP_TEMPLATE_NAME" to "n")
        assertTrue(WhatsAppConfig.fromEnv(full).enabled)
        assertFalse(WhatsAppConfig.fromEnv(full + ("FIREBASE_AUTH_EMULATOR_HOST" to "h")).devLogCodes, "the real sender wins over the log-only one")
        assertEquals(listOf("WHATSAPP_ACCESS_TOKEN", "WHATSAPP_TEMPLATE_NAME"), WhatsAppConfig.fromEnv(mapOf("WHATSAPP_PHONE_NUMBER_ID" to "1")).missing, "a half-set configuration says what is missing")
        assertEquals(3000, WhatsAppConfig.fromEnv(emptyMap()).limits.dailyCap)
        assertEquals(50, WhatsAppConfig.fromEnv(mapOf("WHATSAPP_DAILY_CAP" to "50")).limits.dailyCap)
    }
}
