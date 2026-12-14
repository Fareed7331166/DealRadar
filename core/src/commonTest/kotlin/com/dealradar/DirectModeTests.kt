package com.dealradar

import com.dealradar.data.direct.DirectBackend
import com.dealradar.data.direct.DirectCache
import com.dealradar.data.direct.NoDirectCache
import com.dealradar.data.direct.DirectConfig
import com.dealradar.data.direct.FirebaseClaims
import com.dealradar.data.direct.FirestoreRest
import com.dealradar.data.direct.FirestoreRestException
import com.dealradar.data.direct.RestDocStore
import com.dealradar.data.direct.percentDecode
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SampleDataResult
import com.dealradar.data.remote.SeedData
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

private val T0 = Instant.parse("2026-12-10T09:00:00Z")
private const val PROJECT = "demo-test"

/** A Firebase ID token as the app would hold one. Only the payload matters to [FirebaseClaims]; the signature is checked by Firestore, not here. */
@OptIn(ExperimentalEncodingApi::class)
private fun token(
    email: String? = "you@example.com", provider: String = "google.com", verified: Boolean = true,
    aud: String = PROJECT, iss: String = "https://securetoken.google.com/$aud",
): String {
    fun b64(s: String) = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(s.encodeToByteArray())
    val payload = buildJsonObject {
        put("aud", aud); put("iss", iss); put("email_verified", verified); email?.let { put("email", it) }; put("exp", 4_102_444_800L)
        putJsonObject("firebase") { put("sign_in_provider", provider) }
    }
    return b64("""{"alg":"none","typ":"JWT"}""") + "." + b64(payload.toString()) + ".signature"
}

/**
 * Firestore's REST API, as far as the app uses it, in memory. [failWith] makes every request fail (0 = no network at all), [denyList] makes
 * listing a collection answer 403 as the security rules do, and [writeToken] makes a commit succeed only with that bearer token.
 */
private class FakeFirestore {
    val docs = LinkedHashMap<String, Map<String, String>>()   // "collection/id" -> top-level string fields
    private val times = HashMap<String, String>()
    private var clock = 0
    var failWith: Int? = null
    var writeToken: String? = null
    val denyList = HashSet<String>()
    /** Collections whose single documents may not be read (security rules that say no), as opposed to [denyList], which refuses listing. */
    val denyGet = HashSet<String>()
    var pageSize: Int? = null
    var commits = 0
    val requests = ArrayList<String>()
    val seen = ArrayList<io.ktor.client.request.HttpRequestData>()

    fun put(path: String, vararg fields: Pair<String, String>) { docs[path] = fields.toMap(); times[path] = "2026-12-10T09:00:00.${(++clock).toString().padStart(6, '0')}Z" }

    private fun docJson(path: String) = buildJsonObject {
        put("name", "projects/$PROJECT/databases/(default)/documents/$path")
        putJsonObject("fields") { for ((k, v) in docs.getValue(path)) putJsonObject(k) { put("stringValue", v) } }
        put("updateTime", times.getValue(path))
    }

    private fun MockRequestHandleScope.fail(code: Int, message: String) =
        respond(buildJsonObject { putJsonObject("error") { put("code", code); put("message", message) } }.toString(), HttpStatusCode.fromValue(code), headersOf(HttpHeaders.ContentType, "application/json"))

    val http = HttpClient(MockEngine { req ->
        val rel = req.url.encodedPath.substringAfter("/documents", "")
        requests += "${req.method.value} $rel"; seen += req
        val auth = req.headers[HttpHeaders.Authorization]
        when (val f = failWith) {
            0 -> throw Exception("offline")
            404 -> return@MockEngine fail(404, "The database (default) does not exist for project $PROJECT. Please create it.")
            null -> {}
            else -> return@MockEngine fail(f, "refused")
        }
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when {
            req.method.value == "POST" && rel == ":commit" -> {
                if (writeToken != null && auth != "Bearer $writeToken") return@MockEngine fail(403, "Missing or insufficient permissions.")
                commits++
                for (w in Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject["writes"]!!.jsonArray) {
                    val o = w.jsonObject
                    o["update"]?.jsonObject?.let { u ->
                        val path = u["name"]!!.jsonPrimitive.content.substringAfter("/documents/")
                        put(path, "json" to u["fields"]!!.jsonObject["json"]!!.jsonObject["stringValue"]!!.jsonPrimitive.content)
                    }
                    o["delete"]?.let { d -> val path = d.jsonPrimitive.content.substringAfter("/documents/"); docs.remove(path); times.remove(path) }
                }
                respond("{}", HttpStatusCode.OK, json)
            }
            req.method.value == "GET" && rel.removePrefix("/").count { it == '/' } == 0 -> {          // list a collection
                val c = rel.removePrefix("/")
                if (c in denyList) return@MockEngine fail(403, "Missing or insufficient permissions.")
                val all = docs.keys.filter { it.substringBefore('/') == c }
                val from = req.url.parameters["pageToken"]?.toInt() ?: 0
                val take = pageSize ?: all.size.coerceAtLeast(1)
                val page = all.drop(from).take(take)
                respond(buildJsonObject {
                    if (page.isNotEmpty()) put("documents", buildJsonArray { page.forEach { add(docJson(it)) } })
                    if (from + take < all.size) put("nextPageToken", (from + take).toString())
                }.toString(), HttpStatusCode.OK, json)
            }
            req.method.value == "GET" -> {                                                              // one document
                val path = rel.removePrefix("/").split('/').joinToString("/") { percentDecode(it) }
                if (path.substringBefore('/') in denyGet) return@MockEngine fail(403, "Missing or insufficient permissions.")
                if (path in docs) respond(docJson(path).toString(), HttpStatusCode.OK, json)
                else fail(404, "Document \"projects/$PROJECT/databases/(default)/documents/$path\" not found.")
            }
            else -> fail(400, "unexpected ${req.method.value} $rel")
        }
    })

