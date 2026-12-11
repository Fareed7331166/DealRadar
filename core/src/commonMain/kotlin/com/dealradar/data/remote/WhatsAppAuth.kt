package com.dealradar.data.remote

import com.dealradar.data.local.LocalStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable

@Serializable
internal data class StoredWhatsAppAuth(val idToken: String, val refreshToken: String, val expiresAtMs: Long)

/**
 * The device's half of signing in with a code sent through WhatsApp (real backend only). The server checks the code and hands back a real
 * Firebase sign-in: an ID token that goes with every request, and a refresh token that gets the next ID token when it is about to expire.
 * This keeps both, renews the ID token when needed, and forgets them on sign-out. No platform code is involved, so it works the same on
 * Android, iOS and desktop.
 *
 * The tokens are kept in the app's private database, the same place the rest of the signed-in state lives. A refresh token is a long-lived
 * credential: anyone who can read the app's private storage on an unlocked, rooted device could use it until the person signs out.
 */
class WhatsAppAuth(
    private val api: KtorDealRadarApi,
    private val store: LocalStore,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val stored = MutableStateFlow(store.getJson(KEY, StoredWhatsAppAuth.serializer()))
    private val refreshing = Mutex()

    /** Whether this device holds a WhatsApp sign-in. */
    val signedIn: Boolean get() = stored.value != null

    suspend fun channels(): AuthChannels = api.whatsAppChannels()

    suspend fun send(phone: String): WhatsAppSendReply = api.whatsAppSend(phone)

    /** Checks the code and keeps the sign-in it earns. Throws [ApiException]; on failure nothing is kept. */
    suspend fun verify(phone: String, code: String): WhatsAppTokens = api.whatsAppVerify(phone, code).also(::keep)

    /**
     * A current ID token, or null when not signed in this way (or Firebase has refused the sign-in for good). A token that is about to
     * expire is renewed first; several requests asking at once cause one renewal. If renewing fails because the network is down, the old
     * token is returned: the request will fail for the same reason, and the person stays signed in for when it is back.
     */
    suspend fun idToken(): String? {
        val now = stored.value ?: return null
        if (stillGood(now)) return now.idToken
        return refreshing.withLock {
            val cur = stored.value ?: return null                 // signed out while this waited
            if (stillGood(cur)) return cur.idToken                // another request already renewed it
            try {
                api.whatsAppRefresh(cur.refreshToken).also(::keep).idToken
            } catch (e: ApiException.Http) {
                if (e.status == 401) { forgetIf(cur); null } else cur.idToken   // 401: Firebase refuses it for good (revoked or the account was deleted)
            } catch (e: ApiException.Network) {
                cur.idToken
            }
        }
    }

    fun signOut() {
        stored.value = null
        store.kvRemove(KEY)
    }

    private fun stillGood(s: StoredWhatsAppAuth) = s.expiresAtMs - nowMs() > EXPIRY_MARGIN_MS

    private fun keep(t: WhatsAppTokens) {
        val s = StoredWhatsAppAuth(t.idToken, t.refreshToken, nowMs() + t.expiresInSeconds * 1000L)
        stored.value = s
        store.putJson(KEY, s, StoredWhatsAppAuth.serializer())
    }

    private fun forgetIf(old: StoredWhatsAppAuth) { if (stored.value == old) signOut() }

    private companion object {
        const val KEY = "whatsapp_auth"
        const val EXPIRY_MARGIN_MS = 60_000L   // renew a minute early so a request never goes out with a token that dies in flight
    }
}
