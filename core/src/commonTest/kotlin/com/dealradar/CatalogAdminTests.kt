package com.dealradar

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.BackendError
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.NetworkConditions
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.logic.PhoneNumbers
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.OfferState
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.SellerKind
import com.dealradar.domain.model.SellerPriceInput
import com.dealradar.domain.model.VariantInput
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

private fun merchantInput(
    name: String = "Chai Wala", owner: String = "0300 1234567", lat: Double = 31.5204, lon: Double = 74.3587,
    contact: String? = null, verified: Boolean = false,
) = MerchantInput(
    name = name, category = Category.Cafe, tagline = "Tea and parathas", contactPhone = contact, ownerPhone = owner, verified = verified,
    branch = BranchInput("Gulberg", "Gulberg", "Main Boulevard, Gulberg III", lat, lon),
)

private fun price(seller: String = "Daraz", rupees: Long = 90_000, delivery: Long? = 300, inStock: Boolean = true, condition: ItemCondition = ItemCondition.New) =
    SellerPriceInput(seller, SellerKind.OnlineStore, rupees, delivery, condition = condition, inStock = inStock)

private fun productInput(name: String = "Galaxy S24", brand: String = "Samsung", vararg variants: VariantInput) = ProductInput(
    name, brand, Category.Electronics,
    variants.toList().ifEmpty { listOf(VariantInput("256 GB, Black", mapOf("Storage" to "256 GB"), listOf(price(), price("Telemart", 88_500, 0)))) },
)

class CatalogValidatorTests {
    @Test fun aSensibleMerchantHasNoProblems() {
        assertEquals(emptyList(), CatalogValidator.merchant(merchantInput()))
        assertEquals(emptyList(), CatalogValidator.merchant(merchantInput(contact = "+92 42 3578 1234")))
    }

    @Test fun merchantProblemsAreReportedInPlainWords() {
        fun problems(m: MerchantInput) = CatalogValidator.merchant(m).map { it.where }
        assertTrue("Merchant name" in problems(merchantInput(name = " ")))
        assertTrue("Merchant name" in problems(merchantInput(name = "x".repeat(61))))
        assertTrue("Owner's mobile number" in problems(merchantInput(owner = "0421234567")), "a landline can't receive the sign-in text")
        assertTrue("Owner's mobile number" in problems(merchantInput(owner = "")))
        assertTrue("Contact number" in problems(merchantInput(contact = "call me")))
        // swapped latitude and longitude, and a place far from any launched city, are the typical typing slips
        assertTrue("Location" in problems(merchantInput(lat = 74.3587, lon = 31.5204)))
        assertTrue("Location" in problems(merchantInput(lat = 24.8607, lon = 67.0011)), "Karachi isn't launched")
        assertTrue("Location" in problems(merchantInput(lat = 95.0, lon = 74.0)))
        assertEquals(emptyList(), CatalogValidator.merchant(merchantInput(lat = 31.4697, lon = 74.4093)), "DHA is inside Lahore")
    }

    @Test fun namesThatLookTheSameAreTheSame() {
        assertEquals("Karahi Junction", CatalogValidator.tidy("  Karahi   Junction "))
        assertTrue(CatalogValidator.sameName("karahi  junction", "Karahi Junction "))
        assertFalse(CatalogValidator.sameName("Karahi Junction", "Karahi Junction 2"))
    }

    @Test fun phoneNumbersAreNormalisedTheWaySignInDoes() {
        for (raw in listOf("0300 1234567", "+92 300 1234567", "923001234567", "3001234567", "(0300) 123-4567")) assertEquals("+923001234567", PhoneNumbers.normalizePk(raw), raw)
        for (raw in listOf("", "12345", "0421234567", "+14155550123", "0300 12345")) assertNull(PhoneNumbers.normalizePk(raw), raw)
    }

    @Test fun aSensibleProductHasNoProblems() = assertEquals(emptyList(), CatalogValidator.product(productInput()))

