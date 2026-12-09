package com.dealradar

import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.PhoneAuthException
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
}
