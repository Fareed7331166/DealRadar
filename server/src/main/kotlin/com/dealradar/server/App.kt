package com.dealradar.server

import com.dealradar.data.remote.ApiCall
import com.dealradar.data.remote.AuthChannels
import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiReply
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.Session
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.log
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.encodeToString

class ServerDeps(
    val engine: PersistentEngine,
    val verifier: TokenVerifier,
    val users: UserDirectory,
    val eraser: AccountEraser = AccountEraser { _, _ -> },
    /** Who runs the service; fills in the privacy policy and the web delete page. */
    val site: SiteConfig = SiteConfig(),
    /** Sign-in codes through WhatsApp; null when this server isn't set up for them. */
    val whatsApp: WhatsAppSignIn? = null,
)

private const val MAX_BODY_BYTES = 64 * 1024L

/** The `/v1` HTTP API: the same URL table the app's demo mode uses, plus `/v1/auth/session` and a health check. */
fun Application.dealRadarModule(deps: ServerDeps) {
    routing {
        get("/healthz") { call.respondText("ok") }

        // The pages Google Play and the app's store listing link to. Public, no sign-in; the delete page signs the person in itself (Firebase phone code).
        get("/privacy") { call.respondPage(LegalPages.privacy(deps.site)) }
        get("/delete-account") { call.respondPage(LegalPages.deleteAccount(deps.site)) }
        get("/assets/delete-account.js") {
            call.respondPage(Page(LegalPages.deleteScript, ContentType.Application.JavaScript.withCharset(Charsets.UTF_8)))
        }

        route("/v1") {
            // What this server can send sign-in codes through, so the app only offers WhatsApp where it will work.
            get("/auth/channels") { call.reply(ApiReply(200, AppJson.encodeToString(AuthChannels(whatsapp = deps.whatsApp != null)))) }
            post("/auth/whatsapp/send") { call.whatsAppSend(deps.whatsApp) }
            post("/auth/whatsapp/verify") { call.whatsAppVerify(deps.whatsApp) }
            post("/auth/whatsapp/refresh") { call.whatsAppRefresh(deps.whatsApp) }

            post("/auth/session") {
                val token = bearer(call) ?: return@post call.reply(error(401, "unauthenticated", "Please sign in."))
                val user = deps.verifier.verify(token) ?: return@post call.reply(error(401, "unauthenticated", "Please sign in again."))
                val phone = user.phone ?: return@post call.reply(error(401, "phone_required", "Sign in with a phone number."))
                val rec = deps.users.lookup(phone)
                val role = when (rec.role) { Principal.Role.Admin -> "admin"; Principal.Role.Merchant -> "merchant"; else -> "consumer" }
                call.reply(ApiReply(200, AppJson.encodeToString(Session(token, role, rec.merchantId))))
            }

            // Deleting an account is the one request that also touches the host's own records (the Firebase user), so it is handled here.
            delete("/me") {
                val token = bearer(call) ?: return@delete call.reply(error(401, "unauthenticated", "Please sign in."))
                val user = deps.verifier.verify(token) ?: return@delete call.reply(error(401, "unauthenticated", "Please sign in again."))
                val phone = user.phone ?: return@delete call.reply(error(401, "phone_required", "Sign in with a phone number."))
                try {
                    val rec = deps.users.lookup(phone)
                    val reply = deps.engine.handle(ApiCall("DELETE", listOf("me"), emptyMap(), "", Principal(rec.role, phone, rec.merchantId), clientAddress(call)))
                        ?: error(404, "not_found", "No such endpoint: DELETE /v1/me")
                    if (reply.status !in 200..299) return@delete call.reply(reply)
                    // The engine's records are gone and saved. Now the sign-in itself; if that fails the app asks again, and every step repeats safely.
                    try {
                        deps.eraser.erase(user.uid, phone)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        call.application.log.error("Deleting the sign-in failed", e)
                        return@delete call.reply(error(502, "erase_incomplete", "Your data was deleted, but we couldn't finish removing your sign-in. Please try again."))
                    }
                    call.reply(reply)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    call.application.log.error("Unhandled error", e)
                    call.reply(error(500, "internal", "Something went wrong on our side. Please try again."))
                }
            }

            route("{path...}") {
                handle {
                    try {
                        val body = readBody(call) ?: return@handle call.reply(error(413, "too_large", "That request is too large."))
                        val principal = principalOf(call, deps)
                        val apiCall = ApiCall(
                            method = call.request.httpMethod.value,
                            path = call.parameters.getAll("path").orEmpty().filter { it.isNotEmpty() },
                            query = call.request.queryParameters.entries().associate { it.key to it.value.first() },
                            body = body,
                            principal = principal,
                            callerKey = clientAddress(call),
                        )
                        call.reply(deps.engine.handle(apiCall) ?: error(404, "not_found", "No such endpoint: ${apiCall.method} /v1/${apiCall.path.joinToString("/")}"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        call.application.log.error("Unhandled error", e)
                        call.reply(error(500, "internal", "Something went wrong on our side. Please try again."))
                    }
                }
            }
        }
    }
}

/** A public page: cacheable for a few minutes (also by the CDN in front), never framed by another site (it holds a delete button), never sniffed. */
private suspend fun ApplicationCall.respondPage(p: Page) {
    response.header(HttpHeaders.CacheControl, "public, max-age=300, s-maxage=900")
    response.header("X-Content-Type-Options", "nosniff")
    response.header("X-Frame-Options", "DENY")
    response.header("Content-Security-Policy", "frame-ancestors 'none'")
    response.header("Referrer-Policy", "no-referrer")
    if (!p.indexable) response.header("X-Robots-Tag", "noindex")
    respondText(p.body, p.contentType)
}

private fun error(status: Int, code: String, message: String) = ApiReply(status, AppJson.encodeToString(ApiError(code, message)))

private suspend fun ApplicationCall.reply(r: ApiReply) {
    // Responses can hold personal data (codes, wallets), so nothing is cached by browsers or a CDN in front.
    response.header(HttpHeaders.CacheControl, "no-store")
    if (r.body == null) respond(HttpStatusCode.fromValue(r.status))
    else respondText(r.body!!, ContentType.Application.Json, HttpStatusCode.fromValue(r.status))
}

private fun bearer(call: ApplicationCall): String? =
    call.request.header(HttpHeaders.Authorization)?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()?.takeIf { it.isNotEmpty() }

/**
 * Who is calling. A missing, forged or expired token is simply anonymous: public endpoints still work and protected ones answer 401.
 * A verified token without a phone number (some other Firebase sign-in method) is also anonymous: only phone-verified people get accounts.
 */
private suspend fun principalOf(call: ApplicationCall, deps: ServerDeps): Principal {
    val token = bearer(call) ?: return Principal.ANON
    val user = deps.verifier.verify(token) ?: return Principal.ANON
    val phone = user.phone ?: return Principal.ANON
    val rec = deps.users.lookup(phone)
    return Principal(rec.role, phone, rec.merchantId)
}

/** The address of the caller as the front end saw it (used only to rate-limit anonymous callers). */
private fun clientAddress(call: ApplicationCall): String =
    call.request.header("X-Forwarded-For")?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: call.request.origin.remoteHost

/** The request body as text, or null when it is bigger than [MAX_BODY_BYTES]. */
private suspend fun readBody(call: ApplicationCall): String? {
    val declared = call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()
    if (declared != null && declared > MAX_BODY_BYTES) return null
    val bytes = call.receiveChannel().readRemaining(MAX_BODY_BYTES + 1).readByteArray()
    return if (bytes.size > MAX_BODY_BYTES) null else bytes.decodeToString()
}