    @Test fun productProblemsAreReportedWhereTheyAre() {
        fun problems(p: ProductInput) = CatalogValidator.product(p).map { it.where }
        assertTrue("Product name" in problems(productInput(name = "")))
        assertTrue("Brand" in problems(productInput(brand = "")))
        assertTrue("Variants" in problems(ProductInput("Phone", "Brand", Category.Electronics, emptyList())))
        assertTrue("Variant 1 prices" in problems(productInput(variants = arrayOf(VariantInput("One", prices = emptyList())))), "a variant nobody sells can't be compared")
        assertTrue("Variant 2 label" in problems(productInput(variants = arrayOf(VariantInput("Same", prices = listOf(price())), VariantInput("same ", prices = listOf(price()))))))
        assertTrue("Variant 1, price 2 seller" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price("Daraz"), price(" daraz ")))))))
        assertTrue("Variant 1, price 1 price" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price(rupees = 0)))))))
        assertTrue("Variant 1, price 1 price" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price(rupees = 10_000_001)))))))
        assertTrue("Variant 1, price 1 delivery" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price(delivery = -5)))))))
        assertTrue("Variant 1, price 1 link" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price().copy(url = "javascript:alert(1)")))))))
        assertTrue("Variant 1, price 1 link" in problems(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price().copy(url = "https://a b.pk")))))))
        assertEquals(emptyList(), CatalogValidator.product(productInput(variants = arrayOf(VariantInput("A", prices = listOf(price().copy(url = "https://www.daraz.pk/products/s24")))))))
        assertTrue("Variants" in problems(productInput(variants = Array(9) { VariantInput("V$it", prices = listOf(price())) })))
    }
}

class CatalogAdminEngineTests {
    private val admin = Principal(Principal.Role.Admin, "+923009990000")
    private val shopper = Principal(Principal.Role.Consumer, "+923001111111")
    private val karahi = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
    private var n = 0
    private fun engine(config: EngineConfig = EngineConfig.Production) = BackendEngine({ NOW }, SeedData.build(NOW), config, idGen = { "${it}_new${++n}" }, rnd = Random(4))

    @Test fun onlyAnAdminMayListOrAdd() {
        val e = engine()
        for ((who, status) in listOf(Principal.ANON to 401, shopper to 403, karahi to 403)) {
            assertEquals(status, assertFailsWith<BackendError> { e.adminMerchants(who) }.status)
            assertEquals(status, assertFailsWith<BackendError> { e.adminCreateMerchant(who, merchantInput()) }.status)
            assertEquals(status, assertFailsWith<BackendError> { e.adminProducts(who) }.status)
            assertEquals(status, assertFailsWith<BackendError> { e.adminCreateProduct(who, productInput()) }.status)
        }
        assertEquals(null, e.merchantOwnedBy("+923001234567"), "a refused request changes nothing")
    }

    @Test fun anAddedMerchantExistsWithItsFirstBranchAndItsOwnerSignsInAsIt() {
        val e = engine()
        val made = e.adminCreateMerchant(admin, merchantInput(name = " Chai   Wala ", contact = "042 3578 1234"))
        assertEquals("Chai Wala", made.merchant.name)
        assertFalse(made.merchant.verified, "no badge unless the admin ticks it")
        assertEquals("042 3578 1234", made.merchant.phone)
        assertEquals(listOf("+923001234567"), made.ownerPhones, "stored in one form, however it was typed")
        assertEquals(made.merchant.id, e.merchantOwnedBy("+923001234567"))
        assertEquals(made.merchant.id, e.merchantOwnedBy("0300 1234567"))
        assertEquals(made.merchant.id, e.merchantOwnedBy("923001234567"))
        assertEquals(1, made.branches.size)
        assertEquals(made.merchant.id, made.branches.single().merchantId)
        val dir = e.directory("lahore")
        assertTrue(dir.merchants.any { it.id == made.merchant.id } && dir.branches.any { it.id == made.branches.single().id })
        // it shows in the admin list (sorted by name), with the owner's number (admins only)
        val listed = e.adminMerchants(admin)
        assertEquals(made, listed.single { it.merchant.id == made.merchant.id })
        assertEquals(SeedData.build(NOW).merchants.size + 1, listed.size)
        assertEquals(listed.map { it.merchant.name.lowercase() }.sorted(), listed.map { it.merchant.name.lowercase() })
        // the public directory carries no sign-in number
        assertFalse(com.dealradar.data.remote.AppJson.encodeToString(com.dealradar.data.remote.Directory.serializer(), dir).contains("1234567"))
    }

    @Test fun inTheDemoTheNewOwnerCanSignInWithTheDemoCode() {
        val e = BackendEngine({ NOW }, SeedData.build(NOW), idGen = { "${it}_new${++n}" })
        val made = e.adminCreateMerchant(admin, merchantInput())
        val s = e.verifyOtp("+92 300 1234567", MockBackend.DEMO_OTP)
        assertEquals("merchant", s.role); assertEquals(made.merchant.id, s.merchantId)
        assertEquals("consumer", e.verifyOtp("+92 300 7654321", MockBackend.DEMO_OTP).role, "everyone else is still a shopper")
    }