    fun rest(config: DirectConfig = DirectConfig(PROJECT)) = FirestoreRest(config, http)

    /** The sample catalogue, as the documents the server and the app write. */
    fun fillWithSample() {
        val snap = BackendEngine({ T0 }, SeedData.build(T0), EngineConfig.Production, idGen = { "${it}_x" }).snapshot()
        for ((path, json) in EngineDocs.encode(snap)) if (path.substringBefore('/') in RestDocStore.PUBLIC) put(path, "json" to json)
        put(RestDocStore.META, "json" to "{}")
    }
}

class FirebaseClaimsTests {
    @Test fun aVerifiedGoogleOrAppleTokenIsReadAndTheEmailIsNormalised() {
        val g = assertNotNull(FirebaseClaims.parse(token("You@Example.com"), PROJECT))
        assertEquals("you@example.com", g.email); assertTrue(g.isSocial); assertEquals(4_102_444_800L, g.expiresAtSeconds)
        assertTrue(assertNotNull(FirebaseClaims.parse(token(provider = "apple.com"), PROJECT)).isSocial)
    }

    @Test fun otherSignInMethodsAreNotSocial() {
        for (p in listOf("phone", "password", "anonymous", "")) assertFalse(assertNotNull(FirebaseClaims.parse(token(provider = p), PROJECT)).isSocial, p)
    }

    @Test fun aTokenForAnotherProjectOrWithAnUnverifiedOrMissingEmailIsRefused() {
        assertNull(FirebaseClaims.parse(token(aud = "other-project"), PROJECT), "another project")
        assertNull(FirebaseClaims.parse(token(iss = "https://evil.example/$PROJECT"), PROJECT), "another issuer")
        assertNull(FirebaseClaims.parse(token(verified = false), PROJECT), "email not verified")
        assertNull(FirebaseClaims.parse(token(email = null), PROJECT), "no email")
        assertNull(FirebaseClaims.parse(token(email = "  "), PROJECT), "blank email")
    }

    @Test fun garbageIsRefusedNotThrown() {
        for (t in listOf("", "abc", "a.b.c", "x.!!!.y", "a..c", "a.e30.c")) assertNull(FirebaseClaims.parse(t, PROJECT), t)
    }

    @Test fun percentDecodingHandlesEmailsAndUtf8() {
        assertEquals("you@example.com", percentDecode("you%40example.com"))
        assertEquals("café", percentDecode("caf%C3%A9"))
        assertEquals("100%", percentDecode("100%")); assertEquals("a%zzb", percentDecode("a%zzb")); assertEquals("plain", percentDecode("plain"))
    }
}

class RestDocStoreTests {
    private val adminToken = token("admin@example.com")

