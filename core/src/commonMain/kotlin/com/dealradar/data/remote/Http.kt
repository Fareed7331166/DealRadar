package com.dealradar.data.remote

import com.dealradar.domain.logic.SearchPage
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AccountErasure
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.AuditPage
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.ProductInput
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

    try {
        require(seg.firstOrNull() == "v1") { "unknown version" }
        val path = seg.drop(1)
        // Sign-in and the simulation hooks belong to the demo server only; everything else is the shared URL table.
        val reply: ApiReply = when {
            method == HttpMethod.Post && path == listOf("auth", "otp") -> { backend.requestOtp(AppJson.decodeFromString<OtpRequest>(bodyText).phone); ApiReply(204, null) }
            method == HttpMethod.Post && path == listOf("auth", "verify") -> {
                val r = AppJson.decodeFromString<OtpVerify>(bodyText)
                ApiReply(200, AppJson.encodeToString(backend.verifyOtp(r.phone, r.code)))
            }
            method == HttpMethod.Post && path == listOf("dev", "tick") -> { backend.devTick(); ApiReply(204, null) }
            method == HttpMethod.Post && path == listOf("dev", "ad-traffic") -> { backend.devAdTraffic(); ApiReply(204, null) }
            else -> ApiRouter.route(backend, ApiCall(method.value, path, q.entries().associate { it.key to it.value.first() }, bodyText, principal, "demo"))
                ?: throw BackendError(404, "not_found", "No such endpoint: ${method.value} /${seg.joinToString("/")}")
        }
        if (reply.body == null) respond("", HttpStatusCode.fromValue(reply.status)) else respond(reply.body, HttpStatusCode.fromValue(reply.status), JSON_HEADERS)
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
class KtorDealRadarApi(private val client: HttpClient, private val token: suspend () -> String?) : DealRadarApi {

    /** Real server only: asks who the signed-in Firebase user is (role, merchant) once the app holds an ID token. */
    suspend fun createSession(): Session = AppJson.decodeFromString(exec(HttpMethod.Post, "auth/session", body = "{}").bodyAsText())

    // Sign-in with a code sent through WhatsApp (real server only; see WhatsAppApi.kt). None of these needs an existing sign-in.
    suspend fun whatsAppChannels(): AuthChannels = AppJson.decodeFromString(exec(HttpMethod.Get, "auth/channels").bodyAsText())
    suspend fun whatsAppSend(phone: String): WhatsAppSendReply =
        AppJson.decodeFromString(exec(HttpMethod.Post, "auth/whatsapp/send", body = AppJson.encodeToString(WhatsAppSendRequest(phone))).bodyAsText())
    suspend fun whatsAppVerify(phone: String, code: String): WhatsAppTokens =
        AppJson.decodeFromString(exec(HttpMethod.Post, "auth/whatsapp/verify", body = AppJson.encodeToString(WhatsAppVerifyRequest(phone, code))).bodyAsText())
    suspend fun whatsAppRefresh(refreshToken: String): WhatsAppTokens =
        AppJson.decodeFromString(exec(HttpMethod.Post, "auth/whatsapp/refresh", body = AppJson.encodeToString(WhatsAppRefreshRequest(refreshToken))).bodyAsText())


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
    override suspend fun adminCredit(req: AdminCreditRequest): WalletView = send(HttpMethod.Post, "admin/wallet/credits", req)
    override suspend fun adminMerchants(): List<AdminMerchant> = get("admin/merchants")
    override suspend fun adminCreateMerchant(input: MerchantInput): AdminMerchant = send(HttpMethod.Post, "admin/merchants", input)
    override suspend fun adminProducts(): List<AdminProduct> = get("admin/products")
    override suspend fun adminCreateProduct(input: ProductInput): AdminProduct = send(HttpMethod.Post, "admin/products", input)
    override suspend fun adminUpdateMerchant(id: String, input: MerchantUpdate): AdminMerchant = send(HttpMethod.Put, "admin/merchants/$id", input)
    override suspend fun adminSuspendMerchant(id: String, suspended: Boolean): AdminMerchant =
        AppJson.decodeFromString(exec(HttpMethod.Post, "admin/merchants/$id/${if (suspended) "suspend" else "reinstate"}", body = "{}").bodyAsText())
    override suspend fun adminDeleteMerchant(id: String) { exec(HttpMethod.Delete, "admin/merchants/$id") }
    override suspend fun adminAddBranch(merchantId: String, input: BranchInput): AdminMerchant = send(HttpMethod.Post, "admin/merchants/$merchantId/branches", input)
    override suspend fun adminUpdateBranch(id: String, input: BranchInput): AdminMerchant = send(HttpMethod.Put, "admin/branches/$id", input)
    override suspend fun adminDeleteBranch(id: String): AdminMerchant = AppJson.decodeFromString(exec(HttpMethod.Delete, "admin/branches/$id").bodyAsText())
    override suspend fun adminProduct(id: String): AdminProductDetail = get("admin/products/$id")
    override suspend fun adminUpdateProduct(id: String, input: ProductInput): AdminProduct = send(HttpMethod.Put, "admin/products/$id", input)
    override suspend fun adminDeleteProduct(id: String) { exec(HttpMethod.Delete, "admin/products/$id") }
    override suspend fun adminAudit(limit: Int, before: Long?): AuditPage = get("admin/audit", mapOf("limit" to limit.toString(), "before" to before?.toString()))
    override suspend fun deleteMyAccount(): AccountErasure = AppJson.decodeFromString(exec(HttpMethod.Delete, "me").bodyAsText())

    override suspend fun devTick() { exec(HttpMethod.Post, "dev/tick", body = "{}") }
    override suspend fun devAdTraffic() { exec(HttpMethod.Post, "dev/ad-traffic", body = "{}") }
}
