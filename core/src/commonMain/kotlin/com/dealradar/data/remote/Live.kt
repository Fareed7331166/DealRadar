package com.dealradar.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest

/**
 * Present in the dependency graph only when the app should talk to the real backend (Firebase-hosted, see docs/BACKEND.md)
 * instead of the built-in demo server. [baseUrl] is the site root, e.g. `https://your-project.web.app/`; requests go to `/v1/...`.
 */
data class BackendConfig(val baseUrl: String)

/**
 * Where the privacy policy and the web "delete my account" page are: on the same site as the API (the server serves them, see docs/BACKEND.md).
 * Both are null in the demo build, which has no website.
 */
class LegalLinks(baseUrl: String?) {
    private val root: String? = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val privacyPolicy: String? = root?.let { "$it/privacy" }
    val deleteAccount: String? = root?.let { "$it/delete-account" }
}

/** Tells the UI which world it is in, so demo-only hints (fixed codes, "try the demo merchant") never show on a real backend. */
class AppMode(val live: Boolean) {
    val demo: Boolean get() = !live
}

/** Why a phone sign-in step failed, in terms the UI can word kindly. */
class PhoneAuthException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { InvalidPhone, TooManyRequests, InvalidCode, ExpiredCode, Network, NotConfigured, Failed }
}

/**
 * Phone-number sign-in with a one-time SMS code, provided by Firebase Authentication. Firebase's SDK must run on the device (it
 * proves the app is genuine with Play Integrity / reCAPTCHA / APNs before it sends an SMS), so each platform supplies this:
 * Android in `androidApp`, iOS as a Swift class handed to `MainViewController`.
 */
interface PhoneAuth {
    /** Texts a code to [phoneE164] (e.g. +923001234567). Throws [PhoneAuthException]. */
    suspend fun sendCode(phoneE164: String)

    /** Completes the sign-in begun by [sendCode]. Throws [PhoneAuthException]. */
    suspend fun confirmCode(code: String)

    /** A current ID token for the signed-in user (refreshed when needed), or null when signed out. The server verifies this on every request. */
    suspend fun idToken(): String?

    fun signOut()
}

/**
 * The real-backend API. Everything is the same HTTP contract as the demo, except sign-in. Two ways in:
 *  - SMS (always): the OTP is sent and checked by Firebase on the device, and then the server is asked who the signed-in user is
 *    (`POST /v1/auth/session`).
 *  - WhatsApp (when the server offers it, [whatsApp] non-null): the server sends and checks the code and returns a Firebase sign-in,
 *    and then the same `POST /v1/auth/session` says who it is. Only one of the two is ever signed in at a time.
 */
class LiveDealRadarApi(
    private val http: KtorDealRadarApi,
    private val phoneAuth: PhoneAuth,
    private val whatsApp: WhatsAppAuth? = null,
) : DealRadarApi by http {

    override suspend fun requestOtp(phone: String) = translate { phoneAuth.sendCode(phone) }

    override suspend fun verifyOtp(phone: String, code: String): Session {
        translate { phoneAuth.confirmCode(code) }
        whatsApp?.signOut()   // only after Firebase accepted the code, so a typo never signs anyone out
        return http.createSession()
    }

    /** Which extra channels the server offers. Failing to ask is not an error: SMS always works and sign-in must not depend on this. */
    override suspend fun otpChannels(): AuthChannels {
        val wa = whatsApp ?: return AuthChannels()
        return try { wa.channels() } catch (e: ApiException) { AuthChannels() }
    }

    override suspend fun requestOtp(phone: String, channel: OtpChannel) {
        if (channel != OtpChannel.WhatsApp) return requestOtp(phone)
        (whatsApp ?: throw whatsAppUnavailable()).send(phone)
    }

    override suspend fun verifyOtp(phone: String, code: String, channel: OtpChannel): Session {
        if (channel != OtpChannel.WhatsApp) return verifyOtp(phone, code)
        val wa = whatsApp ?: throw whatsAppUnavailable()
        val tokens = wa.verify(phone, code)
        phoneAuth.signOut()
        return try {
            http.createSession().copy(newAccount = tokens.newAccount)
        } catch (e: Throwable) {
            wa.signOut()   // a sign-in that didn't finish leaves nothing behind
            throw e
        }
    }

    private fun whatsAppUnavailable() = ApiException.Http(503, ApiError("whatsapp_unavailable", "Codes through WhatsApp aren't available in this build. Use SMS instead."))

    // The simulation hooks only exist on the demo server.
    override suspend fun devTick() {}
    override suspend fun devAdTraffic() {}

    private inline fun <T> translate(block: () -> T): T = try {
        block()
    } catch (e: PhoneAuthException) {
        throw when (e.kind) {
            PhoneAuthException.Kind.InvalidPhone -> ApiException.Http(422, ApiError("invalid_phone", "Enter a valid mobile number."))
            PhoneAuthException.Kind.TooManyRequests -> ApiException.Http(429, ApiError("rate_limited", "Too many tries. Please wait a while and try again."))
            PhoneAuthException.Kind.InvalidCode -> ApiException.Http(422, ApiError("invalid_code", "That code is incorrect. Check it and try again."))
            PhoneAuthException.Kind.ExpiredCode -> ApiException.Http(422, ApiError("code_expired", "That code has expired. Go back and ask for a new one."))
            PhoneAuthException.Kind.Network -> ApiException.Network(e)
            PhoneAuthException.Kind.NotConfigured -> ApiException.Http(503, ApiError("auth_unavailable", "Sign-in isn't available in this build yet."))
            PhoneAuthException.Kind.Failed -> ApiException.Http(502, ApiError("auth_failed", "We couldn't sign you in. Please try again."))
        }
    }
}

/** Holds the real backend's HTTP client, which is null in demo mode (the dependency container cannot hold a null itself). */
class LiveHttp(val client: HttpClient?)

/** Holds the WhatsApp sign-in, which exists only against the real backend. */
class LiveAuth(val whatsApp: WhatsAppAuth?)

/** An HTTP client for the real backend. Pass the platform's engine (OkHttp, Darwin, CIO). */
fun liveHttpClient(baseUrl: String, engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    expectSuccess = false
    install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 25_000; socketTimeoutMillis = 25_000 }
    defaultRequest { url(baseUrl.trimEnd('/') + "/") }
}
