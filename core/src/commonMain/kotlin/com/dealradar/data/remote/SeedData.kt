package com.dealradar.data.remote

import com.dealradar.domain.model.Branch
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

/** Everything the mock backend serves. All merchants/products are fictional; times are relative to `now`. */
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
        val offers = offers(now).toMutableList()
        val (products, prices) = products(now)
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
        Branch("b_wrap_gt", "m_wrap", "Garden Town", "Garden Town", "Sheikh Zayed Road area, Garden Town", GeoPoint(31.5030, 74.3190), "12:00 – 00:00"),
    )

    // ------------------------------------------------------------------------------------------------ offers

    private fun art(palette: Int, glyph: String) = OfferArt(palette, glyph)

    @Suppress("LongParameterList")
    private fun o(
        now: Instant, id: String, m: String, b: List<String>, c: Category, title: String, sub: String,
        d: Discount, orig: Long?, price: Long?, hoursLeft: Double, checkedMinAgo: Int,
        src: SourceType, ver: VerificationStatus, saves: Int, glyph: String, palette: Int, tags: List<String>,
        conds: List<String>, steps: List<String> = DEFAULT_STEPS,
        sponsored: Boolean = false, affiliate: String? = null, productId: String? = null,
        state: OfferState = OfferState.Active, minSpend: Long? = null, startedHoursAgo: Int = 30,
        views: Int = saves * 14, flags: Int = 0, note: String? = null,
    ): Offer {
        val checked = now - checkedMinAgo.minutes
        return Offer(
            id = id, title = title, subtitle = sub, merchantId = m, branchIds = b, category = c, discount = d,
            originalPrice = orig?.let(Money::rupees), offerPrice = price?.let(Money::rupees),
            terms = OfferTerms(conds, steps, minSpend?.let(Money::rupees)),
            source = SourceInfo(
                type = src, reference = when (src) {
                    SourceType.MerchantSubmitted -> "merchant:$m"; SourceType.Editorial -> "editor:lahore-desk"
                    SourceType.PartnerFeed -> "feed:partner-$m"; SourceType.AffiliateApi -> "affiliate:$m"
                },
                checkedAt = checked, updatedAt = checked - 2.hours, verification = ver,
                reviewedAt = if (ver == VerificationStatus.Verified) checked - 1.hours else null,
                reviewedBy = if (ver == VerificationStatus.Verified) "DealRadar review team" else null,
            ),
            startsAt = now - startedHoursAgo.hours, expiresAt = now + (hoursLeft * 60).toInt().minutes,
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

        return listOf(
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
                Discount.FreeItem("Loaded fries"), null, null, 70.0, 240, MS, P, 76, "wrap", 11, listOf("wrap", "fries", "lunch"),
                listOf("Dine-in and takeaway", "While stocks last")),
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
                Discount.Percent(25), 9500, 7125, 120.0, 1700, MS, U, 37, "plate", 9, listOf("dinner set", "ceramic", "tableware"),
                listOf("Selected designs", "Free gift wrapping")),

            // ---- Merchant demo account (m_karahi): offers in every lifecycle state. Not public unless Active.
            o(now, "o_karahi_feast", "m_karahi", listOf("b_karahi_dha"), Category.Food, "Weekend family feast bundle", "Karahi + sides + dessert",
                Discount.Percent(25), 5200, 3900, 96.0, 10, MS, U, 0, "plate", 0, listOf("feast", "family"),
                listOf(dineIn), state = OfferState.Draft, views = 0),
            o(now, "o_karahi_lunchbox", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Office lunch box Rs 799", "Chicken karahi + rice + salad",
                Discount.FixedPrice(Money.rupees(799)), 1100, 799, 70.0, 20, MS, P, 0, "bread", 0, listOf("lunch", "office"),
                listOf("Weekdays 12–3 pm", "Min. 3 boxes"), state = OfferState.Submitted, views = 0),
            o(now, "o_karahi_midnight", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Midnight special: 70% off karahi", "After 12 am",
                Discount.Percent(70), null, null, 70.0, 20, MS, U, 0, "flame", 0, listOf("midnight"),
                listOf(dineIn), state = OfferState.ChangesRequested, views = 0,
                note = "Discounts of 50% or more need a reference price so customers can verify the claim."),
            o(now, "o_karahi_paused", "m_karahi", listOf("b_karahi_dha"), Category.Food, "Free kheer with any karahi", "Seasonal",
                Discount.FreeItem("Kheer"), null, null, 100.0, 200, MS, V, 85, "icecream", 0, listOf("kheer"),
                listOf("Dine-in only"), state = OfferState.Paused),
            o(now, "o_karahi_ended", "m_karahi", listOf("b_karahi_g3"), Category.Food, "Ramadan-style iftar deal", "Ended yesterday",
                Discount.Percent(20), 2500, 2000, -26.0, 1800, MS, V, 330, "flame", 0, listOf("iftar"),
                listOf(dineIn), state = OfferState.Active, startedHoursAgo = 24 * 14),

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
        )
    }

    // ------------------------------------------------------------------------------------------------ products

    private fun variant(pid: String, id: String, label: String, vararg attrs: Pair<String, String>) = ProductVariant(id, pid, label, attrs.toMap())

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
        return listOf(nova, pods, aero) to prices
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
