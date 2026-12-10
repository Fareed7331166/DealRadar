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

/** Tokens in tests are "tok:<phone>": the fake verifier accepts exactly those. Everything else is forged. */
object FakeVerifier : TokenVerifier {
    override suspend fun verify(idToken: String): VerifiedUser? =
        if (idToken.startsWith("tok:")) VerifiedUser("uid-" + idToken.drop(4), idToken.drop(4)) else null
}

/** Stands in for the Firebase side of deleting an account: remembers who it was asked to remove, and can be told to fail. */
class RecordingEraser : AccountEraser {
    val calls = mutableListOf<Pair<String, String>>()
    var failures = 0
    override suspend fun erase(uid: String, phone: String) {
        if (failures > 0) { failures--; error("simulated Firebase outage") }
        calls += uid to phone
    }
}

fun demoSnapshot(): EngineSnapshot =
    BackendEngine({ Clock.System.now() }, SeedData.build(Clock.System.now()), EngineConfig.Production, ::randomId).snapshot()

/** A real server's engine + persistence + users, wired like Main.kt but with an in-memory (or emulator) database. */
class Harness(val store: DocStore = InMemoryDocStore(), private val seed: Boolean = true, flushMs: Long = 25, extraMerchants: Map<String, String> = emptyMap()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The rules come from the same place Main.kt gets them, so the admin number is reserved exactly as on a real server. */
    val engine = BackendEngine({ Clock.System.now() }, SeedData.empty(), ServerConfig(projectId = "test", adminPhones = setOf(ADMIN)).engineConfig(), ::randomId, secure.asKotlinRandom())
    val persistent = PersistentEngine(engine, store, flushMs)
    val users = ResolvedUsers(
        StaticUserDirectory(mapOf(MERCHANT to UserRecord(Principal.Role.Merchant, "m_karahi")) + extraMerchants.mapValues { (_, id) -> UserRecord(Principal.Role.Merchant, id) }), setOf(ADMIN),
        merchantExists = { id -> persistent.read { e -> e.directory("").merchants.any { it.id == id } } },
        ownerOf = { phone -> persistent.read { e -> e.merchantOwnedBy(phone) } },
    )
    var verifier: TokenVerifier = FakeVerifier
    val eraser = RecordingEraser()
    val deps get() = ServerDeps(persistent, verifier, users, eraser)

    suspend fun start() = persistent.start(scope, if (seed) ::demoSnapshot else null)
    suspend fun stop() { persistent.stop(); scope.cancel() }
}

fun HttpClient.api(phone: String?) = KtorDealRadarApi(this, token = { phone?.let { "tok:$it" } })

/** Every live offer, following the feed's pages (it returns at most 50 at a time and the sample catalogue is bigger than that). */
suspend fun com.dealradar.data.remote.DealRadarApi.allLiveOffers(city: String = "lahore"): List<com.dealradar.domain.model.Offer> {
    val out = mutableListOf<com.dealradar.domain.model.Offer>(); var cursor: String? = null
    do { val page = feed(city, null, cursor, 50); out += page.offers; cursor = page.nextCursor } while (cursor != null)
    return out
}
