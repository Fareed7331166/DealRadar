package com.dealradar.data.remote

import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.CardKind
import com.dealradar.domain.model.CardOffer
import com.dealradar.domain.model.CardTier
import com.dealradar.domain.model.Weekday
import com.dealradar.domain.model.CardNetwork
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.GeoPoint
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.OfferTerms
import com.dealradar.domain.model.PriceObservation
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.ProductVariant
import com.dealradar.domain.model.SellerKind
import com.dealradar.domain.model.SellerPrice
import com.dealradar.domain.model.SourceInfo
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.VerificationStatus
import kotlinx.datetime.Instant
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Everything the mock backend serves. The merchants, branches, products and prices are fictional and their times are
 * relative to `now`. The one exception is `SeedData.bankSiteOffers`: real Lahore restaurants whose card discounts were
 * copied from a bank's own web page, with that page as the source, the date it was read and fixed end dates.
 */
class SeedState(
    var merchants: List<Merchant>,
    var branches: List<Branch>,
    val offers: MutableList<Offer>,
    var products: List<Product>,
    val sellerPrices: MutableList<SellerPrice>,
    val history: MutableMap<String, MutableList<PriceObservation>>,
)

object SeedData {
    /** A state with nothing in it: a real server starts from this and loads what its database holds. */
    fun empty() = SeedState(emptyList(), emptyList(), mutableListOf(), emptyList(), mutableListOf(), mutableMapOf())

    /** The demo merchant account used by "Merchant portal (demo)". */
    const val DEMO_MERCHANT_ID = "m_karahi"

    fun build(now: Instant): SeedState {
        val merchants = merchants()
        val branches = branches()
        val offers = (offers(now) + SeedMoreProducts.offers(now)).toMutableList()
        val (firstProducts, firstPrices) = products(now)
        val (moreProducts, morePrices) = SeedMoreProducts.products(now)
        val products = firstProducts + moreProducts
        val prices = firstPrices + morePrices
        val history = mutableMapOf<String, MutableList<PriceObservation>>()
        for (p in products) for (v in p.variants) history[v.id] = priceHistory(v.id, prices.filter { it.variantId == v.id }, now)
        return SeedState(merchants, branches, offers, products, prices.toMutableList(), history)
    }

    // ------------------------------------------------------------------------------------------------ merchants

    private fun merchants() = listOf(
        Merchant("m_karahi", "Karahi Junction", Category.Food, "Wood-fired karahi & fresh naan", true, 0, 46, "+92 300 0000001"),
        Merchant("m_brew", "Brew & Co", Category.Cafe, "Single-origin coffee, slow mornings", true, 1, 47, "+92 300 0000002"),
        Merchant("m_slice", "Slice Society", Category.Food, "Hand-stretched pizza & sides", true, 2, 44, null),
        Merchant("m_threads", "Gulberg Threads", Category.Fashion, "Lawn, kurtas & festive wear", true, 3, 43, null),
        Merchant("m_glow", "Glow Studio", Category.Beauty, "Hair, skin & bridal", false, 4, 45, null),
        Merchant("m_fithub", "FitHub Gym", Category.Fitness, "Strength, cardio & yoga floors", true, 5, 42, null),
        Merchant("m_technest", "TechNest", Category.Electronics, "Phones, audio & laptops", true, 6, 44, null),
        Merchant("m_fresh", "FreshMart Express", Category.Grocery, "Daily produce & pantry", false, 7, 41, null),
        Merchant("m_arcade", "Playdome Arcade", Category.Entertainment, "Arcade, bowling & party rooms", true, 8, 45, null),
        Merchant("m_loft", "Home Loft", Category.Home, "Soft furnishings & tableware", false, 9, 40, null),
        Merchant("m_kulfa", "Kulfa Corner", Category.Food, "Falooda, kulfi & Lahori sweets", true, 10, 48, null),
        Merchant("m_wrap", "Wrap Republic", Category.Food, "Wraps, rolls & loaded fries", false, 11, 42, null),
        Merchant("m_smash", "Smash House", Category.Food, "Smashed beef burgers & loaded fries", true, 2, 44, null),
        // Real restaurants (see bankSiteOffers): no rating, no phone, not verified. They have no branches here because the offer
        // lists the outlets the bank names and links to the bank's page, instead of giving a DealRadar code.
        Merchant("m_web_jade", "Jade Café", Category.Food, "Listed on Bank AL Habib's Platinum card offers", false, 1, null, null),
        Merchant("m_web_chinatown", "Chinatown", Category.Food, "Listed on Bank AL Habib's Platinum card offers", false, 4, null, null),
        Merchant("m_web_barbq", "Bar BQ Tonight", Category.Food, "Listed on Bank AL Habib's Platinum card offers", false, 6, null, null),
        Merchant("m_web_marcopolo", "Marco Polo (Pearl-Continental Lahore)", Category.Food, "Listed on Bank AL Habib's Platinum card offers", false, 9, null, null),
        Merchant("m_web_pfchangs", "P.F. Chang's (MM Alam Road)", Category.Food, "Listed on Bank AL Habib's card offers", false, 3, null, null),
        Merchant("m_web_aylanto", "Café Aylanto (MM Alam Road)", Category.Food, "Listed on Bank AL Habib's card offers", false, 5, null, null),
        Merchant("m_web_spicebazaar", "Spice Bazaar (Gulberg, off MM Alam Road)", Category.Food, "Listed on Bank AL Habib's card offers", false, 7, null, null),
        Merchant("m_web_mandarin", "Mandarin Kitchen", Category.Food, "Listed on Bank AL Habib's card offers", false, 2, null, null),
        Merchant("m_web_tayto", "Tayto Café", Category.Food, "Listed on Bank AL Habib's card offers", false, 8, null, null),
        Merchant("m_web_kitchencuisine", "Kitchen Cuisine", Category.Food, "Listed on Bank AL Habib's card offers", false, 1, null, null),
        Merchant("m_web_asianwok", "Asian Wok", Category.Food, "Listed on Bank AL Habib's card offers", false, 4, null, null),
        Merchant("m_web_eggspectation", "Eggspectation", Category.Food, "Listed on Bank AL Habib's card offers", false, 6, null, null),
        Merchant("m_web_carnivore", "The Carnivore (Gulberg III)", Category.Food, "Listed on Bank AL Habib's card offers", false, 9, null, null),
        Merchant("m_web_loafology", "Loafology (Gold Crest Mall, DHA)", Category.Food, "Listed on Bank AL Habib's card offers", false, 3, null, null),
        Merchant("m_web_monal", "Monal (Gulberg II)", Category.Food, "Listed on Bank AL Habib's card offers", false, 5, null, null),
    )

    private fun branches() = listOf(
        Branch("b_karahi_g3", "m_karahi", "Gulberg III", "Gulberg", "MM Alam Road, Gulberg III", GeoPoint(31.5106, 74.3437), "12:00 – 00:00"),
        Branch("b_karahi_dha", "m_karahi", "DHA Phase 5", "DHA", "Sector Y, DHA Phase 5", GeoPoint(31.4697, 74.4093), "12:00 – 00:00"),
        Branch("b_brew_dha", "m_brew", "DHA Phase 3", "DHA", "Y-Block, DHA Phase 3", GeoPoint(31.4789, 74.3998), "08:00 – 23:00"),
        Branch("b_brew_mt", "m_brew", "Model Town", "Model Town", "Link Road, Model Town", GeoPoint(31.4829, 74.3260), "08:00 – 23:00"),
        Branch("b_slice_jt", "m_slice", "Johar Town", "Johar Town", "Block R1, Johar Town", GeoPoint(31.4697, 74.2728), "12:00 – 01:00"),
        Branch("b_slice_g", "m_slice", "Gulberg", "Gulberg", "Main Boulevard, Gulberg", GeoPoint(31.5135, 74.3498), "12:00 – 01:00"),
        Branch("b_threads_lib", "m_threads", "Liberty Market", "Gulberg", "Liberty Market, Gulberg III", GeoPoint(31.5106, 74.3458), "11:00 – 22:00"),
        Branch("b_threads_emp", "m_threads", "Emporium Mall", "Johar Town", "Emporium Mall, Johar Town", GeoPoint(31.4672, 74.2662), "11:00 – 23:00"),
        Branch("b_glow_dha", "m_glow", "DHA Phase 5", "DHA", "Commercial Zone, DHA Phase 5", GeoPoint(31.4715, 74.4065), "10:00 – 21:00"),
        Branch("b_fit_mt", "m_fithub", "Model Town", "Model Town", "C-Block, Model Town", GeoPoint(31.4829, 74.3245), "05:00 – 23:00"),
        Branch("b_fit_g", "m_fithub", "Gulberg", "Gulberg", "Zafar Ali Road, Gulberg V", GeoPoint(31.5160, 74.3411), "05:00 – 23:00"),
        Branch("b_tech_hafeez", "m_technest", "Hafeez Centre", "Gulberg", "Hafeez Centre, Main Boulevard", GeoPoint(31.5150, 74.3396), "11:00 – 21:00"),
        Branch("b_tech_emp", "m_technest", "Emporium Mall", "Johar Town", "Emporium Mall, Johar Town", GeoPoint(31.4676, 74.2668), "11:00 – 23:00"),
        Branch("b_fresh_dha", "m_fresh", "DHA Phase 4", "DHA", "Phase 4 Market, DHA", GeoPoint(31.4780, 74.4010), "08:00 – 23:00"),
        Branch("b_arcade_pk", "m_arcade", "Packages Mall", "Walton", "Packages Mall, Walton Road", GeoPoint(31.4710, 74.3556), "12:00 – 00:00"),
        Branch("b_loft_g3", "m_loft", "Gulberg III", "Gulberg", "Tipu Sultan Road, Gulberg III", GeoPoint(31.5070, 74.3470), "11:00 – 21:00"),
        Branch("b_kulfa_fs", "m_kulfa", "Fort Road Food Street", "Walled City", "Fort Road Food Street", GeoPoint(31.5880, 74.3118), "16:00 – 01:00"),
        Branch("b_smash_g3", "m_smash", "Gulberg III", "Gulberg", "Main Market, Gulberg III", GeoPoint(31.5128, 74.3441), "12:00 – 02:00"),
        Branch("b_wrap_gt", "m_wrap", "Garden Town", "Garden Town", "Sheikh Zayed Road area, Garden Town", GeoPoint(31.5030, 74.3190), "12:00 – 00:00"),
    )

    // ------------------------------------------------------------------------------------------------ offers

    private fun art(palette: Int, glyph: String) = OfferArt(palette, glyph)

