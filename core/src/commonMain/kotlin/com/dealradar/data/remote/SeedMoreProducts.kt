package com.dealradar.data.remote

import com.dealradar.domain.model.Category
import com.dealradar.domain.model.Discount
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.SellerKind
import com.dealradar.domain.model.SellerPrice
import com.dealradar.domain.model.SourceType
import com.dealradar.domain.model.VerificationStatus
import kotlinx.datetime.Instant
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.minutes

/**
 * Thirty more made-up products for the sample catalogue (the first thirty are in [SeedData]). Each has two variants, a price from a
 * local shop, an online store and (for the first variant) a marketplace, and one live offer that opens its price comparison. They are
 * written as a table because they all follow the same shape; [SeedData.build] adds them to the rest. The brands are fictional and the
 * prices are made up, so the sample is for trying the app out, never for real shoppers.
 */
internal object SeedMoreProducts {
    private class V(val key: String, val label: String, val attrs: List<Pair<String, String>>, val shop: Long, val online: Long, val market: Long? = null)

    @Suppress("LongParameterList")
    private class P(
        val slug: String, val name: String, val brand: String, val cat: Category, val glyph: String,
        val merchant: String, val branch: String, val percent: Int, val saves: Int, val hours: Double,
        val tags: List<String>, val conds: List<String>, val warranty: String?, val variants: List<V>,
        val deliveryOnline: Long = 200, val deliveryMarket: Long = 0,
    ) {
        val id get() = "p_$slug"
        val offerId get() = "o_more_$slug"
    }

    private const val MEGA = "https://example.com/aff/megamart"
    private const val SPHERE = "https://example.com/aff/shopsphere"
    private const val TECH_H = "b_tech_hafeez"; private const val TECH_E = "b_tech_emp"
    private const val LOFT = "b_loft_g3"; private const val THREADS_L = "b_threads_lib"; private const val THREADS_E = "b_threads_emp"
    private const val GLOW = "b_glow_dha"; private const val FRESH = "b_fresh_dha"; private const val FIT_G = "b_fit_g"; private const val FIT_M = "b_fit_mt"

    /** Where each local shop's branch is called in the price list, so the seller name matches the branch it points at. */
    private val shopName = mapOf(
        TECH_H to "TechNest · Hafeez Centre", TECH_E to "TechNest · Emporium", LOFT to "Home Loft · Gulberg III",
        THREADS_L to "Gulberg Threads · Liberty Market", THREADS_E to "Gulberg Threads · Emporium Mall", GLOW to "Glow Studio · DHA Phase 5",
        FRESH to "FreshMart Express · DHA Phase 4", FIT_G to "FitHub Gym · Gulberg", FIT_M to "FitHub Gym · Model Town",
    )

    /** Minutes since each kind of shop last updated its price: a partner feed is fresh, a shop that types its own prices is older. */
    private fun shopAgeMin(branch: String) = when (branch) {
        TECH_H, TECH_E -> 60; LOFT -> 120; THREADS_L, THREADS_E -> 200; GLOW -> 90; FRESH -> 45; else -> 300
    }

    private fun palette(c: Category) = when (c) {
        Category.Electronics -> 6; Category.Entertainment -> 8; Category.Home -> 9; Category.Fashion -> 3
        Category.Beauty -> 4; Category.Grocery -> 7; Category.Fitness -> 5; else -> 0
    }

    private fun v(key: String, label: String, shop: Long, online: Long, market: Long? = null, vararg attrs: Pair<String, String>) =
        V(key, label, attrs.toList(), shop, online, market)

