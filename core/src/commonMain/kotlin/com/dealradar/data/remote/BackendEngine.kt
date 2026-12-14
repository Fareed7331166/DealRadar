package com.dealradar.data.remote

import com.dealradar.domain.logic.Fmt
import com.dealradar.art.FoodArt
import com.dealradar.domain.logic.OfferRules
import com.dealradar.domain.logic.OfferValidator
import com.dealradar.domain.logic.SearchDoc
import com.dealradar.domain.logic.SearchEngine
import com.dealradar.domain.logic.SearchPage
import com.dealradar.domain.logic.SearchRequest
import com.dealradar.domain.logic.Emails
import com.dealradar.domain.logic.PhoneNumbers
import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AccountErasure
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AdminProductDetail
import com.dealradar.domain.model.AuditEntry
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
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.toDraftInput
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.OfferTerms
import com.dealradar.domain.model.ProductComparison
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.SourceInfo
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.VerificationStatus
import com.dealradar.domain.model.DailyStat
import com.dealradar.domain.model.MerchantStats
import com.dealradar.domain.model.PriceObservation
import kotlinx.datetime.Instant
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** A failure the "server" reports; the HTTP layer turns it into a status code + [ApiError] body. */
class BackendError(val status: Int, val code: String, message: String) : Exception(message)

/** Who is calling. Parsed from the bearer token by the HTTP layer; the backend only deals with this value. */
data class Principal(val role: Role, val phone: String? = null, val merchantId: String? = null) {
    enum class Role { Anonymous, Consumer, Merchant, Admin }
    companion object { val ANON = Principal(Role.Anonymous) }
}

/**
 * What differs between the in-app demo server and the real one. The rules themselves (visibility, ownership, review,
 * single-use codes, ad billing) are identical: they are the same code.
 *
 * @param selfServeTopUp merchants may credit their own wallet. Demo only: on a real server this would be free money, so
 *   money enters the wallet only when an admin records a payment that was actually received ([BackendEngine.adminCredit]).
 * @param seedDemoCampaigns create four funded demo boosts (with made-up wallet money) at start.
 * @param reportsNeedSignIn anonymous callers can't report an offer.
 * @param reservedOwnerEmails email addresses (lower case) that already mean something else, such as the operator's own admin emails. An admin
 *   can't make one of them a new merchant's sign-in: the admin role would win and the merchant could never sign in.
 * @param demoAdminPhones phone numbers (digits only, with the country code) that the demo sign-in ([BackendEngine.verifyOtp], fixed code)
 *   signs in as an admin. **None by default: the app's demo has no admin account**, so nobody can become an admin by signing in to it.
 *   Only tests turn one on, to exercise the admin rules. A real deployment signs in through Firebase, never through this path.
 */
data class EngineConfig(
    val selfServeTopUp: Boolean = true,
    val seedDemoCampaigns: Boolean = true,
    /** Reports can hide an offer (see FLAG_SUSPEND_THRESHOLD), so on a real server only signed-in phones may file them. */
    val reportsNeedSignIn: Boolean = false,
    val reservedOwnerEmails: Set<String> = emptySet(),
    val demoAdminPhones: Set<String> = emptySet(),
) {
    companion object {
        /** Settings for a real deployment: no free money, no fake campaigns, no anonymous reports. */
        val Production = EngineConfig(selfServeTopUp = false, seedDemoCampaigns = false, reportsNeedSignIn = true)
    }
}

/**
 * The backend's rules and state, in memory. Two things host it:
 *  - the app itself, behind a Ktor MockEngine ([MockBackend], the demo / offline mode), and
 *  - the `:server` module, behind real HTTP, which persists [snapshot]s to Firestore.
 *
 * It enforces the rules the product spec demands of the server: unapproved offers are never public, merchants only touch
 * their own offers, reports are rate limited, redemption codes are single-use, and edits to a live offer re-enter review.
 * It is NOT thread-safe: the host must serialize calls.
 */
