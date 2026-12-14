package com.dealradar.app

import android.app.Activity
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.PhoneAuthException
import com.dealradar.data.remote.PhoneAuthException.Kind
import com.dealradar.data.remote.SocialAccount
import com.dealradar.data.remote.SocialProvider
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Phone sign-in with Firebase Authentication. UNVERIFIED: written without an Android SDK to compile or a device to run on.
 * Firebase proves the app is genuine (Play Integrity, or a reCAPTCHA page as a fallback) before it sends the SMS, which is why
 * this needs the visible [Activity] and cannot run in shared code.
 */
class FirebasePhoneAuth : PhoneAuth {
    private val auth get() = FirebaseAuth.getInstance()
    private var verificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    /** Set when Android read the SMS itself (or Google verified the number instantly): no code needs typing. */
    private var instantCredential: PhoneAuthCredential? = null

    override suspend fun sendCode(phoneE164: String) {
        val activity = currentActivity?.get() ?: throw PhoneAuthException(Kind.Failed, "No visible screen to verify from.")
        suspendCancellableCoroutine<Unit> { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    instantCredential = credential
                    if (cont.isActive) cont.resume(Unit)
                }
                override fun onVerificationFailed(e: FirebaseException) { if (cont.isActive) cont.resumeWithException(map(e)) }
                override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                    verificationId = id; resendToken = token; instantCredential = null
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            val options = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(phoneE164)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(callbacks)
                .apply { resendToken?.let { setForceResendingToken(it) } }
                .build()
            PhoneAuthProvider.verifyPhoneNumber(options)
        }
    }

    override suspend fun confirmCode(code: String) {
        val credential = instantCredential
            ?: PhoneAuthProvider.getCredential(verificationId ?: throw PhoneAuthException(Kind.ExpiredCode, "No code was requested."), code)
        try {
            auth.signInWithCredential(credential).await()
            instantCredential = null
        } catch (e: Exception) {
            throw map(e)
        }
    }

    override suspend fun idToken(): String? = try {
        auth.currentUser?.getIdToken(false)?.await()?.token   // cached until it is about to expire, then refreshed by the SDK
    } catch (e: Exception) {
        null
    }

    override fun signOut() { auth.signOut(); verificationId = null; resendToken = null; instantCredential = null }

    /** Google only: Apple's own sign-in belongs to iOS (and the web), and Android would have to use a browser flow for it. */
    override val socialProviders: List<SocialProvider> = listOf(SocialProvider.Google)

    override suspend fun signInWith(provider: SocialProvider): SocialAccount {
        if (provider != SocialProvider.Google) throw PhoneAuthException(Kind.NotConfigured, "Only Google sign-in is offered on Android.")
        val activity = currentActivity?.get() ?: throw PhoneAuthException(Kind.Failed, "No visible screen to sign in from.")
        return GoogleSignIn.signIn(activity, auth)
    }

    private fun map(e: Exception): PhoneAuthException = when {
        e is FirebaseTooManyRequestsException -> PhoneAuthException(Kind.TooManyRequests, e.message.orEmpty(), e)
        e is FirebaseNetworkException -> PhoneAuthException(Kind.Network, e.message.orEmpty(), e)
        e is FirebaseAuthInvalidCredentialsException && e.errorCode == "ERROR_INVALID_PHONE_NUMBER" -> PhoneAuthException(Kind.InvalidPhone, e.message.orEmpty(), e)
        e is FirebaseAuthInvalidCredentialsException -> PhoneAuthException(Kind.InvalidCode, e.message.orEmpty(), e)
        (e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode == "ERROR_SESSION_EXPIRED" -> PhoneAuthException(Kind.ExpiredCode, e.message.orEmpty(), e)
        else -> PhoneAuthException(Kind.Failed, e.message.orEmpty(), e)
    }

    companion object {
        /** The Activity currently on screen; set by [MainActivity]. Held weakly so a rotation can't leak it. */
        @Volatile var currentActivity: WeakReference<Activity>? = null
    }
}