    @Test fun anyoneReadsTheCatalogueWithoutAToken() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample()
        val docs = RestDocStore(fs.rest(), token = { null }).loadAll()
        assertTrue(docs.keys.any { it.startsWith("offers/") } && docs.keys.any { it.startsWith("products/") })
        assertTrue(docs.keys.none { it.startsWith("owners/") || it.startsWith("audit/") || it.startsWith("meta/") })
    }

    @Test fun adminOnlyCollectionsAreReadOnlyForAnAdminAndRefusalsAreTolerated() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample()
        fs.put("${EngineDocs.AUDIT}/a1", "json" to "{}")
        assertTrue(RestDocStore(fs.rest(), token = { adminToken }, adminData = { true }).loadAll().keys.any { it.startsWith("${EngineDocs.AUDIT}/") })
        val before = fs.requests.size
        assertTrue(RestDocStore(fs.rest(), token = { adminToken }, adminData = { false }).loadAll().keys.none { it.startsWith("${EngineDocs.AUDIT}/") })
        assertTrue(fs.requests.drop(before).none { it.contains(EngineDocs.AUDIT) || it.contains(EngineDocs.OWNERS) }, "a shopper's phone never asks for them")
        fs.denyList += listOf(EngineDocs.AUDIT, EngineDocs.OWNERS)
        assertTrue(RestDocStore(fs.rest(), token = { adminToken }).loadAll().isNotEmpty(), "a 403 on admin-only data is not an error")
    }

    @Test fun pagesAreFollowed() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample(); fs.pageSize = 2
        val all = RestDocStore(fs.rest(), token = { null }).loadAll()
        assertEquals(fs.docs.keys.filter { it.substringBefore('/') in RestDocStore.PUBLIC }.toSet(), all.keys)
    }

    @Test fun thingsThatAreNeverStoredHereAreIgnoredAndNeedNoToken() = runTest {
        val fs = FakeFirestore()
        RestDocStore(fs.rest(), token = { null }).commit(mapOf("redemptions/r1" to "{}", "ledger/l1" to "{}", "campaigns/c1" to "{}"), listOf("adDays/d1"), atomic = true)
        assertEquals(0, fs.commits); assertTrue(fs.requests.isEmpty(), "nothing was sent")
    }

    @Test fun aWriteNeedsASignedInPersonAndTheRulesDecideTheRest() = runTest {
        val fs = FakeFirestore(); fs.writeToken = adminToken
        val e1 = assertFailsWith<BackendError> { RestDocStore(fs.rest(), token = { null }).commit(mapOf("offers/o1" to "{}"), emptyList(), true) }
        assertEquals(401, e1.status)
        val e2 = assertFailsWith<BackendError> { RestDocStore(fs.rest(), token = { token("shopper@example.com") }).commit(mapOf("offers/o1" to "{}"), emptyList(), true) }
        assertEquals(403, e2.status); assertEquals("forbidden", e2.code); assertTrue("admin" in e2.message!!)
        assertTrue(fs.docs.isEmpty(), "nothing was written")
        RestDocStore(fs.rest(), token = { adminToken }).commit(mapOf("offers/o1" to "{}"), emptyList(), true)
        assertTrue("offers/o1" in fs.docs && RestDocStore.META in fs.docs, "the change and the freshness marker are written together")
        RestDocStore(fs.rest(), token = { adminToken }).commit(emptyMap(), listOf("offers/o1"), true)
        assertFalse("offers/o1" in fs.docs)
    }

    @Test fun noConnectionAndOtherFailuresAreFriendlyErrors() = runTest {
        val fs = FakeFirestore(); val store = RestDocStore(fs.rest(), token = { adminToken })
        fs.failWith = 0
        assertEquals(503, assertFailsWith<BackendError> { store.commit(mapOf("offers/o1" to "{}"), emptyList(), true) }.status)
        fs.failWith = 500
        assertEquals("storage_unavailable", assertFailsWith<BackendError> { store.commit(mapOf("offers/o1" to "{}"), emptyList(), true) }.code)
        assertEquals(0, assertFailsWith<FirestoreRestException> { fs.also { it.failWith = 0 }.rest().list("offers") }.status)
    }

    @Test fun bigWritesAreSplitIntoCommitsAndEveryCommitCarriesTheMarker() = runTest {
        val fs = FakeFirestore(); val store = RestDocStore(fs.rest(), token = { adminToken })
        store.commit((1..1000).associate { "offers/o$it" to "{}" }, emptyList(), atomic = false)
        assertEquals(3, fs.commits); assertEquals(1000 + 1, fs.docs.size)
        assertFailsWith<IllegalArgumentException> { store.commit((1..1000).associate { "offers/x$it" to "{}" }, emptyList(), atomic = true) }
    }

    @Test fun theApiKeyAndTheAppsIdentityTravelWithEveryRequest() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample()
        val rest = fs.rest(DirectConfig(PROJECT, apiKey = "web-key", headers = mapOf("X-Android-Package" to "com.example.app", "X-Android-Cert" to "AB12")))
        rest.list("offers"); rest.get("meta/catalog"); rest.commit(mapOf("offers/o1" to "{}"), emptyList(), "t")
        assertEquals(3, fs.seen.size)
        for (r in fs.seen) {
            assertEquals("web-key", r.url.parameters["key"], "${r.method.value} ${r.url.encodedPath}")
            assertEquals("com.example.app", r.headers["X-Android-Package"]); assertEquals("AB12", r.headers["X-Android-Cert"])
        }
        val plain = FakeFirestore().also { it.fillWithSample() }; plain.rest().list("offers")
        assertNull(plain.seen.single().url.parameters["key"], "no key configured, none sent")
    }

    @Test fun aMissingDatabaseIsAnErrorButAMissingDocumentIsNot() = runTest {
        val fs = FakeFirestore(); val rest = fs.rest()
        assertNull(rest.get("meta/catalog"), "no such document")
        assertEquals(emptyList(), rest.list("offers").map { it.path }, "a collection nobody wrote to is empty")
        fs.failWith = 404
        assertEquals(404, assertFailsWith<FirestoreRestException> { rest.get("meta/catalog") }.status)
        assertEquals(404, assertFailsWith<FirestoreRestException> { rest.list("offers") }.status)
    }
}