    @Suppress("LongParameterList")
    internal fun o(
        now: Instant, id: String, m: String, b: List<String>, c: Category, title: String, sub: String,
        d: Discount, orig: Long?, price: Long?, hoursLeft: Double, checkedMinAgo: Int,
        src: SourceType, ver: VerificationStatus, saves: Int, glyph: String, palette: Int, tags: List<String>,
        conds: List<String>, steps: List<String> = DEFAULT_STEPS,
        sponsored: Boolean = false, affiliate: String? = null, productId: String? = null,
        state: OfferState = OfferState.Active, minSpend: Long? = null, startedHoursAgo: Int = 30,
        views: Int = saves * 14, flags: Int = 0, note: String? = null,
        ref: String? = null, checkedOn: Instant? = null, endsAt: Instant? = null,
    ): Offer {
        // checkedOn is a real date (the day a web page was read). A clock earlier than that, as in the tests, reads "just now".
        val checked = checkedOn?.let { minOf(it, now - 1.minutes) } ?: (now - checkedMinAgo.minutes)
        return Offer(
            id = id, title = title, subtitle = sub, merchantId = m, branchIds = b, category = c, discount = d,
            originalPrice = orig?.let(Money::rupees), offerPrice = price?.let(Money::rupees),
            terms = OfferTerms(conds, steps, minSpend?.let(Money::rupees)),
            source = SourceInfo(
                type = src, reference = ref ?: when (src) {
                    SourceType.MerchantSubmitted -> "merchant:$m"; SourceType.Editorial -> "editor:lahore-desk"
                    SourceType.PartnerFeed -> "feed:partner-$m"; SourceType.AffiliateApi -> "affiliate:$m"
                    SourceType.WebPage -> "web:$m"   // a real page always passes its own `ref`
                },
                checkedAt = checked, updatedAt = if (checkedOn != null) checked else checked - 2.hours, verification = ver,
                reviewedAt = if (ver == VerificationStatus.Verified) checked - 1.hours else null,
                reviewedBy = if (ver == VerificationStatus.Verified) "DealRadar review team" else null,
            ),
            startsAt = now - startedHoursAgo.hours, expiresAt = endsAt ?: (now + (hoursLeft * 60).toInt().minutes),
            state = state, sponsored = sponsored, affiliateUrl = affiliate, productId = productId,
            saves = saves, views = views, flagCount = flags, reviewNote = note,
            art = art(palette, glyph), tags = tags,
        )
    }

    private val DEFAULT_STEPS = listOf(
        "Tap “Get code” on this offer to receive your one-time code.",
        "Show the code to the cashier before you order.",
        "The cashier confirms it in the DealRadar merchant app — done.",
    )

    /**
     * Bank-card discounts on some of the sample offers. These are MADE UP, like everything in the sample catalogue: the bank
     * names are real because the app's bank list is, but no bank offers these deals. Do not seed this into a real, public database.
     * (The four restaurants in `bankSiteOffers` are the exception: those were copied from a bank's web page.)
     * Triple = the card discounts, whether the offer is only for those cards, and a new title when the old one wouldn't say so.
     */
    private fun withCardOffers(list: List<Offer>): List<Offer> {
        fun c(bank: String, percent: Int, kind: CardKind = CardKind.Any, maxOff: Long? = null, minSpend: Long? = null, network: CardNetwork = CardNetwork.Any, tier: CardTier = CardTier.Any, days: Set<Weekday> = emptySet()) =
            CardOffer(bank, kind, percent, maxOff?.let(Money::rupees), minSpend?.let(Money::rupees), network, tier, days)
        data class Cards(val cards: List<CardOffer>, val only: Boolean = false, val title: String? = null)
        val WEEKDAYS = setOf(Weekday.Mon, Weekday.Tue, Weekday.Wed, Weekday.Thu, Weekday.Fri)
        val table = mapOf(
            // on top of the offer, for anyone paying with the card
            "o_karahi_family" to Cards(listOf(c("HBL", 10, maxOff = 1_000, minSpend = 3_000, days = setOf(Weekday.Mon, Weekday.Tue, Weekday.Wed, Weekday.Thu)), c("Meezan Bank", 10, CardKind.Debit, maxOff = 1_000, network = CardNetwork.Visa, tier = CardTier.Infinite))),
            "o_tech_nova" to Cards(listOf(c("HBL", 5, CardKind.Credit, maxOff = 5_000, tier = CardTier.Platinum), c("Standard Chartered", 6, CardKind.Credit, maxOff = 5_000, minSpend = 50_000, network = CardNetwork.Mastercard, tier = CardTier.Signature))),
            "o_tech_aero" to Cards(listOf(c("Bank Alfalah", 7, CardKind.Credit, maxOff = 10_000), c("UBL", 5, CardKind.Credit, maxOff = 8_000, network = CardNetwork.Mastercard, tier = CardTier.Signature))),
            "o_threads_lawn" to Cards(listOf(c("Meezan Bank", 10, maxOff = 1_500, minSpend = 5_000))),
            "o_glow_keratin" to Cards(listOf(c("Allied Bank", 10, CardKind.Credit, maxOff = 2_000))),
            "o_fit_month" to Cards(listOf(c("Bank of Punjab", 10, maxOff = 500))),
            "o_arcade_bowl" to Cards(listOf(c("UBL", 10, maxOff = 800), c("MCB", 10, CardKind.Debit, maxOff = 800, network = CardNetwork.Visa, tier = CardTier.Platinum))),
            "o_loft_dinner" to Cards(listOf(c("UBL", 10, CardKind.Credit, maxOff = 3_000, minSpend = 10_000))),
            "o_deal_tabby" to Cards(listOf(c("HBL", 8, CardKind.Credit, maxOff = 3_000))),
            "o_deal_quest" to Cards(listOf(c("Standard Chartered", 5, CardKind.Credit, maxOff = 8_000, minSpend = 100_000))),
            "o_deal_crisp" to Cards(listOf(c("Bank Al Habib", 10, CardKind.Credit, maxOff = 2_000))),
            "o_deal_stride" to Cards(listOf(c("Meezan Bank", 10, maxOff = 1_200), c("Faysal Bank", 10, CardKind.Credit, maxOff = 1_200))),
            "o_slice_combo" to Cards(listOf(c("Standard Chartered", 15, CardKind.Credit, maxOff = 500), c("UBL", 10, maxOff = 400))),
            "o_smash_double" to Cards(listOf(c("Bank Alfalah", 12, maxOff = 700), c("HBL", 10, CardKind.Debit, maxOff = 600, days = setOf(Weekday.Fri, Weekday.Sat, Weekday.Sun)))),
            "o_brew_bogo" to Cards(listOf(c("Askari Bank", 10, CardKind.Debit, maxOff = 300))),
            // the whole offer is for these cards only
            "o_slice_brunch" to Cards(listOf(c("Bank Alfalah", 20, CardKind.Credit, maxOff = 2_000, days = setOf(Weekday.Sun)), c("Faysal Bank", 20, maxOff = 2_000, days = setOf(Weekday.Sun))), only = true,
                title = "20% off Sunday brunch buffet with selected bank cards"),
            "o_kulfa_falooda" to Cards(listOf(c("JS Bank", 25, maxOff = 500)), only = true, title = "25% off Kulfa Falooda with a JS Bank card"),
            "o_brew_pastry" to Cards(listOf(c("HBL", 15, CardKind.Debit, maxOff = 400, days = WEEKDAYS), c("Askari Bank", 15, maxOff = 400, days = WEEKDAYS)), only = true,
                title = "15% off weekday pastries with selected bank cards"),
        )
        return list.map { o -> table[o.id]?.let { t -> o.copy(cardOffers = t.cards, cardOnly = t.only, title = t.title ?: o.title) } ?: o }
    }