    @Test fun theNewMerchantCanPublishAnOfferAnAdminApproves() {
        val e = engine()
        val made = e.adminCreateMerchant(admin, merchantInput())
        val owner = Principal(Principal.Role.Merchant, "+923001234567", e.merchantOwnedBy("+923001234567"))
        val draft = e.saveDraft(owner, OfferDraftInput(
            title = "Free paratha with any chai", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha",
            conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = NOW, expiresAt = NOW + 10.days,
            branchIds = listOf(made.branches.single().id),
        ))
        assertEquals(made.merchant.id, draft.merchantId)
        e.submitOffer(owner, draft.id)
        assertEquals(OfferState.Active, e.adminReview(admin, draft.id, ReviewDecision.Approve, "").state)
        assertTrue(e.feed("lahore", null, null, 50).offers.any { it.id == draft.id })
        assertEquals("Chai Wala", e.requestRedemption(shopper, draft.id, null).merchantName)
        assertEquals(1, e.adminMerchants(admin).first { it.merchant.id == made.merchant.id }.liveOffers)
    }

    @Test fun anOperatorsAdminNumberCannotBeGivenToAMerchant() {
        val e = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production.copy(reservedOwnerPhones = setOf("923009998877")), idGen = { "${it}_x" })
        val code = assertFailsWith<BackendError> { e.adminCreateMerchant(admin, merchantInput(owner = "0300 9998877")) }.code
        assertEquals("owner_in_use", code)
        assertEquals(emptyList(), e.adminMerchants(admin), "nothing was created")
        e.adminCreateMerchant(admin, merchantInput(owner = "0300 9998878"))   // a neighbouring number is fine
    }

    @Test fun duplicatesAndBadInputAreRefusedAndChangeNothing() {
        val e = engine()
        e.adminCreateMerchant(admin, merchantInput())
        val before = EngineDocs.encode(e.snapshot())
        fun fail(status: Int, code: String, input: MerchantInput) = assertEquals(status to code, assertFailsWith<BackendError> { e.adminCreateMerchant(admin, input) }.let { it.status to it.code })
        fail(409, "duplicate_merchant", merchantInput(name = "chai wala", owner = "0301 7654321"))
        fail(409, "owner_in_use", merchantInput(name = "Another", owner = "+92 300 1234567"))
        fail(409, "owner_in_use", merchantInput(name = "Another", owner = "0300 0000001"))   // the demo merchant's number
        fail(409, "owner_in_use", merchantInput(name = "Another", owner = "0300 0000000"))   // the demo admin's number
        fail(409, "duplicate_merchant", merchantInput(name = "Karahi Junction", owner = "0301 7654321"))   // a seeded one
        val invalid = assertFailsWith<BackendError> { e.adminCreateMerchant(admin, merchantInput(owner = "nope", lat = 0.0, lon = 0.0)) }
        assertEquals(422, invalid.status); assertEquals("validation_failed", invalid.code)
        assertTrue(invalid.message!!.contains("Owner's mobile number") && invalid.message!!.contains("Location"))
        assertEquals(before, EngineDocs.encode(e.snapshot()), "nothing was half-created")
    }

    @Test fun anAddedProductCanBeComparedWithItsPricesAndAFirstHistoryPoint() {
        val e = engine()
        val made = e.adminCreateProduct(admin, productInput(variants = arrayOf(
            VariantInput("256 GB, Black", mapOf("Storage" to "256 GB", "Colour" to "Black"), listOf(price("Daraz", 90_000, 300), price("Telemart", 88_500, 0), price("Mall", 80_000, 0, inStock = false), price("Refurb", 70_000, 0, condition = ItemCondition.Refurbished))),
            VariantInput("512 GB, Black", prices = listOf(price("Daraz", 110_000, 300))),
        )))
        assertEquals(5, made.sellerPrices)
        assertEquals("Samsung", made.product.brand)
        assertEquals(2, made.product.variants.size)
        assertEquals(mapOf("Storage" to "256 GB", "Colour" to "Black"), made.product.variants[0].attributes)
        assertTrue(e.directory("lahore").products.any { it.id == made.product.id })

        val cmp = e.compare(made.product.id, made.product.variants[0].id)
        assertEquals(4, cmp.prices.size)
        assertEquals(Category.Electronics, cmp.product.category)
        // the history starts at the lowest delivered price among new, in-stock offers: Telemart's Rs 88,500
        assertEquals(1, cmp.history.size)
        assertEquals(88_500L * 100, cmp.history.single().lowest.minor)
        assertEquals(1, e.compare(made.product.id, made.product.variants[1].id).history.size)
        assertEquals(made, e.adminProducts(admin).single { it.product.id == made.product.id })
        // every id is new
        val ids = listOf(made.product.id) + made.product.variants.map { it.id } + cmp.prices.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.none { id -> SeedData.build(NOW).products.any { it.id == id } })
    }

    @Test fun duplicateProductsAndBadInputAreRefused() {
        val e = engine()
        e.adminCreateProduct(admin, productInput())
        assertEquals("duplicate_product", assertFailsWith<BackendError> { e.adminCreateProduct(admin, productInput(name = "galaxy  s24", brand = "SAMSUNG")) }.code)
        e.adminCreateProduct(admin, productInput(name = "Galaxy S24", brand = "Other brand"))   // same name, different brand is fine
        val before = EngineDocs.encode(e.snapshot())
        val bad = assertFailsWith<BackendError> { e.adminCreateProduct(admin, productInput(name = "", variants = arrayOf(VariantInput("x", prices = emptyList())))) }
        assertEquals(422, bad.status)
        assertEquals(before, EngineDocs.encode(e.snapshot()))
    }

    @Test fun ownersAndNewCatalogueSurviveASnapshotRoundTrip() {
        val a = engine()
        val m = a.adminCreateMerchant(admin, merchantInput())
        val p = a.adminCreateProduct(admin, productInput())
        val docs = EngineDocs.encode(a.snapshot())
        assertTrue(docs.keys.any { it.startsWith("merchantOwners/") } && docs.keys.any { it.startsWith("merchants/${m.merchant.id}") } && docs.keys.any { it.startsWith("products/${p.product.id}") })
        assertTrue(docs.keys.none { it.contains('+') || it.contains(' ') }, "document ids stay readable and safe")
        val b = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production, idGen = { "${it}_b${++n}" })
        b.restore(EngineDocs.decode(docs))
        assertEquals(docs, EngineDocs.encode(b.snapshot()))
        assertEquals(m.merchant.id, b.merchantOwnedBy("0300 1234567"))
        assertEquals(a.adminMerchants(admin), b.adminMerchants(admin))
        assertEquals(a.adminProducts(admin), b.adminProducts(admin))
        // the restarted engine still refuses to give the same number to a second merchant
        assertEquals("owner_in_use", assertFailsWith<BackendError> { b.adminCreateMerchant(admin, merchantInput(name = "Second", owner = "03001234567")) }.code)
    }
}