/** The phone's own copy of the catalogue, in memory. */
private class FakeCache : DirectCache {
    var kept: DirectCache.Cached? = null
    var saves = 0
    override suspend fun load() = kept
    override suspend fun save(stamp: String, docs: Map<String, String>) { kept = DirectCache.Cached(stamp, docs.toMap()); saves++ }
}

class DirectBackendTests {
    private val adminEmail = "admin@example.com"
    private val shopperToken = token("shopper@example.com")
    private val adminToken = token(adminEmail)
    private var ms = 1_000_000L

    private suspend fun backend(fs: FakeFirestore, every: Long = 30_000, cache: DirectCache = NoDirectCache) =
        DirectBackend(DirectConfig(PROJECT), fs.http, clock = { T0 }, checkEveryMs = every, nowMs = { ms }, cache = cache).also { it.start() }

    private fun draft(branch: String, title: String = "Free dessert with any meal") = OfferDraftInput(
        title = title, category = Category.Food, kind = DiscountKind.Free, freeItem = "Dessert",
        conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = T0, expiresAt = T0 + 10.days, branchIds = listOf(branch),
    )

    private suspend fun DirectBackend.call(method: String, path: String, bearer: String?, body: String = "") =
        handle(method, path.split('/'), emptyMap(), body, bearer)

    private fun adminFirestore(): FakeFirestore = FakeFirestore().also {
        it.fillWithSample(); it.put("users/$adminEmail", "role" to "admin"); it.writeToken = adminToken
    }

