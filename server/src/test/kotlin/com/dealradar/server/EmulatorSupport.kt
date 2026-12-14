package com.dealradar.server

import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.PhoneAuthException
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.firestore.Firestore
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.cloud.FirestoreClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assumptions
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Date
import java.util.UUID

/**
 * The Firebase Emulator Suite (Firestore + Authentication) is the closest thing to the real services that runs anywhere:
 * the Admin SDK talks to it exactly as it would to Google. These tests run only when the emulators are up:
 *
 *   firebase emulators:start --only auth,firestore --project demo-dealradar
 *   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099 ./gradlew :server:test
 */
object Emulators {
    const val PROJECT = "demo-dealradar"
    val firestoreHost: String? = System.getenv("FIRESTORE_EMULATOR_HOST")
    val authHost: String? = System.getenv("FIREBASE_AUTH_EMULATOR_HOST")
    val available get() = firestoreHost != null && authHost != null

    fun require() = Assumptions.assumeTrue(available, "Firebase emulators are not running; see EmulatorSupport.kt")

    private val http = HttpClient.newHttpClient()

    fun send(method: String, url: String, json: String? = null): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI(url)).method(method, if (json == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(json))
            .header("Content-Type", "application/json").build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** Empties both emulators so each test starts from nothing. */
    fun reset() {
        send("DELETE", "http://$firestoreHost/emulator/v1/projects/$PROJECT/databases/(default)/documents")
        send("DELETE", "http://$authHost/emulator/v1/projects/$PROJECT/accounts")
    }

    /** A Firebase app wired like Main.kt's, for [project]. Each call makes its own named app. */
    fun app(project: String = PROJECT): FirebaseApp = FirebaseApp.initializeApp(
        FirebaseOptions.builder().setProjectId(project).setCredentials(GoogleCredentials.create(AccessToken("emulator", Date(Long.MAX_VALUE)))).build(),
        "test-" + UUID.randomUUID(),
    )

    fun firestore(app: FirebaseApp): Firestore = FirestoreClient.getFirestore(app)
    fun auth(app: FirebaseApp): FirebaseAuth = FirebaseAuth.getInstance(app)
}

/**
 * Plays the part of the device: asks Firebase (the emulator) to text a code, and signs in with it. Firebase's emulator
 * keeps the "SMS" where a test can read it, which is how [smsCodeFor] stands in for the user reading their phone.
 */
class EmulatorPhoneAuth : PhoneAuth {
    private val base = "http://${Emulators.authHost}"
    private var sessionInfo: String? = null
    private var token: String? = null

    override suspend fun sendCode(phoneE164: String) = withContext(Dispatchers.IO) {
        val r = Emulators.send("POST", "$base/identitytoolkit.googleapis.com/v1/accounts:sendVerificationCode?key=fake", """{"phoneNumber":"$phoneE164","recaptchaToken":"x"}""")
        if (r.statusCode() != 200) throw PhoneAuthException(PhoneAuthException.Kind.InvalidPhone, r.body())
        sessionInfo = Json.parseToJsonElement(r.body()).jsonObject["sessionInfo"]!!.jsonPrimitive.content
        Unit
    }

    fun smsCodeFor(phoneE164: String): String {
        val codes = Json.parseToJsonElement(Emulators.send("GET", "$base/emulator/v1/projects/${Emulators.PROJECT}/verificationCodes").body()).jsonObject["verificationCodes"]!!.jsonArray
        return codes.map { it.jsonObject }.last { it["phoneNumber"]!!.jsonPrimitive.content == phoneE164 }["code"]!!.jsonPrimitive.content
    }

    override suspend fun confirmCode(code: String) = withContext(Dispatchers.IO) {
        val r = Emulators.send("POST", "$base/identitytoolkit.googleapis.com/v1/accounts:signInWithPhoneNumber?key=fake", """{"sessionInfo":"$sessionInfo","code":"$code"}""")
        if (r.statusCode() != 200) throw PhoneAuthException(PhoneAuthException.Kind.InvalidCode, r.body())
        token = Json.parseToJsonElement(r.body()).jsonObject["idToken"]!!.jsonPrimitive.content
        Unit
    }

    override suspend fun idToken(): String? = token
    override fun signOut() { token = null }
}

/** What the emulator does for "Continue with Google/Apple": it takes a made-up provider token (plain JSON) and returns a Firebase ID token. */
fun Emulators.signInWithIdp(providerId: String, sub: String, email: String, emailVerified: Boolean): String {
    val providerToken = """{"sub":"$sub","email":"$email","email_verified":$emailVerified}"""
    val postBody = "id_token=" + java.net.URLEncoder.encode(providerToken, Charsets.UTF_8) + "&providerId=" + providerId
    val r = send(
        "POST", "http://$authHost/identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=fake",
        """{"postBody":"$postBody","requestUri":"http://localhost","returnIdpCredential":true,"returnSecureToken":true}""",
    )
    check(r.statusCode() == 200) { r.body() }
    return Json.parseToJsonElement(r.body()).jsonObject["idToken"]!!.jsonPrimitive.content
}

fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