class CatalogAdminApiTests {
    private var token: String? = null
    private val backend = MockBackend({ NOW })
    private val api = KtorDealRadarApi(mockHttpClient(backend, NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0))) { token }
    private suspend fun signIn(phone: String) { api.requestOtp(phone); token = api.verifyOtp(phone, MockBackend.DEMO_OTP).token }

    @Test fun overHttpAdminsAddAndEveryoneElseIsTurnedAway() = runTest {
        token = null
        assertEquals(401, assertFailsWith<ApiException.Http> { api.adminMerchants() }.status)
        signIn("+92 300 1111111")
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminCreateMerchant(merchantInput()) }.status)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminCreateProduct(productInput()) }.status)
        signIn(MockBackend.DEMO_MERCHANT_PHONE)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminProducts() }.status)

        signIn(MockBackend.DEMO_ADMIN_PHONE)
        val m = api.adminCreateMerchant(merchantInput())
        assertTrue(api.adminMerchants().any { it.merchant.id == m.merchant.id && it.ownerPhones == listOf("+923001234567") })
        val p = api.adminCreateProduct(productInput())
        assertTrue(api.adminProducts().any { it.product.id == p.product.id })
        token = null
        assertTrue(api.directory("lahore").merchants.any { it.id == m.merchant.id }, "the public can see the merchant")
        assertEquals(2, api.compare(p.product.id, null).prices.size)

        signIn(MockBackend.DEMO_ADMIN_PHONE)
        val dup = assertFailsWith<ApiException.Http> { api.adminCreateMerchant(merchantInput(owner = "0302 5555555")) }
        assertEquals(409, dup.status); assertEquals("duplicate_merchant", dup.error.code)
        val bad = assertFailsWith<ApiException.Http> { api.adminCreateProduct(productInput(name = "")) }
        assertEquals(422, bad.status); assertTrue(bad.error.message.contains("Product name"))
    }
}
