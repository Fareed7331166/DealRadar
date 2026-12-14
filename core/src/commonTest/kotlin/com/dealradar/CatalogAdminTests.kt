package com.dealradar

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.AdminCreditRequest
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
import com.dealradar.domain.logic.Emails
import com.dealradar.domain.logic.PhoneNumbers
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.ReportReason
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.AccountErasure
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
import com.dealradar.domain.model.RedemptionStatus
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
import kotlin.time.Duration.Companion.hours
import kotlinx.datetime.Instant

private fun merchantInput(
    name: String = "Chai Wala", owner: String = "Chai.Owner@Example.com", lat: Double = 31.5204, lon: Double = 74.3587,
    contact: String? = null, verified: Boolean = false,
) = MerchantInput(
    name = name, category = Category.Cafe, tagline = "Tea and parathas", contactPhone = contact, ownerEmail = owner, verified = verified,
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
        assertTrue("Owner's email" in problems(merchantInput(owner = "0300 1234567")), "a phone number is no longer a sign-in: owners sign in with Google or Apple")
        assertTrue("Owner's email" in problems(merchantInput(owner = "nobody@")))
        assertTrue("Owner's email" in problems(merchantInput(owner = "two words@example.com")))
        assertTrue("Owner's email" in problems(merchantInput(owner = "")))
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

    @Test fun emailsAreNormalisedOneWayForTheServerAndTheAdminForm() {
        assertEquals("ana@example.com", Emails.normalize("  Ana@Example.com "))
        assertEquals("a.b+c@sub.example.co.uk", Emails.normalize("A.B+c@Sub.Example.co.uk"))
        for (raw in listOf(null, "", "ana", "ana@", "@example.com", "ana@example", "a b@example.com", "ana@@example.com", "ana/x@example.com", "ana@example.c"))
            assertNull(Emails.normalize(raw), raw.toString())
        assertNull(Emails.normalize("a".repeat(250) + "@example.com"), "longer than an address can be")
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
        assertEquals(null, e.merchantOwnedBy("chai.owner@example.com"), "a refused request changes nothing")
    }

    @Test fun anAddedMerchantExistsWithItsFirstBranchAndItsOwnerSignsInAsIt() {
        val e = engine()
        val made = e.adminCreateMerchant(admin, merchantInput(name = " Chai   Wala ", contact = "042 3578 1234"))
        assertEquals("Chai Wala", made.merchant.name)
        assertFalse(made.merchant.verified, "no badge unless the admin ticks it")
        assertEquals("042 3578 1234", made.merchant.phone)
        assertEquals(listOf("chai.owner@example.com"), made.ownerEmails, "stored in one form, however it was typed")
        assertEquals(made.merchant.id, e.merchantOwnedBy("chai.owner@example.com"))
        assertEquals(made.merchant.id, e.merchantOwnedBy("CHAI.OWNER@example.com"))
        assertEquals(made.merchant.id, e.merchantOwnedBy("  chai.owner@example.com "))
        assertEquals(1, made.branches.size)
        assertEquals(made.merchant.id, made.branches.single().merchantId)
        val dir = e.directory("lahore")
        assertTrue(dir.merchants.any { it.id == made.merchant.id } && dir.branches.any { it.id == made.branches.single().id })
        // it shows in the admin list (sorted by name), with the owner's email (admins only)
        val listed = e.adminMerchants(admin)
        assertEquals(made, listed.single { it.merchant.id == made.merchant.id })
        assertEquals(SeedData.build(NOW).merchants.size + 1, listed.size)
        assertEquals(listed.map { it.merchant.name.lowercase() }.sorted(), listed.map { it.merchant.name.lowercase() })
        // the public directory carries no sign-in email
        assertFalse(com.dealradar.data.remote.AppJson.encodeToString(com.dealradar.data.remote.Directory.serializer(), dir).contains("chai.owner"))
    }

    @Test fun aMerchantMadeForAnEmailIsNotReachableByPhoneInTheDemoAndEveryoneElseIsAShopper() {
        val e = BackendEngine({ NOW }, SeedData.build(NOW), idGen = { "${it}_new${++n}" })
        e.adminCreateMerchant(admin, merchantInput())
        assertEquals("consumer", e.verifyOtp("+92 300 1234567", MockBackend.DEMO_OTP).role, "owners sign in with their Google or Apple email, not a phone number")
        assertEquals("consumer", e.verifyOtp("+92 300 7654321", MockBackend.DEMO_OTP).role, "everyone else is still a shopper")
    }

    @Test fun theNewMerchantCanPublishAnOfferAnAdminApproves() {
        val e = engine()
        val made = e.adminCreateMerchant(admin, merchantInput())
        val owner = Principal(Principal.Role.Merchant, "chai.owner@example.com", e.merchantOwnedBy("chai.owner@example.com"))
        val draft = e.saveDraft(owner, OfferDraftInput(
            title = "Free paratha with any chai", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha",
            conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = NOW, expiresAt = NOW + 10.days,
            branchIds = listOf(made.branches.single().id),
        ))
        assertEquals(made.merchant.id, draft.merchantId)
        e.submitOffer(owner, draft.id)
        assertEquals(OfferState.Active, e.adminReview(admin, draft.id, ReviewDecision.Approve, "").state)
        assertTrue(e.allLiveOffers().any { it.id == draft.id })
        assertEquals("Chai Wala", e.requestRedemption(shopper, draft.id, null).merchantName)
        assertEquals(1, e.adminMerchants(admin).first { it.merchant.id == made.merchant.id }.liveOffers)
    }

    @Test fun anOperatorsAdminNumberCannotBeGivenToAMerchant() {
        val e = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production.copy(reservedOwnerEmails = setOf("ops@example.com")), idGen = { "${it}_x" })
        val code = assertFailsWith<BackendError> { e.adminCreateMerchant(admin, merchantInput(owner = "Ops@Example.com")) }.code
        assertEquals("owner_in_use", code)
        assertEquals(emptyList(), e.adminMerchants(admin), "nothing was created")
        e.adminCreateMerchant(admin, merchantInput(owner = "ops2@example.com"))   // a similar email is fine
    }

    @Test fun duplicatesAndBadInputAreRefusedAndChangeNothing() {
        val e = engine()
        e.adminCreateMerchant(admin, merchantInput())
        val before = EngineDocs.encode(e.snapshot())
        fun fail(status: Int, code: String, input: MerchantInput) = assertEquals(status to code, assertFailsWith<BackendError> { e.adminCreateMerchant(admin, input) }.let { it.status to it.code })
        fail(409, "duplicate_merchant", merchantInput(name = "chai wala", owner = "New.Owner@Example.com"))
        fail(409, "owner_in_use", merchantInput(name = "Another", owner = "CHAI.OWNER@example.com"))
        fail(409, "duplicate_merchant", merchantInput(name = "Karahi Junction", owner = "New.Owner@Example.com"))   // a seeded one
        val invalid = assertFailsWith<BackendError> { e.adminCreateMerchant(admin, merchantInput(owner = "nope", lat = 0.0, lon = 0.0)) }
        assertEquals(422, invalid.status); assertEquals("validation_failed", invalid.code)
        assertTrue(invalid.message!!.contains("Owner's email") && invalid.message!!.contains("Location"))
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
        assertTrue(docs.keys.none { it.contains('+') || it.contains(' ') || it.contains('@') }, "document ids stay safe: an email owner is stored under an encoded id")
        val b = BackendEngine({ NOW }, SeedData.empty(), EngineConfig.Production, idGen = { "${it}_b${++n}" })
        b.restore(EngineDocs.decode(docs))
        assertEquals(docs, EngineDocs.encode(b.snapshot()))
        assertEquals(m.merchant.id, b.merchantOwnedBy("chai.owner@example.com"))
        assertEquals(a.adminMerchants(admin), b.adminMerchants(admin))
        assertEquals(a.adminProducts(admin), b.adminProducts(admin))
        // the restarted engine still refuses to give the same email to a second merchant
        assertEquals("owner_in_use", assertFailsWith<BackendError> { b.adminCreateMerchant(admin, merchantInput(name = "Second", owner = "chai.owner@example.com")) }.code)
    }
}

