package com.dealradar.server

import com.dealradar.data.direct.DirectBackend
import com.dealradar.data.direct.DirectConfig
import com.dealradar.data.direct.FirestoreRest
import com.dealradar.data.direct.FirestoreRestException
import com.dealradar.data.direct.RestDocStore
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.OfferDraftInput
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import java.io.File
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * "No server" mode against the real Firestore security rules (firebase/firestore.direct.rules), loaded into the Firestore emulator, and the
 * real Firebase Auth emulator for the sign-ins. Nothing here is faked: the app's own classes ([DirectBackend], [FirestoreRest]) talk to
 * Firestore over HTTP exactly as the app does, so these tests show what a shopper and an admin can and cannot do to the data.
 */
class DirectModeEmulatorTests {

    companion object {
        private const val OPEN = "rules_version = '2'; service cloud.firestore { match /databases/{d}/documents { match /{doc=**} { allow read, write: if true; } } }"
        private const val CLOSED = "rules_version = '2'; service cloud.firestore { match /databases/{d}/documents { match /{doc=**} { allow read, write: if false; } } }"
        private const val ADMIN_MAIL = "boss@example.com"
        private const val SHOPPER_MAIL = "shopper@example.com"

        @BeforeAll @JvmStatic fun rulesOn() { Emulators.require(); putRules(File("../firebase/firestore.direct.rules").readText()) }
        @AfterAll @JvmStatic fun rulesOff() { if (Emulators.available) putRules(OPEN) }   // the other emulator tests expect an open database

        private fun putRules(text: String) {
            val body = buildJsonObject { putJsonObject("rules") { putJsonArray("files") { add(buildJsonObject { put("name", "firestore.rules"); put("content", text) }) } } }.toString()
            val r = Emulators.send("PUT", "http://${Emulators.firestoreHost}/emulator/v1/projects/${Emulators.PROJECT}:securityRules", body)
            check(r.statusCode() == 200) { "could not load the rules: ${r.body()}" }
        }
    }

    private val cfg get() = DirectConfig(Emulators.PROJECT, emulatorHost = Emulators.firestoreHost)
    private val requests = java.util.concurrent.atomic.AtomicInteger()
    private val http = HttpClient(CIO).also { c -> c.sendPipeline.intercept(io.ktor.client.request.HttpSendPipeline.Before) { requests.incrementAndGet() } }
    private val rest get() = FirestoreRest(cfg, http)

    @BeforeEach fun clean() { Emulators.reset() }

    private fun token(email: String, verified: Boolean = true, provider: String = "google.com") =
        Emulators.signInWithIdp(provider, "sub-" + email.substringBefore('@'), email, verified)

