package com.dealradar.data.direct

import com.dealradar.data.remote.ApiCall
import com.dealradar.data.remote.ApiReply
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.SampleDataResult
import com.dealradar.data.remote.PersistentEngine
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.data.remote.Session
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import kotlin.concurrent.Volatile
import kotlin.random.Random

/**
 * "No server" mode. The app keeps the same rules it always had ([BackendEngine]) on the phone, fills them from Firestore, and an admin's
 * changes to the catalogue are written straight back to Firestore. Another phone sees them when it next checks [META][RestDocStore.META].
 *
 * ```
 * app screens -> KtorDealRadarApi -> (in-process HTTP engine) -> DirectBackend -> BackendEngine
 *                                                                      ^-> Firestore over HTTPS (REST)
 * ```
 *
 * What this is NOT: a trusted server. The rules on the phone can be bypassed by anyone who modifies the app, so the only thing that
 * actually protects the data is the Firestore security rules (firebase/firestore.direct.rules): they let anyone read the catalogue and only
 * an admin write it. Features that need a trusted server (ad billing and the wallet, single-use redemption codes, anything merchants
 * would do on their own) are therefore not shared between phones in this mode: they exist only in that phone's memory.
 */
class DirectBackend(
    private val config: DirectConfig,
    http: HttpClient,
    private val clock: () -> Instant,
    /** How soon another check for a changed catalogue may happen. */
    private val checkEveryMs: Long = 30_000,
    private val nowMs: () -> Long = { kotlinx.datetime.Clock.System.now().toEpochMilliseconds() },
    private val engineConfig: EngineConfig = EngineConfig.Production,
    /** Where the last catalogue is kept between runs (see [DirectCache]). */
    private val cache: DirectCache = NoDirectCache,
) {
    val rest = FirestoreRest(config, http)

    /**
     * The token and role of whoever is using this phone right now, set at the start of every request, for the store's reads and writes.
     * One phone has one signed-in person, so concurrent requests carry the same values.
     */
    @Volatile private var currentToken: String? = null
    @Volatile private var wantAdminData = false
    private var adminLoaded = false
    private val callLock = Mutex()
    private val freshLock = Mutex()
    private var loaded = false
    private var lastCheck = Long.MIN_VALUE / 2
    private var lastStamp: String? = null
    /** The public catalogue exactly as Firestore holds it, kept so an admin signing in later needs no second full read. */
    private var publicDocs: Map<String, String> = emptyMap()
    /** Why the last attempt to read Firestore failed, in words for the person using the app; null once it works. */
    private var loadProblem: String? = null
    private val roles = HashMap<String, Pair<Long, UserRecord>>()

    val engine = BackendEngine(
        clock = clock, seed = SeedData.empty(), config = engineConfig,
        idGen = { prefix -> prefix + "_" + Random.nextLong().toULong().toString(36) },
        rnd = Random.Default,
    )

    private val store = RestDocStore(rest, token = { currentToken }, adminData = { wantAdminData })
    private val persistent = PersistentEngine(
        engine, store, flushIntervalMs = 0,
        persistWhen = { it.principal.role == Principal.Role.Admin },
    )

    /** What `users/{email}` says: `role` (admin | merchant | consumer) and, for a merchant, `merchantId`. Edited by hand in the Firebase console. */
    class UserRecord(val role: Principal.Role, val merchantId: String?)

    /** Loads the catalogue now. Safe to call again: it only reads Firestore again if the catalogue changed or if the last attempt failed. */
    suspend fun start() {
        persistent.startEmpty()    // nothing is read yet; the catalogue arrives through ensureFresh
        ensureFresh(force = true)
    }

    /** True once the catalogue has been read from Firestore at least once. */
    val isLoaded: Boolean get() = loaded

    /**
     * Reads Firestore's change marker (one read) and re-reads the catalogue only if it moved. Never throws: offline, the phone keeps what it
     * has. On a cold start the catalogue comes from the phone's own copy when the marker still matches it, so starting the app costs one read.
     */
    /** [reload] reads every public collection again even when the change marker has not moved (a hand edit in the console never moves it). */
    suspend fun ensureFresh(force: Boolean = false, reload: Boolean = false) = freshLock.withLock {
        val t = nowMs()
        if (!force && loaded && t - lastCheck < checkEveryMs) return@withLock
        lastCheck = t
        try {
            val stamp = rest.get(RestDocStore.META)?.updateTime ?: "none"
            if (!loaded || reload || stamp != lastStamp) {
                val kept = if (!loaded) cache.load()?.takeIf { it.stamp == stamp } else null
                val pub = kept?.docs ?: store.loadPublic().also { runCatching { cache.save(stamp, it) } }
                publicDocs = pub
                persistent.applyCatalogue(if (wantAdminData) pub + store.loadAdminOnly() else pub)
                lastStamp = stamp; loaded = true; adminLoaded = wantAdminData
            } else if (wantAdminData && !adminLoaded) {
                persistent.applyCatalogue(publicDocs + store.loadAdminOnly())      // the catalogue has not changed: read only what an admin adds
                adminLoaded = true
            }
            loadProblem = null
        } catch (e: FirestoreRestException) {
            // No network, or Firestore said no. Keep what we have; the next request tries again after the interval.
            if (!loaded && e.status == 0) cache.load()?.let { c ->
                // Starting with no connection: show the copy from the last time, and check the marker again at the next request.
                publicDocs = c.docs; persistent.applyCatalogue(c.docs); lastStamp = c.stamp; loaded = true; adminLoaded = false
            }
            loadProblem = when (e.status) {
                0 -> "Couldn't reach Firebase. Check your internet connection and try again."
                401, 403 -> "Firebase refused to let the app read the catalogue. Publish the security rules from docs/NO_SERVER.md in the Firebase console (Firestore Database > Rules)."
                404 -> "This Firebase project has no Firestore database yet. Create one in the Firebase console (Firestore Database > Create database)."
                else -> "Firebase answered with an error (${e.status}). Please try again."
            }
        }
    }

    // ---- who is calling ---------------------------------------------------------------------------------------

    /**
     * The caller as the app should treat them: anonymous without a token, otherwise a shopper, merchant or admin according to `users/{email}`.
     * [fresh] skips the short-lived cache (sign-in does that, so a role you were just given shows up at once).
     */
    suspend fun principalFor(bearer: String?, fresh: Boolean = false): Principal {
        val claims = bearer?.takeIf { it.isNotBlank() }?.let { FirebaseClaims.parse(it, config.projectId) } ?: return Principal.ANON
        if (!claims.isSocial) return Principal.ANON       // a Google or Apple account only, as everywhere else in the app
        val rec = userRecord(claims.email, bearer, fresh)
        return Principal(rec.role, claims.email, rec.merchantId)
    }

    /** Why the last role lookup failed, for the screen to show. Null when the last lookup worked. */
    var roleProblem: String? = null
        private set
    private val roleFailedAt = HashMap<String, Long>()

    /**
     * What `users/{email}` says about this person. A missing document is an ordinary shopper. A lookup that FAILS is not: it is never remembered as
     * "shopper" (that once hid an admin behind the word "consumer" for five minutes), it is retried shortly, and when [strict] (signing in) it is
     * reported, with the reason, instead of pretending.
     */
    private suspend fun userRecord(email: String, token: String, fresh: Boolean, strict: Boolean = false): UserRecord {
        val t = nowMs()
        roles[email]?.let { (at, rec) -> if (!fresh && t - at < ROLE_CACHE_MS) return rec }
        if (!fresh && !strict) roleFailedAt[email]?.let { failed -> if (t - failed < ROLE_RETRY_MS) return roles[email]?.second ?: UserRecord(Principal.Role.Consumer, null) }
        val rec = try {
            val d = rest.get("users/$email", token)
            val role = when (d?.strings?.get("role")?.trim()?.lowercase()) { "admin" -> Principal.Role.Admin; "merchant" -> Principal.Role.Merchant; else -> Principal.Role.Consumer }
            UserRecord(role, d?.strings?.get("merchantId"))
        } catch (e: FirestoreRestException) {
            roleProblem = roleProblemText(e.status)
            roleFailedAt[email] = t
            if (strict) throw BackendError(503, if (e.status == 0) "offline" else "role_unavailable", roleProblem!!)
            // Not remembered: the next request looks again. With no answer at all (offline, a 5xx) the last known role stands, so an admin who loses
            // signal stays one; when Firestore explicitly REFUSES (401/403) nothing is assumed and the person is a shopper until it says otherwise.
            if (e.status == 401 || e.status == 403) roles.remove(email)
            return roles[email]?.second ?: UserRecord(Principal.Role.Consumer, null)
        }
        roleProblem = null
        roleFailedAt.remove(email)
        roles[email] = t to rec
        return rec
    }

    private fun roleProblemText(status: Int) = when (status) {
        0 -> "Couldn't reach Firebase to check your account. Check your internet connection and try again."
        401, 403 -> "Firebase would not let the app read your account's role, so it can't tell whether you are an admin. Publish the security rules from docs/NO_SERVER.md (Firebase console > Firestore Database > Rules), then open Me again."
        404 -> "This Firebase project has no Firestore database yet. Create one in the Firebase console (Firestore Database > Create database)."
        else -> "Firebase answered with an error ($status) while checking your account. Please try again."
    }

    // ---- the request path --------------------------------------------------------------------------------------

    /** Answers one `/v1` request. [bearer] is the Firebase ID token, or null. */
    suspend fun handle(method: String, path: List<String>, query: Map<String, String>, body: String, bearer: String?): ApiReply {
        if (method == "POST" && path == listOf("auth", "session")) return session(bearer)
        if (path.firstOrNull() == "auth" || path.firstOrNull() == "dev") return ApiReply.error(BackendError(404, "not_found", "No such endpoint: $method /${path.joinToString("/")}"))
        val principal = principalFor(bearer)
        arrive(bearer, principal.role)
        // Never answer from an empty engine just because Firestore could not be read: the app would think the catalogue is empty and could drop what it
        // has cached. An error keeps the cached copy on screen.
        if (!loaded) return ApiReply.error(BackendError(503, "storage_unavailable", loadProblem ?: "Couldn't reach Firebase. Please try again."))
        if (method == "POST" && path == listOf("admin", "sample-data")) return loadSampleData(principal, onlyMissing = query["missing"] == "1", refresh = query["refresh"] == "1")
        return callLock.withLock {
            val commitsBefore = store.commits
            try {
                val reply = persistent.handle(ApiCall(method, path, query, body, principal, "direct"))
                    ?: ApiReply.error(BackendError(404, "not_found", "No such endpoint: $method /${path.joinToString("/")}"))
                // This phone just changed the catalogue itself: remember the new marker so that it does not reload what it already has.
                if (store.commits != commitsBefore) rememberOwnWrite()
                reply
            } catch (e: BackendError) {
                ApiReply.error(e)
            }
        }
    }

    /**
     * Puts the app's built-in sample catalogue into Firestore, for an admin, and only into an EMPTY database. It is a convenience for trying the app; it
     * never merges with or overwrites what is already there.
     */
    private suspend fun loadSampleData(principal: Principal, onlyMissing: Boolean = false, refresh: Boolean = false): ApiReply {
        if (principal.role == Principal.Role.Anonymous) return ApiReply.error(BackendError(401, "unauthenticated", "Please sign in."))
        if (principal.role != Principal.Role.Admin) return ApiReply.error(BackendError(403, "forbidden", "Your account can't do that."))
        if (onlyMissing || refresh) ensureFresh(force = true, reload = true)      // look at Firestore as it is right now, so that nothing another admin just added is overwritten
        return callLock.withLock {
            try {
                val have = persistent.read { it.directory("").let { d -> d.merchants.size + d.products.size } } + persistent.read { it.snapshot().offers.size }
                if (!onlyMissing && !refresh && have > 0) throw BackendError(409, "not_empty", "The database already has a catalogue, so the sample data was not added. Delete the documents in the Firebase console first if you want it.")
                if (!loaded) throw BackendError(503, "storage_unavailable", loadProblem ?: "Couldn't reach Firebase. Please try again.")
                val now = clock()
                val sample = BackendEngine(clock = { now }, seed = SeedData.build(now), config = EngineConfig.Production, idGen = { prefix -> prefix + "_" + Random.nextLong().toULong().toString(36) }).snapshot()
                // "Add what's new" writes only the sample documents Firestore does not have yet, so it never changes or removes anything that is there.
                // "Refresh" rewrites every sample document that differs from what Firestore holds, edits to it included. It only ever touches documents whose id
                // is one of the sample's, so anything an admin created under another id stays exactly as it is.
                val docs = EngineDocs.encode(sample).filter { (path, json) ->
                    path.substringBefore('/') in RestDocStore.PUBLIC && (if (refresh) publicDocs[path] != json else !onlyMissing || path !in publicDocs)
                }
                if (docs.isEmpty()) return@withLock ApiReply(200, AppJson.encodeToString(SampleDataResult(0)))
                try {
                    store.commit(docs, emptyList(), atomic = false)
                } catch (e: FirestoreRestException) {
                    throw BackendError(503, "storage_unavailable", "Couldn't write to Firebase (${e.status}). Some of the sample data may have been saved.")
                }
                persistent.refreshCatalogue()
                rememberOwnWrite()
                ApiReply(200, AppJson.encodeToString(SampleDataResult(docs.size)))
            } catch (e: BackendError) {
                ApiReply.error(e)
            }
        }
    }

    /**
     * This phone just changed the catalogue itself: remember the new marker so it does not reload what it already has, and keep the phone's own
     * copy in step, so that the admin's next start also costs one read.
     */
    private suspend fun rememberOwnWrite() {
        val stamp = try { rest.get(RestDocStore.META)?.updateTime } catch (_: FirestoreRestException) { null } ?: return
        publicDocs = persistent.read { EngineDocs.encode(it.snapshot()) }.filterKeys { it.substringBefore('/') in RestDocStore.PUBLIC }
        lastStamp = stamp
        runCatching { cache.save(stamp, publicDocs) }
    }

    /** Records who is calling, and makes sure the phone's copy is recent (and, for an admin, includes the admin-only data). */
    private suspend fun arrive(bearer: String?, role: Principal.Role) {
        currentToken = bearer
        wantAdminData = role == Principal.Role.Admin
        ensureFresh(force = wantAdminData && !adminLoaded)
    }

    private suspend fun session(bearer: String?): ApiReply {
        if (bearer.isNullOrBlank()) return ApiReply.error(BackendError(401, "unauthenticated", "Please sign in."))
        val claims = FirebaseClaims.parse(bearer, config.projectId)
            ?: return ApiReply.error(BackendError(401, "unauthenticated", "Please sign in again."))
        if (!claims.isSocial) return ApiReply.error(BackendError(401, "account_required", "Sign in with a Google or Apple account."))
        val rec = try { userRecord(claims.email, bearer, fresh = true, strict = true) } catch (e: BackendError) { return ApiReply.error(e) }
        arrive(bearer, rec.role)
        val role = when (rec.role) { Principal.Role.Admin -> "admin"; Principal.Role.Merchant -> "merchant"; else -> "consumer" }
        return ApiReply(200, AppJson.encodeToString(Session(bearer, role, rec.merchantId)))
    }

    /** The app's HTTP client, served by this object instead of a network. Same URLs and JSON as the real server. */
    fun httpClient(): HttpClient = HttpClient(engine()) {
        expectSuccess = false
        defaultRequest { url("https://direct.dealradar.invalid/") }
    }

    private fun engine(): HttpClientEngine = MockEngine { req ->
        val seg = req.url.encodedPath.trim('/').split('/')
        val bodyText = if (req.method == HttpMethod.Get) "" else runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
        val reply = if (seg.firstOrNull() != "v1") ApiReply.error(BackendError(404, "not_found", "unknown version"))
        else handle(
            req.method.value, seg.drop(1), req.url.parameters.entries().associate { it.key to it.value.first() }, bodyText,
            req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer "),
        )
        if (reply.body == null) respond("", HttpStatusCode.fromValue(reply.status))
        else respond(reply.body!!, HttpStatusCode.fromValue(reply.status), headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private companion object { const val ROLE_CACHE_MS = 5 * 60_000L; const val ROLE_RETRY_MS = 20_000L }
}