class BackendEngine(
    private val clock: () -> Instant,
    seed: SeedState = SeedData.build(clock()),
    val config: EngineConfig = EngineConfig(),
    private val idGen: ((String) -> String)? = null,
    /** Source of redemption codes. A real server must pass a cryptographically secure one; the default is a fixed seed for repeatable tests. */
    private val rnd: Random = Random(2026),
) {
    private val s = seed
    private val redemptions = mutableMapOf<String, Redemption>()
    private val redemptionOwner = mutableMapOf<String, String>()
    private val reportTimes = mutableMapOf<String, ArrayDeque<Instant>>()
    /** "offerId|reporter": one report per person per offer (real server only), so a single phone can't suspend an offer on its own. */
    private val reporters = mutableSetOf<String>()
    /** Sign-in phone (+92 form) -> merchant id, for merchants an admin created. Private: see [merchantOwnedBy]. */
    private val owners = mutableMapOf<String, String>()
    /** The admin activity log, newest first. See [record]. */
    private val audit = mutableListOf<AuditEntry>()
    private var auditSeq = 0L
    private var idCounter = 1000
    private var tickCount = 0
    private val ads = AdServer(clock, s, ::nextId, config)
    private val catalog = CatalogAdmin(
        s, owners, ::now, ::nextId, reserved = config.reservedOwnerEmails,
        historyOf = { merchantId, offerIds -> when {
            redemptions.values.any { it.offerId in offerIds } -> "customers have already claimed codes for its offers"
            ads.hasHistory(merchantId) -> "it has ad balance or boost history"
            else -> null
        } },
        offersRemoved = { ids -> reporters.removeAll { it.substringBefore('|') in ids } },
    )

    private fun now() = clock()
    private fun nextId(prefix: String) = idGen?.invoke(prefix) ?: "${prefix}_${++idCounter}"

    // ---- persistence -------------------------------------------------------------------------------------------

    fun snapshot(): EngineSnapshot {
        val ad = ads.exportState()
        return EngineSnapshot(
            merchants = s.merchants, branches = s.branches, products = s.products, offers = s.offers.toList(), sellerPrices = s.sellerPrices.toList(),
            history = s.history.map { (v, pts) -> StoredHistory(v, pts.toList()) },
            redemptions = redemptions.values.map { StoredRedemption(redemptionOwner[it.code].orEmpty(), it) },
            campaigns = ad.campaigns,
            // seq = position counted from the oldest, so the exact order (newest first) comes back even when two entries share a millisecond.
            ledger = ad.ledger.flatMap { (mid, entries) -> entries.mapIndexed { i, e -> StoredLedger(mid, e, seq = entries.size - 1 - i) } },
            topUpKeys = ad.topUpKeys.map { (k, id) -> StoredTopUpKey(k, id) },
            days = ad.days.map { (d, t) -> StoredDay(d, t.first, t.second, t.third) },
            reports = reporters.map { StoredReport(it.substringBefore('|'), it.substringAfter('|')) },
            owners = owners.map { (phone, merchantId) -> StoredOwner(phone, merchantId) },
            audit = audit.toList(),
        )
    }

    /** Replaces everything with [snap]. Used at start-up, and to roll back after a write to the database failed. */
    fun restore(snap: EngineSnapshot) {
        s.merchants = snap.merchants; s.branches = snap.branches; s.products = snap.products
        s.offers.clear(); s.offers.addAll(snap.offers.sortedByDescending { it.createdAt })
        s.sellerPrices.clear(); s.sellerPrices.addAll(snap.sellerPrices)
        s.history.clear(); snap.history.forEach { s.history[it.variantId] = it.points.sortedBy { p -> p.at }.toMutableList() }
        reporters.clear(); snap.reports.forEach { reporters.add("${it.offerId}|${it.reporter}") }
        owners.clear(); snap.owners.forEach { owners[it.phone] = it.merchantId }
        audit.clear(); audit.addAll(snap.audit.sortedByDescending { it.seq }); auditSeq = audit.firstOrNull()?.seq ?: 0L
        redemptions.clear(); redemptionOwner.clear()
        snap.redemptions.forEach { redemptions[it.redemption.code] = it.redemption; redemptionOwner[it.redemption.code] = it.owner }
        ads.importState(AdServer.State(
            campaigns = snap.campaigns,
            ledger = snap.ledger.sortedByDescending { it.seq }.groupBy({ it.merchantId }, { it.entry }),
            topUpKeys = snap.topUpKeys.associate { it.key to it.entryId },
            days = snap.days.associate { it.day to Triple(it.milli, it.views, it.taps) },
        ))
    }

    // ---- auth (demo server only: a real deployment signs in with Firebase, see :server) --------------------------

    fun requestOtp(phone: String) {
        if (phone.filter { it.isDigit() }.length < 10) throw BackendError(422, "invalid_phone", "Enter a valid mobile number.")
    }

    fun verifyOtp(phone: String, code: String): Session {
        if (code != DEMO_OTP) throw BackendError(401, "invalid_code", "That code is incorrect. Use $DEMO_OTP in this demo.")
        val digits = phone.filter { it.isDigit() }
        return when (digits) {
            in config.demoAdminPhones -> Session(token(Principal.Role.Admin, phone, null), "admin")
            DEMO_MERCHANT_DIGITS -> Session(token(Principal.Role.Merchant, phone, SeedData.DEMO_MERCHANT_ID), "merchant", SeedData.DEMO_MERCHANT_ID)
            else -> merchantOwnedBy(phone)?.let { Session(token(Principal.Role.Merchant, phone, it), "merchant", it) }
                ?: Session(token(Principal.Role.Consumer, phone, null), "consumer")
        }
    }

    /**
     * The merchant this account signs in as (because an admin created that merchant for it), or null. Hosts use it to decide someone's role.
     * An account is the lower-case email of a Google or Apple sign-in; a phone number (+92 form) still resolves too, for merchants that
     * were set up under one before sign-in moved to Google and Apple.
     */
    fun merchantOwnedBy(account: String): String? = owners[Emails.normalize(account) ?: PhoneNumbers.normalizePk(account) ?: account]

    private fun token(role: Principal.Role, phone: String, merchantId: String?) = "${role.name}|$phone|${merchantId.orEmpty()}"

    fun principalFor(bearer: String?): Principal {
        if (bearer.isNullOrBlank()) return Principal.ANON
        val p = bearer.split('|')
        if (p.size < 3) return Principal.ANON
        val role = Principal.Role.entries.firstOrNull { it.name == p[0] } ?: return Principal.ANON
        return Principal(role, p[1], p[2].ifBlank { null })
    }

    private fun require(p: Principal, role: Principal.Role) {
        if (p.role == Principal.Role.Anonymous) throw BackendError(401, "unauthenticated", "Please sign in.")
        if (p.role != role && !(role == Principal.Role.Consumer)) throw BackendError(403, "forbidden", "Your account can't do that.")
    }

    // ---- public catalogue ------------------------------------------------------------------------------------

    private fun publicOffers() = s.offers.filter { OfferRules.isPublic(it, now()) }

    fun feed(city: String, category: Category?, cursor: String?, limit: Int): FeedPage {
        val all = publicOffers().filter { it.city == city && (category == null || it.category == category) }
            .sortedByDescending { it.saves }
        val from = cursor?.toIntOrNull() ?: 0
        val to = minOf(all.size, from + limit.coerceIn(1, 50))
        val next = if (to < all.size) to.toString() else null
        return FeedPage(all.subList(minOf(from, all.size), to), next, now())
    }

    fun directory(@Suppress("UNUSED_PARAMETER") city: String) = Directory(s.merchants, s.branches, s.products)

    fun search(req: SearchRequest): SearchPage = SearchEngine.search(docs(), req, now())

    private fun docs() = s.offers.map { o ->
        SearchDoc(o, s.merchants.firstOrNull { it.id == o.merchantId }, s.branches.filter { it.id in o.branchIds })
    }

    fun offer(id: String): Offer {
        val o = s.offers.firstOrNull { it.id == id } ?: throw BackendError(404, "not_found", "We couldn't find that offer.")
        return when (OfferRules.visibility(o, now())) {
            com.dealradar.domain.logic.Visibility.Live -> o
            com.dealradar.domain.logic.Visibility.Ended -> throw BackendError(410, "offer_ended", "This offer has ended.")
            else -> throw BackendError(404, "offer_unavailable", "This offer isn't available right now.")
        }
    }

    fun compare(productId: String, variantId: String?): ProductComparison {
        val product = s.products.firstOrNull { it.id == productId } ?: throw BackendError(404, "not_found", "Unknown product.")
        val variant = product.variants.firstOrNull { it.id == variantId } ?: product.variants.first()
        return ProductComparison(
            product, variant.id,
            s.sellerPrices.filter { it.variantId == variant.id },
            s.history[variant.id].orEmpty(),
        )
    }

    /** [callerKey] identifies who is reporting (phone, or network address when anonymous) so one person can't lock everyone out. */
    fun report(p: Principal, r: OfferReport, callerKey: String = "") {
        if (config.reportsNeedSignIn && p.role == Principal.Role.Anonymous) throw BackendError(401, "unauthenticated", "Please sign in to report an offer.")
        val who = p.phone ?: callerKey
        val t = now()
        reportTimes.values.removeAll { q -> while (q.isNotEmpty() && t - q.first() > 1.minutes) q.removeFirst(); q.isEmpty() }
        val times = reportTimes.getOrPut(who) { ArrayDeque() }
        if (times.size >= 3) throw BackendError(429, "rate_limited", "You're reporting too fast. Please wait a minute.")
        times.addLast(t)
        val i = s.offers.indexOfFirst { it.id == r.offerId }
        if (i < 0) throw BackendError(404, "not_found", "We couldn't find that offer.")
        // Real server: one report per person per offer. (The demo has one anonymous "person", and its tests pull an offer by reporting it three times.)
        if (config.reportsNeedSignIn && !reporters.add("${r.offerId}|$who")) return
        s.offers[i] = s.offers[i].copy(flagCount = s.offers[i].flagCount + 1)
    }

    // ---- redemption --------------------------------------------------------------------------------------------

    fun requestRedemption(p: Principal, offerId: String, branchId: String?): Redemption {
        require(p, Principal.Role.Consumer)
        val offer = offer(offerId)   // throws 404/410 unless live
        val existing = redemptions.values.firstOrNull { it.offerId == offerId && redemptionOwner[it.code] == p.phone && it.status == RedemptionStatus.Active }
        if (existing != null) return existing
        val branch = s.branches.firstOrNull { it.id == branchId } ?: s.branches.firstOrNull { it.id in offer.branchIds }
        var code: String
        do { code = "DR-" + randomCode(4) + "-" + randomCode(4) } while (code in redemptions)
        val merchant = s.merchants.first { it.id == offer.merchantId }
        val red = Redemption(
            id = nextId("red"), offerId = offer.id, offerTitle = offer.title, merchantName = merchant.name, branchName = branch?.name,
            code = code, status = RedemptionStatus.Active, createdAt = now(), expiresAt = minOf(offer.expiresAt, now() + 24.hours),
        )
        redemptions[code] = red
        redemptionOwner[code] = p.phone.orEmpty()
        return red
    }

    fun redemptionStatus(code: String): Redemption {
        val r = redemptions[code] ?: throw BackendError(404, "not_found", "Code not found.")
        return if (r.status == RedemptionStatus.Active && now() >= r.expiresAt) r.copy(status = RedemptionStatus.Expired).also { redemptions[code] = it } else r
    }

    fun merchantRedeem(p: Principal, code: String): Redemption {
        require(p, Principal.Role.Merchant)
        val normalized = code.trim().uppercase()
        val r = redemptions[normalized] ?: throw BackendError(404, "code_not_found", "That code doesn't exist.")
        val offer = s.offers.first { it.id == r.offerId }
        if (offer.merchantId != p.merchantId) throw BackendError(403, "wrong_merchant", "This code belongs to a different merchant.")
        val current = redemptionStatus(normalized)
        if (current.status == RedemptionStatus.Redeemed) throw BackendError(409, "already_redeemed", "This code was already used.")
        if (current.status == RedemptionStatus.Expired) throw BackendError(409, "expired", "This code has expired.")
        val saved = when (val d = offer.discount) {
            is Discount.Amount -> d.off
            is Discount.Percent -> offer.originalPrice?.let { Money(it.minor * d.percent / 100) }
            is Discount.FixedPrice -> offer.originalPrice?.let { it - d.price }
            else -> null
        }
        val done = current.copy(status = RedemptionStatus.Redeemed, redeemedAt = now(), savedAmount = saved)
        redemptions[normalized] = done
        return done
    }

    private fun randomCode(n: Int): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"   // no 0/O/1/I to avoid misreads at the counter
        return buildString { repeat(n) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }

    // ---- merchant ----------------------------------------------------------------------------------------------

    private fun mine(p: Principal): String {
        require(p, Principal.Role.Merchant)
        return p.merchantId ?: throw BackendError(403, "forbidden", "No merchant on this account.")
    }

    fun merchantOffers(p: Principal): List<Offer> {
        val mid = mine(p)
        return s.offers.filter { it.merchantId == mid }.sortedByDescending { it.createdAt }
    }

    fun merchantStats(p: Principal): MerchantStats {
        val mid = mine(p)
        val r = Random(mid.hashCode())
        val todayRedeemed = redemptions.values.count { it.status == RedemptionStatus.Redeemed && s.offers.first { o -> o.id == it.offerId }.merchantId == mid && it.redeemedAt != null && now() - it.redeemedAt!! < 24.hours }
        val days = (13 downTo 0).map { d ->
            val weekend = d % 7 in 0..1
            val views = (90 + r.nextInt(140)) * (if (weekend) 14 else 10) / 10
            val saves = views * (9 + r.nextInt(7)) / 100
            val reds = saves * (22 + r.nextInt(18)) / 100 + if (d == 0) todayRedeemed else 0
            DailyStat(d, views, saves, reds)
        }
        return MerchantStats(mid, days)
    }

    fun saveDraft(p: Principal, input: OfferDraftInput): Offer {
        val mid = mine(p)
        val merchant = s.merchants.first { it.id == mid }
        val discount = input.toDiscount() ?: Discount.Percent(10)
        // An offer can only be valid at this business's own branches: never at one that does not exist or that belongs to someone else.
        val own = s.branches.filter { it.merchantId == mid }.map { it.id }.toSet()
        if (input.branchIds.any { it !in own }) throw BackendError(422, "validation_failed", "Pick only branches that belong to this business.")
        val existingIdx = input.id?.let { id -> s.offers.indexOfFirst { it.id == id } } ?: -1
        if (existingIdx >= 0 && s.offers[existingIdx].merchantId != mid) throw BackendError(403, "forbidden", "That offer belongs to another merchant.")
        val t = now()
        val base = if (existingIdx >= 0) s.offers[existingIdx] else null
        val src = SourceInfo(SourceType.MerchantSubmitted, "merchant:$mid", t, t, VerificationStatus.Unverified)
        val offer = (base ?: Offer(
            id = nextId("o"), title = "", merchantId = mid, branchIds = emptyList(), category = input.category, discount = discount,
            terms = OfferTerms(emptyList(), emptyList()), source = src, startsAt = input.startsAt, expiresAt = input.expiresAt, state = OfferState.Draft,
        )).copy(
            title = input.title.trim(), subtitle = input.subtitle.trim(), category = input.category, discount = discount,
            originalPrice = input.originalPriceRupees?.let(Money::rupees), offerPrice = input.offerPriceRupees?.let(Money::rupees),
            terms = OfferTerms(input.conditions.filter { it.isNotBlank() }, input.steps.filter { it.isNotBlank() }, input.minSpendRupees?.let(Money::rupees)),
            branchIds = input.branchIds, startsAt = input.startsAt, expiresAt = input.expiresAt, art = artFor(input),
            cardOffers = input.cardOffers, cardOnly = input.cardOnly && input.cardOffers.isNotEmpty(),
            tags = (input.title.lowercase().split(' ').filter { it.length > 3 } + merchant.name.lowercase()).take(6),
            // Editing anything live pulls it back to Draft: a merchant can't swap terms under an approved listing.
            state = OfferState.Draft, source = src, reviewNote = null, flagCount = base?.flagCount ?: 0,
        )
        if (existingIdx >= 0) s.offers[existingIdx] = offer else s.offers.add(0, offer)
        return offer
    }

    /**
     * The picture for a food or café offer whose merchant left the default icon ("tag"): a pizza, a burger, a cup of coffee ...
     * judged by what the offer says. A glyph the merchant chose is never changed, and neither is any other category.
     */
    private fun artFor(input: OfferDraftInput): OfferArt {
        val art = input.art
        if (art.glyph != "tag" && art.glyph.isNotBlank()) return art
        if (input.category != Category.Food && input.category != Category.Cafe) return art
        val picked = FoodArt.suggest(input.title + " " + input.subtitle) ?: return art
        return art.copy(glyph = picked)
    }

    /** A suspended merchant can't put anything new in front of shoppers. It still signs in, and can see and edit its offers. */
    private fun requireNotSuspended(merchantId: String) {
        if (s.merchants.firstOrNull { it.id == merchantId }?.suspended == true)
            throw BackendError(403, "merchant_suspended", "This business is suspended. Please contact DealRadar support.")
    }

    fun submitOffer(p: Principal, id: String): Offer {
        val mid = mine(p)
        requireNotSuspended(mid)
        val i = s.offers.indexOfFirst { it.id == id && it.merchantId == mid }
        if (i < 0) throw BackendError(404, "not_found", "Offer not found.")
        val o = s.offers[i]
        if (o.state !in setOf(OfferState.Draft, OfferState.ChangesRequested, OfferState.Rejected))
            throw BackendError(409, "invalid_state", "Only drafts can be submitted for review.")
        val errors = OfferValidator.validate(o.toDraftInput(), now())
        if (errors.isNotEmpty()) throw BackendError(422, "validation_failed", errors.joinToString(" ") { it.message })
        val sub = o.copy(state = OfferState.Submitted, source = o.source.copy(verification = VerificationStatus.Pending, updatedAt = now()), reviewNote = null)
        s.offers[i] = sub
        return sub
    }

    fun setPaused(p: Principal, id: String, paused: Boolean): Offer {
        val mid = mine(p)
        val i = s.offers.indexOfFirst { it.id == id && it.merchantId == mid }
        if (i < 0) throw BackendError(404, "not_found", "Offer not found.")
        val o = s.offers[i]
        if (!paused) requireNotSuspended(mid)
        val next = when {
            paused && (o.state == OfferState.Active || o.state == OfferState.Approved) -> OfferState.Paused
            !paused && o.state == OfferState.Paused -> OfferState.Active
            else -> throw BackendError(409, "invalid_state", "That offer can't be ${if (paused) "paused" else "resumed"} right now.")
        }
        return o.copy(state = next).also { s.offers[i] = it }
    }

    // ---- ads -----------------------------------------------------------------------------------------------------

    fun decideAds(req: AdRequest): AdResponse = ads.decide(req)

    /** Anonymous callers may report events; a signed-in merchant's own traffic is never billed. */
    fun recordAdEvents(p: Principal, batch: AdEventBatch): AdEventResult =
        ads.record(batch, if (p.role == Principal.Role.Merchant) p.merchantId else null)

    fun merchantWallet(p: Principal): WalletView = ads.wallet(mine(p))
    fun topUp(p: Principal, req: TopUpRequest): WalletView {
        val mid = mine(p)
        if (!config.selfServeTopUp) throw BackendError(
            403, "payments_manual",
            "To add ad balance, pay DealRadar by bank transfer, Raast, JazzCash or Easypaisa and send us the reference. We add it to your balance once the payment is confirmed.",
        )
        return ads.topUp(mid, req)
    }

    /**
     * Records money DealRadar actually received (bank transfer, Raast, a wallet app...) against a merchant's ad balance.
     * [reference] is the payment's own reference; repeating it credits nothing more, so a double click or a retry is safe.
     */
    fun adminCredit(p: Principal, req: AdminCreditRequest): WalletView {
        require(p, Principal.Role.Admin)
        if (s.merchants.none { it.id == req.merchantId }) throw BackendError(404, "not_found", "No merchant with that id.")
        val ref = req.reference.trim()
        val repeated = ads.hasTopUpKey(req.merchantId, ref)
        val wallet = ads.topUp(req.merchantId, TopUpRequest(req.amount, req.method, ref), note = "Payment received ($ref)")
        // A repeated reference credits nothing more, so it is not a new event either.
        if (!repeated) record(p, "wallet.credit", "merchant:${req.merchantId}", "Recorded a payment of ${Fmt.money(req.amount)} for ${merchantName(req.merchantId)} (reference $ref).")
        return wallet
    }
    fun merchantCampaigns(p: Principal): List<AdCampaign> = ads.campaignsOf(mine(p))
    fun createCampaign(p: Principal, input: CampaignInput): AdCampaign = ads.create(mine(p), input)

    fun campaignAction(p: Principal, id: String, action: String): AdCampaign {
        val mid = mine(p)
        return when (action) {
            "pause" -> ads.setPaused(mid, id, true)
            "resume" -> ads.setPaused(mid, id, false)
            "stop" -> ads.stop(mid, id)
            else -> throw BackendError(404, "not_found", "Unknown action.")
        }
    }

    fun adminRevenue(p: Principal): RevenueReport { require(p, Principal.Role.Admin); return ads.report() }

    fun devAdTraffic() = ads.simulateTraffic()

    // ---- admin ---------------------------------------------------------------------------------------------------

    fun adminQueue(p: Principal): List<Offer> {
        require(p, Principal.Role.Admin)
        return s.offers.filter { it.state == OfferState.Submitted }.sortedBy { it.source.updatedAt }
    }

    fun adminReview(p: Principal, id: String, decision: ReviewDecision, note: String): Offer {
        require(p, Principal.Role.Admin)
        val i = s.offers.indexOfFirst { it.id == id }
        if (i < 0) throw BackendError(404, "not_found", "Offer not found.")
        val o = s.offers[i]
        if (o.state != OfferState.Submitted) throw BackendError(409, "invalid_state", "This offer isn't waiting for review.")
        val t = now()
        val updated = when (decision) {
            ReviewDecision.Approve -> {
                if (s.merchants.firstOrNull { it.id == o.merchantId }?.suspended == true)
                    throw BackendError(409, "merchant_suspended", "This merchant is suspended. Reinstate it before approving its offers.")
                val errors = OfferValidator.validate(o.toDraftInput().copy(startsAt = maxOf(o.startsAt, t - 1.hours)), t)
                if (errors.isNotEmpty()) throw BackendError(422, "validation_failed", errors.joinToString(" ") { it.message })
                o.copy(
                    state = if (o.startsAt <= t) OfferState.Active else OfferState.Approved, reviewNote = note.ifBlank { null },
                    source = o.source.copy(verification = VerificationStatus.Verified, reviewedAt = t, reviewedBy = "DealRadar review team", checkedAt = t),
                )
            }
            ReviewDecision.Reject -> o.copy(state = OfferState.Rejected, reviewNote = note.ifBlank { "Does not meet listing guidelines." })
            ReviewDecision.RequestChanges -> o.copy(state = OfferState.ChangesRequested, reviewNote = note.ifBlank { "Please review and resubmit." })
        }
        s.offers[i] = updated
        val what = when (decision) { ReviewDecision.Approve -> "Approved" to "approve"; ReviewDecision.Reject -> "Rejected" to "reject"; ReviewDecision.RequestChanges -> "Asked for changes to" to "request_changes" }
        record(p, "offer.${what.second}", "offer:$id", "${what.first} the offer “${o.title}” from ${merchantName(o.merchantId)}.")
        return updated
    }

    // ---- admin: catalogue ------------------------------------------------------------------------------------------

    // ---- an admin posts offers on a merchant's behalf ----------------------------------------------------------------

    /** The merchant's own view of itself, for an admin acting for it. 404 if there is no such merchant. */
    private fun actingFor(p: Principal, merchantId: String): Principal {
        require(p, Principal.Role.Admin)
        if (s.merchants.none { it.id == merchantId }) throw BackendError(404, "not_found", "Merchant not found.")
        return Principal(Principal.Role.Merchant, p.phone, merchantId)
    }

    /** Every offer of [merchantId], drafts and paused ones included, newest first. */
    fun adminMerchantOffers(p: Principal, merchantId: String): List<Offer> = merchantOffers(actingFor(p, merchantId))

    /**
     * Posts (or edits) an offer for [merchantId] and makes it live in one step: it is saved, submitted and approved, with the same checks a
     * merchant's offer gets. An admin's own post needs no second reviewer. All or nothing: if any step refuses, nothing is changed.
     */
    fun adminPostOffer(p: Principal, merchantId: String, input: OfferDraftInput): Offer {
        val asMerchant = actingFor(p, merchantId)
        requireNotSuspended(merchantId)
        val before = snapshot()
        try {
            val draft = saveDraft(asMerchant, input)
            submitOffer(asMerchant, draft.id)
            val live = adminReview(p, draft.id, ReviewDecision.Approve, "")
            record(p, "offer.post", "offer:${live.id}", "Posted “${live.title}” for ${merchantName(merchantId)}.")
            return live
        } catch (e: BackendError) {
            restore(before)
            throw e
        }
    }

    /** Pauses or resumes one of [merchantId]'s offers. */
    fun adminSetOfferPaused(p: Principal, merchantId: String, offerId: String, paused: Boolean): Offer {
        val asMerchant = actingFor(p, merchantId)
        return setPaused(asMerchant, offerId, paused).also {
            record(p, if (paused) "offer.pause" else "offer.resume", "offer:${it.id}", "${if (paused) "Paused" else "Resumed"} “${it.title}” for ${merchantName(merchantId)}.")
        }
    }

    fun adminMerchants(p: Principal): List<AdminMerchant> { require(p, Principal.Role.Admin); return catalog.merchants() }
    fun adminProducts(p: Principal): List<AdminProduct> { require(p, Principal.Role.Admin); return catalog.products() }
    fun adminProduct(p: Principal, id: String): AdminProductDetail { require(p, Principal.Role.Admin); return catalog.productDetail(id) }

    fun adminCreateMerchant(p: Principal, input: MerchantInput): AdminMerchant {
        require(p, Principal.Role.Admin)
        return catalog.createMerchant(input).also { record(p, "merchant.create", "merchant:${it.merchant.id}", "Added the merchant “${it.merchant.name}”.") }
    }

    fun adminCreateProduct(p: Principal, input: ProductInput): AdminProduct {
        require(p, Principal.Role.Admin)
        return catalog.createProduct(input).also { record(p, "product.create", "product:${it.product.id}", "Added the product “${it.product.brand} ${it.product.name}”.") }
    }

    fun adminUpdateMerchant(p: Principal, id: String, input: MerchantUpdate): AdminMerchant {
        require(p, Principal.Role.Admin)
        val was = merchantName(id)
        val numbersBefore = owners.filterValues { it == id }.keys
        return catalog.updateMerchant(id, input).also {
            val renamed = if (it.merchant.name != was) " (it was “$was”)" else ""
            val signIn = if (owners.filterValues { v -> v == id }.keys != numbersBefore) " Changed its sign-in email." else ""
            record(p, "merchant.update", "merchant:$id", "Edited the merchant “${it.merchant.name}”$renamed.$signIn")
        }
    }

    fun adminSuspendMerchant(p: Principal, id: String, suspended: Boolean): AdminMerchant {
        require(p, Principal.Role.Admin)
        val was = s.merchants.firstOrNull { it.id == id }?.suspended
        val result = if (suspended) catalog.suspend(id) else catalog.reinstate(id)
        // Suspending twice does nothing, so it is not logged twice.
        if (was != result.merchant.suspended) record(p, if (suspended) "merchant.suspend" else "merchant.reinstate", "merchant:$id",
            "${if (suspended) "Suspended" else "Reinstated"} the merchant “${result.merchant.name}”.")
        return result
    }

    fun adminDeleteMerchant(p: Principal, id: String) {
        require(p, Principal.Role.Admin)
        val name = merchantName(id)
        catalog.deleteMerchant(id)
        record(p, "merchant.delete", "merchant:$id", "Deleted the merchant “$name”.")
    }

    fun adminAddBranch(p: Principal, merchantId: String, input: BranchInput): AdminMerchant {
        require(p, Principal.Role.Admin)
        return catalog.addBranch(merchantId, input).also { record(p, "branch.add", "merchant:$merchantId", "Added the branch “${input.name.trim()}” to ${it.merchant.name}.") }
    }

    fun adminUpdateBranch(p: Principal, id: String, input: BranchInput): AdminMerchant {
        require(p, Principal.Role.Admin)
        val was = s.branches.firstOrNull { it.id == id }?.name ?: id
        return catalog.updateBranch(id, input).also { record(p, "branch.update", "branch:$id", "Edited the branch “$was” of ${it.merchant.name}.") }
    }

    fun adminDeleteBranch(p: Principal, id: String): AdminMerchant {
        require(p, Principal.Role.Admin)
        val was = s.branches.firstOrNull { it.id == id }?.name ?: id
        return catalog.deleteBranch(id).also { record(p, "branch.delete", "branch:$id", "Removed the branch “$was” from ${it.merchant.name}.") }
    }

    fun adminUpdateProduct(p: Principal, id: String, input: ProductInput): AdminProduct {
        require(p, Principal.Role.Admin)
        return catalog.updateProduct(id, input).also {
            record(p, "product.update", "product:$id", "Edited the product “${it.product.brand} ${it.product.name}”" + (if (input.markAllChecked) " and marked all its prices as checked." else "."))
        }
    }

    fun adminDeleteProduct(p: Principal, id: String) {
        require(p, Principal.Role.Admin)
        val name = productName(id)
        catalog.deleteProduct(id)
        record(p, "product.delete", "product:$id", "Deleted the product “$name”.")
    }

    // ---- admin: activity log ---------------------------------------------------------------------------------------

    /** The newest [limit] entries (1 to 500) older than [before], or all of them when it is null. */
    fun adminAudit(p: Principal, limit: Int, before: Long?): AuditPage {
        require(p, Principal.Role.Admin)
        val rows = audit.filter { before == null || it.seq < before }
        val n = limit.coerceIn(1, MAX_AUDIT_PAGE)
        return AuditPage(rows.take(n), hasMore = rows.size > n)
    }

    /** Appends to the log. [actor] is who did it (null: the server itself). Called only after an action succeeded, so refused requests leave no trace. */
    private fun record(actor: Principal?, action: String, target: String, summary: String) {
        audit.add(0, AuditEntry(nextId("au"), ++auditSeq, now(), actor?.phone?.takeIf { it.isNotBlank() } ?: AuditEntry.SYSTEM, action, target, summary))
        while (audit.size > MAX_AUDIT) audit.removeAt(audit.lastIndex)
    }

    private fun merchantName(id: String) = s.merchants.firstOrNull { it.id == id }?.name ?: id
    private fun productName(id: String) = s.products.firstOrNull { it.id == id }?.let { "${it.brand} ${it.name}" } ?: id

    // ---- account deletion ------------------------------------------------------------------------------------------

    /**
     * Erases what the server holds about the caller: their unused and expired codes, the reports they made, and their link to any used code.
     * What stays is what is not about them: offers' report counts, the merchants' own records of codes that were used (no longer linked to
     * a person), money records, and the admin log (where a deleted team member shows as "former team member").
     * A merchant owner's sign-in is removed with the account; a merchant left with no sign-in is suspended, so nothing stays
     * live with nobody able to manage it. An admin can give it a new owner and reinstate it. The host deletes the person's Firebase user.
     * Calling it again after it succeeded finds nothing and succeeds.
     */
    fun deleteAccount(p: Principal): AccountErasure {
        val phone = p.phone
        if (p.role == Principal.Role.Anonymous || phone.isNullOrBlank()) throw BackendError(401, "unauthenticated", "Please sign in.")
        val norm = PhoneNumbers.normalizePk(phone) ?: phone
        fun mine(raw: String) = raw == phone || (PhoneNumbers.normalizePk(raw) ?: raw) == norm

        var removed = 0; var unlinked = 0
        for (code in redemptions.keys.filter { redemptionOwner[it]?.let(::mine) == true }) {
            if (redemptions.getValue(code).status == RedemptionStatus.Redeemed) { redemptionOwner[code] = ""; unlinked++ }
            else { redemptions.remove(code); redemptionOwner.remove(code); removed++ }
        }
        val reports = reporters.filter { mine(it.substringAfter('|')) }
        reporters.removeAll(reports.toSet())
        reportTimes.keys.removeAll { mine(it) }

        var suspended: String? = null
        val ownedKeys = owners.keys.filter(::mine)
        val merchantId = ownedKeys.firstNotNullOfOrNull { owners[it] }
        ownedKeys.forEach { owners.remove(it) }
        if (merchantId != null && owners.values.none { it == merchantId } && s.merchants.any { it.id == merchantId }) {
            val m = catalog.suspend(merchantId)
            suspended = m.merchant.name
            record(null, "merchant.suspend", "merchant:$merchantId", "Suspended the merchant “${m.merchant.name}”: its only sign-in was removed because its owner deleted their account.")
        }
        for (i in audit.indices) if (mine(audit[i].actor)) audit[i] = audit[i].copy(actor = AuditEntry.FORMER_MEMBER)
        return AccountErasure(removed, unlinked, reports.size, suspended)
    }

    // ---- simulation --------------------------------------------------------------------------------------------

    /** Market movement for demos and alert testing: some prices drop, some rise, and every second tick a new nearby offer appears. */
    fun devTick() {
        tickCount++
        val t = now()
        for (i in s.sellerPrices.indices) {
            val sp = s.sellerPrices[i]
            if (!sp.inStock || sp.condition != ItemCondition.New || rnd.nextInt(100) >= 45) continue
            val factor = if (rnd.nextInt(100) < 65) 1.0 - rnd.nextDouble(0.03, 0.09) else 1.0 + rnd.nextDouble(0.02, 0.05)
            val newPrice = Money((sp.price.minor * factor / 100).toLong() * 100)
            s.sellerPrices[i] = sp.copy(price = newPrice, checkedAt = t)
        }
        for (v in s.history.keys) {
            val lows = s.sellerPrices.filter { it.variantId == v && it.inStock && it.condition == ItemCondition.New }
            val low = lows.minOfOrNull { it.total } ?: continue
            s.history[v]!!.add(PriceObservation(v, t, low))
        }
        for (i in s.offers.indices) if (rnd.nextInt(100) < 35 && OfferRules.isPublic(s.offers[i], t))
            s.offers[i] = s.offers[i].let { it.copy(source = it.source.copy(checkedAt = t)) }
        if (tickCount % 2 == 0) spawnFlashOffer(t)
    }

    private fun spawnFlashOffer(t: Instant) {
        val templates = listOf(
            Triple("m_brew", "Flash: 20% off every iced drink", Category.Cafe),
            Triple("m_slice", "Happy hour: 2 slices for Rs 599", Category.Food),
            Triple("m_arcade", "Double tokens for the next 3 hours", Category.Entertainment),
        )
        val (mid, title, cat) = templates[(tickCount / 2 - 1) % templates.size]
        val m = s.merchants.first { it.id == mid }
        val branches = s.branches.filter { it.merchantId == mid }.map { it.id }
        s.offers.add(0, Offer(
            id = nextId("o_flash"), title = title, subtitle = "Today only", merchantId = mid, branchIds = branches, category = cat,
            discount = if (title.contains("20%")) Discount.Percent(20) else Discount.FreeItem("Bonus"),
            terms = OfferTerms(listOf("Today only", "While stocks last"), listOf("Show the code at the counter.")),
            source = SourceInfo(SourceType.Editorial, "editor:lahore-desk", t, t, VerificationStatus.Verified, t, "DealRadar review team"),
            startsAt = t, expiresAt = t + 3.hours, state = OfferState.Active, saves = 3, art = com.dealradar.domain.model.OfferArt(m.palette, "bolt"),
            tags = listOf("flash", m.name.lowercase()),
        ))
    }

    companion object {
        const val DEMO_OTP = "123456"
        /** The one demo account: merchant "Karahi Junction". There is no demo admin (see [EngineConfig.demoAdminPhones]). */
        const val DEMO_MERCHANT_PHONE = "+92 300 0000001"
        private const val DEMO_MERCHANT_DIGITS = "923000000001"
        /** The sample shopper the demo build signs in when you tap Continue with Google / Apple. Not a real account of anyone. */
        const val DEMO_SHOPPER_PHONE = "+923000000002"
        const val DEMO_SHOPPER_EMAIL = "demo.shopper@example.com"
        /** The log keeps this many entries; older ones are dropped. */
        const val MAX_AUDIT = 5000
        private const val MAX_AUDIT_PAGE = 500
    }
}

/** The in-app demo server: the same engine with demo settings (fixed OTP, self-serve top-ups, fake campaigns). */
typealias MockBackend = BackendEngine
