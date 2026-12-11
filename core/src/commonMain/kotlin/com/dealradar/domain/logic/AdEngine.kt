package com.dealradar.domain.logic

import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.CampaignState
import com.dealradar.domain.model.MILLI
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import kotlinx.datetime.Instant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours

/** What fills one ad position on a screen. */
enum class AdFill {
    /** A merchant's own paid ad: first-party, always preferred. */
    Merchant,

    /** A banner from an ad network (Google AdMob), used only where no merchant bought the position. */
    Network,

    /** Nothing: the position is left out and no gap is drawn. */
    None,
}

/** Placement, frequency and trust rules for ads. Everything here is a plain function of its inputs. */
object AdPolicy {
    /**
     * Home carries up to five labelled ad cards, one after every [SECTIONS_PER_AD] sections: five is enough for ten sections, which is the
     * most Home can show (flash deals, hot for you, card discounts, price drops, five collections and near you).
     */
    const val HOME_MAX = 5
    const val SEARCH_MAX = 4

    /** On a screen made of sections (Home, Me) an ad follows every this many sections. */
    const val SECTIONS_PER_AD = 2

    /**
     * A banner strip shows ONE ad, and a screen may carry two strips (a second one further down a long page): the strips take the ads in order,
     * so no ad appears twice on a screen. The server offers up to four candidates so a screen can also skip one that repeats an offer it
     * already shows (the detail page of that very offer, for instance) and still have something to display.
     */
    const val BANNER_MAX = 4

    /** In search results the first ad goes after this many organic results, then one every [SEARCH_EVERY]. */
    const val SEARCH_FIRST_AFTER = 3
    const val SEARCH_EVERY = 5

    /** Fewer organic results than this and the page carries no ads at all. */
    const val MIN_RESULTS_FOR_ADS = 3

    /** Device-side cap on how often one campaign is shown per day; the server enforces a higher backstop. */
    const val DEVICE_VIEWS_PER_CAMPAIGN_PER_DAY = 6
    const val SERVER_VIEWS_PER_DEVICE_CAMPAIGN_DAY = 12
    const val SERVER_TAPS_PER_DEVICE_CAMPAIGN_DAY = 3

    /** A decision token (the thing impressions and taps refer to) stops being valid after this long. */
    const val DECISION_TTL_MINUTES = 30

    /** An ad is counted as seen after it has been on screen this long. */
    const val VIEW_DWELL_MS = 1000L

    fun maxFor(p: AdPlacement) = when (p) { AdPlacement.Home -> HOME_MAX; AdPlacement.Search -> SEARCH_MAX; AdPlacement.Banner -> BANNER_MAX }

    /**
     * Which ad goes after a section: [sectionNumber] counts the sections already shown on the screen, starting at 1 for the first.
     * After every [SECTIONS_PER_AD]th section the next ad is due, so the answer is that ad's position in the list the screen holds (0 for the
     * first), or null when no ad is due here or the screen already used its [max] ads. Never before the first pair of sections.
     */
    fun adIndexAfterSection(sectionNumber: Int, max: Int): Int? {
        if (sectionNumber < SECTIONS_PER_AD || sectionNumber % SECTIONS_PER_AD != 0) return null
        val index = sectionNumber / SECTIONS_PER_AD - 1
        return if (index < max) index else null
    }

    /**
     * The most ad-network banners one screen may carry. Network ads only fill positions no merchant bought, and never more than this,
     * so a screen with no merchant ads at all is not wall-to-wall network banners.
     */
    const val NETWORK_MAX_PER_SCREEN = 3

    /**
     * What fills the ad position at [index] (0 for the first position on the screen), given the [merchantAdCount] merchant ads this
     * screen has. Merchants always win: positions below [merchantAdCount] are theirs. After that a network banner fills the position,
     * but only once the merchant ads have finished loading ([merchantsLoaded], so a banner is not drawn and then replaced by a merchant ad
     * a moment later), only when a network is available on this build, and only for [NETWORK_MAX_PER_SCREEN] positions.
     */
    fun fill(index: Int, merchantAdCount: Int, merchantsLoaded: Boolean, networkAvailable: Boolean): AdFill = when {
        index < 0 -> AdFill.None
        index < merchantAdCount -> AdFill.Merchant
        !merchantsLoaded || !networkAvailable -> AdFill.None
        index - merchantAdCount < NETWORK_MAX_PER_SCREEN -> AdFill.Network
        else -> AdFill.None
    }

