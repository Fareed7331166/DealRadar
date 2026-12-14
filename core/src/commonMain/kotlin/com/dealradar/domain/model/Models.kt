package com.dealradar.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Prices are integer minor units (paisa for PKR) + ISO-4217 currency. Never floating point. */
@Serializable
data class Money(val minor: Long, val currency: String = "PKR") : Comparable<Money> {
    operator fun plus(other: Money): Money { require(currency == other.currency); return copy(minor = minor + other.minor) }
    operator fun minus(other: Money): Money { require(currency == other.currency); return copy(minor = minor - other.minor) }
    override fun compareTo(other: Money): Int = minor.compareTo(other.minor)
    val isZero get() = minor == 0L

    companion object {
        fun rupees(r: Long) = Money(r * 100)
        val ZERO = Money(0)
    }
}

@Serializable
data class GeoPoint(val lat: Double, val lon: Double)

@Serializable
data class City(val id: String, val name: String, val center: GeoPoint, val launched: Boolean)

object Cities {
    val lahore = City("lahore", "Lahore", GeoPoint(31.5204, 74.3587), launched = true)
    val karachi = City("karachi", "Karachi", GeoPoint(24.8607, 67.0011), launched = false)
    val islamabad = City("islamabad", "Islamabad", GeoPoint(33.6844, 73.0479), launched = false)
    val all = listOf(lahore, karachi, islamabad)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: lahore
}

@Serializable
enum class Category(val label: String) {
    Food("Food"), Cafe("Cafes"), Fashion("Fashion"), Electronics("Electronics"), Beauty("Beauty"),
    Grocery("Grocery"), Fitness("Fitness"), Entertainment("Fun"), Home("Home");
}

// ---------------------------------------------------------------------------------------------------------------
// Offers
// ---------------------------------------------------------------------------------------------------------------

@Serializable
sealed interface Discount {
    @Serializable @SerialName("percent") data class Percent(val percent: Int) : Discount
    @Serializable @SerialName("amount") data class Amount(val off: Money) : Discount
    @Serializable @SerialName("bogo") data class BuyGet(val buy: Int, val get: Int) : Discount
    @Serializable @SerialName("fixed") data class FixedPrice(val price: Money) : Discount
    @Serializable @SerialName("free") data class FreeItem(val item: String) : Discount
}

/** Which kind of card a bank offer accepts. */
@Serializable
enum class CardKind(val label: String) { Any("Credit or debit"), Credit("Credit card"), Debit("Debit card") }

/** The payment network printed on the card. [Any] when the offer does not say (or takes all of them). */
@Serializable
enum class CardNetwork(val label: String) { Any("Any network"), Visa("Visa"), Mastercard("Mastercard"), UnionPay("UnionPay"), PayPak("PayPak") }

/** The level of the card. Banks give their biggest discounts to the top levels, so a "40% off" often needs [Platinum], [Signature] or [Infinite]. */
@Serializable
enum class CardTier(val label: String) {
    Any("Any level"), Classic("Classic"), Gold("Gold"), Platinum("Platinum"), Titanium("Titanium"), Signature("Signature"), Infinite("Infinite"),
}

/** A day of the week, Monday first, for card discounts that only apply on some days. */
@Serializable
enum class Weekday(val short: String, val long: String) {
    Mon("Mon", "Monday"), Tue("Tue", "Tuesday"), Wed("Wed", "Wednesday"), Thu("Thu", "Thursday"), Fri("Fri", "Friday"), Sat("Sat", "Saturday"), Sun("Sun", "Sunday"),
}

/**
 * "Pay with this bank's card and get [percent] off", up to [maxOff] and only when the bill reaches [minSpend].
 * [bank] is a name from [Banks.all]. Whether it comes on top of the offer or is the whole offer is set by [Offer.cardOnly].
 * [network] and [tier] narrow it to a card such as "Visa Infinite debit"; both default to "any", which is how offers saved before they existed read.
 * [days] are the days of the week it applies on, in Pakistan time; empty means every day, which is how offers saved before they existed read.
 */
@Serializable
data class CardOffer(
    val bank: String,
    val kind: CardKind = CardKind.Any,
    val percent: Int,
    val maxOff: Money? = null,
    val minSpend: Money? = null,
    val network: CardNetwork = CardNetwork.Any,
    val tier: CardTier = CardTier.Any,
    val days: Set<Weekday> = emptySet(),
)

