package com.dealradar.server

import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.WhatsAppRefreshRequest
import com.dealradar.data.remote.WhatsAppSendRequest
import com.dealradar.data.remote.WhatsAppTokens
import com.dealradar.data.remote.WhatsAppVerifyRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import java.security.SecureRandom
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val PHONE_A = "+923005550201"
private const val PHONE_B = "+923005550202"
private const val PHONE_C = "+923005550203"

private suspend fun HttpClient.waPost(path: String, body: String): HttpResponse = post(path) { contentType(ContentType.Application.Json); setBody(body) }
private suspend fun HttpClient.waSend(phone: String) = waPost("/v1/auth/whatsapp/send", AppJson.encodeToString(WhatsAppSendRequest(phone)))
private suspend fun HttpClient.waVerify(phone: String, code: String) = waPost("/v1/auth/whatsapp/verify", AppJson.encodeToString(WhatsAppVerifyRequest(phone, code)))
private suspend fun HttpClient.waRefresh(token: String) = waPost("/v1/auth/whatsapp/refresh", AppJson.encodeToString(WhatsAppRefreshRequest(token)))
private suspend fun HttpClient.waSession(idToken: String): HttpResponse = post("/v1/auth/session") { header(HttpHeaders.Authorization, "Bearer $idToken"); contentType(ContentType.Application.Json); setBody("{}") }

/**
 * The WhatsApp sign-in against Google's Firebase Authentication emulator: the real Admin SDK finds or creates the user and mints the
 * custom token, the emulator's real REST endpoints turn it into an ID token and a refresh token, and the real token verifier (the one
 * Main.kt uses) accepts the result. Only the WhatsApp message itself is faked, since no message can be sent from a test.
 * Skipped when the emulators aren't running.
 */
class WhatsAppEmulatorTests {

    @BeforeTest fun clean() { if (Emulators.available) Emulators.reset() }

    private class Wired(val h: Harness, val sender: CapturingSender, val auth: com.google.firebase.auth.FirebaseAuth, val db: com.google.cloud.firestore.Firestore, var nowMs: Long = 1_000_000_000_000L) {
        fun advance(seconds: Long) { nowMs += seconds * 1000 }
        val signIn = WhatsAppSignIn(
            WhatsAppCodes(sender, CodeLimits(), { nowMs }, SecureRandom()),
            AdminFirebaseAccounts(auth),
            IdentityToolkitExchange(JdkHttpPoster(), "fake-api-key", Emulators.authHost!!),
            h.users,
        )
        suspend fun code(client: HttpClient, phone: String): String { client.waSend(phone); return sender.lastCode(phone) }
        suspend fun signIn(client: HttpClient, phone: String): WhatsAppTokens {
            val r = client.waVerify(phone, code(client, phone))
            assertEquals(HttpStatusCode.OK, r.status, r.bodyAsText())
            advance(61)   // so the next code can be asked for
            return AppJson.decodeFromString(r.bodyAsText())
        }
    }

    private suspend fun ApplicationTestBuilder.wire(): Wired {
        val app = Emulators.app(); val db = Emulators.firestore(app); val auth = Emulators.auth(app)
        val h = Harness(FirestoreDocStore(db)).also { it.start(); it.verifier = FirebaseTokenVerifier(auth) }
        val w = Wired(h, CapturingSender(), auth, db)
        application { dealRadarModule(ServerDeps(h.persistent, h.verifier, h.users, FirebaseAccountEraser(auth, db), whatsApp = w.signIn)) }
        return w
    }

    @Test fun aWhatsAppCodeGivesARealFirebaseSessionThatTheServerAcceptsAndCreatesTheUser() = testApplication {
        Emulators.require()
        val w = wire()
        val t = w.signIn(client, PHONE_A)
        assertTrue(t.newAccount, "first time on this number")
        assertTrue(t.idToken.isNotBlank() && t.refreshToken.isNotBlank() && t.expiresInSeconds > 0)
        val uid = w.auth.getUserByPhoneNumber(PHONE_A).uid        // the Firebase user now exists, keyed by the number
        // the same /v1/auth/session every sign-in uses accepts it: this is the proof that the phone_number claim made it into the ID token
        val s = client.waSession(t.idToken)
        assertEquals(HttpStatusCode.OK, s.status, s.bodyAsText())
        assertEquals("consumer", AppJson.decodeFromString<Session>(s.bodyAsText()).role)
        assertEquals(uid, w.auth.verifyIdToken(t.idToken).uid)
        assertEquals(PHONE_A, w.auth.verifyIdToken(t.idToken).claims["phone_number"])
        w.h.stop()
    }

    @Test fun theSameNumberAgainIsAReturningUserOnTheSameAccount() = testApplication {
        Emulators.require()
        val w = wire()
        assertTrue(w.signIn(client, PHONE_A).newAccount)
        val uid = w.auth.getUserByPhoneNumber(PHONE_A).uid
        val again = w.signIn(client, PHONE_A)
        assertFalse(again.newAccount, "welcome back")
        assertEquals(uid, w.auth.getUserByPhoneNumber(PHONE_A).uid, "no second user was created")
        assertEquals(uid, w.auth.verifyIdToken(again.idToken).uid)
        w.h.stop()
    }

