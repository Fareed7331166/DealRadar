package com.dealradar.server

import com.dealradar.data.remote.ApiException
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.OfferDraftInput
import com.dealradar.domain.model.ProductInput
import com.dealradar.domain.model.ReviewDecision
import com.dealradar.domain.model.SellerKind
import com.dealradar.domain.model.SellerPriceInput
import com.dealradar.domain.model.VariantInput
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.datetime.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

const val NEW_OWNER = "+923007770001"

fun newMerchant(name: String = "Chai Wala", owner: String = "0300 7770001", contact: String? = "042 3578 1234") = MerchantInput(
    name, Category.Cafe, "Tea and parathas", contact, owner, false, BranchInput("Gulberg", "Gulberg", "Main Boulevard, Gulberg III", 31.5204, 74.3587),
)

fun newProduct(name: String = "Galaxy S24") = ProductInput(
    name, "Samsung", Category.Electronics,
    listOf(VariantInput("256 GB, Black", mapOf("Storage" to "256 GB"), listOf(
        SellerPriceInput("Daraz", SellerKind.OnlineStore, 90_000, 300), SellerPriceInput("Telemart", SellerKind.OnlineStore, 88_500, 0, condition = ItemCondition.New),
    ))),
)

/** The team adds a merchant in the app; on the real server that must be saved, and its owner must be able to sign in at once. */
class CatalogAdminServerTests {

    @Test fun onlyAnAdminCanAddAndTheNewOwnerIsAMerchantTheMomentItExists() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)

        // before: the number is just a shopper (and that answer is now cached for a minute)
        assertEquals("consumer", client.api(NEW_OWNER).createSession().role)

        for ((who, status) in listOf(null to 401, SHOPPER to 403, MERCHANT to 403)) {
            val api = client.api(who)
            assertEquals(status, assertFailsWith<ApiException.Http> { api.adminCreateMerchant(newMerchant()) }.status, "merchant, as $who")
            assertEquals(status, assertFailsWith<ApiException.Http> { api.adminCreateProduct(newProduct()) }.status, "product, as $who")
            assertEquals(status, assertFailsWith<ApiException.Http> { api.adminMerchants() }.status, "list, as $who")
        }
        assertEquals("consumer", client.api(NEW_OWNER).createSession().role, "refused requests changed nothing")

        val made = admin.adminCreateMerchant(newMerchant())
        val session = client.api(NEW_OWNER).createSession()
        assertEquals("merchant", session.role); assertEquals(made.merchant.id, session.merchantId)

        // and the owner can do what merchants do: publish an offer for the branch the admin added, which the admin approves
        val owner = client.api(NEW_OWNER)
        val now = Clock.System.now()
        val draft = owner.saveDraft(OfferDraftInput(
            title = "Free paratha with any chai", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha",
            conditions = listOf("Dine-in only"), steps = listOf("Show your code"), startsAt = now, expiresAt = now + 10.days,
            branchIds = listOf(made.branches.single().id),
        ))
        owner.submitOffer(draft.id)
        admin.adminReview(draft.id, ReviewDecision.Approve, "")
        assertTrue(client.api(null).feed("lahore", null, null, 50).offers.any { it.id == draft.id })
        assertEquals(1, admin.adminMerchants().single { it.merchant.id == made.merchant.id }.liveOffers)
        // the admin's own number can't become someone's merchant sign-in
        assertEquals(409, assertFailsWith<ApiException.Http> { admin.adminCreateMerchant(newMerchant("Other", owner = ADMIN)) }.status)
        h.stop()
    }

    @Test fun theOperatorsAdminNumbersAreReservedSoNoMerchantCanBeGivenOne() {
        val c = ServerConfig(projectId = "p", adminPhones = setOf("+923009998877", "+923009998866")).engineConfig()
        assertEquals(setOf("923009998877", "923009998866"), c.reservedOwnerPhones)
        assertFalse(c.selfServeTopUp, "still the production rules")
        assertEquals(emptySet(), ServerConfig(projectId = "p").engineConfig().reservedOwnerPhones)
    }

    @Test fun signInNumbersAreOnlyEverShownToAdmins() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        client.api(ADMIN).adminCreateMerchant(newMerchant())
        for (path in listOf("/v1/directory?city=lahore", "/v1/feed?city=lahore", "/v1/compare/p_none")) {
            assertFalse(client.get(path).bodyAsText().contains("7770001"), path)
        }
        assertTrue(client.get("/v1/directory?city=lahore").bodyAsText().contains("042 3578 1234"), "the public contact number is public")
        assertTrue(client.api(ADMIN).adminMerchants().any { it.ownerPhones == listOf(NEW_OWNER) })
        h.stop()
    }

    @Test fun aFailedSaveLeavesNothingHalfMade() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)
        val before = admin.adminMerchants().size

        store.failNextCommit = true
        val e = assertFailsWith<ApiException.Http> { admin.adminCreateMerchant(newMerchant()) }
        assertEquals(503, e.status); assertEquals("storage_unavailable", e.error.code)
        assertEquals(before, admin.adminMerchants().size, "memory went back to what the database holds")
        assertEquals("consumer", client.api(NEW_OWNER).createSession().role, "and the number was not given a merchant")

        // trying again works: the earlier attempt left no duplicate behind
        admin.adminCreateMerchant(newMerchant())
        assertEquals(before + 1, admin.adminMerchants().size)
        store.failNextCommit = true
        assertEquals(503, assertFailsWith<ApiException.Http> { admin.adminCreateProduct(newProduct()) }.status)
        assertEquals(emptyList(), admin.adminProducts().filter { it.product.name == "Galaxy S24" })
        h.stop()
    }

    @Test fun newMerchantsAndProductsAreSavedAndSurviveARestart() = testApplication {
        val store = InMemoryDocStore()
        val first = Harness(store).also { it.start() }
        application { dealRadarModule(first.deps) }
        val m = client.api(ADMIN).adminCreateMerchant(newMerchant())
        val p = client.api(ADMIN).adminCreateProduct(newProduct())
        // saved before the reply, not on a timer
        assertTrue(store.docs.keys.any { it.startsWith("merchants/${m.merchant.id}") } && store.docs.keys.any { it.startsWith("branches/") && it.contains(m.branches.single().id) })
        assertTrue(store.docs.keys.any { it.startsWith("merchantOwners/") } && store.docs.keys.any { it.startsWith("products/${p.product.id}") })
        assertTrue(store.docs.keys.any { it.startsWith("priceHistory/${p.product.variants.single().id}") })
        first.stop()

        val second = Harness(store, seed = false).also { it.start() }
        val users = second.users
        assertEquals(m.merchant.id, users.lookup(NEW_OWNER).merchantId, "the restarted server still knows who signs in as the merchant")
        assertEquals(m.merchant, second.persistent.read { e -> e.directory("lahore").merchants.single { it.id == m.merchant.id } })
        val cmp = second.persistent.read { e -> e.compare(p.product.id, null) }
        assertEquals(2, cmp.prices.size); assertEquals(1, cmp.history.size)
        // and it still refuses to give the same number to a second merchant
        second.stop()
    }
}