    /** The emulator's rules bypass (the literal token "owner"): what the console and the Admin SDK are, so tests can set the stage. */
    private fun asOwnerPutUser(email: String, role: String) {
        val url = "http://${Emulators.firestoreHost}/v1/projects/${Emulators.PROJECT}/databases/(default)/documents/users/$email"
        val req = HttpRequest.newBuilder(URI(url)).header("Authorization", "Bearer owner").header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString("""{"fields":{"role":{"stringValue":"$role"}}}""")).build()
        val r = java.net.http.HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString())
        check(r.statusCode() == 200) { r.body() }
    }

    private fun seedCatalogue() = runBlocking {
        val docs = EngineDocs.encode(DemoSeeding.snapshot()).filterKeys { it.substringBefore('/') in RestDocStore.PUBLIC }
        for (chunk in docs.entries.chunked(400)) rest.commit(chunk.associate { it.key to it.value }, emptyList(), token = "owner")
        docs.size
    }

    private fun phone(token: () -> String? = { null }): Pair<DirectBackend, KtorDealRadarApi> {
        val b = DirectBackend(cfg, http, clock = { Clock.System.now() }, checkEveryMs = 0)
        return b to KtorDealRadarApi(b.httpClient(), token = { token() })
    }

    // ---- reading -------------------------------------------------------------------------------------------------

    @Test fun anyoneReadsTheCatalogueWithoutAnAccount() = runBlocking<Unit> {
        val n = seedCatalogue()
        val (backend, api) = phone()
        backend.start()
        assertTrue(backend.isLoaded)
        val offers = api.allLiveOffers()
        assertTrue(offers.isNotEmpty(), "the seeded offers are on a phone that never signed in ($n documents were seeded)")
        assertTrue(api.directory("lahore").merchants.size >= 10)
    }

    @Test fun nothingBreaksWhenTheDatabaseIsEmpty() = runBlocking<Unit> {
        val (backend, api) = phone()
        backend.start()
        assertTrue(backend.isLoaded, "an empty catalogue is a valid answer, not a failure")
        assertEquals(0, api.allLiveOffers().size)
    }

    // ---- the rules ----------------------------------------------------------------------------------------------

    @Test fun onlyAnAdminMayWriteTheCatalogueAndTheRulesNotTheAppEnforceIt() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val one = mapOf("merchants/m_x" to """{"id":"m_x"}""")
        val shopper = token(SHOPPER_MAIL)
        for ((who, t) in listOf("signed out" to null, "a shopper" to shopper, "an unverified email" to token("liar@example.com", verified = false))) {
            asOwnerPutUser("liar@example.com", "admin")   // even with an admin document, an unverified email is no admin
            val e = assertFailsWith<FirestoreRestException>("write as $who") { rest.commit(one, emptyList(), t) }
            assertEquals(403, e.status, who)
        }
        rest.commit(one, emptyList(), token(ADMIN_MAIL))
        assertEquals(listOf("merchants/m_x"), rest.list("merchants").map { it.path })
        // and only an admin may delete
        assertEquals(403, assertFailsWith<FirestoreRestException> { rest.commit(emptyMap(), listOf("merchants/m_x"), shopper) }.status)
        rest.commit(emptyMap(), listOf("merchants/m_x"), token(ADMIN_MAIL))
        assertEquals(0, rest.list("merchants").size)
    }

    @Test fun aPhoneSignInIsNotAnAdminEvenWithAnAdminDocument() = runBlocking<Unit> {
        // the rules need a verified Google/Apple email: a token from another provider (here the emulator's anonymous-like "password") is refused
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val other = token(ADMIN_MAIL, provider = "password")
        assertEquals(403, assertFailsWith<FirestoreRestException> { rest.commit(mapOf("merchants/m_y" to "{}"), emptyList(), other) }.status)
    }

    @Test fun adminOnlyCollectionsAreHiddenFromEveryoneElse() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val admin = token(ADMIN_MAIL)
        rest.commit(mapOf("merchantOwners/x6f" to "{}", "audit/au_1" to "{}"), emptyList(), admin)
        for (c in listOf("merchantOwners", "audit")) {
            assertEquals(403, assertFailsWith<FirestoreRestException>("$c, signed out") { rest.list(c) }.status)
            assertEquals(403, assertFailsWith<FirestoreRestException>("$c, shopper") { rest.list(c, token(SHOPPER_MAIL)) }.status)
            assertEquals(1, rest.list(c, admin).size, "$c, admin")
        }
        // the store a shopper's phone uses just leaves them out instead of failing
        val shopperStore = RestDocStore(rest, token = { token(SHOPPER_MAIL) })
        assertTrue(shopperStore.loadAll().keys.none { it.startsWith("merchantOwners/") || it.startsWith("audit/") })
        assertEquals(2, RestDocStore(rest, token = { admin }).loadAll().size)
    }

    @Test fun anAppCannotMakeItselfAnAdminOrStoreAnythingElse() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val admin = token(ADMIN_MAIL)
        val base = "http://${Emulators.firestoreHost}/v1/projects/${Emulators.PROJECT}/databases/(default)/documents"
        fun patch(path: String, body: String, t: String?): Int {
            val b = HttpRequest.newBuilder(URI("$base/$path")).header("Content-Type", "application/json").method("PATCH", HttpRequest.BodyPublishers.ofString(body))
            if (t != null) b.header("Authorization", "Bearer $t")
            return java.net.http.HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode()
        }
        val role = """{"fields":{"role":{"stringValue":"admin"}}}"""
        assertEquals(403, patch("users/${SHOPPER_MAIL}", role, token(SHOPPER_MAIL)), "a shopper gives herself the admin role")
        assertEquals(403, patch("users/${SHOPPER_MAIL}", role, admin), "not even an admin can create users from an app: that is for the console")
        assertEquals(403, patch("users/${SHOPPER_MAIL}", role, null))
        // an admin still may not store anything but the app's own shape, or anywhere else
        assertEquals(403, patch("merchants/m_z", """{"fields":{"json":{"stringValue":"{}"},"isAdmin":{"booleanValue":true}}}""", admin), "extra field")
        assertEquals(403, patch("merchants/m_z", """{"fields":{"json":{"integerValue":"5"}}}""", admin), "json must be text")
        assertEquals(403, patch("redemptions/r1", """{"fields":{"json":{"stringValue":"{}"}}}""", admin), "redemptions are never stored here")
        assertEquals(403, patch("campaigns/c1", """{"fields":{"json":{"stringValue":"{}"}}}""", admin), "neither are ad campaigns or the wallet")
        assertEquals(200, patch("merchants/m_z", """{"fields":{"json":{"stringValue":"{}"}}}""", admin), "the proper shape is accepted")
    }

    @Test fun aUsersDocumentIsReadableOnlyByItsOwner() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin"); asOwnerPutUser(SHOPPER_MAIL, "consumer")
        assertEquals("consumer", rest.get("users/$SHOPPER_MAIL", token(SHOPPER_MAIL))?.strings?.get("role"))
        assertEquals(403, assertFailsWith<FirestoreRestException> { rest.get("users/$ADMIN_MAIL", token(SHOPPER_MAIL)) }.status)
        assertEquals(403, assertFailsWith<FirestoreRestException> { rest.get("users/$ADMIN_MAIL", null) }.status)
    }

    // ---- the app's own flow --------------------------------------------------------------------------------------

    @Test fun anAdminPostsAnOfferOnOnePhoneAndAnotherPhoneSeesItAfterItChecks() = runBlocking<Unit> {
        seedCatalogue()
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val adminToken = token(ADMIN_MAIL)
        val (adminBackend, adminApi) = phone { adminToken }
        adminBackend.start()
        val session = adminApi.createSession()
        assertEquals("admin", session.role)

        val (otherBackend, shopperApi) = phone()      // a second phone, nobody signed in
        otherBackend.start()
        val before = shopperApi.allLiveOffers().map { it.id }.toSet()

        val merchant = adminApi.adminMerchants().first { it.branches.isNotEmpty() }
        val now = Clock.System.now()
        val posted = adminApi.adminPostOffer(merchant.merchant.id, OfferDraftInput(
            title = "Test post: free chai with any paratha", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Chai",
            conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = now - 1.hours, expiresAt = now + 9.days,
            branchIds = merchant.branches.map { it.id }.take(1),
        ))
        assertEquals("Active", posted.state.name, "an admin's post goes straight to live")
        assertTrue(posted.id in adminApi.allLiveOffers().map { it.id }, "the admin's own phone shows it at once")

        // it is in Firestore now, with the change marker moved
        assertTrue(rest.list("offers").any { it.path == "offers/${posted.id}" })
        assertNotNull(rest.get("meta/catalog"))

        // the other phone has not looked yet; when it does, it sees the post
        otherBackend.ensureFresh(force = true)
        val after = shopperApi.allLiveOffers().map { it.id }.toSet()
        assertTrue(posted.id in after && posted.id !in before, "the second phone shows the new offer")

        // pausing is saved too, and disappears from the other phone
        adminApi.adminSetOfferPaused(merchant.merchant.id, posted.id, true)
        otherBackend.ensureFresh(force = true)
        assertFalse(posted.id in shopperApi.allLiveOffers().map { it.id })
        // the activity log records who did it, and only an admin can read it
        assertTrue(adminApi.adminAudit(20).entries.any { it.action == "offer.post" })
    }

    @Test fun anAdminFillsAnEmptyDatabaseWithTheSampleDataOnceAndEveryPhoneThenSeesIt() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val shopperToken = token(SHOPPER_MAIL); val adminToken = token(ADMIN_MAIL)
        val (shopperBackend, shopperApi) = phone { shopperToken }
        shopperBackend.start()
        assertEquals(403, assertFailsWith<ApiException.Http> { shopperApi.adminLoadSampleData() }.status, "a shopper cannot")
        assertEquals(0, runBlocking { rest.list("offers").size }, "and nothing was written")

        val (adminBackend, adminApi) = phone { adminToken }
        adminBackend.start()
        val n = adminApi.adminLoadSampleData().documents
        assertTrue(n > 100, "$n documents")
        assertTrue(rest.list("offers").isNotEmpty() && rest.list("merchants").isNotEmpty() && rest.get("meta/catalog") != null)
        assertTrue(adminApi.allLiveOffers().isNotEmpty(), "the admin's own phone shows them at once")
        assertEquals(409, assertFailsWith<ApiException.Http> { adminApi.adminLoadSampleData() }.status, "never into a database that already has a catalogue")

        val (freshBackend, freshApi) = phone()          // a phone that has never signed in
        freshBackend.start()
        assertTrue(freshApi.allLiveOffers().isNotEmpty() && freshApi.directory("lahore").merchants.isNotEmpty(), "everybody sees the data")
    }

    @Test fun addWhatIsNewPutsBackOnlyWhatIsMissingThroughTheRealRulesAndLeavesTheRestAlone() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        asOwnerPutUser(SHOPPER_MAIL, "shopper")
        val (adminBackend, adminApi) = phone { token(ADMIN_MAIL) }
        adminBackend.start()
        adminApi.adminLoadSampleData()
        val removed = listOf("merchants/m_web_pfchangs", "merchants/m_web_aylanto", "merchants/m_web_spicebazaar",
            "offers/o_bank_pfchangs_signature", "offers/o_bank_pfchangs_credit", "offers/o_bank_aylanto_platinum",
            "offers/o_bank_aylanto_signature", "offers/o_bank_spicebazaar")
        removed.forEach { assertNotNull(rest.get(it), "$it is in the full sample") }
        val mine = "merchants/m_web_jade"                               // the owner of the database edits one document by hand
        val edited = rest.get(mine)!!.json!!.replace("Jade Café", "Jade Café (edited by hand)")
        rest.commit(mapOf(mine to edited), removed, token = "owner")      // and an older database never had the eight new ones
        removed.forEach { assertNull(rest.get(it), "$it is gone, as in an older database") }

        val (shopperBackend, shopperApi) = phone { token(SHOPPER_MAIL) }
        shopperBackend.start()
        assertEquals(403, assertFailsWith<ApiException.Http> { shopperApi.adminLoadSampleData(onlyMissing = true) }.status, "a shopper cannot")
        removed.forEach { assertNull(rest.get(it), "and nothing was written for a shopper") }

        assertEquals(removed.size, adminApi.adminLoadSampleData(onlyMissing = true).documents, "the admin gets back exactly the missing ones")
        removed.forEach { assertNotNull(rest.get(it), "$it is back") }
        assertEquals(edited, rest.get(mine)!!.json, "the document that was already there is untouched")
        assertEquals(0, adminApi.adminLoadSampleData(onlyMissing = true).documents, "a second tap finds nothing to add")

        val (freshBackend, freshApi) = phone()                           // a phone that has never signed in
        freshBackend.start()
        assertTrue(freshApi.directory("lahore").merchants.any { it.name.startsWith("Spice Bazaar") }, "every phone sees the new restaurant")
    }

    @Test fun refreshRewritesTheSampleThroughTheRealRulesAndLeavesAnAdminsOwnDocumentsAlone() = runBlocking<Unit> {
        asOwnerPutUser(ADMIN_MAIL, "admin")
        asOwnerPutUser(SHOPPER_MAIL, "shopper")
        val (adminBackend, adminApi) = phone { token(ADMIN_MAIL) }
        adminBackend.start()
        adminApi.adminLoadSampleData()
        val mine = "merchants/m_web_jade"
        val ownDoc = "offers/o_my_own_post"                              // an admin's own document, under an id the sample does not use
        val ownJson = rest.get("offers/o_bank_barbq")!!.json!!.replace("o_bank_barbq", "o_my_own_post")
        val gone = "offers/o_bank_asianwok"
        rest.commit(mapOf(mine to rest.get(mine)!!.json!!.replace("Jade Café", "Jade Café (edited by hand)"), ownDoc to ownJson), listOf(gone), token = "owner")
        assertNull(rest.get(gone))

        val (shopperBackend, shopperApi) = phone { token(SHOPPER_MAIL) }
        shopperBackend.start()
        assertEquals(403, assertFailsWith<ApiException.Http> { shopperApi.adminLoadSampleData(refresh = true) }.status, "a shopper cannot")
        assertNull(rest.get(gone), "and nothing was written for a shopper")

        assertTrue(adminApi.adminLoadSampleData(refresh = true).documents >= 2, "the admin's refresh writes at least the edited and the deleted document")
        assertNotNull(rest.get(gone), "the deleted sample document is back")
        assertTrue("edited by hand" !in rest.get(mine)!!.json!! && "Jade Café" in rest.get(mine)!!.json!!, "the hand edit was overwritten")
        assertEquals(ownJson, rest.get(ownDoc)!!.json, "the admin's own document is untouched")
    }

    @Test fun aRestartedPhoneReadsOnlyTheMarkerWhileNothingHasChanged() = runBlocking<Unit> {
        seedCatalogue()
        rest.commit(mapOf(RestDocStore.META to "{}"), emptyList(), token = "owner")
        val copy = object : com.dealradar.data.direct.DirectCache {
            var kept: com.dealradar.data.direct.DirectCache.Cached? = null
            override suspend fun load() = kept
            override suspend fun save(stamp: String, docs: Map<String, String>) { kept = com.dealradar.data.direct.DirectCache.Cached(stamp, docs.toMap()) }
        }
        val first = DirectBackend(cfg, http, clock = { Clock.System.now() }, checkEveryMs = 0, cache = copy)
        first.start()
        val firstReads = requests.get()
        assertTrue(firstReads > 6, "the first start reads every collection ($firstReads requests)")
        val before = requests.get()
        val second = DirectBackend(cfg, http, clock = { Clock.System.now() }, checkEveryMs = 0, cache = copy)
        second.start()
        assertEquals(1, requests.get() - before, "a restart reads just the marker")
        assertTrue(KtorDealRadarApi(second.httpClient(), token = { null }).allLiveOffers().isNotEmpty(), "and still shows the whole catalogue")
    }

    @Test fun theMarkerStopsPhonesFromReloadingEverythingWhenNothingChanged() = runBlocking<Unit> {
        seedCatalogue()
        val (backend, _) = phone()
        backend.start()
        val made = countingRequests { backend.ensureFresh(force = true) }
        assertEquals(1, made, "one read of the marker, and no reload, when nothing moved")
    }

    @Test fun aShopperCannotChangeTheCatalogueEvenThroughTheAppsOwnRoutes() = runBlocking<Unit> {
        seedCatalogue()
        asOwnerPutUser(SHOPPER_MAIL, "consumer")
        val t = token(SHOPPER_MAIL)
        val (backend, api) = phone { t }
        backend.start()
        assertEquals("consumer", api.createSession().role)
        val e = assertFailsWith<ApiException.Http> { api.adminCreateMerchant(newMerchant()) }
        assertEquals(403, e.status)
        assertEquals(0, rest.list("audit", token("x@example.com").also { asOwnerPutUser("x@example.com", "admin") }).size, "and nothing was written")
    }

    @Test fun aMerchantAccountReadsButCannotWriteInThisMode() = runBlocking<Unit> {
        seedCatalogue()
        asOwnerPutUser("owner@example.com", "merchant")
        val t = token("owner@example.com")
        val (backend, api) = phone { t }
        backend.start()
        assertEquals("merchant", api.createSession().role)
        // a merchant's own save is refused by the engine (no merchant is attached to the account) or by the rules: either way nothing is stored
        assertFailsWith<ApiException.Http> { api.saveDraft(OfferDraftInput(title = "x", startsAt = Clock.System.now(), expiresAt = Clock.System.now() + 3.days)) }
        assertEquals(0, rest.list("audit", token("y@example.com").also { asOwnerPutUser("y@example.com", "admin") }).size)
    }

    @Test fun aDottedGmailAddressIsRecognisedAsAnAdminThroughTheRealRules() = runBlocking<Unit> {
        seedCatalogue()
        val mail = "first.last@gmail.com"                       // the shape of a real Gmail address: dots, and an @ in the document id
        asOwnerPutUser(mail, "admin")
        val t = token(mail)
        val (backend, api) = phone { t }
        backend.start()
        assertEquals("admin", api.createSession().role)
        assertEquals("admin", rest.get("users/$mail", t)?.strings?.get("role"), "the owner may read their own users document")
    }

    @Test fun withNoRulesPublishedSigningInSaysSoInsteadOfShowingConsumer() = runBlocking<Unit> {
        seedCatalogue()
        asOwnerPutUser(ADMIN_MAIL, "admin")
        val t = token(ADMIN_MAIL)
        val (backend, api) = phone { t }
        backend.start()
        putRules(CLOSED)                                         // a new Firestore database starts like this: everything refused
        try {
            val e = assertFailsWith<ApiException.Http> { api.createSession() }
            assertEquals(503, e.status); assertEquals("role_unavailable", e.error.code)
            assertTrue("security rules" in e.error.message, e.error.message)
        } finally { putRules(File("../firebase/firestore.direct.rules").readText()) }
        assertEquals("admin", api.createSession().role, "and once the rules are published the same sign-in is an admin")
    }

    @Test fun theLoadedRoleFollowsTheUsersDocumentAtEachSignIn() = runBlocking<Unit> {
        seedCatalogue()
        val t = token(ADMIN_MAIL)
        val (_, api) = phone { t }
        assertEquals("consumer", api.createSession().role, "no users document: a plain shopper")
        asOwnerPutUser(ADMIN_MAIL, "admin")
        assertEquals("admin", api.createSession().role, "once you are given the role, signing in shows it at once")
        asOwnerPutUser(ADMIN_MAIL, "consumer")
        assertEquals("consumer", api.createSession().role, "and taking it away works the same way")
        // tokens that are not a verified Google or Apple account are no account at all
        val unverified = token("u@example.com", verified = false)
        val e = assertFailsWith<ApiException.Http> { phone { unverified }.second.createSession() }
        assertEquals(401, e.status)
    }

    /** How many HTTP requests the phone made to Firestore while [block] ran: a marker read is one, a full reload is one per collection or more. */
    private suspend fun countingRequests(block: suspend () -> Unit): Int {
        val before = requests.get()
        block()
        return requests.get() - before
    }
}
