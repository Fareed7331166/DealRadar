package com.dealradar.server

import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiReply
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.WhatsAppRefreshRequest
import com.dealradar.data.remote.WhatsAppSendReply
import com.dealradar.data.remote.WhatsAppSendRequest
import com.dealradar.data.remote.WhatsAppTokens
import com.dealradar.data.remote.WhatsAppVerifyRequest
import com.dealradar.domain.logic.PhoneNumbers
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.log
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.encodeToString

// The three public sign-in routes for codes sent through WhatsApp (see docs/BACKEND.md). They need no sign-in because they are how you sign in.
// Nothing here logs a phone number or a code.

private const val MAX_AUTH_BODY = 4 * 1024L

private fun fail(status: Int, code: String, message: String, retryAfterSeconds: Int? = null) =
    Triple(status, AppJson.encodeToString(ApiError(code, message)), retryAfterSeconds)

private suspend fun ApplicationCall.answer(status: Int, body: String, retryAfterSeconds: Int? = null) {
    response.header(HttpHeaders.CacheControl, "no-store")   // tokens and codes: nothing may cache these
    retryAfterSeconds?.let { response.header(HttpHeaders.RetryAfter, it.toString()) }
    respondText(body, ContentType.Application.Json, HttpStatusCode.fromValue(status))
}

private suspend fun ApplicationCall.answer(f: Triple<Int, String, Int?>) = answer(f.first, f.second, f.third)

private suspend inline fun <reified T> ApplicationCall.readJson(): T? {
    val declared = request.header(HttpHeaders.ContentLength)?.toLongOrNull()
    if (declared != null && declared > MAX_AUTH_BODY) return null
    val bytes = receiveChannel().readRemaining(MAX_AUTH_BODY + 1).readByteArray()
    if (bytes.size > MAX_AUTH_BODY) return null
    return runCatching { AppJson.decodeFromString<T>(bytes.decodeToString()) }.getOrNull()
}

private val UNAVAILABLE = fail(503, "whatsapp_unavailable", "Codes through WhatsApp aren't available right now. Use SMS instead.")

suspend fun ApplicationCall.whatsAppSend(signIn: WhatsAppSignIn?) {
    if (signIn == null) return answer(UNAVAILABLE)
    val req = readJson<WhatsAppSendRequest>() ?: return answer(fail(422, "invalid_phone", "Enter a valid Pakistani mobile number."))
    val phone = PhoneNumbers.normalizePk(req.phone) ?: return answer(fail(422, "invalid_phone", "Enter a valid Pakistani mobile number."))
    try {
        when (val r = signIn.send(phone)) {
            is CodeSend.Sent -> answer(200, AppJson.encodeToString(WhatsAppSendReply(r.resendInSeconds, r.expiresInSeconds)))
            is CodeSend.Wait -> answer(fail(429, "rate_limited", "Please wait ${r.retryAfterSeconds} seconds before asking for another code.", r.retryAfterSeconds))
            CodeSend.DailyCapReached -> answer(fail(503, "whatsapp_unavailable", "Codes through WhatsApp are paused for today. Use SMS instead."))
            CodeSend.NotOnWhatsApp -> answer(fail(422, "not_on_whatsapp", "This number doesn't seem to be on WhatsApp. Use SMS instead."))
            CodeSend.Unavailable -> answer(fail(502, "whatsapp_failed", "We couldn't send a WhatsApp message just now. Use SMS instead."))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        application.log.error("WhatsApp send failed", e)
        answer(fail(500, "internal", "Something went wrong on our side. Please try again."))
    }
}

suspend fun ApplicationCall.whatsAppVerify(signIn: WhatsAppSignIn?) {
    if (signIn == null) return answer(UNAVAILABLE)
    val req = readJson<WhatsAppVerifyRequest>() ?: return answer(fail(422, "invalid_code", "That code is incorrect. Check it and try again."))
    val phone = PhoneNumbers.normalizePk(req.phone) ?: return answer(fail(422, "invalid_phone", "Enter a valid Pakistani mobile number."))
    val code = req.code.trim()
    if (code.length != 6 || !code.all { it.isDigit() }) return answer(fail(422, "invalid_code", "That code is incorrect. Check it and try again."))
    try {
        when (val r = signIn.verify(phone, code)) {
            is WhatsAppVerify.SignedIn -> answer(200, AppJson.encodeToString<WhatsAppTokens>(r.tokens))
            is WhatsAppVerify.Rejected -> answer(
                when (val c = r.check) {
                    is CodeCheck.Wrong ->
                        if (c.attemptsLeft > 0) fail(422, "invalid_code", "That code is incorrect. ${c.attemptsLeft} ${if (c.attemptsLeft == 1) "try" else "tries"} left.")
                        else fail(429, "too_many_attempts", "Too many wrong tries. Go back and ask for a new code.")
                    CodeCheck.Expired, CodeCheck.NoCode -> fail(422, "code_expired", "That code has expired. Go back and ask for a new one.")
                    is CodeCheck.Locked -> fail(429, "too_many_attempts", "Too many wrong tries on this number. Please try again later.", c.retryAfterSeconds)
                    CodeCheck.Ok -> fail(500, "internal", "Something went wrong on our side. Please try again.")   // not reachable: Ok means signed in
                },
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The code was right but Firebase couldn't finish the sign-in. The code is used up, so the person asks for a new one.
        application.log.error("Completing the WhatsApp sign-in failed", e)
        answer(fail(502, "sign_in_failed", "We couldn't finish signing you in. Go back and ask for a new code."))
    }
}

suspend fun ApplicationCall.whatsAppRefresh(signIn: WhatsAppSignIn?) {
    if (signIn == null) return answer(UNAVAILABLE)
    val req = readJson<WhatsAppRefreshRequest>() ?: return answer(fail(401, "refresh_rejected", "Please sign in again."))
    if (req.refreshToken.isBlank() || req.refreshToken.length > 4096) return answer(fail(401, "refresh_rejected", "Please sign in again."))
    try {
        val t = signIn.refresh(req.refreshToken) ?: return answer(fail(401, "refresh_rejected", "Please sign in again."))
        answer(200, AppJson.encodeToString(WhatsAppTokens(t.idToken, t.refreshToken, t.expiresInSeconds)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        application.log.error("Refreshing the sign-in failed", e)
        answer(fail(502, "refresh_failed", "We couldn't refresh your sign-in. Please try again."))   // the app keeps its tokens and tries again
    }
}