class CatalogAdminApiTests {
    private var token: String? = null
    private val backend = MockBackend({ NOW }, config = TestAccounts.config)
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

        signIn(TestAccounts.ADMIN_PHONE)
        val m = api.adminCreateMerchant(merchantInput())
        assertTrue(api.adminMerchants().any { it.merchant.id == m.merchant.id && it.ownerEmails == listOf("chai.owner@example.com") })
        val p = api.adminCreateProduct(productInput())
        assertTrue(api.adminProducts().any { it.product.id == p.product.id })
        token = null
        assertTrue(api.directory("lahore").merchants.any { it.id == m.merchant.id }, "the public can see the merchant")
        assertEquals(2, api.compare(p.product.id, null).prices.size)

        signIn(TestAccounts.ADMIN_PHONE)
        val dup = assertFailsWith<ApiException.Http> { api.adminCreateMerchant(merchantInput(owner = "other.owner@example.com")) }
        assertEquals(409, dup.status); assertEquals("duplicate_merchant", dup.error.code)
        val bad = assertFailsWith<ApiException.Http> { api.adminCreateProduct(productInput(name = "")) }
        assertEquals(422, bad.status); assertTrue(bad.error.message.contains("Product name"))
    }
}

class CatalogAdminChangeApiTests {
    private var token: String? = null
    private val backend = MockBackend({ NOW }, config = TestAccounts.config)
    private val api = KtorDealRadarApi(mockHttpClient(backend, NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0))) { token }
    private suspend fun signIn(phone: String) { api.requestOtp(phone); token = api.verifyOtp(phone, MockBackend.DEMO_OTP).token }

    @Test fun overHttpOnlyAnAdminCanChangeAndTheRoutesAllWork() = runTest {
        signIn(TestAccounts.ADMIN_PHONE)
        val m = api.adminCreateMerchant(merchantInput()); val p = api.adminCreateProduct(productInput())
        val branch = m.branches.single(); val detail = api.adminProduct(p.product.id)
        for (who in listOf<String?>(null, "+92 300 1111111", MockBackend.DEMO_MERCHANT_PHONE)) {
            if (who == null) token = null else signIn(who)
            val want = if (who == null) 401 else 403
            suspend fun denied(f: suspend () -> Unit) = assertEquals(want, assertFailsWith<ApiException.Http> { f() }.status)
            denied { api.adminUpdateMerchant(m.merchant.id, MerchantUpdate("X", Category.Cafe)) }
            denied { api.adminSuspendMerchant(m.merchant.id, true) }
            denied { api.adminDeleteMerchant(m.merchant.id) }
            denied { api.adminAddBranch(m.merchant.id, BranchInput("B", "B", "Some address", 31.5, 74.3)) }
            denied { api.adminUpdateBranch(branch.id, BranchInput("B", "B", "Some address", 31.5, 74.3)) }
            denied { api.adminDeleteBranch(branch.id) }
            denied { api.adminProduct(p.product.id) }
            denied { api.adminUpdateProduct(p.product.id, productInput()) }
            denied { api.adminDeleteProduct(p.product.id) }
        }

        signIn(TestAccounts.ADMIN_PHONE)
        val renamed = api.adminUpdateMerchant(m.merchant.id, MerchantUpdate("Chai Wala Gold", Category.Cafe, "New tagline", null, "", true))
        assertEquals("Chai Wala Gold", renamed.merchant.name); assertTrue(renamed.merchant.verified); assertEquals(listOf("chai.owner@example.com"), renamed.ownerEmails)
        assertTrue(api.adminSuspendMerchant(m.merchant.id, true).merchant.suspended)
        assertFalse(api.adminSuspendMerchant(m.merchant.id, false).merchant.suspended)
        val two = api.adminAddBranch(m.merchant.id, BranchInput("DHA", "DHA", "Y Block, DHA Phase 5", 31.4697, 74.4081))
        assertEquals(2, two.branches.size)
        val dha = two.branches.first { it.name == "DHA" }
        assertEquals("DHA Phase 6", api.adminUpdateBranch(dha.id, BranchInput("DHA Phase 6", "DHA", "Z Block, DHA Phase 6", 31.47, 74.41)).branches.first { it.id == dha.id }.name)
        assertEquals(1, api.adminDeleteBranch(dha.id).branches.size)
        assertEquals("last_branch", assertFailsWith<ApiException.Http> { api.adminDeleteBranch(branch.id) }.error.code)

        val prices = detail.prices
        val edited = api.adminUpdateProduct(p.product.id, ProductInput("Galaxy S24 FE", "Samsung", Category.Electronics, listOf(VariantInput(
            "256 GB, Black", mapOf("Storage" to "256 GB"), listOf(price("Daraz", 85_000, 300).copy(id = prices[0].id)), id = p.product.variants.single().id,
        ))))
        assertEquals("Galaxy S24 FE", edited.product.name); assertEquals(1, api.adminProduct(p.product.id).prices.size)
        token = null
        assertEquals(1, api.compare(p.product.id, null).prices.size, "shoppers see the new prices")
        assertEquals(2, api.compare(p.product.id, null).history.size)

        signIn(TestAccounts.ADMIN_PHONE)
        api.adminDeleteProduct(p.product.id)
        assertEquals(404, assertFailsWith<ApiException.Http> { api.adminProduct(p.product.id) }.status)
        api.adminDeleteMerchant(m.merchant.id)
        assertTrue(api.adminMerchants().none { it.merchant.id == m.merchant.id })
        val gone = assertFailsWith<ApiException.Http> { api.adminDeleteMerchant(m.merchant.id) }
        assertEquals(404, gone.status)
        val kept = assertFailsWith<ApiException.Http> { api.adminDeleteMerchant("m_brew") }   // the demo data has boosts for this one
        assertEquals(409, kept.status); assertEquals("merchant_has_history", kept.error.code)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Changing what is already there: edit, suspend, delete, branches, price updates
// ---------------------------------------------------------------------------------------------------------------------

class CatalogAdminChangeTests {
    private val admin = Principal(Principal.Role.Admin, "+923009990000")
    private val shopper = Principal(Principal.Role.Consumer, "+923001111111")
    private val karahi = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
    private var n = 0
    private var clock: Instant = NOW
    private fun engine(config: EngineConfig = EngineConfig.Production) = BackendEngine({ clock }, SeedData.build(NOW), config, idGen = { "${it}_new${++n}" }, rnd = Random(4))
    private fun ownerOf(e: BackendEngine, account: String) = Principal(Principal.Role.Merchant, account, e.merchantOwnedBy(account))
    private fun update(m: com.dealradar.domain.model.AdminMerchant, name: String = m.merchant.name, owner: String = "", verified: Boolean = m.merchant.verified) =
        MerchantUpdate(name, m.merchant.category, m.merchant.tagline, m.merchant.phone, owner, verified)
    private fun branchInput(name: String = "DHA", lat: Double = 31.4697, lon: Double = 74.4081) = BranchInput(name, "DHA Phase 5", "Y Block, DHA Phase 5", lat, lon, "10:00 – 22:00")
    private fun offerFor(e: BackendEngine, who: Principal, branchIds: List<String>, title: String = "Free paratha with any chai") =
        e.saveDraft(who, OfferDraftInput(
            title = title, category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha", conditions = listOf("Dine-in only"),
            steps = listOf("Show your code"), startsAt = clock, expiresAt = clock + 10.days, branchIds = branchIds,
        ))
    private fun live(e: BackendEngine, who: Principal, branchIds: List<String>, title: String = "Free paratha with any chai"): String {
        val d = offerFor(e, who, branchIds, title)
        e.submitOffer(who, d.id)
        e.adminReview(admin, d.id, ReviewDecision.Approve, "")
        return d.id
    }

    @Test fun onlyAnAdminMayChangeAnything() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput()); val p = e.adminCreateProduct(admin, productInput())
        val before = EngineDocs.encode(e.snapshot())
        for ((who, status) in listOf(Principal.ANON to 401, shopper to 403, karahi to 403)) {
            fun denied(f: () -> Unit) = assertEquals(status, assertFailsWith<BackendError> { f() }.status)
            denied { e.adminUpdateMerchant(who, m.merchant.id, update(m, name = "Hijack")) }
            denied { e.adminSuspendMerchant(who, m.merchant.id, true) }
            denied { e.adminDeleteMerchant(who, m.merchant.id) }
            denied { e.adminAddBranch(who, m.merchant.id, branchInput()) }
            denied { e.adminUpdateBranch(who, m.branches.single().id, branchInput()) }
            denied { e.adminDeleteBranch(who, m.branches.single().id) }
            denied { e.adminProduct(who, p.product.id) }
            denied { e.adminUpdateProduct(who, p.product.id, productInput(name = "Hijack")) }
            denied { e.adminDeleteProduct(who, p.product.id) }
        }
        assertEquals(before, EngineDocs.encode(e.snapshot()), "refused requests changed nothing")
    }

    @Test fun editingAMerchantChangesItsDetailsAndOptionallyItsSignIn() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput(contact = "042 3578 1234"))
        val id = m.merchant.id
        val edited = e.adminUpdateMerchant(admin, id, MerchantUpdate("  Chai  Wala Gold ", Category.Food, "Now with samosas", " 0300 1112223 ", "", verified = true))
        assertEquals("Chai Wala Gold", edited.merchant.name); assertEquals(Category.Food, edited.merchant.category); assertEquals("Now with samosas", edited.merchant.tagline)
        assertEquals("0300 1112223", edited.merchant.phone); assertTrue(edited.merchant.verified)
        assertEquals(m.merchant.id, edited.merchant.id); assertEquals(m.merchant.palette, edited.merchant.palette)
        assertEquals(listOf("chai.owner@example.com"), edited.ownerEmails, "an empty owner email keeps the sign-in as it was")
        assertEquals(edited.merchant, e.directory("lahore").merchants.single { it.id == id })
        assertEquals(edited.merchant.name, e.requestRedemption(shopper, live(e, ownerOf(e, "chai.owner@example.com"), listOf(m.branches.single().id)), null).merchantName)

        // a different number replaces the old one: the new one signs in, the old one is a shopper again
        val moved = e.adminUpdateMerchant(admin, id, update(edited, owner = "New.Owner@Example.com"))
        assertEquals(listOf("new.owner@example.com"), moved.ownerEmails)
        assertEquals(id, e.merchantOwnedBy("New.Owner@Example.com")); assertNull(e.merchantOwnedBy("chai.owner@example.com"))
        // the same number typed another way changes nothing
        assertEquals(moved, e.adminUpdateMerchant(admin, id, update(moved, owner = "NEW.OWNER@example.com")))
        // an empty contact number clears it
        assertNull(e.adminUpdateMerchant(admin, id, MerchantUpdate("Chai Wala Gold", Category.Food, "x", "  ", "", true)).merchant.phone)
        // a seeded merchant with no sign-in number of its own can be renamed without inventing one
        val seeded = e.adminMerchants(admin).first { it.merchant.id == "m_karahi" }
        assertEquals("Karahi Junction II", e.adminUpdateMerchant(admin, "m_karahi", update(seeded, name = "Karahi Junction II")).merchant.name)
    }

    @Test fun editingAMerchantRefusesWhatCreatingWouldAndChangesNothing() {
        val e = engine()
        val a = e.adminCreateMerchant(admin, merchantInput(name = "Alpha", owner = "alpha@example.com"))
        val b = e.adminCreateMerchant(admin, merchantInput(name = "Beta", owner = "beta@example.com"))
        val before = EngineDocs.encode(e.snapshot())
        fun fail(status: Int, code: String, f: () -> Unit) = assertEquals(status to code, assertFailsWith<BackendError> { f() }.let { it.status to it.code })
        fail(409, "duplicate_merchant") { e.adminUpdateMerchant(admin, b.merchant.id, update(b, name = " alpha ")) }
        fail(409, "duplicate_merchant") { e.adminUpdateMerchant(admin, b.merchant.id, update(b, name = "Karahi Junction")) }   // a seeded one
        fail(409, "owner_in_use") { e.adminUpdateMerchant(admin, b.merchant.id, update(b, owner = "alpha@example.com")) }
        fail(422, "validation_failed") { e.adminUpdateMerchant(admin, b.merchant.id, update(b, name = "", owner = "nope")) }
        fail(404, "not_found") { e.adminUpdateMerchant(admin, "m_nobody", update(b)) }
        assertEquals(before, EngineDocs.encode(e.snapshot()))
        e.adminUpdateMerchant(admin, b.merchant.id, update(b, name = "BETA", owner = "BETA@example.com"))   // keeping its own name and email (changed case) is fine
        assertEquals("BETA", e.adminMerchants(admin).first { it.merchant.id == b.merchant.id }.merchant.name)
    }

    @Test fun suspendingAMerchantTakesItsOffersDownAndReinstatingBringsThemBack() {
        val e = engine(EngineConfig())   // the demo rules: the seeded merchants have running boosts
        val brew = e.offer("o_brew_bogo").merchantId
        val me = Principal(Principal.Role.Merchant, "+923000000009", brew)
        val ownOffers = e.allLiveOffers().filter { it.merchantId == brew }.map { it.id }
        assertTrue("o_brew_bogo" in ownOffers)
        assertTrue(e.merchantCampaigns(me).any { it.state == com.dealradar.domain.model.CampaignState.Active })

        val paused = ownOffers.first { it != "o_brew_bogo" }.also { e.setPaused(me, it, true) }
        assertTrue(e.adminSuspendMerchant(admin, brew, true).merchant.suspended)
        assertTrue(e.allLiveOffers().none { it.merchantId == brew }, "nothing of theirs is in the shop window")
        assertEquals("offer_unavailable", assertFailsWith<BackendError> { e.offer("o_brew_bogo") }.code)
        assertTrue(e.merchantCampaigns(me).none { it.state == com.dealradar.domain.model.CampaignState.Active }, "their boosts ended and the budget went back")
        assertTrue(e.decideAds(com.dealradar.domain.model.AdRequest(com.dealradar.domain.model.AdPlacement.Home)).ads.none { it.offer.merchantId == brew })
        // while suspended: no publishing, no un-pausing, no approvals
        val draft = e.saveDraft(me, OfferDraftInput(
            title = "Another deal", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Tea", conditions = listOf("x"), steps = listOf("y"),
            startsAt = NOW, expiresAt = NOW + 5.days, branchIds = e.directory("lahore").branches.filter { it.merchantId == brew }.map { it.id },
        ))
        assertEquals("merchant_suspended", assertFailsWith<BackendError> { e.submitOffer(me, draft.id) }.code)
        assertEquals("merchant_suspended", assertFailsWith<BackendError> { e.setPaused(me, paused, false) }.code)
        assertEquals(e.adminSuspendMerchant(admin, brew, true), e.adminSuspendMerchant(admin, brew, true), "suspending twice is harmless")

        assertFalse(e.adminSuspendMerchant(admin, brew, false).merchant.suspended)
        assertTrue(ownOffers.filter { it != paused }.all { id -> e.allLiveOffers().any { it.id == id } }, "what was live is live again")
        assertTrue(e.allLiveOffers().none { it.id == paused }, "an offer the merchant had paused stays paused")
        e.submitOffer(me, draft.id)   // publishing works again
        assertEquals(404, assertFailsWith<BackendError> { e.adminSuspendMerchant(admin, "m_nobody", true) }.status)
    }

    @Test fun anApprovalIsRefusedWhileTheMerchantIsSuspended() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput()); val owner = ownerOf(e, "chai.owner@example.com")
        val d = offerFor(e, owner, listOf(m.branches.single().id)); e.submitOffer(owner, d.id)
        e.adminSuspendMerchant(admin, m.merchant.id, true)
        assertEquals("merchant_suspended", assertFailsWith<BackendError> { e.adminReview(admin, d.id, ReviewDecision.Approve, "") }.code)
        e.adminSuspendMerchant(admin, m.merchant.id, false)
        assertEquals(OfferState.Active, e.adminReview(admin, d.id, ReviewDecision.Approve, "").state)
    }

    @Test fun aMerchantThatNeverTradedCanBeDeletedWithEverythingThatBelongsToIt() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput()); val owner = ownerOf(e, "chai.owner@example.com")
        val extra = e.adminAddBranch(admin, m.merchant.id, branchInput())
        val liveId = live(e, owner, listOf(m.branches.single().id))
        val draftId = offerFor(e, owner, extra.branches.map { it.id }, "Another").id
        e.report(shopper, com.dealradar.domain.model.OfferReport(liveId, com.dealradar.domain.model.ReportReason.Other), "x")
        val others = e.adminMerchants(admin).filter { it.merchant.id != m.merchant.id }

        e.adminDeleteMerchant(admin, m.merchant.id)
        assertTrue(e.snapshot().reports.none { it.offerId == liveId }, "reports about its offers are dropped too")
        val docs = EngineDocs.encode(e.snapshot())
        assertTrue(docs.keys.none { it.contains(m.merchant.id) || it.contains(liveId) || it.contains(draftId) } && docs.keys.none { it.startsWith("merchantOwners/") && "1234567" in it })
        assertEquals(others, e.adminMerchants(admin), "other merchants are untouched")
        assertTrue(e.directory("lahore").branches.none { it.merchantId == m.merchant.id })
        assertTrue(e.allLiveOffers().none { it.id == liveId })
        assertNull(e.merchantOwnedBy("chai.owner@example.com"), "its sign-in email is a shopper's again")
        assertEquals(404, assertFailsWith<BackendError> { e.adminDeleteMerchant(admin, m.merchant.id) }.status)
        // the name and number are free to use again
        e.adminCreateMerchant(admin, merchantInput())
    }

    @Test fun aMerchantWithClaimedCodesOrAdMoneyIsKeptAndCanBeSuspendedInstead() {
        val e = engine(EngineConfig())
        val brew = e.offer("o_brew_bogo").merchantId   // has a funded boost
        val before = EngineDocs.encode(e.snapshot())
        val money = assertFailsWith<BackendError> { e.adminDeleteMerchant(admin, brew) }
        assertEquals(409, money.status); assertEquals("merchant_has_history", money.code); assertTrue(money.message!!.contains("ad balance"))
        assertEquals(before, EngineDocs.encode(e.snapshot()))

        val e2 = engine()
        val m = e2.adminCreateMerchant(admin, merchantInput()); val owner = ownerOf(e2, "chai.owner@example.com")
        val id = live(e2, owner, listOf(m.branches.single().id))
        e2.requestRedemption(shopper, id, null)
        val codes = assertFailsWith<BackendError> { e2.adminDeleteMerchant(admin, m.merchant.id) }
        assertEquals("merchant_has_history", codes.code); assertTrue(codes.message!!.contains("codes"))
        assertTrue(e2.adminSuspendMerchant(admin, m.merchant.id, true).merchant.suspended, "suspending is the way out")
    }

    @Test fun branchesCanBeAddedEditedAndRemoved() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput()); val id = m.merchant.id
        val first = m.branches.single()
        val two = e.adminAddBranch(admin, id, branchInput())
        assertEquals(listOf("DHA", "Gulberg"), two.branches.map { it.name }, "listed by name")
        val dha = two.branches.first { it.name == "DHA" }
        assertEquals(id, dha.merchantId); assertEquals("10:00 – 22:00", dha.hours)
        assertTrue(e.directory("lahore").branches.any { it.id == dha.id })

        val moved = e.adminUpdateBranch(admin, dha.id, BranchInput("DHA Phase 6", "DHA", "Z Block, DHA Phase 6", 31.47, 74.41, ""))
        val after = moved.branches.first { it.id == dha.id }
        assertEquals("DHA Phase 6", after.name); assertEquals("11:00 – 23:00", after.hours, "empty hours fall back to the default"); assertEquals(31.47, after.geo.lat)
        assertEquals(2, moved.branches.size)

        fun fail(status: Int, code: String, f: () -> Unit) = assertEquals(status to code, assertFailsWith<BackendError> { f() }.let { it.status to it.code })
        fail(409, "duplicate_branch") { e.adminAddBranch(admin, id, branchInput(name = " gulberg ")) }
        fail(409, "duplicate_branch") { e.adminUpdateBranch(admin, dha.id, branchInput(name = "Gulberg")) }
        fail(422, "validation_failed") { e.adminAddBranch(admin, id, branchInput(lat = 0.0, lon = 0.0)) }
        fail(422, "validation_failed") { e.adminUpdateBranch(admin, dha.id, branchInput(name = "")) }
        fail(404, "not_found") { e.adminAddBranch(admin, "m_nobody", branchInput()) }
        fail(404, "not_found") { e.adminUpdateBranch(admin, "b_nobody", branchInput()) }
        e.adminUpdateBranch(admin, dha.id, branchInput(name = "DHA PHASE 6"))   // its own name in another case is fine
        // two merchants can each have a branch of the same name
        e.adminAddBranch(admin, "m_karahi", branchInput(name = "DHA PHASE 6"))

        assertEquals(listOf(first.id), e.adminDeleteBranch(admin, dha.id).branches.map { it.id })
        fail(409, "last_branch") { e.adminDeleteBranch(admin, first.id) }
        fail(404, "not_found") { e.adminDeleteBranch(admin, dha.id) }
    }

    @Test fun aBranchAnOfferDependsOnStaysUntilTheOfferIsDealtWith() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput()); val owner = ownerOf(e, "chai.owner@example.com")
        val g = m.branches.single().id
        val d = e.adminAddBranch(admin, m.merchant.id, branchInput()).branches.first { it.name == "DHA" }.id
        val onlyG = live(e, owner, listOf(g), "Only at Gulberg"); val both = live(e, owner, listOf(g, d), "At both branches"); val draftOnD = offerFor(e, owner, listOf(d), "Draft on DHA").id

        assertEquals("branch_in_use", assertFailsWith<BackendError> { e.adminDeleteBranch(admin, g) }.code, "a live offer valid only there")
        e.adminDeleteBranch(admin, d)
        assertEquals(listOf(g), e.offer(both).branchIds, "an offer valid at several branches simply loses this one")
        assertEquals(emptyList(), e.merchantOffers(owner).first { it.id == draftOnD }.branchIds, "a draft is left for its merchant to fix")
        assertEquals(listOf(g), e.offer(onlyG).branchIds)
    }

    @Test fun editingAProductKeepsIdsAndStampsOnlyWhatChanged() {
        val e = engine()
        val made = e.adminCreateProduct(admin, productInput())
        val pid = made.product.id; val v1 = made.product.variants.single().id
        val before = e.adminProduct(admin, pid)
        assertEquals(2, before.prices.size)
        val daraz = before.prices.first { it.sellerName == "Daraz" }; val telemart = before.prices.first { it.sellerName == "Telemart" }
        assertEquals(NOW, daraz.checkedAt)

        clock = NOW + 2.days
        val edited = e.adminUpdateProduct(admin, pid, ProductInput(
            " Galaxy  S24 Ultra ", "Samsung", Category.Electronics, listOf(VariantInput(
                "256 GB, Black", mapOf("Storage" to "256 GB"),
                listOf(
                    price("Daraz", 90_000, 300).copy(id = daraz.id),            // unchanged
                    price("Telemart", 85_000, 0).copy(id = telemart.id),        // cheaper
                    price("Mobilink Store", 91_000, 0),                         // new
                ), id = v1,
            )),
        ))
        assertEquals(pid, edited.product.id); assertEquals("Galaxy S24 Ultra", edited.product.name); assertEquals(3, edited.sellerPrices)
        assertEquals(v1, edited.product.variants.single().id, "the variant is the same one, so anyone watching it keeps watching")
        val after = e.adminProduct(admin, pid).prices
        assertEquals(setOf(daraz.id, telemart.id), after.map { it.id }.toSet() - after.first { it.sellerName == "Mobilink Store" }.id)
        assertEquals(NOW, after.first { it.id == daraz.id }.checkedAt, "an untouched price keeps its checked time")
        assertEquals(clock, after.first { it.id == telemart.id }.checkedAt, "a changed one is stamped now")
        assertEquals(clock, after.first { it.sellerName == "Mobilink Store" }.checkedAt)
        // the cheaper Telemart price is the new lowest delivered price: a new history point, after the first
        val history = e.compare(pid, v1).history
        assertEquals(listOf(88_500L * 100, 85_000L * 100), history.map { it.lowest.minor })
        assertEquals(listOf(NOW, clock), history.map { it.at })

        // saving again with nothing changed adds no point; "I just checked everything" refreshes every time
        clock = NOW + 3.days
        val same = e.adminProduct(admin, pid)
        fun resend(mark: Boolean) = e.adminUpdateProduct(admin, pid, ProductInput(same.product.name, "Samsung", Category.Electronics, same.product.variants.map { v ->
            VariantInput(v.label, v.attributes, same.prices.filter { it.variantId == v.id }.map { p -> price(p.sellerName, p.price.minor / 100, (p.delivery?.minor ?: 0) / 100).copy(id = p.id) }, id = v.id)
        }, markAllChecked = mark))
        resend(false)
        assertEquals(2, e.compare(pid, v1).history.size)
        assertEquals(NOW, e.adminProduct(admin, pid).prices.first { it.id == daraz.id }.checkedAt)
        resend(true)
        assertTrue(e.adminProduct(admin, pid).prices.all { it.checkedAt == clock }, "every price is stamped")
        assertEquals(2, e.compare(pid, v1).history.size, "still nothing new in the history: no price moved")
    }

    @Test fun editingAProductCanAddAndRemoveVariantsAndPrices() {
        val e = engine()
        val made = e.adminCreateProduct(admin, productInput(variants = arrayOf(
            VariantInput("A", prices = listOf(price("Daraz", 50_000), price("Telemart", 52_000))), VariantInput("B", prices = listOf(price("Daraz", 60_000))),
        )))
        val pid = made.product.id; val (a, b) = made.product.variants.map { it.id }
        val old = e.adminProduct(admin, pid).prices
        val priceCount = e.adminProduct(admin, pid).prices.size
        assertEquals(3, priceCount)
        clock = NOW + 1.days
        val edited = e.adminUpdateProduct(admin, pid, ProductInput("Galaxy S24", "Samsung", Category.Fashion, listOf(
            VariantInput("A", prices = listOf(price("Daraz", 50_000).copy(id = old.first { it.variantId == a && it.sellerName == "Daraz" }.id)), id = a),   // Telemart removed
            VariantInput("C", prices = listOf(price("Daraz", 70_000))),                                                                                        // B removed, C added
        )))
        val v = edited.product.variants
        assertEquals(listOf(a), v.map { it.id }.filter { it == a }); assertTrue(b !in v.map { it.id }); assertEquals(2, v.size)
        assertEquals(2, e.adminProduct(admin, pid).prices.size)
        assertTrue(e.adminProduct(admin, pid).prices.none { it.sellerName == "Telemart" })
        assertEquals(Category.Fashion, edited.product.category); assertEquals("shirt", edited.product.art.glyph, "the picture follows the category")
        assertTrue(e.compare(pid, b).variantId != b, "the removed variant is gone: asking for it shows the first one that is left")
        val c = v.first { it.label == "C" }
        assertEquals(1, e.compare(pid, c.id).history.size, "a new variant gets its first history point")
        assertNull(e.snapshot().history.firstOrNull { it.variantId == b }, "and the removed one's history is deleted")
    }

    @Test fun badProductEditsAreRefusedAndChangeNothing() {
        val e = engine()
        val made = e.adminCreateProduct(admin, productInput()); val other = e.adminCreateProduct(admin, productInput(name = "Galaxy A55"))
        val pid = made.product.id; val v = made.product.variants.single().id
        val prices = e.adminProduct(admin, pid).prices
        val before = EngineDocs.encode(e.snapshot())
        fun fail(status: Int, code: String, input: ProductInput, id: String = pid) = assertEquals(status to code, assertFailsWith<BackendError> { e.adminUpdateProduct(admin, id, input) }.let { it.status to it.code })
        fun one(vararg ps: SellerPriceInput, variantId: String? = v, name: String = "Galaxy S24") = ProductInput(name, "Samsung", Category.Electronics, listOf(VariantInput("256 GB, Black", prices = ps.toList(), id = variantId)))
        fail(409, "duplicate_product", one(price().copy(id = prices[0].id), name = "galaxy a55"))
        fail(422, "validation_failed", one(price(rupees = 0).copy(id = prices[0].id)))
        fail(422, "validation_failed", ProductInput("Galaxy S24", "Samsung", Category.Electronics, emptyList()))
        fail(422, "unknown_variant", one(price(), variantId = "v_other"))
        fail(422, "unknown_variant", one(price(), variantId = other.product.variants.single().id), id = pid)   // another product's variant
        fail(422, "unknown_price", one(price().copy(id = "sp_other")))
        fail(422, "validation_failed", one(price("Daraz").copy(id = prices[0].id), price("Telemart").copy(id = prices[0].id)))   // the same price twice
        fail(404, "not_found", one(price()), id = "p_nobody")
        assertEquals(before, EngineDocs.encode(e.snapshot()), "nothing was half-changed")
        e.adminUpdateProduct(admin, pid, one(price().copy(id = prices[0].id), name = "GALAXY S24"))   // its own name in another case is fine
    }

    @Test fun deletingAProductRemovesItsPricesAndHistoryAndUnlinksOffers() {
        val e = engine()
        val linked = e.allLiveOffers().first { it.productId != null }
        val pid = linked.productId!!
        val variantIds = e.directory("lahore").products.first { it.id == pid }.variants.map { it.id }
        assertTrue(e.compare(pid, null).prices.isNotEmpty())
        e.adminDeleteProduct(admin, pid)
        assertTrue(e.directory("lahore").products.none { it.id == pid })
        assertEquals(404, assertFailsWith<BackendError> { e.compare(pid, null) }.status)
        assertTrue(e.snapshot().sellerPrices.none { it.variantId in variantIds } && e.snapshot().history.none { it.variantId in variantIds })
        assertNull(e.offer(linked.id).productId, "the offer stays, just without the link")
        assertEquals(404, assertFailsWith<BackendError> { e.adminDeleteProduct(admin, pid) }.status)
        assertEquals(404, assertFailsWith<BackendError> { e.adminProduct(admin, pid) }.status)
    }

    @Test fun changesAndDeletionsRoundTripThroughTheStoredDocuments() {
        val a = engine()
        val m = a.adminCreateMerchant(admin, merchantInput()); val gone = a.adminCreateMerchant(admin, merchantInput(name = "Gone", owner = "gone@example.com"))
        a.adminAddBranch(admin, m.merchant.id, branchInput()); a.adminSuspendMerchant(admin, m.merchant.id, true)
        a.adminUpdateMerchant(admin, m.merchant.id, update(m, name = "Chai Wala Gold", owner = "New.Owner@Example.com"))
        a.adminDeleteMerchant(admin, gone.merchant.id)
        val p = a.adminCreateProduct(admin, productInput()); val q = a.adminCreateProduct(admin, productInput(name = "Galaxy A55"))
        clock = NOW + 1.days
        val prices = a.adminProduct(admin, p.product.id).prices
        a.adminUpdateProduct(admin, p.product.id, productInput(variants = arrayOf(VariantInput("256 GB, Black", prices = listOf(price("Daraz", 80_000).copy(id = prices[0].id)), id = p.product.variants.single().id))))
        a.adminDeleteProduct(admin, q.product.id)

        val docs = EngineDocs.encode(a.snapshot())
        assertTrue(docs.keys.none { it.contains(gone.merchant.id) || it.contains(q.product.id) } && docs.keys.none { it.startsWith("merchantOwners/") && "3333333" in it })
        val b = BackendEngine({ clock }, SeedData.empty(), EngineConfig.Production, idGen = { "${it}_b${++n}" })
        b.restore(EngineDocs.decode(docs))
        assertEquals(docs, EngineDocs.encode(b.snapshot()))
        assertEquals(a.adminMerchants(admin), b.adminMerchants(admin)); assertEquals(a.adminProducts(admin), b.adminProducts(admin))
        assertTrue(b.adminMerchants(admin).first { it.merchant.id == m.merchant.id }.merchant.suspended, "being suspended survives a restart")
        assertEquals(m.merchant.id, b.merchantOwnedBy("New.Owner@Example.com")); assertNull(b.merchantOwnedBy("chai.owner@example.com")); assertNull(b.merchantOwnedBy("gone@example.com"))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The admin activity log, and deleting an account on the server
// ---------------------------------------------------------------------------------------------------------------------

class AdminAuditTests {
    private val admin = Principal(Principal.Role.Admin, "+923009990000")
    private val admin2 = Principal(Principal.Role.Admin, "+923009990001")
    private val shopper = Principal(Principal.Role.Consumer, "+923001111111")
    private var n = 0
    private var clock: Instant = NOW
    private fun engine() = BackendEngine({ clock }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_new${++n}" }, rnd = Random(4))
    private fun log(e: BackendEngine, who: Principal = admin, limit: Int = 500) = e.adminAudit(who, limit, null).entries
    private fun branch(name: String) = BranchInput(name, "DHA Phase 5", "Y Block, DHA Phase 5", 31.4697, 74.4081, "10:00 – 22:00")

    @Test fun everyChangeAnAdminMakesIsLoggedWithWhoWhatAndWhen() {
        val e = engine()
        assertEquals(emptyList(), log(e), "a fresh server has an empty log")
        val m = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala"))
        val id = m.merchant.id
        clock = NOW + 1.hours
        e.adminAddBranch(admin, id, branch("DHA"))
        val dha = e.adminMerchants(admin).first { it.merchant.id == id }.branches.first { it.name == "DHA" }
        e.adminUpdateBranch(admin, dha.id, branch("DHA Phase 5"))
        e.adminDeleteBranch(admin, dha.id)
        e.adminUpdateMerchant(admin, id, MerchantUpdate("Chai Wala Gold", Category.Cafe, "x", null, "New.Owner@Example.com", false))
        e.adminSuspendMerchant(admin, id, true)
        e.adminSuspendMerchant(admin, id, true)   // already suspended: nothing happened, so nothing is logged
        e.adminSuspendMerchant(admin, id, false)
        val p = e.adminCreateProduct(admin, productInput())
        e.adminUpdateProduct(admin, p.product.id, productInput().copy(markAllChecked = true))
        e.adminDeleteProduct(admin, p.product.id)
        e.adminDeleteMerchant(admin, id)

        val rows = log(e)
        assertEquals(
            listOf("merchant.delete", "product.delete", "product.update", "product.create", "merchant.reinstate", "merchant.suspend",
                "merchant.update", "branch.delete", "branch.update", "branch.add", "merchant.create"),
            rows.map { it.action }, "newest first, one entry per real change",
        )
        assertTrue(rows.all { it.actor == admin.phone }, "each says who did it")
        assertEquals(rows.size, rows.map { it.seq }.toSet().size); assertEquals(rows.map { it.seq }.sortedDescending(), rows.map { it.seq })
        assertEquals(NOW, rows.last().at); assertEquals(NOW + 1.hours, rows.first().at)
        assertEquals("merchant:$id", rows.last().target)
        fun said(action: String) = rows.first { it.action == action }.summary
        assertEquals("Added the merchant “Chai Wala”.", said("merchant.create"))
        assertEquals("Added the branch “DHA” to Chai Wala.", said("branch.add"))
        assertEquals("Edited the branch “DHA” of Chai Wala.", said("branch.update"))
        assertEquals("Removed the branch “DHA Phase 5” from Chai Wala.", said("branch.delete"))
        assertEquals("Edited the merchant “Chai Wala Gold” (it was “Chai Wala”). Changed its sign-in email.", said("merchant.update"))
        assertEquals("Suspended the merchant “Chai Wala Gold”.", said("merchant.suspend"))
        assertEquals("Reinstated the merchant “Chai Wala Gold”.", said("merchant.reinstate"))
        assertEquals("Added the product “Samsung Galaxy S24”.", said("product.create"))
        assertEquals("Edited the product “Samsung Galaxy S24” and marked all its prices as checked.", said("product.update"))
        assertEquals("Deleted the product “Samsung Galaxy S24”.", said("product.delete"))
        assertEquals("Deleted the merchant “Chai Wala Gold”.", said("merchant.delete"))
        assertTrue(rows.none { r -> listOf("+92", "0300", "0301", "7654321").any { it in r.summary } }, "a summary never contains a phone number")
    }

    @Test fun reviewDecisionsAndRecordedPaymentsAreLoggedButARepeatedPaymentIsNot() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala"))
        val owner = Principal(Principal.Role.Merchant, "chai.owner@example.com", m.merchant.id)
        fun draft(title: String) = e.saveDraft(owner, OfferDraftInput(
            title = title, category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha", conditions = listOf("Dine-in only"),
            steps = listOf("Show your code"), startsAt = clock, expiresAt = clock + 10.days, branchIds = m.branches.map { it.id },
        )).also { e.submitOffer(owner, it.id) }
        val a = draft("Free paratha with any chai"); val b = draft("Free samosa with any chai"); val c = draft("Free biscuit with any chai")
        e.adminReview(admin, a.id, ReviewDecision.Approve, "")
        e.adminReview(admin2, b.id, ReviewDecision.RequestChanges, "Add the opening hours please")
        e.adminReview(admin, c.id, ReviewDecision.Reject, "Not allowed")
        assertEquals(409, assertFailsWith<BackendError> { e.adminReview(admin, a.id, ReviewDecision.Approve, "") }.status)   // refused: not logged

        val pay = AdminCreditRequest("m_karahi", Money.rupees(1_500), reference = "RAAST-001")
        e.adminCredit(admin, pay); e.adminCredit(admin, pay)   // the same reference twice credits once
        val rows = log(e)
        assertEquals(listOf("wallet.credit", "offer.reject", "offer.request_changes", "offer.approve", "merchant.create"), rows.map { it.action })
        assertEquals("Approved the offer “Free paratha with any chai” from Chai Wala.", rows.first { it.action == "offer.approve" }.summary)
        assertEquals("Asked for changes to the offer “Free samosa with any chai” from Chai Wala.", rows.first { it.action == "offer.request_changes" }.summary)
        assertEquals(admin2.phone, rows.first { it.action == "offer.request_changes" }.actor, "each entry names the admin who did it")
        assertEquals("Recorded a payment of Rs 1,500 for Karahi Junction (reference RAAST-001).", rows.first { it.action == "wallet.credit" }.summary)
    }

    @Test fun refusedRequestsAndReadsLeaveNoTrace() {
        val e = engine()
        e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala"))
        val before = EngineDocs.encode(e.snapshot())
        fun fails(f: () -> Unit) { assertFailsWith<BackendError> { f() } }
        fails { e.adminCreateMerchant(admin, merchantInput(name = "chai  wala", owner = "dup.owner@example.com")) }              // duplicate name
        fails { e.adminCreateMerchant(admin, merchantInput(name = "")) }                                               // invalid
        fails { e.adminSuspendMerchant(admin, "m_nobody", true) }
        fails { e.adminCreateMerchant(shopper, merchantInput(name = "Sneaky")) }
        e.adminMerchants(admin); e.adminProducts(admin); log(e)
        assertEquals(1, log(e).size)
        assertEquals(before, EngineDocs.encode(e.snapshot()), "nothing changed")
    }

    @Test fun onlyAnAdminCanReadTheLogAndItPagesNewestFirst() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala"))
        repeat(4) { e.adminSuspendMerchant(admin, m.merchant.id, it % 2 == 0) }   // 4 more entries: 5 in all
        for ((who, status) in listOf(Principal.ANON to 401, shopper to 403, Principal(Principal.Role.Merchant, "+923000000001", "m_karahi") to 403))
            assertEquals(status, assertFailsWith<BackendError> { e.adminAudit(who, 10, null) }.status)

        val first = e.adminAudit(admin, 2, null)
        assertEquals(2, first.entries.size); assertTrue(first.hasMore)
        val second = e.adminAudit(admin, 2, first.entries.last().seq)
        assertEquals(2, second.entries.size); assertTrue(second.hasMore)
        val third = e.adminAudit(admin, 2, second.entries.last().seq)
        assertEquals(1, third.entries.size); assertFalse(third.hasMore); assertEquals("merchant.create", third.entries.single().action)
        assertEquals(log(e).map { it.id }, (first.entries + second.entries + third.entries).map { it.id }, "the pages are the whole log, in order, with no gaps or repeats")
        assertEquals(1, e.adminAudit(admin, 0, null).entries.size, "a limit below 1 is raised to 1")
    }

    @Test fun theLogKeepsTheNewestFiveThousandEntries() {
        val e = engine()
        val id = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala")).merchant.id
        repeat(2_600) { e.adminSuspendMerchant(admin, id, true); e.adminSuspendMerchant(admin, id, false) }   // 5,200 entries, plus the first one
        val snapshotLog = e.snapshot().audit
        assertEquals(BackendEngine.MAX_AUDIT, snapshotLog.size)
        assertEquals(5_201L, snapshotLog.first().seq, "the newest is kept")
        assertEquals(5_201L - BackendEngine.MAX_AUDIT + 1, snapshotLog.last().seq, "the oldest ones are dropped")
        assertEquals(500, e.adminAudit(admin, 10_000, null).entries.size, "a page is never more than 500")
    }

    @Test fun theLogComesBackAfterARestartInTheSameOrderAndKeepsCounting() {
        val e = engine()
        val id = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala")).merchant.id
        e.adminSuspendMerchant(admin, id, true)
        val docs = EngineDocs.encode(e.snapshot())
        assertTrue(docs.keys.any { it.startsWith("audit/") })
        val e2 = engine(); e2.restore(EngineDocs.decode(docs))
        assertEquals(log(e), log(e2))
        e2.adminSuspendMerchant(admin, id, false)
        assertEquals(3L, log(e2).first().seq, "numbering carries on from where it stopped")
        assertEquals(EngineDocs.encode(e2.snapshot()).keys.filter { it.startsWith("audit/") }.size, 3)
    }
}

