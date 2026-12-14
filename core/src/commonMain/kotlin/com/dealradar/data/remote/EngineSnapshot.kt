package com.dealradar.data.remote

import com.dealradar.domain.model.AdCampaign
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.LedgerEntry
import com.dealradar.domain.model.Merchant
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.PriceObservation
import com.dealradar.domain.model.Product
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.SellerPrice
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Serializable class StoredRedemption(val owner: String, val redemption: Redemption)
@Serializable class StoredLedger(val merchantId: String, val entry: LedgerEntry, val seq: Int = 0)
@Serializable class StoredHistory(val variantId: String, val points: List<PriceObservation>)
@Serializable class StoredTopUpKey(val key: String, val entryId: String)
@Serializable class StoredDay(val day: String, val milli: Long, val views: Int, val taps: Int)
@Serializable class StoredReport(val offerId: String, val reporter: String)
/** The account [phone] signs in as merchant [merchantId]: the lower-case email of a Google or Apple account (a +92 phone number in older records). The field keeps its old name so stored data still reads. Private: only ever sent to an admin. */
@Serializable class StoredOwner(val phone: String, val merchantId: String)

/** Everything the backend must not lose across a restart, as plain lists. See [EngineDocs] for how it is laid out as documents. */
class EngineSnapshot(
    val merchants: List<Merchant>,
    val branches: List<Branch>,
    val products: List<Product>,
    val offers: List<Offer>,
    val sellerPrices: List<SellerPrice>,
    val history: List<StoredHistory>,
    val redemptions: List<StoredRedemption>,
    val campaigns: List<AdCampaign>,
    val ledger: List<StoredLedger>,
    val topUpKeys: List<StoredTopUpKey>,
    val days: List<StoredDay>,
    val reports: List<StoredReport> = emptyList(),
    val owners: List<StoredOwner> = emptyList(),
    val audit: List<AuditEntry> = emptyList(),
) {
    val isEmpty: Boolean get() = merchants.isEmpty() && offers.isEmpty() && products.isEmpty() && campaigns.isEmpty()

    /**
     * This snapshot, with the shared catalogue (merchants, branches, products, offers, prices, price history, owners, audit) taken from [o].
     * Everything that belongs to one device or to the ad system (codes, reports, campaigns, wallet, metering) is kept as it is.
     */
    fun withCatalogueFrom(o: EngineSnapshot) = EngineSnapshot(
        merchants = o.merchants, branches = o.branches, products = o.products, offers = o.offers, sellerPrices = o.sellerPrices, history = o.history,
        redemptions = redemptions, campaigns = campaigns, ledger = ledger, topUpKeys = topUpKeys, days = days, reports = reports,
        owners = o.owners, audit = o.audit,
    )
}

/**
 * The snapshot as one document per entity: path `collection/id` -> JSON. A document store (Firestore) keeps these as-is, and
 * comparing two such maps tells it exactly which documents to write or delete. An admin adds, edits and deletes merchants, branches and products in
 * the app (they live in `merchants`, `branches`, `merchantOwners`, `products`, ...); a deletion is simply a document present in the old map and absent
 * from the new one. The collections can also be edited by hand in the console, and the server picks that change up at its next start (never while it is running).
 */
object EngineDocs {
    const val MERCHANTS = "merchants"
    const val BRANCHES = "branches"
    const val PRODUCTS = "products"
    const val OFFERS = "offers"
    const val SELLER_PRICES = "sellerPrices"
    const val HISTORY = "priceHistory"
    const val REDEMPTIONS = "redemptions"
    const val CAMPAIGNS = "campaigns"
    const val LEDGER = "ledger"
    const val TOPUP_KEYS = "topUpKeys"
    const val AD_DAYS = "adDays"
    const val REPORTS = "offerReports"
    const val OWNERS = "merchantOwners"
    const val AUDIT = "audit"

    /** The collections that hold ads and wallet money. */
    val AD_COLLECTIONS = listOf(CAMPAIGNS, LEDGER, TOPUP_KEYS, AD_DAYS)

    val collections = listOf(MERCHANTS, BRANCHES, PRODUCTS, OFFERS, SELLER_PRICES, HISTORY, REDEMPTIONS, CAMPAIGNS, LEDGER, TOPUP_KEYS, AD_DAYS, REPORTS, OWNERS, AUDIT)