    private fun offers(now: Instant): List<Offer> {
        val V = VerificationStatus.Verified
        val P = VerificationStatus.Pending
        val U = VerificationStatus.Unverified
        val MS = SourceType.MerchantSubmitted
        val ED = SourceType.Editorial
        val PF = SourceType.PartnerFeed
        val AF = SourceType.AffiliateApi
        val dineIn = "Dine-in only"
        val noMix = "Cannot be combined with other offers"

        return withCardOffers(listOf(
            // ---- Food
            o(now, "o_karahi_family", "m_karahi", listOf("b_karahi_g3", "b_karahi_dha"), Category.Food, "Flat 30% off Family Karahi", "Serves 4–5 · naan basket included",
                Discount.Percent(30), 3200, 2240, 7.5, 6, MS, V, 412, "flame", 0, listOf("karahi", "dinner", "family", "naan"),
                listOf(dineIn, "Valid Monday to Thursday", noMix)),
            o(now, "o_karahi_bogo", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Buy 1 Get 1 Naan Platter", "Garlic, butter or plain",
                Discount.BuyGet(1, 1), null, null, 30.0, 35, MS, V, 188, "bread", 0, listOf("naan", "platter", "lunch"),
                listOf("Valid for lunch, 12:00–16:00", "One free platter per table")),
            o(now, "o_slice_combo", "m_slice", listOf("b_slice_jt", "b_slice_g"), Category.Food, "Large pizza + 2 drinks for Rs 1,499", "Any signature pizza",
                Discount.FixedPrice(Money.rupees(1499)), 2400, 1499, 2.4, 14, MS, V, 366, "pizza", 2, listOf("pizza", "combo", "drinks", "dinner"),
                listOf("Dine-in and takeaway", "Signature range only", noMix), sponsored = true),
            o(now, "o_slice_brunch", "m_slice", listOf("b_slice_g"), Category.Food, "20% off Sunday brunch buffet", "Live pasta & waffle station",
                Discount.Percent(20), 2500, 2000, 52.0, 90, MS, P, 97, "plate", 2, listOf("brunch", "buffet", "sunday"),
                listOf("Sundays 11:00–15:00", "Booking recommended")),
            o(now, "o_kulfa_falooda", "m_kulfa", listOf("b_kulfa_fs"), Category.Food, "25% off Kulfa Falooda", "Fort Road Food Street special",
                Discount.Percent(25), 600, 450, 4.2, 20, ED, V, 254, "icecream", 10, listOf("kulfa", "falooda", "dessert", "sweets"),
                listOf("Valid after 6 pm", "Dine-in only")),
            o(now, "o_wrap_free", "m_wrap", listOf("b_wrap_gt"), Category.Food, "Free loaded fries with any 2 wraps", "Peri-peri or cheese",
                Discount.FreeItem("Loaded fries"), null, null, 70.0, 240, MS, P, 76, "fries", 11, listOf("wrap", "fries", "lunch"),
                listOf("Dine-in and takeaway", "While stocks last")),
            o(now, "o_smash_double", "m_smash", listOf("b_smash_g3"), Category.Food, "Double smash burger + fries for Rs 1,299", "Two beef patties, cheese, house sauce",
                Discount.FixedPrice(Money.rupees(1299)), 1850, 1299, 41.0, 18, MS, V, 233, "burger", 2, listOf("burger", "smash", "fries", "combo", "dinner"),
                listOf("Dine-in and takeaway", "Fries are regular size", noMix)),
            o(now, "o_smash_zinger", "m_smash", listOf("b_smash_g3"), Category.Food, "Buy 1 Get 1 Zinger burger", "Crispy chicken, spicy mayo",
                Discount.BuyGet(1, 1), null, null, 60.0, 50, MS, V, 141, "burger", 2, listOf("burger", "zinger", "chicken", "lunch"),
                listOf("Monday to Wednesday", "The free burger is the lower-priced one")),
            // ---- Cafe
            o(now, "o_brew_bogo", "m_brew", listOf("b_brew_dha", "b_brew_mt"), Category.Cafe, "Buy 1 Get 1 on all lattes", "Hot or iced · any size",
                Discount.BuyGet(1, 1), null, null, 5.1, 9, MS, V, 301, "coffee", 1, listOf("latte", "coffee", "cafe", "morning"),
                listOf("Before 12:00 noon", "Free drink is the lower-priced one")),
            o(now, "o_brew_cold", "m_brew", listOf("b_brew_dha"), Category.Cafe, "Cold brew for Rs 350 (was Rs 550)", "12-hour steeped, single origin",
                Discount.FixedPrice(Money.rupees(350)), 550, 350, 22.0, 55, MS, V, 144, "coffee", 1, listOf("cold brew", "coffee", "iced"),
                listOf("Dine-in only", "Limited to 2 per customer")),
            o(now, "o_brew_pastry", "m_brew", listOf("b_brew_mt"), Category.Cafe, "15% off weekday pastries", "Croissants, danishes & cookies",
                Discount.Percent(15), null, null, 96.0, 400, MS, U, 58, "cake", 1, listOf("pastry", "croissant", "bakery"),
                listOf("Monday to Friday", "After 3 pm")),
            // ---- Fashion
            o(now, "o_threads_lawn", "m_threads", listOf("b_threads_lib", "b_threads_emp"), Category.Fashion, "Flat 40% off Summer Lawn ’26", "3-piece unstitched · printed",
                Discount.Percent(40), 6500, 3900, 36.0, 12, MS, V, 520, "shirt", 3, listOf("lawn", "summer", "unstitched", "kapray"),
                listOf("In-store only", "Sale items excluded", noMix)),
            o(now, "o_threads_off", "m_threads", listOf("b_threads_lib"), Category.Fashion, "Rs 1,000 off orders above Rs 5,000", "Festive & formal wear",
                Discount.Amount(Money.rupees(1000)), null, null, 120.0, 180, MS, V, 133, "bag", 3, listOf("festive", "formal", "kurta"),
                listOf("Minimum spend Rs 5,000", "One use per customer"), minSpend = 5000),
            o(now, "o_threads_kurta", "m_threads", listOf("b_threads_emp"), Category.Fashion, "2-piece kurta set for Rs 3,999", "Cotton · ready to wear",
                Discount.FixedPrice(Money.rupees(3999)), 5500, 3999, 14.0, 1500, MS, U, 71, "shirt", 3, listOf("kurta", "cotton", "ready to wear"),
                listOf("While stocks last", "Exchange within 7 days")),
            // ---- Beauty
            o(now, "o_glow_keratin", "m_glow", listOf("b_glow_dha"), Category.Beauty, "35% off Keratin treatment", "Includes wash & blow-dry",
                Discount.Percent(35), 12000, 7800, 60.0, 50, MS, P, 119, "sparkle", 4, listOf("keratin", "hair", "salon"),
                listOf("By appointment", "Hair length up to shoulder")),
            o(now, "o_glow_blow", "m_glow", listOf("b_glow_dha"), Category.Beauty, "Free blow-dry with any colour service", "Weekdays only",
                Discount.FreeItem("Blow-dry"), null, null, 150.0, 700, MS, U, 44, "sparkle", 4, listOf("colour", "blow-dry", "hair"),
                listOf("Monday to Thursday", "Booking required")),
            // ---- Fitness
            o(now, "o_fit_month", "m_fithub", listOf("b_fit_mt", "b_fit_g"), Category.Fitness, "1-month membership for Rs 3,999 (was Rs 6,500)", "All floors · no joining fee",
                Discount.FixedPrice(Money.rupees(3999)), 6500, 3999, 100.0, 45, MS, V, 287, "dumbbell", 5, listOf("gym", "membership", "fitness"),
                listOf("New members only", "Valid ID required"), sponsored = true),
            o(now, "o_fit_pt", "m_fithub", listOf("b_fit_g"), Category.Fitness, "Free personal training session", "45 minutes with a certified coach",
                Discount.FreeItem("PT session"), null, null, 44.0, 130, MS, V, 164, "dumbbell", 5, listOf("trainer", "pt", "workout"),
                listOf("First visit only", "Book 24h ahead")),
            // ---- Electronics (linked to products for Compare)
            o(now, "o_tech_nova", "m_technest", listOf("b_tech_hafeez", "b_tech_emp"), Category.Electronics, "Nova X5 128GB: Rs 4,000 off today", "Official warranty · PTA approved",
                Discount.Amount(Money.rupees(4000)), 94999, 90999, 18.0, 8, PF, V, 640, "phone", 6, listOf("nova", "smartphone", "mobile"),
                listOf("Original box & warranty card", "Cash or card"), productId = "p_nova"),
            o(now, "o_tech_pods", "m_technest", listOf("b_tech_hafeez"), Category.Electronics, "SoundPods Pro 2: launch price Rs 24,999", "USB-C case · 1-year warranty",
                Discount.FixedPrice(Money.rupees(24999)), 29999, 24999, 40.0, 25, AF, V, 358, "headphones", 6, listOf("earbuds", "audio", "soundpods"),
                listOf("Brand warranty included", "Ships in 2–3 days online"), sponsored = true, affiliate = "https://example.com/aff/soundpods", productId = "p_pods"),
            o(now, "o_tech_aero", "m_technest", listOf("b_tech_emp"), Category.Electronics, "AeroBook 14 student deal: 12% off", "i5 · 16GB · 512GB",
                Discount.Percent(12), 189999, 167199, 90.0, 300, PF, P, 92, "laptop", 6, listOf("laptop", "student", "aerobook"),
                listOf("Valid student ID", "Warranty 1 year"), productId = "p_aero"),
            // ---- Grocery
            o(now, "o_fresh_produce", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "Weekend produce 15% off", "Fruit & vegetables",
                Discount.Percent(15), null, null, 20.0, 70, MS, P, 63, "leaf", 7, listOf("fruit", "vegetables", "weekend", "khana"),
                listOf("Saturday & Sunday", "Selected items")),
            o(now, "o_fresh_oil", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "Buy 2 Get 1 on olive oil", "500 ml bottles",
                Discount.BuyGet(2, 1), null, null, 160.0, 900, MS, U, 41, "bottle", 7, listOf("olive oil", "pantry"),
                listOf("Same brand and size", "While stocks last")),
            // ---- Entertainment
            o(now, "o_arcade_tokens", "m_arcade", listOf("b_arcade_pk"), Category.Entertainment, "50 free tokens on Rs 1,000", "Packages Mall arcade",
                Discount.FreeItem("50 tokens"), null, null, 9.0, 33, MS, V, 218, "gamepad", 8, listOf("arcade", "tokens", "games", "kids"),
                listOf("Weekends & public holidays", "Tokens valid 30 days")),
            o(now, "o_arcade_bowl", "m_arcade", listOf("b_arcade_pk"), Category.Entertainment, "Family bowling 30% off weekdays", "Up to 6 players",
                Discount.Percent(30), 4000, 2800, 88.0, 210, MS, P, 105, "gamepad", 8, listOf("bowling", "family", "weekday"),
                listOf("Monday to Thursday", "Shoe rental extra")),
            // ---- Home
            o(now, "o_loft_cushion", "m_loft", listOf("b_loft_g3"), Category.Home, "Cushion cover set for Rs 1,199", "Set of 4 · velvet finish",
                Discount.FixedPrice(Money.rupees(1199)), 2000, 1199, 48.0, 600, MS, U, 52, "sofa", 9, listOf("cushion", "decor", "velvet"),
                listOf("While stocks last", "No exchange on sale items")),
            o(now, "o_loft_dinner", "m_loft", listOf("b_loft_g3"), Category.Home, "Flat 25% off dinner sets", "Ceramic · 24 pieces",
                Discount.Percent(25), 9500, 7125, 120.0, 1700, MS, U, 37, "sparkle", 9, listOf("dinner set", "ceramic", "tableware"),
                listOf("Selected designs", "Free gift wrapping")),

            // ---- Merchant demo account (m_karahi): offers in every lifecycle state. Not public unless Active.
            o(now, "o_karahi_feast", "m_karahi", listOf("b_karahi_dha"), Category.Food, "Weekend family feast bundle", "Karahi + sides + dessert",
                Discount.Percent(25), 5200, 3900, 96.0, 10, MS, U, 0, "plate", 0, listOf("feast", "family"),
                listOf(dineIn), state = OfferState.Draft, views = 0),
            o(now, "o_karahi_lunchbox", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Office lunch box Rs 799", "Chicken karahi + rice + salad",
                Discount.FixedPrice(Money.rupees(799)), 1100, 799, 70.0, 20, MS, P, 0, "plate", 0, listOf("lunch", "office"),
                listOf("Weekdays 12–3 pm", "Min. 3 boxes"), state = OfferState.Submitted, views = 0),
            o(now, "o_karahi_midnight", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Midnight special: 70% off karahi", "After 12 am",
                Discount.Percent(70), null, null, 70.0, 20, MS, U, 0, "flame", 0, listOf("midnight"),
                listOf(dineIn), state = OfferState.ChangesRequested, views = 0,
                note = "Discounts of 50% or more need a reference price so customers can verify the claim."),
            o(now, "o_karahi_paused", "m_karahi", listOf("b_karahi_dha"), Category.Food, "Free kheer with any karahi", "Seasonal",
                Discount.FreeItem("Kheer"), null, null, 100.0, 200, MS, V, 85, "flame", 0, listOf("kheer"),
                listOf("Dine-in only"), state = OfferState.Paused),
            o(now, "o_karahi_ended", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Ramadan-style iftar deal", "Ended yesterday",
                Discount.Percent(20), 2500, 2000, -26.0, 1800, MS, V, 330, "flame", 0, listOf("iftar"),
                listOf(dineIn), state = OfferState.Active, startedHoursAgo = 24 * 14),

            // ---- Product-linked deals: each one opens Compare, so every sample product can be reached from the app
            o(now, "o_deal_vista", "m_technest", listOf("b_tech_emp"), Category.Electronics, "VistaView 43\" 4K TV: 12% off", "Rs 58,999 at the shop · compare with online sellers",
                Discount.Percent(12), 67044, 58999, 60.0, 90, PF, V, 210, "laptop", 6, listOf("tv", "vistaview", "4k", "television"),
                listOf("Official warranty card", "Wall-mount extra"), productId = "p_vista"),
            o(now, "o_deal_pulse", "m_technest", listOf("b_tech_hafeez"), Category.Electronics, "Pulse Watch 41mm: 10% off", "Rs 31,999 at the shop · compare with online sellers",
                Discount.Percent(10), 35554, 31999, 48.0, 20, PF, V, 175, "bolt", 6, listOf("smartwatch", "pulse", "watch"),
                listOf("Original box & warranty card", "Cash or card"), productId = "p_pulse"),
            o(now, "o_deal_charge", "m_technest", listOf("b_tech_hafeez"), Category.Electronics, "ChargeMax 20W fast charger: 20% off", "Rs 6,499 at the shop · compare with online sellers",
                Discount.Percent(20), 8124, 6499, 36.0, 15, PF, V, 96, "bolt", 6, listOf("charger", "fast charging", "usb-c"),
                listOf("While stocks last"), productId = "p_charge"),
            o(now, "o_deal_boom", "m_technest", listOf("b_tech_emp"), Category.Electronics, "BoomBox Mini speaker: 15% off", "Rs 8,999 at the shop · compare with online sellers",
                Discount.Percent(15), 10587, 8999, 72.0, 60, PF, P, 64, "headphones", 6, listOf("speaker", "bluetooth", "boombox"),
                listOf("Colour while stocks last"), productId = "p_boom"),
            o(now, "o_deal_crisp", "m_loft", listOf("b_loft_g3"), Category.Home, "CrispAir Air Fryer 5L: 18% off", "Rs 17,999 at the shop · compare with online sellers",
                Discount.Percent(18), 21950, 17999, 96.0, 120, MS, V, 142, "bolt", 9, listOf("air fryer", "kitchen", "crispair"),
                listOf("1-year brand warranty", "While stocks last"), productId = "p_crisp"),
            o(now, "o_deal_stride", "m_threads", listOf("b_threads_lib", "b_threads_emp"), Category.Fashion, "Stride Cloud Sneakers: 20% off", "Rs 12,999 at the shop · compare with online sellers",
                Discount.Percent(20), 16249, 12999, 120.0, 200, MS, V, 188, "shirt", 3, listOf("sneakers", "shoes", "stride"),
                listOf("Exchange within 7 days with receipt", "Sizes 40–45"), productId = "p_stride"),
            o(now, "o_deal_sela", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "Sela Basmati Rice 5 kg: 8% off", "Rs 2,650 at the shop · compare with online sellers",
                Discount.Percent(8), 2880, 2650, 60.0, 45, MS, V, 77, "bag", 7, listOf("rice", "basmati", "pantry", "sela"),
                listOf("Limit 3 bags per customer"), productId = "p_sela"),
            o(now, "o_deal_gold", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "GoldDrop Cooking Oil 5 L: 10% off", "Rs 3,699 at the shop · compare with online sellers",
                Discount.Percent(10), 4110, 3699, 48.0, 45, MS, V, 58, "bottle", 7, listOf("cooking oil", "pantry", "golddrop"),
                listOf("Limit 2 per customer"), productId = "p_gold"),
            o(now, "o_deal_flex", "m_fithub", listOf("b_fit_g"), Category.Fitness, "FlexMat Yoga Mat 6mm: 15% off", "Rs 3,499 at the shop · compare with online sellers",
                Discount.Percent(15), 4116, 3499, 120.0, 300, MS, V, 49, "dumbbell", 5, listOf("yoga", "mat", "flexmat"),
                listOf("While stocks last"), productId = "p_flex"),
            o(now, "o_deal_tabby", "m_technest", listOf("b_tech_hafeez"), Category.Electronics, "Tabby A9 Tablet 64GB: 10% off", "Rs 38,999 at the shop · compare with online sellers",
                Discount.Percent(10), 43332, 38999, 72.0, 60, PF, V, 120, "phone", 6, listOf("tablet", "tabby", "android"),
                listOf("Official warranty card", "Cash or card"), productId = "p_tabby"),
            o(now, "o_deal_aurora", "m_technest", listOf("b_tech_emp"), Category.Electronics, "Aurora Over-Ear Headphones: 15% off", "Rs 14,999 at the shop · compare with online sellers",
                Discount.Percent(15), 17646, 14999, 60.0, 60, PF, V, 133, "headphones", 6, listOf("headphones", "aurora", "wireless"),
                listOf("1-year brand warranty"), productId = "p_aurora"),
            o(now, "o_deal_viewpro", "m_technest", listOf("b_tech_emp"), Category.Electronics, "ViewPro 27\" QHD Monitor: 12% off", "Rs 42,999 at the shop · compare with online sellers",
                Discount.Percent(12), 48862, 42999, 84.0, 60, PF, V, 88, "laptop", 6, listOf("monitor", "viewpro", "display", "qhd"),
                listOf("3-year official warranty"), productId = "p_viewpro"),
            o(now, "o_deal_netlink", "m_technest", listOf("b_tech_hafeez"), Category.Electronics, "NetLink AX3000 Router: 10% off", "Rs 17,999 at the shop · compare with online sellers",
                Discount.Percent(10), 19999, 17999, 90.0, 60, PF, P, 61, "bolt", 6, listOf("router", "wifi", "netlink", "internet"),
                listOf("2-year official warranty"), productId = "p_netlink"),
            o(now, "o_deal_quest", "m_technest", listOf("b_tech_hafeez"), Category.Entertainment, "Quest Game Console 512GB: 8% off", "Rs 119,999 at the shop · compare with online sellers",
                Discount.Percent(8), 130434, 119999, 66.0, 60, PF, V, 302, "gamepad", 6, listOf("console", "gaming", "quest", "games"),
                listOf("Official warranty card", "Limited stock"), productId = "p_quest"),
            o(now, "o_deal_keyforge", "m_technest", listOf("b_tech_emp"), Category.Electronics, "KeyForge Wireless Keyboard: 20% off", "Rs 4,999 at the shop · compare with online sellers",
                Discount.Percent(20), 6249, 4999, 48.0, 60, PF, V, 54, "laptop", 6, listOf("keyboard", "wireless", "keyforge"),
                listOf("While stocks last"), productId = "p_keyforge"),
            o(now, "o_deal_volt", "m_loft", listOf("b_loft_g3"), Category.Home, "VoltBrew Electric Kettle: 15% off", "Rs 5,499 at the shop · compare with online sellers",
                Discount.Percent(15), 6469, 5499, 100.0, 120, MS, V, 71, "bolt", 9, listOf("kettle", "kitchen", "voltbrew"),
                listOf("1-year brand warranty"), productId = "p_volt"),
            o(now, "o_deal_airpure", "m_loft", listOf("b_loft_g3"), Category.Home, "AirPure Room Purifier: 12% off", "Rs 21,999 at the shop · compare with online sellers",
                Discount.Percent(12), 24999, 21999, 110.0, 120, MS, V, 66, "leaf", 9, listOf("air purifier", "airpure", "smog", "home"),
                listOf("1-year brand warranty"), productId = "p_airpure"),
            o(now, "o_deal_cozy", "m_loft", listOf("b_loft_g3"), Category.Home, "CozyNest Bedsheet Set (King): 15% off", "Rs 6,999 at the shop · compare with online sellers",
                Discount.Percent(15), 8234, 6999, 130.0, 120, MS, V, 92, "sofa", 9, listOf("bedsheet", "cozynest", "bedding", "cotton"),
                listOf("While stocks last"), productId = "p_cozy"),
            o(now, "o_deal_swift", "m_loft", listOf("b_loft_g3"), Category.Home, "SwiftVac Cordless Vacuum: 10% off", "Rs 32,999 at the shop · compare with online sellers",
                Discount.Percent(10), 36666, 32999, 80.0, 120, MS, P, 47, "bolt", 9, listOf("vacuum", "swiftvac", "cleaning"),
                listOf("1-year brand warranty"), productId = "p_swift"),
            o(now, "o_deal_trek", "m_threads", listOf("b_threads_lib"), Category.Fashion, "Trek Daypack 25L: 15% off", "Rs 7,499 at the shop · compare with online sellers",
                Discount.Percent(15), 8822, 7499, 150.0, 200, MS, V, 84, "bag", 3, listOf("backpack", "daypack", "trek", "bag"),
                listOf("Exchange within 7 days with receipt"), productId = "p_trek"),
            o(now, "o_deal_zarposh", "m_threads", listOf("b_threads_lib", "b_threads_emp"), Category.Fashion, "Zarposh Lawn 3-Piece: 25% off", "Rs 6,990 at the shop · compare with online sellers",
                Discount.Percent(25), 9320, 6990, 140.0, 200, MS, V, 260, "shirt", 3, listOf("lawn", "zarposh", "unstitched", "suit"),
                listOf("Unstitched · while stocks last"), productId = "p_zarposh"),
            o(now, "o_deal_glowly", "m_glow", listOf("b_glow_dha"), Category.Beauty, "Glowly Vitamin C Serum 30 ml: 12% off", "Rs 3,299 at the shop · compare with online sellers",
                Discount.Percent(12), 3749, 3299, 90.0, 90, MS, V, 118, "sparkle", 4, listOf("serum", "vitamin c", "skincare", "glowly"),
                listOf("While stocks last"), productId = "p_glowly"),
            o(now, "o_deal_oud", "m_glow", listOf("b_glow_dha"), Category.Beauty, "Oud Royale Perfume 50 ml: 10% off", "Rs 5,999 at the shop · compare with online sellers",
                Discount.Percent(10), 6666, 5999, 100.0, 90, MS, V, 73, "bottle", 4, listOf("perfume", "oud", "fragrance"),
                listOf("While stocks last"), productId = "p_oud"),
            o(now, "o_deal_chai", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "Chai Garden Black Tea 475 g: 10% off", "Rs 990 at the shop · compare with online sellers",
                Discount.Percent(10), 1100, 990, 60.0, 45, MS, V, 39, "coffee", 7, listOf("tea", "chai", "black tea", "pantry"),
                listOf("Limit 4 per customer"), productId = "p_chai"),
            o(now, "o_deal_cream", "m_fresh", listOf("b_fresh_dha"), Category.Grocery, "Cream Cloud Milk Powder 900 g: 8% off", "Rs 1,950 at the shop · compare with online sellers",
                Discount.Percent(8), 2120, 1950, 60.0, 45, MS, V, 44, "bag", 7, listOf("milk powder", "cream cloud", "pantry"),
                listOf("Limit 3 per customer"), productId = "p_cream"),
            o(now, "o_deal_iron", "m_fithub", listOf("b_fit_g"), Category.Fitness, "IronGrip Dumbbell Set 20 kg: 12% off", "Rs 17,999 at the shop · compare with online sellers",
                Discount.Percent(12), 20453, 17999, 160.0, 300, MS, V, 57, "dumbbell", 5, listOf("dumbbells", "irongrip", "weights", "home gym"),
                listOf("Collect from the gym desk"), productId = "p_iron"),
            o(now, "o_deal_power", "m_fithub", listOf("b_fit_mt"), Category.Fitness, "PowerPulse Whey Protein 2 lb: 10% off", "Rs 9,999 at the shop · compare with online sellers",
                Discount.Percent(10), 11110, 9999, 140.0, 300, MS, P, 68, "bottle", 5, listOf("protein", "whey", "powerpulse", "supplement"),
                listOf("Sealed tubs only"), productId = "p_power"),

            // ---- Awaiting admin review (other merchants)
            o(now, "o_loft_flash", "m_loft", listOf("b_loft_g3"), Category.Home, "Flash sale: 60% off everything", "Storewide",
                Discount.Percent(60), null, null, 48.0, 5, MS, U, 0, "sofa", 9, listOf("sale"),
                listOf("While stocks last"), state = OfferState.Submitted, views = 0),
            o(now, "o_glow_bridal", "m_glow", listOf("b_glow_dha"), Category.Beauty, "Bridal makeup trial: Rs 3,000 off", "Free consultation",
                Discount.Amount(Money.rupees(3000)), 15000, 12000, 200.0, 8, MS, P, 0, "sparkle", 4, listOf("bridal", "makeup"),
                listOf("By appointment"), state = OfferState.Submitted, views = 0),
            // ---- Pulled by community reports (stays hidden until reviewed)
            o(now, "o_wrap_flagged", "m_wrap", listOf("b_wrap_gt"), Category.Food, "Unlimited wraps for Rs 499", "Reported as not honoured",
                Discount.FixedPrice(Money.rupees(499)), 1500, 499, 40.0, 60, MS, U, 12, "wrap", 11, listOf("wrap", "unlimited"),
                listOf("While stocks last"), flags = 3, state = OfferState.Active),
        )) + bankSiteOffers(now)
    }