class AccountDeletionTests {
    private val admin = Principal(Principal.Role.Admin, "+923009990000")
    private val ana = Principal(Principal.Role.Consumer, "+923001111111")
    private val bilal = Principal(Principal.Role.Consumer, "+923002222222")
    private var n = 0
    private var clock: Instant = NOW
    private fun engine() = BackendEngine({ clock }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_new${++n}" }, rnd = Random(4))
    private fun ownerOf(e: BackendEngine, account: String) = Principal(Principal.Role.Merchant, account, e.merchantOwnedBy(account))
    private fun everythingStored(e: BackendEngine) = EngineDocs.encode(e.snapshot()).entries.joinToString("\n") { it.key + " " + it.value }
    private fun liveOffer(e: BackendEngine, owner: Principal, branchIds: List<String>, title: String): String {
        val d = e.saveDraft(owner, OfferDraftInput(
            title = title, category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha", conditions = listOf("Dine-in only"),
            steps = listOf("Show your code"), startsAt = clock, expiresAt = clock + 10.days, branchIds = branchIds,
        ))
        e.submitOffer(owner, d.id); e.adminReview(admin, d.id, ReviewDecision.Approve, "")
        return d.id
    }
    private fun report(offerId: String) = OfferReport(offerId, ReportReason.Other, "x")

    @Test fun deletingAnAccountErasesTheCodesAndReportsAndUnlinksUsedCodesWithoutHarmingAnyoneElse() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala")); val owner = ownerOf(e, "chai.owner@example.com")
        val o1 = liveOffer(e, owner, m.branches.map { it.id }, "Free paratha with any chai")
        val o2 = liveOffer(e, owner, m.branches.map { it.id }, "Free samosa with any chai")
        val o3 = liveOffer(e, owner, m.branches.map { it.id }, "Free biscuit with any chai")
        val used = e.requestRedemption(ana, o1, null); e.merchantRedeem(owner, used.code)
        val unused = e.requestRedemption(ana, o2, null)
        val bilalsCode = e.requestRedemption(bilal, o2, null)
        e.report(ana, report(o3)); e.report(bilal, report(o3)); e.report(ana, report(o2))
        val flags = e.offer(o3).flagCount
        assertTrue(ana.phone!! in everythingStored(e))

        val erased = e.deleteAccount(ana)
        assertEquals(AccountErasure(codesRemoved = 1, usedCodesUnlinked = 1, reportsRemoved = 2, merchantSuspended = null), erased)
        assertEquals("not_found", assertFailsWith<BackendError> { e.redemptionStatus(unused.code) }.code, "an unused code is gone")
        assertEquals(RedemptionStatus.Redeemed, e.redemptionStatus(used.code).status, "the merchant's record of a used code stays")
        assertEquals(RedemptionStatus.Active, e.redemptionStatus(bilalsCode.code).status, "someone else's code is untouched")
        assertEquals(flags, e.offer(o3).flagCount, "an offer's report count is an aggregate, not about her")
        assertFalse(ana.phone!! in everythingStored(e), "her number appears nowhere in what the server stores")
        assertFalse(EngineDocs.encode(e.snapshot()).keys.any { unused.code in it }, "and the document is gone, so Firestore deletes it")
        assertTrue(EngineDocs.encode(e.snapshot()).values.any { bilal.phone!! in it })

        // saving and restoring changes nothing, and doing it twice finds nothing more
        val e2 = engine(); e2.restore(EngineDocs.decode(EngineDocs.encode(e.snapshot())))
        assertEquals(EngineDocs.encode(e.snapshot()), EngineDocs.encode(e2.snapshot()))
        assertEquals(AccountErasure(0, 0, 0), e.deleteAccount(ana))
        // she can come back as a new person: reporting and claiming work again
        e.requestRedemption(ana, o1, null); e.report(ana, report(o3))
    }

