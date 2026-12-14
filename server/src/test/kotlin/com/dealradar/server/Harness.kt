package com.dealradar.server

import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineSnapshot
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.datetime.Clock
import kotlin.random.asKotlinRandom

const val ADMIN = "+923000000000"
const val MERCHANT = "+923000000001"
const val SHOPPER = "+923001111111"
const val SHOPPER_2 = "+923002222222"

/**
 * Tokens in tests are "tok:<phone>" (a phone sign-in), "google:<email>" and "apple:<email>" (the provider verified the address),
 * "unverified:<email>" (a Google sign-in whose email Google did not vouch for) or "password:<email>" (an email/password sign-up, never trusted).
 * Everything else is forged.
 */
object FakeVerifier : TokenVerifier {
    override suspend fun verify(idToken: String): VerifiedUser? {
        val value = idToken.substringAfter(':', "")
        return when (idToken.substringBefore(':')) {
            "tok" -> VerifiedUser("uid-$value", value)
            "google" -> VerifiedUser("uid-g-$value", null, value, "google.com", emailVerified = true)
            "apple" -> VerifiedUser("uid-a-$value", null, value, "apple.com", emailVerified = true)
            "unverified" -> VerifiedUser("uid-u-$value", null, value, "google.com", emailVerified = false)
            "password" -> VerifiedUser("uid-p-$value", null, value, "password", emailVerified = true)
            else -> null
        }
    }
}

/** Stands in for the Firebase side of deleting an account: remembers who it was asked to remove, and can be told to fail. */
class RecordingEraser : AccountEraser {
    val calls = mutableListOf<Pair<String, String>>()
    var failures = 0
    override suspend fun erase(uid: String, account: String) {
        if (failures > 0) { failures--; error("simulated Firebase outage") }
        calls += uid to account
    }
}

fun demoSnapshot(): EngineSnapshot =
    BackendEngine({ Clock.System.now() }, SeedData.build(Clock.System.now()), EngineConfig.Production, ::randomId).snapshot()

/** A real server's engine + persistence + users, wired like Main.kt but with an in-memory (or emulator) database. */
class Harness(
    val store: DocStore = InMemoryDocStore(), private val seed: Boolean = true, flushMs: Long = 25, extraMerchants: Map<String, String> = emptyMap(),
    /** Extra accounts (email addresses) that are always admins, like ADMIN_EMAILS on a real server. */
    adminEmails: Set<String> = emptySet(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The rules come from the same place Main.kt gets them, so the admin number is reserved exactly as on a real server. */
    val engine = BackendEngine({ Clock.System.now() }, SeedData.empty(), ServerConfig(projectId = "test", adminPhones = setOf(ADMIN), adminEmails = adminEmails).engineConfig(), ::randomId, secure.asKotlinRandom())
    val persistent = PersistentEngine(engine, store, flushMs)
    val users = ResolvedUsers(
        StaticUserDirectory(mapOf(MERCHANT to UserRecord(Principal.Role.Merchant, "m_karahi")) + extraMerchants.mapValues { (_, id) -> UserRecord(Principal.Role.Merchant, id) }), setOf(ADMIN) + adminEmails,
        merchantExists = { id -> persistent.read { e -> e.directory("").merchants.any { it.id == id } } },
        ownerOf = { phone -> persistent.read { e -> e.merchantOwnedBy(phone) } },
    )
    var verifier: TokenVerifier = FakeVerifier
    val eraser = RecordingEraser()
    val deps get() = ServerDeps(persistent, verifier, users, eraser)

    suspend fun start() = persistent.start(scope, if (seed) ::demoSnapshot else null)
    suspend fun stop() { persistent.stop(); scope.cancel() }
}

/** A caller signed in as [account]: a phone number (a phone sign-in) or an email address (a Google sign-in whose email Google verified). */
fun HttpClient.api(account: String?) = KtorDealRadarApi(this, token = { account?.let { if ('@' in it) "google:$it" else "tok:$it" } })

/** A caller whose token is exactly [token] (see [FakeVerifier] for the kinds). */
fun HttpClient.apiWithToken(token: String?) = KtorDealRadarApi(this, token = { token })

/** Every live offer, following the feed's pages (it returns at most 50 at a time and the sample catalogue is bigger than that). */
suspend fun com.dealradar.data.remote.DealRadarApi.allLiveOffers(city: String = "lahore"): List<com.dealradar.domain.model.Offer> {
    val out = mutableListOf<com.dealradar.domain.model.Offer>(); var cursor: String? = null
    do { val page = feed(city, null, cursor, 50); out += page.offers; cursor = page.nextCursor } while (cursor != null)
    return out
}
