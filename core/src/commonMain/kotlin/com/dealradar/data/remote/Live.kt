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
class AppMode(val live: Boolean, /** Live, but with no server of your own: the app reads and writes Firestore directly (docs/NO_SERVER.md). */ val direct: Boolean = false) {
    val demo: Boolean get() = !live
}

/** The sign-in methods besides a phone number. Google is offered on Android, Apple on iOS (Apple requires it next to any other social sign-in there). */
enum class SocialProvider { Google, Apple }

/** What the provider told the device about the person: shown in the Me screen. The server never trusts this, it reads the verified Firebase token. */
data class SocialAccount(val email: String?, val displayName: String? = null)

/** A finished Google or Apple sign-in: the server's answer, and who the provider said it was. */
data class SocialSession(val session: Session, val account: SocialAccount)

/** Why a sign-in step failed, in terms the UI can word kindly. */
class PhoneAuthException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** [Cancelled]: the person closed the Google or Apple sheet. [NoAccount]: no Google account on the device. */
    enum class Kind { InvalidPhone, TooManyRequests, InvalidCode, ExpiredCode, Network, NotConfigured, Failed, Cancelled, NoAccount }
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

    /** The other sign-in methods this platform can offer. Empty unless the platform implements [signInWith]. */
    val socialProviders: List<SocialProvider> get() = emptyList()

    /**
     * Shows the provider's own sign-in sheet and signs in to Firebase with the result. Firebase then holds the session, so [idToken] works as for a
     * phone sign-in. Throws [PhoneAuthException] ([PhoneAuthException.Kind.Cancelled] when the person backs out).
     */
    suspend fun signInWith(provider: SocialProvider): SocialAccount =
        throw PhoneAuthException(PhoneAuthException.Kind.NotConfigured, "${provider.name} sign-in isn't available on this platform.")
}

/**
 * The real-backend API. Everything is the same HTTP contract as the demo, except sign-in: the OTP is sent and checked by Firebase
 * on the device, and then the server is asked who the signed-in user is (`POST /v1/auth/session`).
 */
class LiveDealRadarApi(private val http: KtorDealRadarApi, private val phoneAuth: PhoneAuth) : DealRadarApi by http {

    override suspend fun requestOtp(phone: String) = translate { phoneAuth.sendCode(phone) }

    override suspend fun verifyOtp(phone: String, code: String): Session {
        translate { phoneAuth.confirmCode(code) }
        return http.createSession()
    }

    override suspend fun signInWithProvider(provider: SocialProvider): SocialSession? {
        val account = try {
            translate { phoneAuth.signInWith(provider) }
        } catch (e: ApiException) {
            if (e is ApiException.Http && e.error.code == "cancelled") return null
            throw e
        }
        return SocialSession(http.createSession(), account)
    }

    override suspend fun currentSession(): Session = http.createSession()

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
            PhoneAuthException.Kind.Cancelled -> ApiException.Http(499, ApiError("cancelled", "Sign-in was cancelled."))
            PhoneAuthException.Kind.NoAccount -> ApiException.Http(422, ApiError("no_account", "No Google account was found on this device. Add one in your phone's settings and try again."))
        }
    }
}

/** An HTTP client for the real backend. Pass the platform's engine (OkHttp, Darwin, CIO). */
fun liveHttpClient(baseUrl: String, engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    expectSuccess = false
    install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 25_000; socketTimeoutMillis = 25_000 }
    defaultRequest { url(baseUrl.trimEnd('/') + "/") }
}