    @Test fun onlyASignedInPersonCanDeleteAndEveryRoleMay() {
        val e = engine()
        assertEquals(401, assertFailsWith<BackendError> { e.deleteAccount(Principal.ANON) }.status)
        assertEquals(401, assertFailsWith<BackendError> { e.deleteAccount(Principal(Principal.Role.Consumer, null)) }.status)
        assertEquals(AccountErasure(0, 0, 0), e.deleteAccount(ana))
        assertEquals(AccountErasure(0, 0, 0), e.deleteAccount(admin))
        assertEquals(AccountErasure(0, 0, 0), e.deleteAccount(Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")), "the seeded merchant has no sign-in number of its own to remove")
        assertTrue(e.directory("lahore").merchants.none { it.suspended }, "and it is not suspended for that")
    }

    @Test fun aMerchantOwnerWhoDeletesTheirAccountLeavesTheBusinessSuspendedNotUnmanaged() {
        val e = engine()
        val m = e.adminCreateMerchant(admin, merchantInput(name = "Chai Wala")); val id = m.merchant.id
        val owner = ownerOf(e, "chai.owner@example.com")
        val offer = liveOffer(e, owner, m.branches.map { it.id }, "Free paratha with any chai")
        assertTrue(e.allLiveOffers().any { it.id == offer })

        val erased = e.deleteAccount(owner)
        assertEquals("Chai Wala", erased.merchantSuspended)
        assertNull(e.merchantOwnedBy("chai.owner@example.com"), "the email no longer signs in as the merchant")
        assertTrue(e.allLiveOffers().none { it.id == offer }, "nothing of theirs stays live with nobody to manage it")
        val view = e.adminMerchants(admin).first { it.merchant.id == id }
        assertTrue(view.merchant.suspended); assertEquals(emptyList(), view.ownerEmails)
        assertFalse("chai.owner" in everythingStored(e), "the owner's email is gone from the stored data")
        val entry = e.adminAudit(admin, 1, null).entries.single()
        assertEquals(AuditEntry.SYSTEM, entry.actor); assertEquals("merchant.suspend", entry.action)
        assertTrue("owner deleted their account" in entry.summary && "chai.owner" !in entry.summary)

        // the team can hand the business to someone else and bring it back
        e.adminUpdateMerchant(admin, id, MerchantUpdate("Chai Wala", Category.Cafe, "Tea and parathas", null, "hand.over@example.com", false))
        e.adminSuspendMerchant(admin, id, false)
        assertEquals(id, e.merchantOwnedBy("hand.over@example.com"))
        assertTrue(e.allLiveOffers().any { it.id == offer })
    }

    @Test fun aDeletedTeamMembersNameLeavesTheLogButTheEntriesStay() {
        val e = engine()
        val admin2 = Principal(Principal.Role.Admin, "+923009990001")
        val id = e.adminCreateMerchant(admin2, merchantInput(name = "Chai Wala")).merchant.id
        e.adminSuspendMerchant(admin, id, true)
        e.adminSuspendMerchant(admin2, id, false)
        assertTrue(admin2.phone!! in everythingStored(e))

        e.deleteAccount(admin2)
        val rows = e.adminAudit(admin, 10, null).entries
        assertEquals(listOf(AuditEntry.FORMER_MEMBER, admin.phone, AuditEntry.FORMER_MEMBER), rows.map { it.actor })
        assertEquals(listOf("merchant.reinstate", "merchant.suspend", "merchant.create"), rows.map { it.action }, "what was done is still on record")
        assertFalse(admin2.phone!! in everythingStored(e))
    }
}

class AccountAndAuditApiTests {
    private var token: String? = null
    private val backend = MockBackend({ NOW }, config = TestAccounts.config)
    private val api = KtorDealRadarApi(mockHttpClient(backend, NetworkConditions(minLatencyMs = 0, maxLatencyMs = 0))) { token }
    private suspend fun signIn(phone: String) { api.requestOtp(phone); token = api.verifyOtp(phone, MockBackend.DEMO_OTP).token }

    @Test fun overHttpAnAccountCanBeDeletedAndAnAdminCanReadTheLog() = runTest {
        token = null
        assertEquals(401, assertFailsWith<ApiException.Http> { api.deleteMyAccount() }.status)
        assertEquals(401, assertFailsWith<ApiException.Http> { api.adminAudit() }.status)

        signIn("+92 300 1111111")
        val offer = api.feed("lahore", null, null, 5).offers.first()
        api.requestRedemption(offer.id, null)
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminAudit() }.status, "a shopper can't read the log")
        val erased = api.deleteMyAccount()
        assertEquals(1, erased.codesRemoved); assertNull(erased.merchantSuspended)
        assertEquals(0, api.deleteMyAccount().codesRemoved, "asking again is harmless")

        signIn(TestAccounts.ADMIN_PHONE)
        assertEquals(emptyList(), api.adminAudit().entries)
        val m = api.adminCreateMerchant(merchantInput())
        api.adminSuspendMerchant(m.merchant.id, true)
        val page = api.adminAudit(limit = 1)
        assertEquals(listOf("merchant.suspend"), page.entries.map { it.action }); assertTrue(page.hasMore)
        assertEquals(TestAccounts.ADMIN_PHONE, page.entries.single().actor)
        assertEquals(listOf("merchant.create"), api.adminAudit(limit = 5, before = page.entries.single().seq).entries.map { it.action })
        api.deleteMyAccount()   // the admin deletes their own account
        signIn(TestAccounts.ADMIN_PHONE)
        assertEquals(AuditEntry.FORMER_MEMBER, api.adminAudit().entries.first().actor, "an admin who deleted their account shows as a former member")
    }
}