    @Test fun anUnreadableDatabaseAnswersWithAnErrorInsteadOfAnEmptyCatalogue() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample(); fs.failWith = 0
        val b = backend(fs)
        for ((status, word) in listOf(0 to "internet", 403 to "security rules", 404 to "Create")) {
            fs.failWith = status
            b.ensureFresh(force = true)
            val r = b.call("GET", "feed", null)
            assertEquals(503, r.status, "status $status"); assertTrue(word in r.body!!, "status $status says '$word': ${r.body}")
            assertFalse(b.isLoaded)
        }
        fs.failWith = null
        val ok = b.call("GET", "feed", null)
        assertEquals(200, ok.status); assertTrue(b.isLoaded); assertTrue("\"offers\"" in ok.body!!)
    }

    @Test fun aShopperReadsTheCatalogueAndCannotChangeIt() = runTest {
        val fs = adminFirestore(); val b = backend(fs)
        assertEquals(200, b.call("GET", "feed", null).status)
        assertEquals(200, b.call("GET", "feed", shopperToken).status)
        val merchant = b.engine.adminMerchants(Principal(Principal.Role.Admin, adminEmail)).first { it.branches.isNotEmpty() }
        val path = "admin/merchants/${merchant.merchant.id}/offers"
        val body = AppJson.encodeToString(OfferDraftInput.serializer(), draft(merchant.branches.first().id))
        assertEquals(401, b.call("POST", path, null, body).status, "signed out")
        assertEquals(403, b.call("POST", path, shopperToken, body).status, "a shopper")
        assertEquals(401, b.call("POST", path, token("shopper@example.com", provider = "phone"), body).status, "a phone sign-in is not an account here at all")
        assertEquals(0, fs.commits, "nothing reached Firestore")
    }

    @Test fun anAdminPostsAnOfferAndAnotherPhoneSeesItAfterItChecks() = runTest {
        val fs = adminFirestore()
        val adminPhone = backend(fs); val otherPhone = backend(fs)
        adminPhone.call("GET", "feed", adminToken)                         // the admin's phone also loads the admin-only data
        val merchant = adminPhone.engine.adminMerchants(Principal(Principal.Role.Admin, adminEmail)).first { it.branches.isNotEmpty() }
        val posted = adminPhone.call("POST", "admin/merchants/${merchant.merchant.id}/offers", adminToken, AppJson.encodeToString(OfferDraftInput.serializer(), draft(merchant.branches.first().id, "Brand new offer")))
        assertEquals(200, posted.status, posted.body)
        assertTrue(fs.docs.keys.any { it.startsWith("offers/") && "Brand new offer" in fs.docs.getValue(it).getValue("json") }, "it is in Firestore")
        val search = AppJson.encodeToString(SearchRequest.serializer(), SearchRequest("Brand new offer"))
        assertFalse("Brand new offer" in otherPhone.call("POST", "search", null, search).body!!, "the other phone has not looked again yet")
        ms += 31_000                                                       // 30 seconds later, the next request checks the marker
        assertTrue("Brand new offer" in otherPhone.call("POST", "search", null, search).body!!, "now it shows")
        val reads = fs.requests.size
        ms += 31_000; otherPhone.call("GET", "feed", null)
        assertEquals(listOf("GET /meta/catalog"), fs.requests.drop(reads), "an unchanged catalogue costs one read, not a reload")
    }

    // ---- the phone's own copy: the free plan allows 50,000 reads a day, and a restart must not read every document ----------------------

    @Test fun aRestartCostsOneReadWhileNothingHasChanged() = runTest {
        val fs = adminFirestore(); val cache = FakeCache()
        backend(fs, cache = cache)                                   // first run: reads everything and keeps a copy
        assertEquals(1, cache.saves); assertNotNull(cache.kept)
        val reads = fs.requests.size
        val again = backend(fs, cache = cache)                       // the app is started again
        assertEquals(listOf("GET /meta/catalog"), fs.requests.drop(reads), "one read, not one per document")
        assertEquals(1, cache.saves, "and the copy is not rewritten")
        val feed = again.call("GET", "feed", null)
        assertEquals(200, feed.status); assertTrue("\"offers\"" in feed.body!! && feed.body!!.length > 1000, "the data is all there")
    }

    @Test fun aChangedCatalogueIsReadAgainAndTheCopyIsRefreshed() = runTest {
        val fs = adminFirestore(); val cache = FakeCache()
        backend(fs, cache = cache)
        val oldStamp = cache.kept!!.stamp
        val src = fs.docs.keys.first { it.startsWith("offers/") }                                  // somebody else added an offer
        fs.put("offers/o_late", "json" to fs.docs.getValue(src).getValue("json").replace("\"id\":\"${src.removePrefix("offers/")}\"", "\"id\":\"o_late\""))
        fs.put(RestDocStore.META, "json" to "{}")
        val reads = fs.requests.size
        backend(fs, cache = cache)
        assertTrue(fs.requests.drop(reads).any { it == "GET /offers" }, "the marker moved, so the documents are read again")
        assertTrue(cache.kept!!.stamp != oldStamp && "offers/o_late" in cache.kept!!.docs)
    }

    @Test fun startingWithoutAConnectionShowsTheLastCopyAndCatchesUpLater() = runTest {
        val fs = adminFirestore(); val cache = FakeCache()
        backend(fs, cache = cache)
        fs.failWith = 0
        val offline = backend(fs, cache = cache)
        assertTrue(offline.isLoaded, "the copy from last time is used")
        assertEquals(200, offline.call("GET", "feed", null).status)
        fs.failWith = null
        ms += 31_000
        val reads = fs.requests.size
        assertEquals(200, offline.call("GET", "feed", null).status)
        assertEquals(listOf("GET /meta/catalog"), fs.requests.drop(reads), "back online: one read, because the marker still matches the copy")
        // with no copy at all, an offline start is an error, not an empty catalogue (see the test above)
        fs.failWith = 0
        assertFalse(backend(fs, cache = FakeCache()).isLoaded)
    }

    @Test fun onlyThePublicCatalogueIsKeptOnThePhone() = runTest {
        val fs = adminFirestore(); val cache = FakeCache()
        fs.put("audit/a1", "json" to AppJson.encodeToString(AuditEntry.serializer(), AuditEntry("a1", 1, T0, adminEmail, "merchant.create", "merchant:m_x", "Added a merchant.")))
        val b = backend(fs, cache = cache)
        b.call("GET", "feed", adminToken)                            // an admin used this phone: admin-only data was read too
        assertTrue(fs.requests.any { it == "GET /audit" })
        assertTrue(cache.kept!!.docs.keys.all { it.substringBefore('/') in RestDocStore.PUBLIC }, "nothing only an admin may read is stored")
    }

    @Test fun anAdminsOwnPostKeepsTheCopyCurrentSoTheNextStartIsCheap() = runTest {
        val fs = adminFirestore(); val cache = FakeCache()
        val b = backend(fs, cache = cache)
        b.call("GET", "feed", adminToken)
        val merchant = b.engine.adminMerchants(Principal(Principal.Role.Admin, adminEmail)).first { it.branches.isNotEmpty() }
        val posted = b.call("POST", "admin/merchants/${merchant.merchant.id}/offers", adminToken, AppJson.encodeToString(OfferDraftInput.serializer(), draft(merchant.branches.first().id, "Kept offer")))
        assertEquals(200, posted.status, posted.body)
        assertTrue(cache.kept!!.docs.values.any { "Kept offer" in it }, "the post is in the phone's copy")
        val reads = fs.requests.size
        val restarted = backend(fs, cache = cache)
        restarted.call("GET", "feed", adminToken)
        assertTrue(fs.requests.drop(reads).none { it == "GET /offers" || it == "GET /products" }, "restarting reads the marker and the admin-only data, not the catalogue: ${fs.requests.drop(reads)}")
        assertTrue("Kept offer" in restarted.call("POST", "search", null, AppJson.encodeToString(SearchRequest.serializer(), SearchRequest("Kept offer"))).body!!)
    }

    @Test fun sampleDataGoesIntoAnEmptyDatabaseOnlyAndOnlyForAnAdmin() = runTest {
        val fs = FakeFirestore(); fs.put("users/$adminEmail", "role" to "admin"); fs.writeToken = adminToken
        val b = backend(fs)
        assertEquals(401, b.call("POST", "admin/sample-data", null).status)
        assertEquals(403, b.call("POST", "admin/sample-data", shopperToken).status)
        assertTrue(fs.docs.keys.none { it.startsWith("offers/") })
        val r = b.call("POST", "admin/sample-data", adminToken)
        assertEquals(200, r.status, r.body)
        val n = AppJson.decodeFromString(SampleDataResult.serializer(), r.body!!).documents
        assertTrue(n > 100, "$n documents")
        assertTrue(fs.docs.keys.any { it.startsWith("offers/") } && fs.docs.keys.any { it.startsWith("merchants/") } && RestDocStore.META in fs.docs)
        assertTrue(fs.docs.keys.none { it.substringBefore('/') in setOf("ledger", "campaigns", "redemptions", "topUpKeys", "adDays") }, "only the catalogue is stored")
        val again = b.call("POST", "admin/sample-data", adminToken)
        assertEquals(409, again.status); assertTrue("not_empty" in again.body!!)
        assertEquals(200, backend(fs).call("GET", "feed", null).status)       // and a fresh phone can read it
    }

    @Test fun addWhatIsNewWritesOnlyTheMissingSampleDocumentsAndNeverTouchesWhatIsThere() = runTest {
        val fs = adminFirestore()
        val mine = "merchants/m_web_jade"                              // an existing document the admin has edited: it must survive
        val edited = fs.docs.getValue(mine)["json"]!!.replace("Jade Café", "Jade Café (edited by the admin)")
        assertTrue("edited by the admin" in edited)
        fs.put(mine, "json" to edited)
        val gone = fs.docs.keys.filter { "pfchangs" in it || "aylanto" in it || "spicebazaar" in it }   // as if the database was filled before these were added
        assertTrue(gone.size >= 8, "three merchants and five offers: $gone")
        gone.forEach { fs.docs.remove(it) }
        val b = backend(fs)
        suspend fun addNew(token: String?) = b.handle("POST", listOf("admin", "sample-data"), mapOf("missing" to "1"), "", token)

        assertEquals(401, addNew(null).status); assertEquals(403, addNew(shopperToken).status)
        assertTrue(gone.none { it in fs.docs }, "and neither wrote anything")

        val r = addNew(adminToken)
        assertEquals(200, r.status, r.body)
        assertEquals(gone.size, AppJson.decodeFromString(SampleDataResult.serializer(), r.body!!).documents, "exactly what was missing")
        assertTrue(gone.all { it in fs.docs }, "and it is there now")
        assertEquals(edited, fs.docs.getValue(mine)["json"], "what was already there was not touched")
        assertEquals(0, AppJson.decodeFromString(SampleDataResult.serializer(), addNew(adminToken).body!!).documents, "a second tap finds nothing to add")
        assertTrue("Spice Bazaar" in backend(fs).call("POST", "search", null, AppJson.encodeToString(SearchRequest.serializer(), SearchRequest("Spice Bazaar"))).body!!, "and a phone that starts afterwards finds it")
        assertEquals(409, b.call("POST", "admin/sample-data", adminToken).status, "the plain button still refuses a database that has data")
    }

    @Test fun refreshRewritesEverySampleDocumentButLeavesWhatTheAdminCreatedAlone() = runTest {
        val fs = adminFirestore()
        val edited = "merchants/m_web_jade"                            // a sample document the admin edited: refresh overwrites it
        val editedJson = fs.docs.getValue(edited)["json"]!!.replace("Jade Café", "Jade Café (edited by the admin)")
        fs.put(edited, "json" to editedJson)
        val gone = fs.docs.keys.filter { "pfchangs" in it || "aylanto" in it }       // sample documents deleted by hand: refresh brings them back
        assertTrue(gone.size >= 5, "$gone")
        gone.forEach { fs.docs.remove(it) }
        val own = "offers/o_my_own_post"                                // something the admin created under an id the sample does not use
        val ownJson = fs.docs.getValue("offers/o_bank_barbq")["json"]!!.replace("o_bank_barbq", "o_my_own_post")
        fs.put(own, "json" to ownJson)
        val b = backend(fs)
        suspend fun refresh(token: String?) = b.handle("POST", listOf("admin", "sample-data"), mapOf("refresh" to "1"), "", token)

        assertEquals(401, refresh(null).status); assertEquals(403, refresh(shopperToken).status)
        assertTrue(gone.none { it in fs.docs } && "edited by the admin" in fs.docs.getValue(edited)["json"]!!, "and neither wrote anything")

        val r = refresh(adminToken)
        assertEquals(200, r.status, r.body)
        assertTrue(AppJson.decodeFromString(SampleDataResult.serializer(), r.body!!).documents >= gone.size + 1, "at least what was deleted and what was edited")
        assertTrue(gone.all { it in fs.docs }, "the deleted sample documents are back")
        assertTrue("edited by the admin" !in fs.docs.getValue(edited)["json"]!! && "Jade Café" in fs.docs.getValue(edited)["json"]!!, "the edit was overwritten")
        assertEquals(ownJson, fs.docs.getValue(own)["json"], "what the admin created is untouched")
        assertEquals(409, b.call("POST", "admin/sample-data", adminToken).status, "the plain button still refuses a database that has data")
        assertEquals(200, refresh(adminToken).status, "and it can be tapped again")
    }

    @Test fun theRoleComesFromTheUsersDocumentAtEachSignIn() = runTest {
        val fs = adminFirestore(); val b = backend(fs)
        assertEquals("admin", AppJson.parseToJsonElement(b.call("POST", "auth/session", adminToken).body!!).jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("consumer", AppJson.parseToJsonElement(b.call("POST", "auth/session", shopperToken).body!!).jsonObject["role"]!!.jsonPrimitive.content)
        fs.put("users/shopper@example.com", "role" to "Admin")
        assertEquals("admin", AppJson.parseToJsonElement(b.call("POST", "auth/session", shopperToken).body!!).jsonObject["role"]!!.jsonPrimitive.content, "a role given later shows up at the next sign-in")
        assertEquals(401, b.call("POST", "auth/session", null).status)
        assertEquals(401, b.call("POST", "auth/session", token("x@example.com", provider = "phone")).status)
        assertEquals(404, b.call("POST", "auth/otp", null).status, "the server's sign-in routes do not exist here")
    }

    private suspend fun DirectBackend.roleOf(bearer: String) = AppJson.parseToJsonElement(call("POST", "auth/session", bearer).body!!).jsonObject["role"]?.jsonPrimitive?.content

    @Test fun signingInSaysWhyWhenFirebaseWillNotShowTheRoleInsteadOfPretendingToBeAShopper() = runTest {
        val fs = adminFirestore(); val b = backend(fs)
        fs.denyGet += "users"                                   // the security rules were never published
        val r = b.call("POST", "auth/session", adminToken)
        assertEquals(503, r.status, r.body); assertTrue("role_unavailable" in r.body!!)
        assertTrue("security rules" in r.body!! && "NO_SERVER" in r.body!!, "it says what to do: ${r.body}")
        assertNotNull(b.roleProblem)
        fs.denyGet -= "users"                                   // rules published
        assertEquals("admin", b.roleOf(adminToken), "and the very next sign-in is an admin: the failure was not remembered")
        assertEquals(null, b.roleProblem)
    }

    @Test fun aFailedRoleLookupIsNeverRememberedAsAShopper() = runTest {
        val fs = adminFirestore(); val b = backend(fs)
        assertEquals("admin", b.roleOf(adminToken))
        fs.denyGet += "users"; ms += 6 * 60_000                 // the five-minute copy has expired and Firestore now REFUSES
        assertEquals(403, b.call("POST", "admin/sample-data", adminToken).status, "meanwhile nothing is assumed: a shopper, never an admin")
        fs.denyGet -= "users"; ms += 21_000                     // retried after a short wait, not after five minutes
        assertTrue(b.call("POST", "admin/sample-data", adminToken).status != 403, "the admin is back as soon as Firestore answers")
        fs.failWith = 0; ms += 6 * 60_000                       // no answer at all (offline): the last known role stands
        assertTrue(b.call("POST", "admin/sample-data", adminToken).status.let { it != 403 && it != 401 }, "an admin who loses signal stays an admin")
    }

    @Test fun offlineSignInIsReportedAsOfflineNotAsMissingRules() = runTest {
        val fs = adminFirestore(); val b = backend(fs)
        fs.failWith = 0
        val r = b.call("POST", "auth/session", adminToken)
        assertEquals(503, r.status); assertTrue("\"offline\"" in r.body!! && "role_unavailable" !in r.body!!, r.body)
    }

    @Test fun anEmailWrittenWithCapitalsOrSpacesInTheRoleStillWorks() = runTest {
        val fs = FakeFirestore(); fs.fillWithSample(); fs.put("users/shopper@example.com", "role" to " Admin ")
        assertEquals("admin", backend(fs).roleOf(shopperToken))
    }
}

