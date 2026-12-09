package com.dealradar.domain.model

import kotlinx.serialization.Serializable

// What the DealRadar team types in to put a merchant or a product into the catalogue (admin only). Plain values, no ids:
// the server makes the ids, and validates everything again (see CatalogValidator).

@Serializable
data class BranchInput(
    val name: String,
    val area: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val hours: String = "11:00 – 23:00",
)

@Serializable
data class MerchantInput(
    val name: String,
    val category: Category,
    val tagline: String = "",
    /** A number shoppers may call. Shown publicly. Optional. */
    val contactPhone: String? = null,
    /** The mobile number that signs in as this merchant (SMS code). Never shown publicly. */
    val ownerPhone: String,
    /** The "Verified" badge. Only set it for a business the team has actually checked. */
    val verified: Boolean = false,
    /** Every merchant starts with one branch: offers must say where they are valid. */
    val branch: BranchInput,
)

@Serializable
data class SellerPriceInput(
    val sellerName: String,
    val kind: SellerKind = SellerKind.OnlineStore,
    val priceRupees: Long,
    val deliveryRupees: Long? = null,
    val feesRupees: Long? = null,
    val condition: ItemCondition = ItemCondition.New,
    val warranty: String? = null,
    val inStock: Boolean = true,
    val url: String? = null,
)

@Serializable
data class VariantInput(
    val label: String,
    /** Spec name to value, for example "RAM" to "8 GB". */
    val specs: Map<String, String> = emptyMap(),
    val prices: List<SellerPriceInput>,
)

@Serializable
data class ProductInput(
    val name: String,
    val brand: String,
    val category: Category,
    val variants: List<VariantInput>,
)

/** A merchant as the admin list shows it. [ownerPhones] are private: they only ever go to an admin. */
@Serializable
data class AdminMerchant(
    val merchant: Merchant,
    val branches: List<Branch>,
    val ownerPhones: List<String>,
    val offers: Int,
    val liveOffers: Int,
)

@Serializable
data class AdminProduct(val product: Product, val sellerPrices: Int)
