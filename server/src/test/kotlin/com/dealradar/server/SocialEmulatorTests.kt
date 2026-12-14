package com.dealradar.server

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.KtorDealRadarApi
import com.google.firebase.auth.FirebaseAuthException
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Google and Apple sign-ins checked against the Firebase Auth emulator and the real Admin SDK: the emulator issues genuine ID tokens, with the
 * provider and email claims the server relies on. Runs only when the emulators are up (see EmulatorSupport.kt).
 */
class SocialEmulatorTests {
    @BeforeTest fun clean() { if (Emulators.available) Emulators.reset() }

    /** What the emulator does for "Continue with Google/Apple": it takes a made-up provider token (plain JSON) and returns a Firebase ID token. */
    private fun signInWithIdp(providerId: String, sub: String, email: String, emailVerified: Boolean): String {
        val providerToken = """{"sub":"$sub","email":"$email","email_verified":$emailVerified}"""
        val postBody = "id_token=" + URLEncoder.encode(providerToken, Charsets.UTF_8) + "&providerId=" + providerId
        val r = Emulators.send(
            "POST", "http://${Emulators.authHost}/identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=fake",
            """{"postBody":"$postBody","requestUri":"http://localhost","returnIdpCredential":true,"returnSecureToken":true}""",
        )
        assertEquals(200, r.statusCode(), r.body())
        return Json.parseToJsonElement(r.body()).jsonObject["idToken"]!!.jsonPrimitive.content
    }

    @Test fun aRealFirebaseTokenFromGoogleOrAppleNamesTheAccountByItsVerifiedEmail() = runBlocking {
        Emulators.require()
        val verifier = FirebaseTokenVerifier(Emulators.auth(Emulators.app()))

        val google = verifier.verify(signInWithIdp("google.com", "g-1", "Ana@Example.com", true))!!
        assertEquals("google.com", google.provider); assertTrue(google.emailVerified); assertNull(google.phone)
        assertEquals("ana@example.com", google.account)

        val apple = verifier.verify(signInWithIdp("apple.com", "a-1", "bilal@example.com", true))!!
        assertEquals("apple.com", apple.provider)
        assertEquals("bilal@example.com", apple.account)

        // an address the provider did not verify names nobody, even though the token itself is genuine
        val unverified = verifier.verify(signInWithIdp("google.com", "g-2", "mallory@example.com", false))!!
        assertNull(unverified.account, "provider=${unverified.provider} verified=${unverified.emailVerified}")
    }

    @Test fun aGoogleSignInIsAShopperAnAdminListedByEmailIsAnAdminAndDeletingItRemovesTheFirebaseUser() = testApplication {
        Emulators.require()
        val app = Emulators.app(); val db = Emulators.firestore(app); val auth = Emulators.auth(app)
        // a users/{email} document can make an email a merchant, just like a phone number
        db.collection("users").document("shop@example.com").set(mapOf("role" to "merchant", "merchantId" to "m_karahi")).get()
        val h = Harness().also { it.start(); it.verifier = FirebaseTokenVerifier(auth) }
        val users = ResolvedUsers(FirestoreUserDirectory(db), setOf("boss@example.com"), merchantExists = { true })
        application { dealRadarModule(ServerDeps(h.persistent, h.verifier, users, FirebaseAccountEraser(auth, db) { users.forget(it) })) }
        fun api(token: String) = KtorDealRadarApi(client, token = { token })

        assertEquals("consumer", api(signInWithIdp("google.com", "g-10", "ana@example.com", true)).createSession().role)
        assertEquals("merchant", api(signInWithIdp("google.com", "g-11", "Shop@Example.com", true)).createSession().role)
        val bossToken = signInWithIdp("google.com", "g-12", "boss@example.com", true)
        assertEquals("admin", api(bossToken).createSession().role)
        api(bossToken).adminQueue()
        // (the emulator refuses a second sign-in under an address it already holds, so the admin's own address is covered by the route tests with a fake verifier)
        assertEquals(401, assertFailsWith<ApiException.Http> { api(signInWithIdp("google.com", "g-13", "mallory@example.com", false)).createSession() }.status,
            "an address the provider did not verify is nobody, even though the token is genuine")

        // deleting a Google account removes its Firebase user and its users/ document
        val anaToken = signInWithIdp("google.com", "g-14", "ana2@example.com", true)
        val uid = h.verifier.verify(anaToken)!!.uid
        db.collection("users").document("ana2@example.com").set(mapOf("role" to "consumer")).get()
        api(anaToken).deleteMyAccount()
        assertFalse("users doc is gone", db.collection("users").document("ana2@example.com").get().get().exists())
        val gone = assertFailsWith<FirebaseAuthException> { auth.getUser(uid) }
        assertNotNull(gone.authErrorCode)
        h.stop()
    }

    private fun assertFalse(message: String, value: Boolean) = kotlin.test.assertFalse(value, message)
}