class AdminPostOfferTests {
    private val admin = Principal(Principal.Role.Admin, "admin@example.com")
    private fun engine() = BackendEngine({ T0 }, SeedData.build(T0), EngineConfig.Production, idGen = { "${it}_n${counter++}" })
    private var counter = 0
    private fun draft(branch: String, title: String = "Free dessert with any meal") = OfferDraftInput(
        title = title, category = Category.Food, kind = DiscountKind.Free, freeItem = "Dessert",
        conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = T0, expiresAt = T0 + 10.days, branchIds = listOf(branch),
    )

    @Test fun anAdminsPostIsLiveAtOnceAndRecorded() {
        val e = engine(); val m = e.adminMerchants(admin).first { it.branches.isNotEmpty() }
        val before = e.allLiveOffers().size
        val o = e.adminPostOffer(admin, m.merchant.id, draft(m.branches.first().id))
        assertEquals(OfferState.Active, o.state); assertEquals(m.merchant.id, o.merchantId)
        assertEquals(before + 1, e.allLiveOffers().size)
        assertTrue(e.adminMerchantOffers(admin, m.merchant.id).any { it.id == o.id })
        assertTrue(e.adminAudit(admin, 20, null).entries.any { it.action == "offer.post" }, "it is in the activity log")
    }