/** The banks (and card or wallet brands such as Easypaisa and PayPak) a merchant can pick and a shopper can say they hold a card from. */
object Banks {
    val all: List<String> = listOf(
        "HBL", "UBL", "MCB", "Meezan Bank", "Bank Alfalah", "Standard Chartered", "Faysal Bank", "Askari Bank",
        "Allied Bank", "Bank of Punjab", "Bank Al Habib", "Habib Metro", "Soneri Bank", "JS Bank", "NBP",
        "HBL Islamic", "MCB Islamic", "Al Baraka", "BankIslami", "Easypaisa", "PayPak",
    )
}

/** Offer lifecycle. "Reported" is deliberately NOT a state: it is a flag ([Offer.flagCount]) orthogonal to lifecycle. */
@Serializable
enum class OfferState { Draft, Submitted, ChangesRequested, Approved, Active, Paused, Expired, Rejected, Suspended }

@Serializable
enum class SourceType(val label: String) {
    MerchantSubmitted("Submitted by merchant"),
    PartnerFeed("Partner price feed"),
    AffiliateApi("Affiliate API"),
    Editorial("Checked by DealRadar team"),
    /** Copied from a public web page (a bank's discount page, say). Nobody at DealRadar checked it with the business. */
    WebPage("Copied from a public web page"),
}

/** `Verified` is shown only after an explicit review (see [SourceInfo.reviewedAt]). */
@Serializable
enum class VerificationStatus { Unverified, Pending, Verified }

@Serializable
data class SourceInfo(
    val type: SourceType,
    val reference: String,
    val checkedAt: Instant,
    val updatedAt: Instant,
    val verification: VerificationStatus,
    val reviewedAt: Instant? = null,
    val reviewedBy: String? = null,
)

@Serializable
data class OfferTerms(
    val conditions: List<String>,
    val redemptionSteps: List<String>,
    val minSpend: Money? = null,
)

/** Procedural artwork so the app needs no bundled/remote images in the mock stage. */
@Serializable
data class OfferArt(val palette: Int, val glyph: String)

@Serializable
data class Offer(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val merchantId: String,
    val branchIds: List<String>,
    val city: String = "lahore",
    val category: Category,
    val discount: Discount,
    val originalPrice: Money? = null,
    val offerPrice: Money? = null,
    val terms: OfferTerms,
    val source: SourceInfo,
    val startsAt: Instant,
    val expiresAt: Instant,
    val state: OfferState,
    val sponsored: Boolean = false,
    val affiliateUrl: String? = null,
    val productId: String? = null,
    val saves: Int = 0,
    val views: Int = 0,
    val flagCount: Int = 0,
    val reviewNote: String? = null,
    val art: OfferArt = OfferArt(0, "tag"),
    val tags: List<String> = emptyList(),
    val createdAt: Instant = source.updatedAt,
    /** Extra discounts for paying with a bank's card. See [cardOnly] for what they mean. */
    val cardOffers: List<CardOffer> = emptyList(),
    /**
     * False: [cardOffers] come on top of the offer, for anyone who pays with that card.
     * True: the offer's own discount applies only when paying with one of the cards in [cardOffers].
     */
    val cardOnly: Boolean = false,
)

@Serializable
data class Merchant(
    val id: String,
    val name: String,
    val category: Category,
    val tagline: String,
    val verified: Boolean,
    val palette: Int,
    val ratingTenths: Int? = null,
    val phone: String? = null,
    /** Set by the DealRadar team: none of this merchant's offers is public until it is lifted. */
    val suspended: Boolean = false,
)

@Serializable
data class Branch(
    val id: String,
    val merchantId: String,
    val name: String,
    val area: String,
    val address: String,
    val geo: GeoPoint,
    val hours: String = "11:00 – 23:00",
)

// ---------------------------------------------------------------------------------------------------------------
// Product comparison
// ---------------------------------------------------------------------------------------------------------------

@Serializable
data class ProductVariant(val id: String, val productId: String, val label: String, val attributes: Map<String, String>)

@Serializable
data class Product(val id: String, val name: String, val brand: String, val category: Category, val variants: List<ProductVariant>, val art: OfferArt)

@Serializable
enum class SellerKind(val label: String) { OnlineStore("Online"), LocalShop("Local shop"), Marketplace("Marketplace") }

@Serializable
enum class ItemCondition(val label: String) { New("New"), Refurbished("Refurbished"), Used("Used") }

@Serializable
data class SellerPrice(
    val id: String,
    val variantId: String,
    val sellerName: String,
    val kind: SellerKind,
    val price: Money,
    val delivery: Money? = null,
    val mandatoryFees: Money? = null,
    val condition: ItemCondition = ItemCondition.New,
    val warranty: String? = null,
    val inStock: Boolean = true,
    val checkedAt: Instant,
    val source: SourceType,
    val sponsored: Boolean = false,
    val url: String? = null,
    val branchId: String? = null,
) {
    /** Total landed cost: price + delivery + mandatory fees (when the data is available). */
    val total: Money get() = price + (delivery ?: Money.ZERO) + (mandatoryFees ?: Money.ZERO)
}