    private val items: List<P> = listOf(
        // ---- Electronics (TechNest)
        P("orbit", "Orbit Power Bank 20000 mAh", "Orbit", Category.Electronics, "bolt", "m_technest", TECH_E, 12, 96, 80.0,
            listOf("powerbank", "charger", "orbit"), listOf("6-month brand warranty"), "6 months brand",
            listOf(v("black", "Orbit Power Bank 20000 mAh Black", 6499, 6150, 5799, "Colour" to "Black"), v("white", "Orbit Power Bank 20000 mAh White", 6499, 6150, null, "Colour" to "White"))),
        P("clearview", "ClearView Webcam", "ClearView", Category.Electronics, "laptop", "m_technest", TECH_E, 15, 74, 96.0,
            listOf("webcam", "camera", "meetings"), listOf("1-year brand warranty"), "1 yr brand",
            listOf(v("1080", "ClearView Webcam 1080p", 4999, 4750, 4399, "Resolution" to "1080p"), v("2k", "ClearView Webcam 2K", 7999, 7600, null, "Resolution" to "2K"))),
        P("snapcam", "SnapCam Action Camera", "SnapCam", Category.Electronics, "sparkle", "m_technest", TECH_H, 10, 61, 110.0,
            listOf("camera", "action", "4k", "waterproof"), listOf("Official warranty card"), "1 yr official",
            listOf(v("4k", "SnapCam Action Camera 4K", 16999, 16200, 15499, "Video" to "4K"), v("5k", "SnapCam Action Camera 5K", 23999, 22800, null, "Video" to "5K")), deliveryOnline = 300),
        P("homehub", "HomeHub Smart Speaker", "HomeHub", Category.Electronics, "headphones", "m_technest", TECH_H, 18, 142, 60.0,
            listOf("speaker", "smart", "voice", "homehub"), listOf("1-year brand warranty"), "1 yr brand",
            listOf(v("charcoal", "HomeHub Smart Speaker Charcoal", 9999, 9500, 8999, "Colour" to "Charcoal"), v("chalk", "HomeHub Smart Speaker Chalk", 9999, 9500, null, "Colour" to "Chalk"))),
        P("typemaster", "TypeMaster Mechanical Keyboard", "TypeMaster", Category.Electronics, "laptop", "m_technest", TECH_E, 15, 88, 120.0,
            listOf("keyboard", "mechanical", "typing", "gaming"), listOf("6-month brand warranty"), "6 months brand",
            listOf(v("red", "TypeMaster Mechanical Keyboard Red switch", 8999, 8500, 7999, "Switch" to "Red"), v("blue", "TypeMaster Mechanical Keyboard Blue switch", 8999, 8500, null, "Switch" to "Blue"))),
        P("glidepro", "GlidePro Wireless Mouse", "GlidePro", Category.Electronics, "laptop", "m_technest", TECH_E, 20, 119, 72.0,
            listOf("mouse", "wireless", "office"), listOf("6-month brand warranty"), "6 months brand",
            listOf(v("black", "GlidePro Wireless Mouse Black", 2499, 2350, 2149, "Colour" to "Black"), v("grey", "GlidePro Wireless Mouse Grey", 2499, 2350, null, "Colour" to "Grey"))),
        P("datavault", "DataVault Portable SSD", "DataVault", Category.Electronics, "bolt", "m_technest", TECH_H, 10, 83, 130.0,
            listOf("ssd", "storage", "portable", "backup"), listOf("3-year brand warranty"), "3 yr brand",
            listOf(v("500", "DataVault Portable SSD 500 GB", 11999, 11400, 10799, "Storage" to "500 GB"), v("1tb", "DataVault Portable SSD 1 TB", 19999, 19000, 17999, "Storage" to "1 TB")), deliveryOnline = 250),
        // ---- Entertainment (TechNest)
        P("propad", "ProPad Wireless Controller", "ProPad", Category.Entertainment, "gamepad", "m_technest", TECH_H, 12, 105, 90.0,
            listOf("controller", "gamepad", "gaming", "wireless"), listOf("6-month brand warranty"), "6 months brand",
            listOf(v("black", "ProPad Wireless Controller Black", 7499, 7100, 6699, "Colour" to "Black"), v("white", "ProPad Wireless Controller White", 7499, 7100, null, "Colour" to "White"))),
        P("thunder", "Thunder 7.1 Gaming Headset", "Thunder", Category.Entertainment, "gamepad", "m_technest", TECH_H, 15, 79, 100.0,
            listOf("headset", "gaming", "surround", "microphone"), listOf("1-year brand warranty"), "1 yr brand",
            listOf(v("std", "Thunder 7.1 Gaming Headset Standard", 9999, 9500, 8999, "Edition" to "Standard"), v("rgb", "Thunder 7.1 Gaming Headset RGB", 12999, 12300, null, "Edition" to "RGB"))),
        P("racer", "Racer Steering Wheel Kit", "Racer", Category.Entertainment, "gamepad", "m_technest", TECH_H, 8, 38, 150.0,
            listOf("steering", "racing", "wheel", "pedals"), listOf("1-year brand warranty"), "1 yr brand",
            listOf(v("wheel", "Racer Steering Wheel Kit wheel only", 24999, 23800, 22499, "Kit" to "Wheel only"), v("pedals", "Racer Steering Wheel Kit with pedals", 34999, 33200, null, "Kit" to "With pedals")), deliveryOnline = 500),
        // ---- Home (Home Loft)
        P("presspot", "PressPot Coffee Maker 1.5 L", "PressPot", Category.Home, "bolt", "m_loft", LOFT, 15, 92, 84.0,
            listOf("percolator", "maker", "kitchen", "appliance"), listOf("1-year brand warranty"), "1 yr brand",
            listOf(v("black", "PressPot Coffee Maker 1.5 L Black", 8999, 8500, 7999, "Colour" to "Black"), v("steel", "PressPot Coffee Maker 1.5 L Steel", 9999, 9450, null, "Colour" to "Steel")), deliveryOnline = 250),
        P("cookwell", "CookWell Non-stick Cookware Set", "CookWell", Category.Home, "sparkle", "m_loft", LOFT, 18, 70, 100.0,
            listOf("cookware", "pots", "pans", "kitchen"), listOf("While stocks last"), "1 yr brand",
            listOf(v("7pc", "CookWell Non-stick Cookware Set 7-piece", 7499, 7000, 6499, "Pieces" to "7"), v("10pc", "CookWell Non-stick Cookware Set 10-piece", 10999, 10300, null, "Pieces" to "10")), deliveryOnline = 300),
        P("sleepwell", "SleepWell Memory Foam Pillow", "SleepWell", Category.Home, "sofa", "m_loft", LOFT, 20, 66, 72.0,
            listOf("pillow", "sleep", "memory foam", "bedroom"), listOf("Unopened packs can be exchanged within 7 days"), null,
            listOf(v("std", "SleepWell Memory Foam Pillow Standard", 2999, 2800, 2599, "Shape" to "Standard"), v("contour", "SleepWell Memory Foam Pillow Contour", 3499, 3250, null, "Shape" to "Contour"))),
        P("lumiglow", "LumiGlow LED Floor Lamp", "LumiGlow", Category.Home, "bolt", "m_loft", LOFT, 12, 49, 140.0,
            listOf("lamp", "light", "led", "living room"), listOf("6-month brand warranty"), "6 months brand",
            listOf(v("warm", "LumiGlow LED Floor Lamp Warm white", 6499, 6100, 5699, "Light" to "Warm white"), v("cool", "LumiGlow LED Floor Lamp Cool white", 6499, 6100, null, "Light" to "Cool white")), deliveryOnline = 300),
        P("orchid", "Orchid Dinner Set", "Orchid", Category.Home, "sparkle", "m_loft", LOFT, 15, 58, 160.0,
            listOf("dinner set", "crockery", "tableware", "dining"), listOf("Check for chips before you leave"), null,
            listOf(v("24", "Orchid Dinner Set 24-piece", 8999, 8500, 7999, "Pieces" to "24"), v("36", "Orchid Dinner Set 36-piece", 12999, 12200, null, "Pieces" to "36")), deliveryOnline = 350),
        // ---- Fashion (Gulberg Threads)
        P("urbanjeans", "Urban Slim Jeans", "Urban", Category.Fashion, "shirt", "m_threads", THREADS_L, 20, 110, 90.0,
            listOf("jeans", "denim", "slim", "men"), listOf("Exchange within 7 days with the tag on"), null,
            listOf(v("30", "Urban Slim Jeans waist 30", 3999, 3700, 3399, "Waist" to "30"), v("32", "Urban Slim Jeans waist 32", 3999, 3700, null, "Waist" to "32"))),
        P("heritage", "Heritage Leather Wallet", "Heritage", Category.Fashion, "bag", "m_threads", THREADS_L, 15, 64, 110.0,
            listOf("wallet", "leather", "men", "gift"), listOf("Gift box on request"), null,
            listOf(v("brown", "Heritage Leather Wallet Brown", 2999, 2750, 2499, "Colour" to "Brown"), v("black", "Heritage Leather Wallet Black", 2999, 2750, null, "Colour" to "Black"))),
        P("kurta", "Soft Cotton Kurta", "Soft", Category.Fashion, "shirt", "m_threads", THREADS_E, 25, 131, 70.0,
            listOf("kurta", "cotton", "eid", "men"), listOf("Exchange within 7 days with the tag on"), null,
            listOf(v("m", "Soft Cotton Kurta Medium", 2499, 2300, 2099, "Size" to "M"), v("l", "Soft Cotton Kurta Large", 2499, 2300, null, "Size" to "L"))),
        P("frost", "Frost Fleece Hoodie", "Frost", Category.Fashion, "shirt", "m_threads", THREADS_L, 20, 97, 100.0,
            listOf("hoodie", "winter", "fleece", "unisex"), listOf("Exchange within 7 days with the tag on"), null,
            listOf(v("charcoal", "Frost Fleece Hoodie Charcoal", 4499, 4200, 3899, "Colour" to "Charcoal"), v("maroon", "Frost Fleece Hoodie Maroon", 4499, 4200, null, "Colour" to "Maroon"))),
        // ---- Beauty (Glow Studio)
        P("silkshampoo", "SilkSmooth Shampoo 400 ml", "SilkSmooth", Category.Beauty, "sparkle", "m_glow", GLOW, 10, 52, 120.0,
            listOf("shampoo", "hair", "care"), listOf("Sealed bottles only"), null,
            listOf(v("normal", "SilkSmooth Shampoo 400 ml Normal hair", 1099, 1020, 949, "Hair" to "Normal"), v("dry", "SilkSmooth Shampoo 400 ml Dry hair", 1099, 1020, null, "Hair" to "Dry")), deliveryOnline = 149),
        P("hydraboost", "HydraBoost Moisturiser 50 ml", "HydraBoost", Category.Beauty, "sparkle", "m_glow", GLOW, 12, 73, 96.0,
            listOf("moisturiser", "skin", "face", "hydrating"), listOf("Sealed jars only"), null,
            listOf(v("normal", "HydraBoost Moisturiser 50 ml Normal skin", 1899, 1750, 1599, "Skin" to "Normal"), v("oily", "HydraBoost Moisturiser 50 ml Oily skin", 1899, 1750, null, "Skin" to "Oily")), deliveryOnline = 149),
        P("sunshield", "SunShield SPF 50 Sunscreen 60 ml", "SunShield", Category.Beauty, "sparkle", "m_glow", GLOW, 15, 86, 110.0,
            listOf("sunscreen", "spf", "skin", "summer"), listOf("Sealed tubes only"), null,
            listOf(v("regular", "SunShield SPF 50 Sunscreen 60 ml Regular", 1599, 1480, 1399, "Finish" to "Regular"), v("tinted", "SunShield SPF 50 Sunscreen 60 ml Tinted", 1799, 1650, null, "Finish" to "Tinted")), deliveryOnline = 149),
        // ---- Grocery (FreshMart Express)
        P("ghee", "PureDesi Ghee", "PureDesi", Category.Grocery, "bag", "m_fresh", FRESH, 8, 101, 100.0,
            listOf("ghee", "desi", "cooking", "dairy"), listOf("Sealed tins only"), null,
            listOf(v("1kg", "PureDesi Ghee 1 kg", 2450, 2350, 2290, "Pack" to "1 kg"), v("2kg", "PureDesi Ghee 2 kg", 4800, 4650, null, "Pack" to "2 kg")), deliveryOnline = 199, deliveryMarket = 150),
        P("honey", "Honeycomb Raw Honey 500 g", "Honeycomb", Category.Grocery, "leaf", "m_fresh", FRESH, 10, 77, 120.0,
            listOf("honey", "raw", "natural", "breakfast"), listOf("Sealed jars only"), null,
            listOf(v("wild", "Honeycomb Raw Honey 500 g Wild flower", 1750, 1690, 1620, "Kind" to "Wild flower"), v("acacia", "Honeycomb Raw Honey 500 g Acacia", 1950, 1880, null, "Kind" to "Acacia")), deliveryOnline = 199, deliveryMarket = 150),
        P("olivia", "Olivia Extra Virgin Olive Oil", "Olivia", Category.Grocery, "bag", "m_fresh", FRESH, 12, 59, 140.0,
            listOf("olive oil", "extra virgin", "cooking", "salad"), listOf("Sealed bottles only"), null,
            listOf(v("500", "Olivia Extra Virgin Olive Oil 500 ml", 1990, 1920, 1850, "Size" to "500 ml"), v("1l", "Olivia Extra Virgin Olive Oil 1 L", 3690, 3550, null, "Size" to "1 L")), deliveryOnline = 199, deliveryMarket = 150),
        P("nutrimix", "NutriMix Mixed Nuts", "NutriMix", Category.Grocery, "bag", "m_fresh", FRESH, 10, 69, 90.0,
            listOf("nuts", "dry fruit", "snack", "almonds"), listOf("Sealed packs only"), null,
            listOf(v("250", "NutriMix Mixed Nuts 250 g", 1450, 1390, 1340, "Pack" to "250 g"), v("500", "NutriMix Mixed Nuts 500 g", 2790, 2690, null, "Pack" to "500 g")), deliveryOnline = 199, deliveryMarket = 150),
        // ---- Fitness (FitHub Gym)
        P("flexband", "FlexBand Resistance Band Set", "FlexBand", Category.Fitness, "dumbbell", "m_fithub", FIT_G, 15, 84, 110.0,
            listOf("resistance", "bands", "workout", "home gym"), listOf("While stocks last"), null,
            listOf(v("light", "FlexBand Resistance Band Set Light", 1999, 1850, 1699, "Strength" to "Light"), v("heavy", "FlexBand Resistance Band Set Heavy", 2499, 2300, null, "Strength" to "Heavy"))),
        P("prorun", "ProRun Foldable Treadmill", "ProRun", Category.Fitness, "dumbbell", "m_fithub", FIT_G, 8, 45, 168.0,
            listOf("treadmill", "running", "cardio", "foldable"), listOf("Delivery and set-up quoted by the shop"), "1 yr brand",
            listOf(v("20", "ProRun Foldable Treadmill 2.0 HP", 59999, 57500, 54999, "Motor" to "2.0 HP"), v("25", "ProRun Foldable Treadmill 2.5 HP", 74999, 72000, null, "Motor" to "2.5 HP")), deliveryOnline = 1500),
        P("jumpfast", "JumpFast Skipping Rope", "JumpFast", Category.Fitness, "dumbbell", "m_fithub", FIT_M, 20, 91, 80.0,
            listOf("skipping", "rope", "cardio", "boxing"), listOf("While stocks last"), null,
            listOf(v("std", "JumpFast Skipping Rope Standard", 899, 830, 779, "Type" to "Standard"), v("weighted", "JumpFast Skipping Rope Weighted", 1299, 1190, null, "Type" to "Weighted")), deliveryOnline = 149),
        P("hydrogrip", "HydroGrip Gym Bottle 1 L", "HydroGrip", Category.Fitness, "bottle", "m_fithub", FIT_M, 15, 72, 100.0,
            listOf("bottle", "gym", "water", "steel"), listOf("While stocks last"), null,
            listOf(v("black", "HydroGrip Gym Bottle 1 L Black", 1499, 1390, 1299, "Colour" to "Black"), v("blue", "HydroGrip Gym Bottle 1 L Blue", 1499, 1390, null, "Colour" to "Blue")), deliveryOnline = 149),
    )

