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
    /** The email of the Google or Apple account that signs in as this merchant. Never shown publicly. */
    val ownerEmail: String,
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
    /** Editing a product: the id of the price being changed. Empty for a new one; prices left out of the request are removed. */
    val id: String? = null,
)

@Serializable
data class VariantInput(
    val label: String,
    /** Spec name to value, for example "RAM" to "8 GB". */
    val specs: Map<String, String> = emptyMap(),
    val prices: List<SellerPriceInput>,
    /** Editing a product: the id of the variant being changed. Empty for a new one; variants left out of the request are removed. */
    val id: String? = null,
)

@Serializable
data class ProductInput(
    val name: String,
    val brand: String,
    val category: Category,
    val variants: List<VariantInput>,
    /** Editing: "I have just checked every price here". Prices that changed are stamped as checked now either way. */
    val markAllChecked: Boolean = false,
)

/** Changing a merchant's details. Its branches have their own requests, because a merchant can have several. */
@Serializable
data class MerchantUpdate(
    val name: String,
    val category: Category,
    val tagline: String = "",
    val contactPhone: String? = null,
    /** The number that signs in as this merchant. Empty keeps the sign-in as it is; a different number replaces the old one(s). */
    val ownerEmail: String = "",
    val verified: Boolean = false,
)

/** A merchant as the admin list shows it. [ownerEmails] are private: they only ever go to an admin. */
@Serializable
data class AdminMerchant(
    val merchant: Merchant,
    val branches: List<Branch>,
    val ownerEmails: List<String>,
    val offers: Int,
    val liveOffers: Int,
)

@Serializable
data class AdminProduct(val product: Product, val sellerPrices: Int)

/** A product with every seller price, which is what the edit screen starts from. */
@Serializable
data class AdminProductDetail(val product: Product, val prices: List<SellerPrice>)
