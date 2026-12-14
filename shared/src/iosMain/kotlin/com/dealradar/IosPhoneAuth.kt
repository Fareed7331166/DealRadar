package com.dealradar

import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.PhoneAuthException
import com.dealradar.data.remote.SocialAccount
import com.dealradar.data.remote.SocialProvider
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

// UNVERIFIED: Apple targets cannot be compiled on Linux.

/**
 * What the Swift side of the iOS app implements with the Firebase iOS SDK (iosApp/iosApp/FirebasePhoneAuthBridge.swift).
 * Plain callbacks, because Swift can't reliably implement Kotlin's suspend functions. Every method must call its callback
 * exactly once. An error is reported as one of the [PhoneAuthException.Kind] names, or null for success.
 */
interface IosPhoneAuthBridge {
    fun sendCode(phoneE164: String, done: (errorKind: String?) -> Unit)
    fun confirmCode(code: String, done: (errorKind: String?) -> Unit)
    fun idToken(done: (token: String?) -> Unit)
    fun signOut()

    /** The [SocialProvider] names this app can sign in with, e.g. `["Apple"]`. */
    val socialProviders: List<String>

    /** Shows the provider's own sheet, signs in to Firebase, and reports the account's email (when the provider shared one). */
    fun signInWith(provider: String, done: (errorKind: String?, email: String?) -> Unit)
}

internal class IosPhoneAuth(private val bridge: IosPhoneAuthBridge) : PhoneAuth {
    private suspend fun step(call: ((String?) -> Unit) -> Unit) = suspendCancellableCoroutine<Unit> { cont ->
        call { kind ->
            if (!cont.isActive) return@call
            if (kind == null) cont.resume(Unit)
            else cont.resumeWithException(PhoneAuthException(PhoneAuthException.Kind.entries.firstOrNull { it.name == kind } ?: PhoneAuthException.Kind.Failed, kind))
        }
    }

    override suspend fun sendCode(phoneE164: String) = step { bridge.sendCode(phoneE164, it) }
    override suspend fun confirmCode(code: String) = step { bridge.confirmCode(code, it) }
    override suspend fun idToken(): String? = suspendCancellableCoroutine { cont -> bridge.idToken { if (cont.isActive) cont.resume(it) } }
    override fun signOut() = bridge.signOut()

    override val socialProviders: List<SocialProvider> =
        bridge.socialProviders.mapNotNull { name -> SocialProvider.entries.firstOrNull { it.name == name } }

    override suspend fun signInWith(provider: SocialProvider): SocialAccount = suspendCancellableCoroutine { cont ->
        bridge.signInWith(provider.name) { kind, email ->
            if (!cont.isActive) return@signInWith
            if (kind == null) cont.resume(SocialAccount(email))
            else cont.resumeWithException(PhoneAuthException(PhoneAuthException.Kind.entries.firstOrNull { it.name == kind } ?: PhoneAuthException.Kind.Failed, kind))
        }
    }
}
