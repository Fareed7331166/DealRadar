package com.dealradar.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** How sending one code went. Never carries the code or the access token, so it is safe to log. */
sealed interface SendOutcome {
    data object Sent : SendOutcome

    /** The number can't receive WhatsApp messages (no account, or it blocked the sender): the app offers SMS instead. */
    data object NotOnWhatsApp : SendOutcome

    /** Anything else: bad configuration, a rejected template, WhatsApp being down, no network. [reason] is for the server log. */
    data class Failed(val reason: String) : SendOutcome
}

/** Delivers a one-time code to a phone number over WhatsApp. */
fun interface WhatsAppSender {
    suspend fun sendCode(phoneE164: String, code: String): SendOutcome
}

/**
 * Settings for Meta's WhatsApp Cloud API. [accessToken] is a secret (keep it in Secret Manager and pass it to Cloud Run with
 * `--set-secrets`, not in the repository). [templateName] must be an approved AUTHENTICATION template whose body takes the code as its one
 * variable, with a "copy code" button; see docs/BACKEND.md.
 */
data class MetaConfig(
    val phoneNumberId: String,
    val accessToken: String,
    val templateName: String,
    val templateLanguage: String = "en_US",
    val graphVersion: String = "v23.0",
    val baseUrl: String = "https://graph.facebook.com",
) {
    override fun toString() = "MetaConfig(phoneNumberId=$phoneNumberId, templateName=$templateName, templateLanguage=$templateLanguage, graphVersion=$graphVersion)"   // never prints the token
}

/**
 * Sends the code with an authentication template through the WhatsApp Cloud API:
 * `POST {base}/{version}/{phone-number-id}/messages`. The request shape is Meta's authentication-template format (the code goes in the body
 * component and again in the button component), reconstructed from Meta's documentation through a web search; it has never been sent to
 * Meta, so check it against the current docs and try it with your own number first.
 *
 * Meta answers 200 with a message id as soon as it accepts the message. A message that later fails to reach the phone is reported
 * through a webhook, which this server does not listen to: the app therefore always offers "send it by SMS instead".
 */
class MetaCloudSender(private val http: HttpPoster, private val config: MetaConfig) : WhatsAppSender {
    override suspend fun sendCode(phoneE164: String, code: String): SendOutcome {
        val to = phoneE164.filter { it.isDigit() }   // Meta wants the country code and digits only, no "+"
        val body = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("recipient_type", "individual")
            put("to", to)
            put("type", "template")
            putJsonObject("template") {
                put("name", config.templateName)
                putJsonObject("language") { put("code", config.templateLanguage) }
                putJsonArray("components") {
                    add(buildJsonObject {
                        put("type", "body")
                        putJsonArray("parameters") { add(buildJsonObject { put("type", "text"); put("text", code) }) }
                    })
                    add(buildJsonObject {
                        put("type", "button")
                        put("sub_type", "url")
                        put("index", "0")
                        putJsonArray("parameters") { add(buildJsonObject { put("type", "text"); put("text", code) }) }
                    })
                }
            }
        }.toString()
        val url = "${config.baseUrl.trimEnd('/')}/${config.graphVersion}/${config.phoneNumberId}/messages"
        val result = try {
            http.post(url, mapOf("Authorization" to "Bearer ${config.accessToken}", "Content-Type" to "application/json"), body)
        } catch (e: IOException) {
            return SendOutcome.Failed("network error talking to WhatsApp: ${e.javaClass.simpleName}")
        }
        if (result.status in 200..299) return SendOutcome.Sent
        val error = runCatching { Json.parseToJsonElement(result.body).jsonObject["error"]?.jsonObject }.getOrNull()
        val metaCode = error?.get("code")?.jsonPrimitive?.intOrNull
        val message = error?.get("message")?.jsonPrimitive?.contentOrNull
        return when (metaCode) {
            131026 -> SendOutcome.NotOnWhatsApp   // "message undeliverable": the number is not on WhatsApp
            else -> SendOutcome.Failed("WhatsApp refused the message (HTTP ${result.status}, code ${metaCode ?: "none"}): ${message ?: "no message"}")
        }
    }
}

/**
 * For running the server on your own machine against the Firebase emulators, where no WhatsApp message can be sent: the code is written to
 * the server log instead. [WhatsAppConfig] only allows this when the emulators are in use, so it can never run in production.
 */
class LogOnlySender(private val log: (String) -> Unit) : WhatsAppSender {
    override suspend fun sendCode(phoneE164: String, code: String): SendOutcome {
        log("WhatsApp code for $phoneE164 (development only, not sent): $code")
        return SendOutcome.Sent
    }
}