    @Test fun onlyAnAdminMayPost() {
        val e = engine(); val m = e.adminMerchants(admin).first { it.branches.isNotEmpty() }; val d = draft(m.branches.first().id)
        assertEquals(401, assertFailsWith<BackendError> { e.adminPostOffer(Principal.ANON, m.merchant.id, d) }.status)
        assertEquals(403, assertFailsWith<BackendError> { e.adminPostOffer(Principal(Principal.Role.Consumer, "s@example.com"), m.merchant.id, d) }.status)
        assertEquals(403, assertFailsWith<BackendError> { e.adminPostOffer(Principal(Principal.Role.Merchant, "m@example.com", m.merchant.id), m.merchant.id, d) }.status)
    }

    @Test fun aRefusedPostChangesNothingAndLeavesNoDraft() {
        val e = engine(); val m = e.adminMerchants(admin).first { it.branches.isNotEmpty() }
        val offers = e.adminMerchantOffers(admin, m.merchant.id).size; val audit = e.adminAudit(admin, 50, null).entries.size
        assertFailsWith<BackendError> { e.adminPostOffer(admin, m.merchant.id, draft(m.branches.first().id, title = "")) }
        assertEquals(422, assertFailsWith<BackendError> { e.adminPostOffer(admin, m.merchant.id, draft("b_nowhere")) }.status, "a branch that does not exist")
        val other = e.adminMerchants(admin).first { it.merchant.id != m.merchant.id && it.branches.isNotEmpty() }
        assertEquals(422, assertFailsWith<BackendError> { e.adminPostOffer(admin, m.merchant.id, draft(other.branches.first().id)) }.status, "another business's branch")
        assertEquals(offers, e.adminMerchantOffers(admin, m.merchant.id).size, "no half-saved draft")
        assertEquals(audit, e.adminAudit(admin, 50, null).entries.size, "and no log entry")
        assertEquals(404, assertFailsWith<BackendError> { e.adminPostOffer(admin, "m_none", draft("b1")) }.status)
    }

    @Test fun aSuspendedMerchantCannotBeAdvertised() {
        val e = engine(); val m = e.adminMerchants(admin).first { it.branches.isNotEmpty() }
        e.adminSuspendMerchant(admin, m.merchant.id, true)
        assertEquals("merchant_suspended", assertFailsWith<BackendError> { e.adminPostOffer(admin, m.merchant.id, draft(m.branches.first().id)) }.code)
    }

    @Test fun pausingHidesAnOfferAndResumingBringsItBack() {
        val e = engine(); val m = e.adminMerchants(admin).first { it.branches.isNotEmpty() }
        val o = e.adminPostOffer(admin, m.merchant.id, draft(m.branches.first().id))
        assertEquals(OfferState.Paused, e.adminSetOfferPaused(admin, m.merchant.id, o.id, true).state)
        assertTrue(e.allLiveOffers().none { it.id == o.id })
        assertEquals(OfferState.Active, e.adminSetOfferPaused(admin, m.merchant.id, o.id, false).state)
        assertTrue(e.allLiveOffers().any { it.id == o.id })
        val actions = e.adminAudit(admin, 20, null).entries.map { it.action }
        assertTrue("offer.pause" in actions && "offer.resume" in actions)
    }
}