    fun encode(s: EngineSnapshot): Map<String, String> = buildMap {
        s.merchants.forEach { put("$MERCHANTS/${safeId(it.id)}", AppJson.encodeToString(it)) }
        s.branches.forEach { put("$BRANCHES/${safeId(it.id)}", AppJson.encodeToString(it)) }
        s.products.forEach { put("$PRODUCTS/${safeId(it.id)}", AppJson.encodeToString(it)) }
        s.offers.forEach { put("$OFFERS/${safeId(it.id)}", AppJson.encodeToString(it)) }
        s.sellerPrices.forEach { put("$SELLER_PRICES/${safeId(it.id)}", AppJson.encodeToString(it)) }
        s.history.forEach { put("$HISTORY/${safeId(it.variantId)}", AppJson.encodeToString(it)) }
        s.redemptions.forEach { put("$REDEMPTIONS/${safeId(it.redemption.code)}", AppJson.encodeToString(it)) }
        putAll(encodeAds(s.campaigns, s.ledger))
        s.topUpKeys.forEach { put("$TOPUP_KEYS/${safeId(it.key)}", AppJson.encodeToString(it)) }
        s.days.forEach { put("$AD_DAYS/${safeId(it.day)}", AppJson.encodeToString(it)) }
        s.reports.forEach { put("$REPORTS/${safeId(it.offerId + "|" + it.reporter)}", AppJson.encodeToString(it)) }
        // A phone owner (older records) is stored under its digits, as before; an email owner under its (hex-encoded, collision-free) address.
        s.owners.forEach { put("$OWNERS/${safeId(if ('@' in it.phone) it.phone else it.phone.filter { c -> c.isDigit() })}", AppJson.encodeToString(it)) }
        s.audit.forEach { put("$AUDIT/${safeId(it.id)}", AppJson.encodeToString(it)) }
    }

    /** Just the campaign and wallet-ledger documents, for adding boosts to a database that already holds a catalogue. */
    fun encodeAds(campaigns: List<AdCampaign>, ledger: List<StoredLedger>): Map<String, String> = buildMap {
        campaigns.forEach { put("$CAMPAIGNS/${safeId(it.id)}", AppJson.encodeToString(it)) }
        ledger.forEach { put("$LEDGER/${safeId(it.entry.id)}", AppJson.encodeToString(it)) }
    }

    fun decode(docs: Map<String, String>): EngineSnapshot {
        fun <T> of(collection: String, ser: KSerializer<T>): List<T> =
            docs.entries.filter { it.key.startsWith("$collection/") }.sortedBy { it.key }.map { AppJson.decodeFromString(ser, it.value) }
        return EngineSnapshot(
            merchants = of(MERCHANTS, Merchant.serializer()), branches = of(BRANCHES, Branch.serializer()),
            products = of(PRODUCTS, Product.serializer()), offers = of(OFFERS, Offer.serializer()),
            sellerPrices = of(SELLER_PRICES, SellerPrice.serializer()), history = of(HISTORY, StoredHistory.serializer()),
            redemptions = of(REDEMPTIONS, StoredRedemption.serializer()), campaigns = of(CAMPAIGNS, AdCampaign.serializer()),
            ledger = of(LEDGER, StoredLedger.serializer()), topUpKeys = of(TOPUP_KEYS, StoredTopUpKey.serializer()),
            days = of(AD_DAYS, StoredDay.serializer()), reports = of(REPORTS, StoredReport.serializer()),
            owners = of(OWNERS, StoredOwner.serializer()), audit = of(AUDIT, AuditEntry.serializer()),
        )
    }

    /**
     * Document ids may not contain '/', and some other shapes are reserved by Firestore. Ids we generate are already safe and
     * stay readable; anything else (client-supplied payment references) is hex-encoded, which is reversible and collision free.
     */
    fun safeId(raw: String): String {
        val plain = raw.isNotEmpty() && raw.length <= 200 && raw.all { it.isLetterOrDigit() && it.code < 128 || it in "_-.|" } &&
            raw != "." && raw != ".." && !(raw.startsWith("__") && raw.endsWith("__"))
        return if (plain) raw else "x" + raw.encodeToByteArray().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