    @Test fun aPersonWhoSignedInBySmsIsRecognisedByWhatsAppAndTheOtherWayRound() = testApplication {
        Emulators.require()
        val w = wire()
        // SMS first (the device's Firebase sign-in), then WhatsApp
        val sms = EmulatorPhoneAuth(); sms.sendCode(PHONE_B); sms.confirmCode(sms.smsCodeFor(PHONE_B))
        val smsUid = w.auth.verifyIdToken(sms.idToken()!!).uid
        val viaWhatsApp = w.signIn(client, PHONE_B)
        assertFalse(viaWhatsApp.newAccount, "SMS had already made this person's account")
        assertEquals(smsUid, w.auth.verifyIdToken(viaWhatsApp.idToken).uid, "one person, one uid, whichever way they come in")

        // WhatsApp first, then SMS
        val first = w.signIn(client, PHONE_C)
        assertTrue(first.newAccount)
        val sms2 = EmulatorPhoneAuth(); sms2.sendCode(PHONE_C); sms2.confirmCode(sms2.smsCodeFor(PHONE_C))
        assertEquals(w.auth.verifyIdToken(first.idToken).uid, w.auth.verifyIdToken(sms2.idToken()!!).uid)
        w.h.stop()
    }

    @Test fun theRefreshTokenGetsANewIdTokenTheServerAccepts() = testApplication {
        Emulators.require()
        val w = wire()
        val t = w.signIn(client, PHONE_A)
        val r = client.waRefresh(t.refreshToken)
        assertEquals(HttpStatusCode.OK, r.status, r.bodyAsText())
        val next = AppJson.decodeFromString<WhatsAppTokens>(r.bodyAsText())
        assertTrue(next.idToken.isNotBlank() && next.refreshToken.isNotBlank())
        assertEquals(HttpStatusCode.OK, client.waSession(next.idToken).status)
        assertEquals(w.auth.verifyIdToken(t.idToken).uid, w.auth.verifyIdToken(next.idToken).uid)
        assertEquals(HttpStatusCode.Unauthorized, client.waRefresh("not-a-real-refresh-token").status, "Firebase refusing a refresh token comes back as 'sign in again'")
        w.h.stop()
    }

    @Test fun deletingTheAccountEndsTheWhatsAppSessionAndTheNumberCanJoinAsNewAgain() = testApplication {
        Emulators.require()
        val w = wire()
        val t = w.signIn(client, PHONE_A)
        val uid = w.auth.getUserByPhoneNumber(PHONE_A).uid
        val del = client.delete("/v1/me") { header(HttpHeaders.Authorization, "Bearer ${t.idToken}") }
        assertEquals(HttpStatusCode.OK, del.status, del.bodyAsText())
        assertTrue(runCatching { w.auth.getUser(uid) }.isFailure, "the Firebase user is gone")
        // the old refresh token must not bring the person back from the dead
        assertEquals(HttpStatusCode.Unauthorized, client.waRefresh(t.refreshToken).status, "a deleted user's refresh token is refused")
        // and signing in again starts a brand new account
        val back = w.signIn(client, PHONE_A)
        assertTrue(back.newAccount)
        assertNotEquals(uid, w.auth.getUserByPhoneNumber(PHONE_A).uid)
        w.h.stop()
    }

    @Test fun aTokenWithoutThePhoneClaimStillResolvesTheNumberFromTheFirebaseUser() = testApplication {
        Emulators.require()
        val w = wire()
        // A user who has no phone number when the token is issued, so the token cannot carry the claim; the number is added afterwards.
        val user = w.auth.createUser(com.google.firebase.auth.UserRecord.CreateRequest())
        val tokens = IdentityToolkitExchange(JdkHttpPoster(), "fake-api-key", Emulators.authHost!!).fromCustomToken(w.auth.createCustomToken(user.uid))
        w.auth.updateUser(com.google.firebase.auth.UserRecord.UpdateRequest(user.uid).setPhoneNumber(PHONE_A))
        kotlin.test.assertNull(w.auth.verifyIdToken(tokens.idToken).claims["phone_number"], "this token has no phone_number claim")

        assertEquals(PHONE_A, FirebaseTokenVerifier(w.auth).verify(tokens.idToken)?.phone, "the number comes from the Firebase user instead")
        val s = client.waSession(tokens.idToken)
        assertEquals(HttpStatusCode.OK, s.status, s.bodyAsText())
        assertEquals("consumer", AppJson.decodeFromString<Session>(s.bodyAsText()).role)

        // a user with no number anywhere is still not a phone sign-in
        val bare = w.auth.createUser(com.google.firebase.auth.UserRecord.CreateRequest())
        val bareToken = IdentityToolkitExchange(JdkHttpPoster(), "fake-api-key", Emulators.authHost!!).fromCustomToken(w.auth.createCustomToken(bare.uid)).idToken
        assertEquals(null, FirebaseTokenVerifier(w.auth).verify(bareToken)?.phone)
        w.h.stop()
    }

    @Test fun theNumberLookupIsRememberedForAFewMinutes() = kotlinx.coroutines.runBlocking<Unit> {
        Emulators.require()
        val app = Emulators.app(); val auth = Emulators.auth(app)
        val user = auth.createUser(com.google.firebase.auth.UserRecord.CreateRequest())
        val token = IdentityToolkitExchange(JdkHttpPoster(), "fake-api-key", Emulators.authHost!!).fromCustomToken(auth.createCustomToken(user.uid)).idToken
        auth.updateUser(com.google.firebase.auth.UserRecord.UpdateRequest(user.uid).setPhoneNumber(PHONE_B))
        var now = 1_000L
        val verifier = FirebaseTokenVerifier(auth) { now }
        assertEquals(PHONE_B, verifier.verify(token)?.phone)
        auth.updateUser(com.google.firebase.auth.UserRecord.UpdateRequest(user.uid).setPhoneNumber(PHONE_C))   // changes behind its back
        assertEquals(PHONE_B, verifier.verify(token)?.phone, "still the remembered number: no second lookup")
        now += 5 * 60 * 1000L + 1
        assertEquals(PHONE_C, verifier.verify(token)?.phone, "looked up afresh after the memory runs out")
    }
}