    /**
     * What fills a small ad STRIP, the spots on every page other than Home's cards and the search results. Here the network banner comes
     * first, at the same size as Home's, so every page looks alike; a merchant ad takes the strip only as a fallback, when this build has
     * no network ([networkAvailable] false) or the network has nothing for it ([networkFailed]). The strip at [slot] then shows the
     * merchant ad at the same index, so two strips on one page never show the same ad. Merchant ads keep Home's cards and the search
     * results, where [fill] still gives them priority.
     *
     * A network banner is shown only for the first [NETWORK_MAX_PER_SCREEN] strips of a screen.
     */
    fun stripFill(slot: Int, merchantAdCount: Int, networkAvailable: Boolean, networkFailed: Boolean): AdFill = when {
        slot < 0 -> AdFill.None
        networkAvailable && !networkFailed && slot < NETWORK_MAX_PER_SCREEN -> AdFill.Network
        slot < merchantAdCount -> AdFill.Merchant
        else -> AdFill.None
    }

    /** The fills for the first [positions] ad positions of a screen, stopping at the first one that stays empty. */
    fun fills(positions: Int, merchantAdCount: Int, merchantsLoaded: Boolean, networkAvailable: Boolean): List<AdFill> =
        (0 until positions).map { fill(it, merchantAdCount, merchantsLoaded, networkAvailable) }.takeWhile { it != AdFill.None }

    fun dayKey(now: Instant): String = now.toLocalDateTime(Pkt.zone).date.toString()

    /**
     * Where ads go in a result list: each returned number N means "insert this ad after N organic items".
     * Never first, never in a short list, and never more ads than were supplied.
     */
    fun searchSlots(organicCount: Int, adCount: Int): List<Int> {
        if (organicCount < MIN_RESULTS_FOR_ADS) return emptyList()
        return (0 until minOf(adCount, SEARCH_MAX)).map { SEARCH_FIRST_AFTER + it * SEARCH_EVERY }.filter { it <= organicCount }
    }
}

/** Advertiser pricing limits and the pure checks on a campaign request. The numbers are launch placeholders to tune from real data. */
object AdPricing {
    val CPM_MIN = Money.rupees(100)
    val CPM_MAX = Money.rupees(1000)
    val CPM_DEFAULT = Money.rupees(250)
    val CPC_MIN = Money.rupees(5)
    val CPC_MAX = Money.rupees(100)
    val CPC_DEFAULT = Money.rupees(15)
    val BUDGET_MIN = Money.rupees(500)
    val BUDGET_MAX = Money.rupees(100_000)
    val BUDGET_DEFAULT = Money.rupees(2000)
    val DAILY_MIN = Money.rupees(100)
    val TOPUP_MIN = Money.rupees(500)
    val TOPUP_MAX = Money.rupees(200_000)
    const val MAX_DAYS = 30
    const val DEFAULT_DAYS = 7
    const val MAX_RUNNING_CAMPAIGNS = 3

    /** Tap rate assumed by the "about how many views" estimate. Real results vary; the UI says so. */
    const val ASSUMED_TAP_RATE_PERCENT = 2

    fun minBid(m: BidModel) = if (m == BidModel.Cpm) CPM_MIN else CPC_MIN
    fun maxBid(m: BidModel) = if (m == BidModel.Cpm) CPM_MAX else CPC_MAX
    fun defaultBid(m: BidModel) = if (m == BidModel.Cpm) CPM_DEFAULT else CPC_DEFAULT

    data class Issue(val code: String, val message: String)

    /** What the budget buys at this bid. Illustrative: it assumes [ASSUMED_TAP_RATE_PERCENT] % of views are tapped. */
    data class Estimate(val views: Int, val taps: Int)

    fun estimate(model: BidModel, bid: Money, budget: Money): Estimate {
        if (bid.minor <= 0 || budget.minor <= 0) return Estimate(0, 0)
        return when (model) {
            BidModel.Cpm -> { val v = budget.minor * MILLI / bid.minor; Estimate(v.toInt(), (v * ASSUMED_TAP_RATE_PERCENT / 100).toInt()) }
            BidModel.Cpc -> { val t = budget.minor / bid.minor; Estimate((t * 100 / ASSUMED_TAP_RATE_PERCENT).toInt(), t.toInt()) }
        }
    }