    /**
     * Fifteen real Lahore restaurants and the card discounts Bank AL Habib lists for them on its own pages
     * (www.bankalhabib.com/discounts-platinum/..., /signature-discount/..., /discounts/...). The figures were taken on 10 December 2026 (six of the
     * restaurants on 14 December 2026) from web-search
     * results that quote those pages, NOT from the pages themselves (the bank's site could not be opened from where they were collected), so each
     * offer carries the bank's page as its source (type `WebPage`, which the app labels "Copied from a web page", never "Checked by our team"),
     * `Unverified`, no saves or views, and the end date the bank prints; they stop being live on their own after it.
     * Only offers whose page gave a percentage, a cap, an end date and a Lahore outlet are here. Nothing is guessed: there is no rating, no opening
     * hours and no coordinates, so the offers have no branches and the outlets are named in the conditions.
     * "Open offer" takes the shopper to the bank's page, because a restaurant that is not on DealRadar cannot confirm a code.
     * These are a snapshot, not a feed: the bank can change or withdraw them at any time.
     */
    private fun bankSiteOffers(now: Instant): List<Offer> {
        val read = Instant.parse("2026-12-10T00:00:00Z")   // the day (10 December 2026); the time of day was not recorded
        val read2 = Instant.parse("2026-12-14T00:00:00Z")  // the day the later restaurants were read (14 December 2026)
        val page = "https://www.bankalhabib.com/discounts-platinum/"
        val platinum = "Bank AL Habib Platinum debit card"
        fun rs(n: Long) = if (n >= 1000) "${n / 1000},${(n % 1000).toString().padStart(3, '0')}" else "$n"
        fun offer(
            id: String, merchant: String, slug: String, name: String, percent: Int, cap: Long, until: String, endsAt: String,
            outlets: String, palette: Int, extra: List<String> = emptyList(), glyph: String = "plate",
            card: String = platinum, kind: CardKind = CardKind.Debit, url: String = "$page$slug", tags: List<String> = listOf("platinum", "debit card"),
            readOn: Instant = read,
        ): Offer = o(
            now, id, merchant, emptyList(), Category.Food, "$percent% off at $name with a $card",
            "Up to Rs ${rs(cap)} off · until $until", Discount.Percent(percent), null, null, 0.0, 0,
            SourceType.WebPage, VerificationStatus.Unverified, 0, glyph, palette,
            listOf("dining", "restaurant", "bank al habib") + tags,
            listOf("$card only", "The bank takes off at most Rs ${rs(cap)}", "Valid until $until", outlets) + extra +
                "Set by the bank, which may change or withdraw it. DealRadar has not checked it with the bank or the restaurant.",
            listOf(
                "Pay with your $card at the restaurant.",
                "Ask for the card discount before you pay. If the bank requires a card-machine (POS) payment, don't pay in cash.",
                "Tap “Open offer” to read the bank's current terms before you go.",
            ), affiliate = url, ref = "web:$url", checkedOn = readOn, endsAt = Instant.parse(endsAt),
        ).copy(cardOffers = listOf(CardOffer("Bank Al Habib", kind, percent, Money.rupees(cap), null, tier = if ("Signature" in card) CardTier.Signature else CardTier.Platinum)), cardOnly = true)

        // The bank's Signature pages say "Signature card" and do not say whether that is credit, debit or both, so these say so instead of guessing.
        val signature = "Bank AL Habib Signature card"
        val signatureTags = listOf("signature")
        val signatureNote = "The bank's page says \"Signature card\" and does not say whether that means credit, debit or both: check yours"
        val perCardDay = "The bank's cap is per card, per transaction, per day, and the offer can't be combined with other promotions"

        return listOf(
            offer("o_bank_jade", "m_web_jade", "jade_cafe", "Jade Café", 30, 3_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlets the bank lists in Lahore: Packages Mall (Shop 1021, first floor, Walton Road), Emporium Mall (Abdul Haque Road, Johar Town) and MM Alam Road, Gulberg III", 1),
            offer("o_bank_chinatown", "m_web_chinatown", "chinatown", "Chinatown", 30, 3_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlets the bank lists in Lahore: Packages Mall (Shop 1021, first floor, Walton Road), Emporium Mall (Abdul Haque Road, Johar Town) and an address in Gulberg III", 4),
            offer("o_bank_barbq", "m_web_barbq", "bar_bq_tonight", "Bar BQ Tonight", 15, 1_500, "31 January 2027", "2027-01-31T18:59:00Z",
                "Outlet the bank lists in Lahore: Emporium Mall, Johar Town. Its page may name others", 6, glyph = "flame"),
            offer("o_bank_marcopolo", "m_web_marcopolo", "marco_polo", "Marco Polo", 30, 3_000, "31 May 2027", "2027-05-31T18:59:00Z",
                "Pearl-Continental Lahore (the bank's page says Pearl-Continental hotels only)", 9,
                extra = listOf("Card-machine (POS) payments only", "At most four transactions a calendar month, and not with other promotions")),

            // ---- MM Alam Road. Each figure below is what the bank's page printed on 10 December 2026, read through a web search, not from the page itself.
            offer("o_bank_pfchangs_signature", "m_web_pfchangs", "pf_changs_signature", "P.F. Chang's", 30, 3_000, "30 March 2027", "2027-03-30T18:59:00Z",
                "Outlet the bank lists in Lahore: 17 C1, MM Alam Road, Gulberg", 3, extra = listOf(perCardDay, signatureNote),
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/pf_changs_signature", tags = signatureTags),
            offer("o_bank_pfchangs_credit", "m_web_pfchangs", "pf_changs_platinum_creditcard", "P.F. Chang's", 20, 2_000, "31 May 2027", "2027-05-31T18:59:00Z",
                "Outlet the bank lists in Lahore: 17 C1, MM Alam Road, Gulberg", 3, extra = listOf("The bank's cap is per card, per transaction, per day"),
                card = "Bank AL Habib Platinum credit card", kind = CardKind.Credit, url = "https://www.bankalhabib.com/discounts/pf_changs_platinum_creditcard", tags = listOf("platinum", "credit card")),
            offer("o_bank_aylanto_platinum", "m_web_aylanto", "cafe_aylanto", "Café Aylanto", 35, 5_000, "30 June 2027", "2027-06-30T18:59:00Z",
                "Outlet the bank lists in Lahore: 12/C-1, MM Alam Road, Gulberg III", 5, extra = listOf("The bank's cap is per card, per day")),
            offer("o_bank_aylanto_signature", "m_web_aylanto", "cafe_aylanto_signature", "Café Aylanto", 50, 7_000, "30 June 2027", "2027-06-30T18:59:00Z",
                "Outlet the bank lists in Lahore: 12/C-1, MM Alam Road, Gulberg III", 5, extra = listOf(perCardDay, signatureNote),
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/cafe_aylanto_signature", tags = signatureTags),
            offer("o_bank_spicebazaar", "m_web_spicebazaar", "spice_bazaar", "Spice Bazaar", 15, 1_500, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlet the bank lists in Lahore: T Block, Gulberg, off MM Alam Road (the page also lists DHA Phase 6 and Gujranwala Cantt)", 7),

            // ---- More Lahore restaurants from the same pages, read the same way (through a web search, not from the pages) on 14 December 2026.
            // Only ones whose page gave a percentage, a cap, an end date AND a Lahore outlet are here; the others it listed (for example Yum, Kababjees
            // and Del Frio) did not say which city, or did not give a percentage, so they are left out rather than guessed. Loafology and Monal were
            // added later, from a second search on 14 December 2026 that did give those details.
            offer("o_bank_mandarin", "m_web_mandarin", "mandarin_kitchen_signature", "Mandarin Kitchen", 30, 3_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlets the bank lists in Lahore: DHA and Gulberg 2", 2, extra = listOf(perCardDay, signatureNote), readOn = read2,
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/mandarin_kitchen_signature", tags = signatureTags),
            offer("o_bank_tayto", "m_web_tayto", "tayto_cafe_signature", "Tayto Café", 30, 3_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlet the bank lists in Lahore: Emporium Mall, Abdul Haque Road, Johar Town", 8, glyph = "coffee", readOn = read2,
                extra = listOf("Card-machine (POS) payments only", "At most four transactions a calendar month", perCardDay, signatureNote),
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/tayto_cafe_signature", tags = signatureTags),
            offer("o_bank_kitchencuisine", "m_web_kitchencuisine", "kitchen_cuisine_signature", "Kitchen Cuisine", 30, 1_500, "30 April 2027", "2027-04-30T18:59:00Z",
                "The bank's page lists many Lahore branches: check it for the one near you", 1, extra = listOf(perCardDay, signatureNote), readOn = read2,
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/kitchen_cuisine_signature", tags = signatureTags),
            offer("o_bank_asianwok", "m_web_asianwok", "asian_wok", "Asian Wok", 20, 2_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "The bank's page lists a Lahore address: check it for the outlet", 4, readOn = read2,
                extra = listOf("Card-machine (POS) payments only", "One transaction per card per day")),
            offer("o_bank_eggspectation", "m_web_eggspectation", "eggspectation", "Eggspectation", 20, 2_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlets the bank lists in Lahore: DHA Phase 6, Gulberg III, Pine Avenue and DHA Dolmen Mall", 6, glyph = "coffee", readOn = read2),
            offer("o_bank_carnivore", "m_web_carnivore", "the_carnivore_signature", "The Carnivore", 30, 3_000, "31 March 2027", "2027-03-31T18:59:00Z",
                "Outlet the bank lists in Lahore: opposite Xinwa Mall, Mehmood Ali Qasoori Road, Gulberg III", 9, glyph = "flame", readOn = read2,
                extra = listOf("Card-machine (POS) payments only", "Not on government taxes such as GST", perCardDay, signatureNote),
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/the_carnivore_signature", tags = signatureTags),
            offer("o_bank_loafology", "m_web_loafology", "loafology", "Loafology", 20, 2_000, "31 May 2027", "2027-05-31T18:59:00Z",
                "Outlet the bank lists in Lahore: Gold Crest Mall, DHA Phase 4 (its page may list more: check it)", 3, glyph = "coffee", readOn = read2,
                extra = listOf("Card-machine (POS) payments only", "At most four transactions a calendar month", perCardDay)),
            offer("o_bank_monal_signature", "m_web_monal", "monal_restaurant_signature", "Monal", 30, 3_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlet the bank lists in Lahore: Gulberg II", 5, readOn = read2,
                extra = listOf("Card-machine (POS) payments only", "At most four transactions a calendar month", perCardDay, signatureNote),
                card = signature, kind = CardKind.Any, url = "https://www.bankalhabib.com/signature-discount/monal_restaurant_signature", tags = signatureTags),
            offer("o_bank_monal_platinum", "m_web_monal", "monal_resturant", "Monal", 20, 2_000, "28 February 2027", "2027-02-28T18:59:00Z",
                "Outlet the bank lists in Lahore: Gulberg II", 5, readOn = read2,
                extra = listOf("The bank's page does not say whether the cap is per transaction or per day: check it")),
        )
    }

    // ------------------------------------------------------------------------------------------------ products

    internal fun variant(pid: String, id: String, label: String, vararg attrs: Pair<String, String>) = ProductVariant(id, pid, label, attrs.toMap())

    private fun products(now: Instant): Pair<List<Product>, List<SellerPrice>> {
        val nova = Product("p_nova", "Nova X5", "Nova", Category.Electronics, listOf(
            variant("p_nova", "v_nova_128_black", "Nova X5 128GB Black", "Storage" to "128 GB", "Colour" to "Black"),
            variant("p_nova", "v_nova_256_black", "Nova X5 256GB Black", "Storage" to "256 GB", "Colour" to "Black"),
            variant("p_nova", "v_nova_128_blue", "Nova X5 128GB Blue", "Storage" to "128 GB", "Colour" to "Blue"),
        ), OfferArt(6, "phone"))
        val pods = Product("p_pods", "SoundPods Pro 2", "SoundPods", Category.Electronics, listOf(
            variant("p_pods", "v_pods_usbc", "SoundPods Pro 2 USB-C case", "Case" to "USB-C"),
            variant("p_pods", "v_pods_lightning", "SoundPods Pro 2 Lightning case", "Case" to "Lightning"),
        ), OfferArt(6, "headphones"))
        val aero = Product("p_aero", "AeroBook 14", "Aero", Category.Electronics, listOf(
            variant("p_aero", "v_aero_i5", "AeroBook 14 i5 16GB 512GB Silver", "CPU" to "Core i5", "RAM" to "16 GB", "SSD" to "512 GB"),
            variant("p_aero", "v_aero_i7", "AeroBook 14 i7 16GB 1TB Graphite", "CPU" to "Core i7", "RAM" to "16 GB", "SSD" to "1 TB"),
        ), OfferArt(6, "laptop"))

        var n = 0
        fun sp(variant: String, seller: String, kind: SellerKind, price: Long, delivery: Long?, cond: ItemCondition, warranty: String?,
               stock: Boolean, ageMin: Int, src: SourceType, sponsored: Boolean = false, branch: String? = null, url: String? = null) =
            SellerPrice("sp_${++n}", variant, seller, kind, Money.rupees(price), delivery?.let(Money::rupees), null, cond, warranty, stock,
                now - ageMin.minutes, src, sponsored, url, branch)

        val prices = listOf(
            // Nova X5 128GB Black
            sp("v_nova_128_black", "TechNest · Hafeez Centre", SellerKind.LocalShop, 90999, null, ItemCondition.New, "1 yr official", true, 8, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_nova_128_black", "MegaMart Online", SellerKind.OnlineStore, 89500, 300, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, sponsored = true, url = "https://example.com/aff/megamart"),
            sp("v_nova_128_black", "ShopSphere Marketplace", SellerKind.Marketplace, 87999, 0, ItemCondition.New, "6 months seller", true, 140, SourceType.AffiliateApi, url = "https://example.com/aff/shopsphere"),
            sp("v_nova_128_black", "GadgetGhar · Emporium", SellerKind.LocalShop, 92999, null, ItemCondition.New, "1 yr official", true, 600, SourceType.MerchantSubmitted, branch = "b_tech_emp"),
            sp("v_nova_128_black", "PriceHub Refurb", SellerKind.OnlineStore, 74500, 250, ItemCondition.Refurbished, "3 months", true, 55, SourceType.PartnerFeed),
            sp("v_nova_128_black", "MobileMandi", SellerKind.Marketplace, 85500, 0, ItemCondition.New, null, false, 400, SourceType.AffiliateApi),
            // 256GB Black
            sp("v_nova_256_black", "TechNest · Hafeez Centre", SellerKind.LocalShop, 104999, null, ItemCondition.New, "1 yr official", true, 8, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_nova_256_black", "MegaMart Online", SellerKind.OnlineStore, 102500, 300, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
            sp("v_nova_256_black", "ShopSphere Marketplace", SellerKind.Marketplace, 101000, 0, ItemCondition.New, "6 months seller", true, 140, SourceType.AffiliateApi, url = "https://example.com/aff/shopsphere"),
            // 128GB Blue
            sp("v_nova_128_blue", "TechNest · Hafeez Centre", SellerKind.LocalShop, 91999, null, ItemCondition.New, "1 yr official", true, 8, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_nova_128_blue", "MegaMart Online", SellerKind.OnlineStore, 90500, 300, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
            // SoundPods USB-C
            sp("v_pods_usbc", "TechNest · Hafeez Centre", SellerKind.LocalShop, 24999, null, ItemCondition.New, "1 yr brand", true, 25, SourceType.AffiliateApi, sponsored = true, branch = "b_tech_hafeez", url = "https://example.com/aff/soundpods"),
            sp("v_pods_usbc", "MegaMart Online", SellerKind.OnlineStore, 25499, 200, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
            sp("v_pods_usbc", "ShopSphere Marketplace", SellerKind.Marketplace, 23499, 0, ItemCondition.New, "No brand warranty", true, 140, SourceType.AffiliateApi, url = "https://example.com/aff/shopsphere"),
            // SoundPods Lightning
            sp("v_pods_lightning", "MegaMart Online", SellerKind.OnlineStore, 22999, 200, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
            sp("v_pods_lightning", "GadgetGhar · Emporium", SellerKind.LocalShop, 23500, null, ItemCondition.New, "1 yr brand", true, 600, SourceType.MerchantSubmitted, branch = "b_tech_emp"),
            // AeroBook
            sp("v_aero_i5", "TechNest · Emporium", SellerKind.LocalShop, 167199, null, ItemCondition.New, "1 yr official", true, 300, SourceType.PartnerFeed, branch = "b_tech_emp"),
            sp("v_aero_i5", "MegaMart Online", SellerKind.OnlineStore, 171500, 500, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
            sp("v_aero_i7", "TechNest · Emporium", SellerKind.LocalShop, 229999, null, ItemCondition.New, "1 yr official", true, 300, SourceType.PartnerFeed, branch = "b_tech_emp"),
            sp("v_aero_i7", "MegaMart Online", SellerKind.OnlineStore, 226500, 500, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = "https://example.com/aff/megamart"),
        )

        // More everyday things to compare, so the sample catalogue is not just three gadgets. Brands, shops' prices and stock are made up.
        val vista = Product("p_vista", "Vista Smart TV", "Vista", Category.Electronics, listOf(
            variant("p_vista", "v_vista_43", "Vista 43\" Full HD Smart TV", "Screen" to "43 inch", "Resolution" to "Full HD"),
            variant("p_vista", "v_vista_50", "Vista 50\" 4K Smart TV", "Screen" to "50 inch", "Resolution" to "4K"),
        ), OfferArt(2, "bolt"))
        val pulse = Product("p_pulse", "Pulse Watch S2", "Pulse", Category.Electronics, listOf(
            variant("p_pulse", "v_pulse_41_black", "Pulse Watch S2 41mm Black", "Size" to "41 mm", "Colour" to "Black"),
            variant("p_pulse", "v_pulse_45_silver", "Pulse Watch S2 45mm Silver", "Size" to "45 mm", "Colour" to "Silver"),
        ), OfferArt(3, "bolt"))
        val charge = Product("p_charge", "ChargeMax 20000 Power Bank", "ChargeMax", Category.Electronics, listOf(
            variant("p_charge", "v_charge_black", "ChargeMax 20000mAh Black", "Capacity" to "20000 mAh", "Colour" to "Black"),
            variant("p_charge", "v_charge_white", "ChargeMax 20000mAh White", "Capacity" to "20000 mAh", "Colour" to "White"),
        ), OfferArt(4, "bolt"))
        val boom = Product("p_boom", "BoomBox Mini Speaker", "BoomBox", Category.Electronics, listOf(
            variant("p_boom", "v_boom_black", "BoomBox Mini Black", "Colour" to "Black"),
            variant("p_boom", "v_boom_red", "BoomBox Mini Red", "Colour" to "Red"),
        ), OfferArt(5, "headphones"))
        val crisp = Product("p_crisp", "CrispAir Air Fryer", "CrispAir", Category.Home, listOf(
            variant("p_crisp", "v_crisp_5l", "CrispAir Air Fryer 5L Black", "Capacity" to "5 L", "Colour" to "Black"),
            variant("p_crisp", "v_crisp_7l", "CrispAir Air Fryer 7L Black", "Capacity" to "7 L", "Colour" to "Black"),
        ), OfferArt(9, "flame"))
        val stride = Product("p_stride", "Stride Cloud Sneakers", "Stride", Category.Fashion, listOf(
            variant("p_stride", "v_stride_42_white", "Stride Cloud Sneakers 42 White", "Size" to "42", "Colour" to "White"),
            variant("p_stride", "v_stride_43_white", "Stride Cloud Sneakers 43 White", "Size" to "43", "Colour" to "White"),
            variant("p_stride", "v_stride_42_black", "Stride Cloud Sneakers 42 Black", "Size" to "42", "Colour" to "Black"),
        ), OfferArt(7, "shirt"))
        val sela = Product("p_sela", "Sela Basmati Rice", "Sela", Category.Grocery, listOf(
            variant("p_sela", "v_sela_5kg", "Sela Basmati Rice 5 kg", "Pack" to "5 kg"),
            variant("p_sela", "v_sela_10kg", "Sela Basmati Rice 10 kg", "Pack" to "10 kg"),
        ), OfferArt(10, "bag"))
        val gold = Product("p_gold", "GoldDrop Cooking Oil", "GoldDrop", Category.Grocery, listOf(
            variant("p_gold", "v_gold_5l", "GoldDrop Cooking Oil 5 L", "Pack" to "5 L"),
            variant("p_gold", "v_gold_3l", "GoldDrop Cooking Oil 3 L", "Pack" to "3 L"),
        ), OfferArt(11, "bottle"))
        val flex = Product("p_flex", "FlexMat Yoga Mat", "FlexMat", Category.Fitness, listOf(
            variant("p_flex", "v_flex_6mm_purple", "FlexMat Yoga Mat 6mm Purple", "Thickness" to "6 mm", "Colour" to "Purple"),
            variant("p_flex", "v_flex_8mm_black", "FlexMat Yoga Mat 8mm Black", "Thickness" to "8 mm", "Colour" to "Black"),
        ), OfferArt(8, "dumbbell"))

        val mega = "https://example.com/aff/megamart"; val sphere = "https://example.com/aff/shopsphere"
        val morePrices = listOf(
            // Vista TV
            sp("v_vista_43", "TechNest · Emporium", SellerKind.LocalShop, 58999, null, ItemCondition.New, "2 yr official", true, 90, SourceType.PartnerFeed, branch = "b_tech_emp"),
            sp("v_vista_43", "MegaMart Online", SellerKind.OnlineStore, 56500, 1500, ItemCondition.New, "2 yr official", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_vista_43", "ShopSphere Marketplace", SellerKind.Marketplace, 54999, 0, ItemCondition.New, "1 yr seller", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_vista_50", "TechNest · Emporium", SellerKind.LocalShop, 94999, null, ItemCondition.New, "2 yr official", true, 90, SourceType.PartnerFeed, branch = "b_tech_emp"),
            sp("v_vista_50", "MegaMart Online", SellerKind.OnlineStore, 92500, 1500, ItemCondition.New, "2 yr official", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_vista_50", "ShopSphere Marketplace", SellerKind.Marketplace, 89999, 0, ItemCondition.New, "1 yr seller", true, 140, SourceType.AffiliateApi, url = sphere),
            // Pulse Watch
            sp("v_pulse_41_black", "TechNest · Hafeez Centre", SellerKind.LocalShop, 31999, null, ItemCondition.New, "1 yr official", true, 20, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_pulse_41_black", "MegaMart Online", SellerKind.OnlineStore, 30500, 250, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_pulse_41_black", "ShopSphere Marketplace", SellerKind.Marketplace, 29499, 0, ItemCondition.New, "6 months seller", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_pulse_41_black", "PriceHub Refurb", SellerKind.OnlineStore, 24500, 250, ItemCondition.Refurbished, "3 months", true, 55, SourceType.PartnerFeed),
            sp("v_pulse_45_silver", "TechNest · Hafeez Centre", SellerKind.LocalShop, 34999, null, ItemCondition.New, "1 yr official", true, 20, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_pulse_45_silver", "MegaMart Online", SellerKind.OnlineStore, 33800, 250, ItemCondition.New, "1 yr official", true, 35, SourceType.AffiliateApi, url = mega),
            // ChargeMax power bank
            sp("v_charge_black", "TechNest · Hafeez Centre", SellerKind.LocalShop, 6499, null, ItemCondition.New, "6 months brand", true, 15, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_charge_black", "MegaMart Online", SellerKind.OnlineStore, 6200, 200, ItemCondition.New, "6 months brand", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_charge_black", "ShopSphere Marketplace", SellerKind.Marketplace, 5799, 0, ItemCondition.New, "No brand warranty", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_charge_white", "TechNest · Hafeez Centre", SellerKind.LocalShop, 6499, null, ItemCondition.New, "6 months brand", true, 15, SourceType.PartnerFeed, branch = "b_tech_hafeez"),
            sp("v_charge_white", "MegaMart Online", SellerKind.OnlineStore, 6300, 200, ItemCondition.New, "6 months brand", true, 35, SourceType.AffiliateApi, url = mega),
            // BoomBox speaker
            sp("v_boom_black", "TechNest · Emporium", SellerKind.LocalShop, 8999, null, ItemCondition.New, "1 yr brand", true, 60, SourceType.PartnerFeed, branch = "b_tech_emp"),
            sp("v_boom_black", "MegaMart Online", SellerKind.OnlineStore, 8500, 200, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_boom_black", "ShopSphere Marketplace", SellerKind.Marketplace, 7899, 0, ItemCondition.New, "No brand warranty", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_boom_red", "MegaMart Online", SellerKind.OnlineStore, 8500, 200, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_boom_red", "TechNest · Emporium", SellerKind.LocalShop, 8999, null, ItemCondition.New, "1 yr brand", false, 700, SourceType.PartnerFeed, branch = "b_tech_emp"),
            // CrispAir air fryer
            sp("v_crisp_5l", "Home Loft · Gulberg III", SellerKind.LocalShop, 17999, null, ItemCondition.New, "1 yr brand", true, 120, SourceType.MerchantSubmitted, branch = "b_loft_g3"),
            sp("v_crisp_5l", "MegaMart Online", SellerKind.OnlineStore, 16999, 300, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_crisp_5l", "ShopSphere Marketplace", SellerKind.Marketplace, 15999, 0, ItemCondition.New, "6 months seller", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_crisp_7l", "Home Loft · Gulberg III", SellerKind.LocalShop, 23999, null, ItemCondition.New, "1 yr brand", true, 120, SourceType.MerchantSubmitted, branch = "b_loft_g3"),
            sp("v_crisp_7l", "MegaMart Online", SellerKind.OnlineStore, 22499, 300, ItemCondition.New, "1 yr brand", true, 35, SourceType.AffiliateApi, url = mega),
            // Stride sneakers
            sp("v_stride_42_white", "Gulberg Threads · Liberty Market", SellerKind.LocalShop, 12999, null, ItemCondition.New, null, true, 200, SourceType.MerchantSubmitted, branch = "b_threads_lib"),
            sp("v_stride_42_white", "MegaMart Online", SellerKind.OnlineStore, 12499, 250, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_stride_42_white", "ShopSphere Marketplace", SellerKind.Marketplace, 11999, 0, ItemCondition.New, null, true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_stride_43_white", "Gulberg Threads · Liberty Market", SellerKind.LocalShop, 12999, null, ItemCondition.New, null, true, 200, SourceType.MerchantSubmitted, branch = "b_threads_lib"),
            sp("v_stride_43_white", "MegaMart Online", SellerKind.OnlineStore, 12499, 250, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_stride_42_black", "Gulberg Threads · Emporium Mall", SellerKind.LocalShop, 12999, null, ItemCondition.New, null, true, 200, SourceType.MerchantSubmitted, branch = "b_threads_emp"),
            sp("v_stride_42_black", "ShopSphere Marketplace", SellerKind.Marketplace, 11799, 0, ItemCondition.New, null, true, 140, SourceType.AffiliateApi, url = sphere),
            // Sela rice
            sp("v_sela_5kg", "FreshMart Express · DHA Phase 4", SellerKind.LocalShop, 2650, null, ItemCondition.New, null, true, 45, SourceType.MerchantSubmitted, branch = "b_fresh_dha"),
            sp("v_sela_5kg", "MegaMart Online", SellerKind.OnlineStore, 2590, 199, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_sela_5kg", "ShopSphere Marketplace", SellerKind.Marketplace, 2499, 150, ItemCondition.New, null, true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_sela_10kg", "FreshMart Express · DHA Phase 4", SellerKind.LocalShop, 5150, null, ItemCondition.New, null, true, 45, SourceType.MerchantSubmitted, branch = "b_fresh_dha"),
            sp("v_sela_10kg", "MegaMart Online", SellerKind.OnlineStore, 5050, 250, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            // GoldDrop oil
            sp("v_gold_5l", "FreshMart Express · DHA Phase 4", SellerKind.LocalShop, 3699, null, ItemCondition.New, null, true, 45, SourceType.MerchantSubmitted, branch = "b_fresh_dha"),
            sp("v_gold_5l", "MegaMart Online", SellerKind.OnlineStore, 3590, 199, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_gold_5l", "ShopSphere Marketplace", SellerKind.Marketplace, 3499, 150, ItemCondition.New, null, true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_gold_3l", "FreshMart Express · DHA Phase 4", SellerKind.LocalShop, 2299, null, ItemCondition.New, null, true, 45, SourceType.MerchantSubmitted, branch = "b_fresh_dha"),
            sp("v_gold_3l", "MegaMart Online", SellerKind.OnlineStore, 2250, 199, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            // FlexMat yoga mat
            sp("v_flex_6mm_purple", "FitHub Gym · Gulberg", SellerKind.LocalShop, 3499, null, ItemCondition.New, null, true, 300, SourceType.MerchantSubmitted, branch = "b_fit_g"),
            sp("v_flex_6mm_purple", "MegaMart Online", SellerKind.OnlineStore, 3299, 200, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
            sp("v_flex_6mm_purple", "ShopSphere Marketplace", SellerKind.Marketplace, 2999, 0, ItemCondition.New, "No brand warranty", true, 140, SourceType.AffiliateApi, url = sphere),
            sp("v_flex_8mm_black", "FitHub Gym · Gulberg", SellerKind.LocalShop, 3999, null, ItemCondition.New, null, true, 300, SourceType.MerchantSubmitted, branch = "b_fit_g"),
            sp("v_flex_8mm_black", "MegaMart Online", SellerKind.OnlineStore, 3799, 200, ItemCondition.New, null, true, 35, SourceType.AffiliateApi, url = mega),
        )

        // A second batch, so every category has something to compare. Same rule: brands, prices and stock are made up.
        val tabby = Product("p_tabby", "Tabby A9 Tablet", "Tabby", Category.Electronics, listOf(
            variant("p_tabby", "v_tabby_64", "Tabby A9 64GB Grey", "Storage" to "64 GB", "Colour" to "Grey"),
            variant("p_tabby", "v_tabby_128", "Tabby A9 128GB Grey", "Storage" to "128 GB", "Colour" to "Grey"),
        ), OfferArt(0, "phone"))
        val aurora = Product("p_aurora", "Aurora Over-Ear Headphones", "Aurora", Category.Electronics, listOf(
            variant("p_aurora", "v_aurora_black", "Aurora Over-Ear Black", "Colour" to "Black"),
            variant("p_aurora", "v_aurora_silver", "Aurora Over-Ear Silver", "Colour" to "Silver"),
        ), OfferArt(1, "headphones"))
        val viewpro = Product("p_viewpro", "ViewPro 27 Monitor", "ViewPro", Category.Electronics, listOf(
            variant("p_viewpro", "v_viewpro_qhd", "ViewPro 27\" QHD 75Hz", "Resolution" to "QHD", "Refresh" to "75 Hz"),
            variant("p_viewpro", "v_viewpro_4k", "ViewPro 27\" 4K 60Hz", "Resolution" to "4K", "Refresh" to "60 Hz"),
        ), OfferArt(2, "laptop"))
        val netlink = Product("p_netlink", "NetLink AX3000 Router", "NetLink", Category.Electronics, listOf(
            variant("p_netlink", "v_netlink_1", "NetLink AX3000 single", "Pack" to "1 router"),
            variant("p_netlink", "v_netlink_2", "NetLink AX3000 mesh 2-pack", "Pack" to "2 routers"),
        ), OfferArt(3, "bolt"))
        val quest = Product("p_quest", "Quest Game Console", "Quest", Category.Entertainment, listOf(
            variant("p_quest", "v_quest_512", "Quest Console 512GB", "Storage" to "512 GB"),
            variant("p_quest", "v_quest_1tb", "Quest Console 1TB with 2 controllers", "Storage" to "1 TB", "Controllers" to "2"),
        ), OfferArt(5, "gamepad"))
        val keyforge = Product("p_keyforge", "KeyForge Wireless Keyboard", "KeyForge", Category.Electronics, listOf(
            variant("p_keyforge", "v_keyforge_black", "KeyForge Wireless Keyboard Black", "Colour" to "Black"),
            variant("p_keyforge", "v_keyforge_white", "KeyForge Wireless Keyboard White", "Colour" to "White"),
        ), OfferArt(4, "laptop"))
        val volt = Product("p_volt", "VoltBrew Electric Kettle", "VoltBrew", Category.Home, listOf(
            variant("p_volt", "v_volt_steel", "VoltBrew Kettle 1.7L Steel", "Capacity" to "1.7 L", "Finish" to "Steel"),
            variant("p_volt", "v_volt_black", "VoltBrew Kettle 1.7L Black", "Capacity" to "1.7 L", "Finish" to "Black"),
        ), OfferArt(9, "flame"))
        val airpure = Product("p_airpure", "AirPure Room Purifier", "AirPure", Category.Home, listOf(
            variant("p_airpure", "v_airpure_s", "AirPure Purifier small room", "Room" to "Up to 25 m²"),
            variant("p_airpure", "v_airpure_l", "AirPure Purifier large room", "Room" to "Up to 50 m²"),
        ), OfferArt(10, "leaf"))
        val cozy = Product("p_cozy", "CozyNest Bedsheet Set", "CozyNest", Category.Home, listOf(
            variant("p_cozy", "v_cozy_king_grey", "CozyNest Cotton Bedsheet King Grey", "Size" to "King", "Colour" to "Grey"),
            variant("p_cozy", "v_cozy_queen_blue", "CozyNest Cotton Bedsheet Queen Blue", "Size" to "Queen", "Colour" to "Blue"),
        ), OfferArt(9, "sofa"))
        val swift = Product("p_swift", "SwiftVac Cordless Vacuum", "SwiftVac", Category.Home, listOf(
            variant("p_swift", "v_swift_v1", "SwiftVac V1", "Battery" to "1 battery"),
            variant("p_swift", "v_swift_v2", "SwiftVac V2 with spare battery", "Battery" to "2 batteries"),
        ), OfferArt(11, "bolt"))
        val trek = Product("p_trek", "Trek Daypack 25L", "Trek", Category.Fashion, listOf(
            variant("p_trek", "v_trek_black", "Trek Daypack 25L Black", "Colour" to "Black"),
            variant("p_trek", "v_trek_navy", "Trek Daypack 25L Navy", "Colour" to "Navy"),
        ), OfferArt(7, "bag"))
        val zarposh = Product("p_zarposh", "Zarposh Lawn 3-Piece", "Zarposh", Category.Fashion, listOf(
            variant("p_zarposh", "v_zarposh_sage", "Zarposh Lawn 3-Piece Unstitched Sage", "Colour" to "Sage"),
            variant("p_zarposh", "v_zarposh_maroon", "Zarposh Lawn 3-Piece Unstitched Maroon", "Colour" to "Maroon"),
        ), OfferArt(7, "shirt"))
        val glowly = Product("p_glowly", "Glowly Vitamin C Serum", "Glowly", Category.Beauty, listOf(
            variant("p_glowly", "v_glowly_30", "Glowly Vitamin C Serum 30 ml", "Size" to "30 ml"),
            variant("p_glowly", "v_glowly_50", "Glowly Vitamin C Serum 50 ml", "Size" to "50 ml"),
        ), OfferArt(4, "sparkle"))
        val oud = Product("p_oud", "Oud Royale Perfume", "Oud Royale", Category.Beauty, listOf(
            variant("p_oud", "v_oud_50", "Oud Royale Perfume 50 ml", "Size" to "50 ml"),
            variant("p_oud", "v_oud_100", "Oud Royale Perfume 100 ml", "Size" to "100 ml"),
        ), OfferArt(4, "bottle"))
        val chai = Product("p_chai", "Chai Garden Black Tea", "Chai Garden", Category.Grocery, listOf(
            variant("p_chai", "v_chai_475", "Chai Garden Black Tea 475 g", "Pack" to "475 g"),
            variant("p_chai", "v_chai_950", "Chai Garden Black Tea 950 g", "Pack" to "950 g"),
        ), OfferArt(10, "coffee"))
        val cream = Product("p_cream", "Cream Cloud Milk Powder", "Cream Cloud", Category.Grocery, listOf(
            variant("p_cream", "v_cream_900", "Cream Cloud Milk Powder 900 g", "Pack" to "900 g"),
            variant("p_cream", "v_cream_1800", "Cream Cloud Milk Powder 1.8 kg", "Pack" to "1.8 kg"),
        ), OfferArt(10, "bag"))
        val iron = Product("p_iron", "IronGrip Dumbbell Set", "IronGrip", Category.Fitness, listOf(
            variant("p_iron", "v_iron_20", "IronGrip Dumbbell Set 20 kg", "Weight" to "20 kg"),
            variant("p_iron", "v_iron_30", "IronGrip Dumbbell Set 30 kg", "Weight" to "30 kg"),
        ), OfferArt(8, "dumbbell"))
        val power = Product("p_power", "PowerPulse Whey Protein", "PowerPulse", Category.Fitness, listOf(
            variant("p_power", "v_power_choc", "PowerPulse Whey Protein 2 lb Chocolate", "Pack" to "2 lb", "Flavour" to "Chocolate"),
            variant("p_power", "v_power_van", "PowerPulse Whey Protein 2 lb Vanilla", "Pack" to "2 lb", "Flavour" to "Vanilla"),
        ), OfferArt(8, "bottle"))

        fun shop(variant: String, seller: String, branch: String, price: Long, warranty: String?, ageMin: Int = 60, src: SourceType = SourceType.PartnerFeed) =
            sp(variant, seller, SellerKind.LocalShop, price, null, ItemCondition.New, warranty, true, ageMin, src, branch = branch)
        fun online(variant: String, price: Long, delivery: Long, warranty: String?) =
            sp(variant, "MegaMart Online", SellerKind.OnlineStore, price, delivery, ItemCondition.New, warranty, true, 35, SourceType.AffiliateApi, url = mega)
        fun market(variant: String, price: Long, delivery: Long, warranty: String?) =
            sp(variant, "ShopSphere Marketplace", SellerKind.Marketplace, price, delivery, ItemCondition.New, warranty, true, 140, SourceType.AffiliateApi, url = sphere)
        val techH = "TechNest · Hafeez Centre"; val techE = "TechNest · Emporium"; val loft = "Home Loft · Gulberg III"
        val threadsL = "Gulberg Threads · Liberty Market"; val threadsE = "Gulberg Threads · Emporium Mall"; val glow = "Glow Studio · DHA Phase 5"
        val fresh = "FreshMart Express · DHA Phase 4"; val fitG = "FitHub Gym · Gulberg"; val fitM = "FitHub Gym · Model Town"
        val mer = SourceType.MerchantSubmitted
        val evenMorePrices = listOf(
            shop("v_tabby_64", techH, "b_tech_hafeez", 38999, "1 yr official"), online("v_tabby_64", 37500, 250, "1 yr official"), market("v_tabby_64", 35999, 0, "6 months seller"),
            shop("v_tabby_128", techH, "b_tech_hafeez", 46999, "1 yr official"), online("v_tabby_128", 45500, 250, "1 yr official"),
            shop("v_aurora_black", techE, "b_tech_emp", 14999, "1 yr brand"), online("v_aurora_black", 14200, 200, "1 yr brand"), market("v_aurora_black", 13499, 0, "No brand warranty"),
            shop("v_aurora_silver", techE, "b_tech_emp", 14999, "1 yr brand"), online("v_aurora_silver", 14200, 200, "1 yr brand"),
            shop("v_viewpro_qhd", techE, "b_tech_emp", 42999, "3 yr official"), online("v_viewpro_qhd", 41000, 500, "3 yr official"), market("v_viewpro_qhd", 39500, 0, "1 yr seller"),
            shop("v_viewpro_4k", techE, "b_tech_emp", 64999, "3 yr official"), online("v_viewpro_4k", 62500, 500, "3 yr official"),
            shop("v_netlink_1", techH, "b_tech_hafeez", 17999, "2 yr official"), online("v_netlink_1", 17200, 250, "2 yr official"), market("v_netlink_1", 16500, 0, "6 months seller"),
            shop("v_netlink_2", techH, "b_tech_hafeez", 31999, "2 yr official"), online("v_netlink_2", 30500, 250, "2 yr official"),
            shop("v_quest_512", techH, "b_tech_hafeez", 119999, "1 yr official"), online("v_quest_512", 117500, 500, "1 yr official"), market("v_quest_512", 114999, 0, "6 months seller"),
            shop("v_quest_1tb", techH, "b_tech_hafeez", 139999, "1 yr official"), online("v_quest_1tb", 136500, 500, "1 yr official"),
            shop("v_keyforge_black", techE, "b_tech_emp", 4999, "6 months brand"), online("v_keyforge_black", 4750, 200, "6 months brand"), market("v_keyforge_black", 4399, 0, "No brand warranty"),
            shop("v_keyforge_white", techE, "b_tech_emp", 4999, "6 months brand"), online("v_keyforge_white", 4750, 200, "6 months brand"),
            shop("v_volt_steel", loft, "b_loft_g3", 5499, "1 yr brand", 120, mer), online("v_volt_steel", 5200, 200, "1 yr brand"), market("v_volt_steel", 4799, 0, "6 months seller"),
            shop("v_volt_black", loft, "b_loft_g3", 5699, "1 yr brand", 120, mer), online("v_volt_black", 5400, 200, "1 yr brand"),
            shop("v_airpure_s", loft, "b_loft_g3", 21999, "1 yr brand", 120, mer), online("v_airpure_s", 20800, 300, "1 yr brand"), market("v_airpure_s", 19999, 0, "6 months seller"),
            shop("v_airpure_l", loft, "b_loft_g3", 34999, "1 yr brand", 120, mer), online("v_airpure_l", 33200, 300, "1 yr brand"),
            shop("v_cozy_king_grey", loft, "b_loft_g3", 6999, null, 120, mer), online("v_cozy_king_grey", 6500, 250, null), market("v_cozy_king_grey", 5999, 0, null),
            shop("v_cozy_queen_blue", loft, "b_loft_g3", 6499, null, 120, mer), online("v_cozy_queen_blue", 5999, 250, null),
            shop("v_swift_v1", loft, "b_loft_g3", 32999, "1 yr brand", 120, mer), online("v_swift_v1", 31500, 400, "1 yr brand"), market("v_swift_v1", 29999, 0, "6 months seller"),
            shop("v_swift_v2", loft, "b_loft_g3", 38999, "1 yr brand", 120, mer), online("v_swift_v2", 37200, 400, "1 yr brand"),
            shop("v_trek_black", threadsL, "b_threads_lib", 7499, null, 200, mer), online("v_trek_black", 6999, 250, null), market("v_trek_black", 6499, 0, null),
            shop("v_trek_navy", threadsE, "b_threads_emp", 7499, null, 200, mer), online("v_trek_navy", 6999, 250, null),
            shop("v_zarposh_sage", threadsL, "b_threads_lib", 6990, null, 200, mer), shop("v_zarposh_sage", threadsE, "b_threads_emp", 6990, null, 200, mer), online("v_zarposh_sage", 6490, 250, null),
            shop("v_zarposh_maroon", threadsL, "b_threads_lib", 6990, null, 200, mer), online("v_zarposh_maroon", 6490, 250, null),
            shop("v_glowly_30", glow, "b_glow_dha", 3299, null, 90, mer), online("v_glowly_30", 2999, 199, null), market("v_glowly_30", 2799, 0, null),
            shop("v_glowly_50", glow, "b_glow_dha", 4999, null, 90, mer), online("v_glowly_50", 4650, 199, null),
            shop("v_oud_50", glow, "b_glow_dha", 5999, null, 90, mer), online("v_oud_50", 5650, 250, null),
            shop("v_oud_100", glow, "b_glow_dha", 8999, null, 90, mer), online("v_oud_100", 8499, 250, null), market("v_oud_100", 7999, 0, null),
            shop("v_chai_475", fresh, "b_fresh_dha", 990, null, 45, mer), online("v_chai_475", 959, 149, null), market("v_chai_475", 925, 150, null),
            shop("v_chai_950", fresh, "b_fresh_dha", 1790, null, 45, mer), online("v_chai_950", 1740, 199, null),
            shop("v_cream_900", fresh, "b_fresh_dha", 1950, null, 45, mer), online("v_cream_900", 1890, 199, null), market("v_cream_900", 1829, 150, null),
            shop("v_cream_1800", fresh, "b_fresh_dha", 3750, null, 45, mer), online("v_cream_1800", 3650, 199, null),
            shop("v_iron_20", fitG, "b_fit_g", 17999, null, 300, mer), shop("v_iron_20", fitM, "b_fit_mt", 18499, null, 300, mer), online("v_iron_20", 16999, 400, null), market("v_iron_20", 15999, 0, null),
            shop("v_iron_30", fitG, "b_fit_g", 25999, null, 300, mer), online("v_iron_30", 24500, 500, null),
            shop("v_power_choc", fitM, "b_fit_mt", 9999, null, 300, mer), online("v_power_choc", 9500, 250, null), market("v_power_choc", 8999, 0, null),
            shop("v_power_van", fitM, "b_fit_mt", 9999, null, 300, mer), online("v_power_van", 9500, 250, null),
        )
        return listOf(nova, pods, aero, vista, pulse, charge, boom, crisp, stride, sela, gold, flex,
            tabby, aurora, viewpro, netlink, quest, keyforge, volt, airpure, cozy, swift, trek, zarposh, glowly, oud, chai, cream, iron, power) to
            (prices + morePrices + evenMorePrices)
    }

    /** 90 daily "lowest price" points ending at today's actual lowest, with a deterministic, mildly downward drift. */
    private fun priceHistory(variantId: String, current: List<SellerPrice>, now: Instant): MutableList<PriceObservation> {
        val live = current.filter { it.inStock && it.condition == ItemCondition.New }
        val nowLow = live.minOfOrNull { it.total.minor } ?: return mutableListOf()
        val rnd = Random(variantId.hashCode())
        val out = mutableListOf<PriceObservation>()
        var level = nowLow * 1.09
        for (d in 90 downTo 1) {
            level += (nowLow - level) * 0.035 + rnd.nextDouble(-0.012, 0.012) * nowLow
            if (rnd.nextInt(18) == 0) level = nowLow * rnd.nextDouble(1.03, 1.10)   // occasional price bump
            out += PriceObservation(variantId, now - d.days, Money((level / 100).toLong() * 100))
        }
        out += PriceObservation(variantId, now, Money(nowLow))
        return out
    }
}
