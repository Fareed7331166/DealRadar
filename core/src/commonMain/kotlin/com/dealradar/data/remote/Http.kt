package com.dealradar.data.remote

import com.dealradar.domain.logic.SearchPage
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventResult
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.AdResponse
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.RevenueReport
import com.dealradar.domain.model.TopUpRequest
import com.dealradar.domain.model.WalletView
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.ProductComparison
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.ReviewDecision
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

/** Knobs for the simulated network: used by the Dev tools screen and by tests. */
class NetworkConditions(var offline: Boolean = false, var minLatencyMs: Long = 140, var maxLatencyMs: Long = 420)

class SimulatedOffline : Exception("Simulated offline")

private val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")

/** Builds an engine that behaves like https://api.dealradar.app/v1 but is served from [backend] in memory. */
fun mockHttpEngine(backend: MockBackend, conditions: NetworkConditions): HttpClientEngine = MockEngine { req ->
    if (conditions.offline) throw SimulatedOffline()
    val latency = if (conditions.maxLatencyMs <= conditions.minLatencyMs) conditions.minLatencyMs
    else Random.nextLong(conditions.minLatencyMs, conditions.maxLatencyMs)
    if (latency > 0) delay(latency)

    val principal = backend.principalFor(req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer "))
    val seg = req.url.encodedPath.trim('/').split('/')
    val method = req.method
    val q = req.url.parameters
    val bodyText = if (method == HttpMethod.Get) "" else runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")

    fun <T> ok(json: String) = respond(json, HttpStatusCode.OK, JSON_HEADERS)
    fun none() = respond("", HttpStatusCode.NoContent)

    try {
        require(seg.firstOrNull() == "v1") { "unknown version" }
        val path = seg.drop(1)
        when {
            method == HttpMethod.Get && path == listOf("feed") ->
                ok<FeedPage>(AppJson.encodeToString(backend.feed(q["city"] ?: "lahore", q["category"]?.let { Category.valueOf(it) }, q["cursor"], q["limit"]?.toIntOrNull() ?: 20)))
            method == HttpMethod.Get && path == listOf("directory") -> ok<Directory>(AppJson.encodeToString(backend.directory(q["city"] ?: "lahore")))
            method == HttpMethod.Post && path == listOf("search") -> ok<SearchPage>(AppJson.encodeToString(backend.search(AppJson.decodeFromString<SearchRequest>(bodyText))))
            method == HttpMethod.Get && path.size == 2 && path[0] == "offers" -> ok<Offer>(AppJson.encodeToString(backend.offer(path[1])))
            method == HttpMethod.Get && path.size == 2 && path[0] == "compare" -> ok<ProductComparison>(AppJson.encodeToString(backend.compare(path[1], q["variant"])))
            method == HttpMethod.Post && path == listOf("reports") -> { backend.report(AppJson.decodeFromString<OfferReport>(bodyText)); none() }
            method == HttpMethod.Post && path == listOf("redemptions") -> {
                val r = AppJson.decodeFromString<RedemptionRequest>(bodyText)
                ok<Redemption>(AppJson.encodeToString(backend.requestRedemption(principal, r.offerId, r.branchId)))
            }
            method == HttpMethod.Get && path.size == 2 && path[0] == "redemptions" -> ok<Redemption>(AppJson.encodeToString(backend.redemptionStatus(path[1])))
            method == HttpMethod.Post && path == listOf("auth", "otp") -> { backend.requestOtp(AppJson.decodeFromString<OtpRequest>(bodyText).phone); none() }
            method == HttpMethod.Post && path == listOf("auth", "verify") -> {
                val r = AppJson.decodeFromString<OtpVerify>(bodyText)
                ok<Session>(AppJson.encodeToString(backend.verifyOtp(r.phone, r.code)))
            }
            // merchant
            method == HttpMethod.Get && path == listOf("merchant", "offers") -> ok<List<Offer>>(AppJson.encodeToString(backend.merchantOffers(principal)))
            method == HttpMethod.Get && path == listOf("merchant", "stats") -> ok<MerchantStats>(AppJson.encodeToString(backend.merchantStats(principal)))
            method == HttpMethod.Put && path == listOf("merchant", "offers") -> ok<Offer>(AppJson.encodeToString(backend.saveDraft(principal, AppJson.decodeFromString<OfferDraftInput>(bodyText))))
            method == HttpMethod.Post && path.size == 4 && path[0] == "merchant" && path[1] == "offers" -> when (path[3]) {
                "submit" -> ok<Offer>(AppJson.encodeToString(backend.submitOffer(principal, path[2])))
                "pause" -> ok<Offer>(AppJson.encodeToString(backend.setPaused(principal, path[2], true)))
                "resume" -> ok<Offer>(AppJson.encodeToString(backend.setPaused(principal, path[2], false)))
                else -> throw BackendError(404, "not_found", "Unknown action.")
            }
            // ads
            method == HttpMethod.Post && path == listOf("ads", "decide") -> ok<AdResponse>(AppJson.encodeToString(backend.decideAds(AppJson.decodeFromString<AdRequest>(bodyText))))
            method == HttpMethod.Post && path == listOf("ads", "events") -> ok<AdEventResult>(AppJson.encodeToString(backend.recordAdEvents(principal, AppJson.decodeFromString<AdEventBatch>(bodyText))))
            method == HttpMethod.Get && path == listOf("merchant", "wallet") -> ok<WalletView>(AppJson.encodeToString(backend.merchantWallet(principal)))
            method == HttpMethod.Post && path == listOf("merchant", "wallet", "topups") -> ok<WalletView>(AppJson.encodeToString(backend.topUp(principal, AppJson.decodeFromString<TopUpRequest>(bodyText))))
            method == HttpMethod.Get && path == listOf("merchant", "campaigns") -> ok<List<AdCampaign>>(AppJson.encodeToString(backend.merchantCampaigns(principal)))
            method == HttpMethod.Post && path == listOf("merchant", "campaigns") -> ok<AdCampaign>(AppJson.encodeToString(backend.createCampaign(principal, AppJson.decodeFromString<CampaignInput>(bodyText))))
            method == HttpMethod.Post && path.size == 4 && path[0] == "merchant" && path[1] == "campaigns" -> ok<AdCampaign>(AppJson.encodeToString(backend.campaignAction(principal, path[2], path[3])))
            method == HttpMethod.Get && path == listOf("admin", "revenue") -> ok<RevenueReport>(AppJson.encodeToString(backend.adminRevenue(principal)))
            method == HttpMethod.Post && path == listOf("merchant", "redeem") -> ok<Redemption>(AppJson.encodeToString(backend.merchantRedeem(principal, AppJson.decodeFromString<CodeRequest>(bodyText).code)))
            // admin
            method == HttpMethod.Get && path == listOf("admin", "review-queue") -> ok<List<Offer>>(AppJson.encodeToString(backend.adminQueue(principal)))
            method == HttpMethod.Post && path.size == 3 && path[0] == "admin" && path[1] == "review" -> {
                val r = AppJson.decodeFromString<ReviewRequest>(bodyText)
                ok<Offer>(AppJson.encodeToString(backend.adminReview(principal, path[2], r.decision, r.note)))
            }
            method == HttpMethod.Post && path == listOf("dev", "tick") -> { backend.devTick(); none() }
            method == HttpMethod.Post && path == listOf("dev", "ad-traffic") -> { backend.devAdTraffic(); none() }
            else -> throw BackendError(404, "not_found", "No such endpoint: ${method.value} /${seg.joinToString("/")}")
        }
    } catch (e: BackendError) {
        respond(AppJson.encodeToString(ApiError(e.code, e.message ?: "Error")), HttpStatusCode.fromValue(e.status), JSON_HEADERS)
    }
}

fun mockHttpClient(backend: MockBackend, conditions: NetworkConditions): HttpClient =
    HttpClient(mockHttpEngine(backend, conditions)) {
        expectSuccess = false
        defaultRequest { url("https://api.dealradar.app/") }
    }

/** Typed client for the contract in [DealRadarApi]. Works unchanged against a real server. */
class KtorDealRadarApi(private val client: HttpClient, private val token: () -> String?) : DealRadarApi {

    private suspend fun exec(method: HttpMethod, path: String, query: Map<String, String?> = emptyMap(), body: String? = null): HttpResponse {
        val resp = try {
            client.request("v1/$path") {
                this.method = method
                query.forEach { (k, v) -> if (v != null) parameter(k, v) }
                token()?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException.Network(e)
        }
        if (!resp.status.isSuccess()) {
            val err = runCatching { AppJson.decodeFromString<ApiError>(resp.bodyAsText()) }
                .getOrElse { ApiError("http_${resp.status.value}", resp.status.description) }
            throw ApiException.Http(resp.status.value, err)
        }
        return resp
    }

    private suspend inline fun <reified T> get(path: String, query: Map<String, String?> = emptyMap()): T =
        AppJson.decodeFromString<T>(exec(HttpMethod.Get, path, query).bodyAsText())

    private suspend inline fun <reified B, reified T> send(method: HttpMethod, path: String, body: B): T =
        AppJson.decodeFromString<T>(exec(method, path, body = AppJson.encodeToString(body)).bodyAsText())

    private suspend inline fun <reified B> sendUnit(method: HttpMethod, path: String, body: B) {
        exec(method, path, body = AppJson.encodeToString(body))
    }

    override suspend fun feed(city: String, category: Category?, cursor: String?, limit: Int): FeedPage =
        get("feed", mapOf("city" to city, "category" to category?.name, "cursor" to cursor, "limit" to limit.toString()))

    override suspend fun directory(city: String): Directory = get("directory", mapOf("city" to city))
    override suspend fun search(req: SearchRequest): SearchPage = send(HttpMethod.Post, "search", req)
    override suspend fun offer(id: String): Offer = get("offers/$id")
    override suspend fun compare(productId: String, variantId: String?): ProductComparison = get("compare/$productId", mapOf("variant" to variantId))
    override suspend fun report(report: OfferReport) = sendUnit(HttpMethod.Post, "reports", report)
    override suspend fun requestRedemption(offerId: String, branchId: String?): Redemption = send(HttpMethod.Post, "redemptions", RedemptionRequest(offerId, branchId))
    override suspend fun redemptionStatus(code: String): Redemption = get("redemptions/$code")
    override suspend fun requestOtp(phone: String) = sendUnit(HttpMethod.Post, "auth/otp", OtpRequest(phone))
    override suspend fun verifyOtp(phone: String, code: String): Session = send(HttpMethod.Post, "auth/verify", OtpVerify(phone, code))

    override suspend fun merchantOffers(): List<Offer> = get("merchant/offers")
    override suspend fun merchantStats(): MerchantStats = get("merchant/stats")
    override suspend fun saveDraft(input: OfferDraftInput): Offer = send(HttpMethod.Put, "merchant/offers", input)
    override suspend fun submitOffer(id: String): Offer = AppJson.decodeFromString(exec(HttpMethod.Post, "merchant/offers/$id/submit", body = "{}").bodyAsText())
    override suspend fun setPaused(id: String, paused: Boolean): Offer =
        AppJson.decodeFromString(exec(HttpMethod.Post, "merchant/offers/$id/${if (paused) "pause" else "resume"}", body = "{}").bodyAsText())
    override suspend fun merchantRedeem(code: String): Redemption = send(HttpMethod.Post, "merchant/redeem", CodeRequest(code))

    override suspend fun adminQueue(): List<Offer> = get("admin/review-queue")
    override suspend fun adminReview(id: String, decision: ReviewDecision, note: String): Offer = send(HttpMethod.Post, "admin/review/$id", ReviewRequest(decision, note))

    override suspend fun decideAds(req: AdRequest): AdResponse = send(HttpMethod.Post, "ads/decide", req)
    override suspend fun recordAdEvents(batch: AdEventBatch): AdEventResult = send(HttpMethod.Post, "ads/events", batch)
    override suspend fun merchantWallet(): WalletView = get("merchant/wallet")
    override suspend fun topUp(req: TopUpRequest): WalletView = send(HttpMethod.Post, "merchant/wallet/topups", req)
    override suspend fun merchantCampaigns(): List<AdCampaign> = get("merchant/campaigns")
    override suspend fun createCampaign(input: CampaignInput): AdCampaign = send(HttpMethod.Post, "merchant/campaigns", input)
    override suspend fun campaignAction(id: String, action: String): AdCampaign =
        AppJson.decodeFromString(exec(HttpMethod.Post, "merchant/campaigns/$id/$action", body = "{}").bodyAsText())
    override suspend fun adminRevenue(): RevenueReport = get("admin/revenue")

    override suspend fun devTick() { exec(HttpMethod.Post, "dev/tick", body = "{}") }
    override suspend fun devAdTraffic() { exec(HttpMethod.Post, "dev/ad-traffic", body = "{}") }
}