    private fun rs(n: Long) = if (n >= 1000) "${n / 1000},${(n % 1000).toString().padStart(3, '0')}" else "$n"

    /** The products, and the seller prices for every variant (ids `sp_m1`, `sp_m2`, … so they never meet the first thirty's `sp_1`, …). */
    fun products(now: Instant): Pair<List<Product>, List<SellerPrice>> {
        var n = 0
        val prices = mutableListOf<SellerPrice>()
        fun add(variant: String, seller: String, kind: SellerKind, price: Long, delivery: Long?, warranty: String?, ageMin: Int, src: SourceType, url: String?, branch: String?) {
            prices += SellerPrice("sp_m${++n}", variant, seller, kind, Money.rupees(price), delivery?.let(Money::rupees), null, ItemCondition.New, warranty, true,
                now - ageMin.minutes, src, false, url, branch)
        }
        val products = items.map { p ->
            val variants = p.variants.map { SeedData.variant(p.id, "v_${p.slug}_${it.key}", it.label, *it.attrs.toTypedArray()) }
            val shopSource = if (p.merchant == "m_technest") SourceType.PartnerFeed else SourceType.MerchantSubmitted
            val marketWarranty = p.warranty?.let { "6 months seller" }
            for ((v, def) in variants.zip(p.variants)) {
                add(v.id, shopName.getValue(p.branch), SellerKind.LocalShop, def.shop, null, p.warranty, shopAgeMin(p.branch), shopSource, null, p.branch)
                add(v.id, "MegaMart Online", SellerKind.OnlineStore, def.online, p.deliveryOnline, p.warranty, 35, SourceType.AffiliateApi, MEGA, null)
                def.market?.let { add(v.id, "ShopSphere Marketplace", SellerKind.Marketplace, it, p.deliveryMarket, marketWarranty, 140, SourceType.AffiliateApi, SPHERE, null) }
            }
            Product(p.id, p.name, p.brand, p.cat, variants, OfferArt(palette(p.cat), p.glyph))
        }
        return products to prices
    }

    /** One live offer per product, at the first variant's shop price, so Compare can be opened from every one of them. */
    fun offers(now: Instant): List<Offer> = items.map { p ->
        val price = p.variants.first().shop
        val orig = (price * 100.0 / (100 - p.percent)).roundToLong()
        val tech = p.merchant == "m_technest"
        SeedData.o(
            now, p.offerId, p.merchant, listOf(p.branch), p.cat, "${p.name}: ${p.percent}% off", "Rs ${rs(price)} at the shop · compare with online sellers",
            Discount.Percent(p.percent), orig, price, p.hours, shopAgeMin(p.branch),
            if (tech) SourceType.PartnerFeed else SourceType.MerchantSubmitted,
            if (tech) VerificationStatus.Verified else VerificationStatus.Pending,
            p.saves, p.glyph, palette(p.cat), p.tags, p.conds, productId = p.id,
        )
    }
}