@Serializable
data class PriceObservation(val variantId: String, val at: Instant, val lowest: Money)

@Serializable
data class ProductComparison(
    val product: Product,
    val variantId: String,
    val prices: List<SellerPrice>,
    val history: List<PriceObservation>,
)

// ---------------------------------------------------------------------------------------------------------------
// User-side objects
// ---------------------------------------------------------------------------------------------------------------

@Serializable
enum class WatchKind { Offer, Variant }

@Serializable
data class WatchItem(
    val id: String,
    val kind: WatchKind,
    val refId: String,
    /** For [WatchKind.Variant]: the product the variant belongs to (needed to re-check prices). */
    val productId: String? = null,
    val title: String,
    val subtitle: String = "",
    val target: Money? = null,
    val alertOnDrop: Boolean = true,
    val alertOnExpiry: Boolean = true,
    val createdAt: Instant,
    val baseline: Money? = null,
    val lastNotified: Money? = null,
    val art: OfferArt = OfferArt(0, "tag"),
)

@Serializable
enum class AlertType { PriceTarget, PriceDrop, NewNearby, ExpiringSoon, Info }

@Serializable
data class AlertEvent(
    val id: String,
    val type: AlertType,
    val title: String,
    val body: String,
    val refKind: WatchKind? = null,
    val refId: String? = null,
    val createdAt: Instant,
    val read: Boolean = false,
    /** false when produced during quiet hours / digest mode: stored in the inbox but not pushed. */
    val pushed: Boolean = true,
)

@Serializable
enum class RedemptionStatus { Active, Redeemed, Expired }

@Serializable
data class Redemption(
    val id: String,
    val offerId: String,
    val offerTitle: String,
    val merchantName: String,
    val branchName: String?,
    val code: String,
    val status: RedemptionStatus,
    val createdAt: Instant,
    val expiresAt: Instant,
    val redeemedAt: Instant? = null,
    val savedAmount: Money? = null,
)

@Serializable
enum class ReportReason(val label: String) {
    Expired("Offer has expired"), Misleading("Misleading or wrong terms"), WrongPrice("Price is wrong"),
    Duplicate("Duplicate listing"), Closed("Merchant closed / not honouring"), Other("Something else")
}

@Serializable
data class OfferReport(val offerId: String, val reason: ReportReason, val note: String = "")

// ---------------------------------------------------------------------------------------------------------------
// Preferences
// ---------------------------------------------------------------------------------------------------------------

@Serializable enum class LocationConsent { Unknown, Granted, Denied }
@Serializable enum class AppLanguage(val label: String, val rtl: Boolean) { English("English", false), Urdu("اردو", true) }
@Serializable enum class ThemeMode { System, Light, Dark }
@Serializable enum class AlertFrequency { Instant, DailyDigest }

@Serializable
data class UserPrefs(
    val onboardingDone: Boolean = false,
    val city: String = "lahore",
    val interests: Set<Category> = emptySet(),
    val locationConsent: LocationConsent = LocationConsent.Unknown,
    val radiusKm: Int = 5,
    val language: AppLanguage = AppLanguage.English,
    val theme: ThemeMode = ThemeMode.System,
    val notifyPriceDrop: Boolean = true,
    val notifyNearby: Boolean = true,
    val notifyExpiry: Boolean = true,
    val alertFrequency: AlertFrequency = AlertFrequency.Instant,
    val quietHours: Boolean = true,
    val phone: String? = null,
    /** The email of a Google or Apple sign-in. Only a label for the Me screen; the server decides who the account is. */
    val email: String? = null,
    val waitlistCities: Set<String> = emptySet(),
    /** Banks the person holds a card from (names from [Banks.all]); their offers are marked "Your card". */
    val myBanks: Set<String> = emptySet(),
) {
    val signedIn get() = phone != null || email != null
}

// ---------------------------------------------------------------------------------------------------------------
// Merchant side
// ---------------------------------------------------------------------------------------------------------------

@Serializable
data class DailyStat(val dayOffset: Int, val views: Int, val saves: Int, val redemptions: Int)

@Serializable
data class MerchantStats(val merchantId: String, val days: List<DailyStat>) {
    val views get() = days.sumOf { it.views }
    val saves get() = days.sumOf { it.saves }
    val redemptions get() = days.sumOf { it.redemptions }
}

@Serializable
enum class ReviewDecision { Approve, Reject, RequestChanges }