    /**
     * All problems with a campaign request, in the order a person should fix them. [balance] is the merchant's free wallet
     * balance; [runningForOffer] / [runningTotal] count their currently running campaigns.
     */
    fun validate(
        input: CampaignInput, offer: Offer?, merchantId: String, balance: Money, now: Instant,
        runningForOffer: Boolean, runningTotal: Int,
    ): List<Issue> {
        val out = mutableListOf<Issue>()
        if (offer == null || offer.merchantId != merchantId) return listOf(Issue("offer_not_yours", "Pick one of your own offers to boost."))
        if (!OfferRules.isPublic(offer, now)) out += Issue("offer_not_live", "Only live offers can be boosted. Publish this offer first.")
        else if (offer.expiresAt - now < 1.hours) out += Issue("offer_ends_soon", "This offer ends within the hour. Boost an offer with more time left.")
        if (runningForOffer) out += Issue("already_boosted", "This offer already has a running boost.")
        else if (runningTotal >= MAX_RUNNING_CAMPAIGNS) out += Issue("too_many_campaigns", "You can run up to $MAX_RUNNING_CAMPAIGNS boosts at a time.")
        if (input.days !in 1..MAX_DAYS) out += Issue("bad_days", "Choose between 1 and $MAX_DAYS days.")
        val lo = minBid(input.model); val hi = maxBid(input.model)
        if (input.bid < lo || input.bid > hi) out += Issue("bad_bid", "${input.model.label} must be between ${Fmt.money(lo)} and ${Fmt.money(hi)}.")
        if (input.budget < BUDGET_MIN || input.budget > BUDGET_MAX) out += Issue("bad_budget", "Budget must be between ${Fmt.money(BUDGET_MIN)} and ${Fmt.money(BUDGET_MAX)}.")
        else if (input.dailyCap < DAILY_MIN || input.dailyCap > input.budget) out += Issue("bad_daily_cap", "Daily limit must be between ${Fmt.money(DAILY_MIN)} and your budget.")
        if (out.isEmpty() && input.budget > balance) out += Issue("insufficient_funds", "Your ad balance is ${Fmt.money(balance)}. Add ${Fmt.money(input.budget - balance)} more to start this boost.")
        return out
    }
}

/** What each billable event costs, in milli-paisa. */
object AdBilling {
    /** Smallest charge this campaign can incur; below this much budget left, it cannot serve again. */
    fun unitMilli(c: AdCampaign): Long = if (c.model == BidModel.Cpm) c.bid.minor else c.bid.minor * MILLI

    fun costMilli(c: AdCampaign, type: AdEventType): Long = when {
        c.model == BidModel.Cpm && type == AdEventType.Impression -> c.bid.minor
        c.model == BidModel.Cpc && type == AdEventType.Click -> c.bid.minor * MILLI
        else -> 0L
    }
}

/**
 * Picks which campaigns may show, and in what order, for one request.
 *
 * The order is by expected revenue per view, so CPM and CPC bids compete fairly, then adjusted for the quality of the deal
 * (a weak deal earns less than its bid) and for pacing (a campaign that has used most of its daily limit steps aside).
 * None of this touches organic ranking.
 */
object AdEngine {
    class Candidate(val campaign: AdCampaign, val offer: Offer, val score: Double)

    /** Prior used to smooth the tap-rate estimate of new CPC campaigns: 2 taps in 100 views. */
    private const val PRIOR_TAPS = 2.0
    private const val PRIOR_VIEWS = 100.0

    fun spentToday(c: AdCampaign, now: Instant): Long = if (c.spentDay == AdPolicy.dayKey(now)) c.spentTodayMilli else 0L

    fun canServe(c: AdCampaign, offer: Offer?, req: AdRequest, now: Instant): Boolean {
        if (offer == null) return false
        if (c.state != CampaignState.Active) return false
        if (now < c.startsAt || now >= c.endsAt) return false
        if (c.id in req.exclude) return false
        if (c.city != req.city || offer.city != req.city) return false
        if (!OfferRules.isPublic(offer, now)) return false
        val unit = AdBilling.unitMilli(c)
        if (c.remainingMilli < unit) return false
        if (spentToday(c, now) + unit > c.dailyCap.minor * MILLI) return false
        return true
    }

    /** Expected earnings per view, in milli-paisa, after the quality and pacing adjustments. */
    fun score(c: AdCampaign, offer: Offer, now: Instant): Double {
        val perView = when (c.model) {
            BidModel.Cpm -> c.bid.minor.toDouble()
            BidModel.Cpc -> c.bid.minor * MILLI * ((c.clicks + PRIOR_TAPS) / (c.impressions + PRIOR_VIEWS))
        }
        val quality = 0.6 + 0.4 * DealScorer.score(offer, now, null).total / 100.0
        val cap = (c.dailyCap.minor * MILLI).toDouble()
        val pace = if (cap <= 0) 0.25 else (1.0 - spentToday(c, now) / cap).coerceIn(0.25, 1.0)
        return perView * quality * pace
    }

    /**
     * [relevant] is the set of offer ids that match the user's search (null means "no relevance filter", used on Home).
     * At most one ad per merchant, and never more than the placement allows.
     */
    fun select(
        campaigns: List<AdCampaign>, offerOf: (String) -> Offer?, relevant: Set<String>?, req: AdRequest, now: Instant,
    ): List<Candidate> {
        val limit = req.max.coerceIn(0, AdPolicy.maxFor(req.placement))
        if (limit == 0) return emptyList()
        return campaigns.asSequence()
            .mapNotNull { c -> offerOf(c.offerId)?.let { o -> c to o } }
            .filter { (c, o) -> canServe(c, o, req, now) && (relevant == null || o.id in relevant) }
            .map { (c, o) -> Candidate(c, o, score(c, o, now)) }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.campaign.id })
            .distinctBy { it.campaign.merchantId }
            .take(limit)
            .toList()
    }
}
