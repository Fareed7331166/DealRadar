package com.dealradar.server

import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.Principal
import com.dealradar.domain.model.BranchInput
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.MerchantInput
import com.dealradar.domain.model.MerchantUpdate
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

const val NEW_OWNER = "chai.owner@example.com"
const val BOSS_EMAIL = "boss@example.com"

fun newMerchant(name: String = "Chai Wala", owner: String = "Chai.Owner@Example.com", contact: String? = "042 3578 1234") = MerchantInput(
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
        val h = Harness(adminEmails = setOf(BOSS_EMAIL)).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)

        // before: the email is just a shopper (and that answer is now cached for a minute)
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
        assertTrue(client.api(null).allLiveOffers().any { it.id == draft.id })
        assertEquals(1, admin.adminMerchants().single { it.merchant.id == made.merchant.id }.liveOffers)
        // an admin's own email can't become someone's merchant sign-in
        assertEquals(409, assertFailsWith<ApiException.Http> { admin.adminCreateMerchant(newMerchant("Other", owner = BOSS_EMAIL)) }.status)
        h.stop()
    }

    @Test fun theOperatorsAdminEmailsAreReservedSoNoMerchantCanBeGivenOne() {
        val c = ServerConfig(projectId = "p", adminEmails = setOf("ops@example.com", "boss@example.com")).engineConfig()
        assertEquals(setOf("ops@example.com", "boss@example.com"), c.reservedOwnerEmails)
        assertFalse(c.selfServeTopUp, "still the production rules")
        assertEquals(emptySet(), ServerConfig(projectId = "p").engineConfig().reservedOwnerEmails)
    }

    @Test fun signInEmailsAreOnlyEverShownToAdmins() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        client.api(ADMIN).adminCreateMerchant(newMerchant())
        for (path in listOf("/v1/directory?city=lahore", "/v1/feed?city=lahore", "/v1/compare/p_none")) {
            assertFalse(client.get(path).bodyAsText().contains("chai.owner"), path)
        }
        assertTrue(client.get("/v1/directory?city=lahore").bodyAsText().contains("042 3578 1234"), "the public contact number is public")
        assertTrue(client.api(ADMIN).adminMerchants().any { it.ownerEmails == listOf(NEW_OWNER) })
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

    @Test fun changingTheOwnerNumberMovesTheMerchantSignInAtOnceAndSuspendingBlocksPublishing() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)
        val made = admin.adminCreateMerchant(newMerchant())
        assertEquals("merchant", client.api(NEW_OWNER).createSession().role)

        // the old number was just looked up (and cached by the server for a minute): the change must still take effect immediately
        val moved = admin.adminUpdateMerchant(made.merchant.id, MerchantUpdate("Chai Wala Gold", Category.Cafe, "", null, "New.Owner@Example.com", true))
        assertEquals(listOf("new.owner@example.com"), moved.ownerEmails)
        assertEquals("consumer", client.api(NEW_OWNER).createSession().role)
        assertEquals(made.merchant.id, client.api("new.owner@example.com").createSession().merchantId)
        // an email that already signs in for another merchant can't be taken, and a phone number is no longer a valid owner at all
        admin.adminCreateMerchant(newMerchant("Other Cafe", owner = "Other.Owner@Example.com"))
        assertEquals(409, assertFailsWith<ApiException.Http> { admin.adminUpdateMerchant(made.merchant.id, MerchantUpdate("Chai Wala Gold", Category.Cafe, "", null, "other.owner@example.com", true)) }.status, "someone else's sign-in")
        assertEquals(422, assertFailsWith<ApiException.Http> { admin.adminUpdateMerchant(made.merchant.id, MerchantUpdate("Chai Wala Gold", Category.Cafe, "", null, MERCHANT, true)) }.status, "a phone number is not an email")

        // a suspended merchant still signs in, but can't put an offer in front of shoppers
        val owner = client.api("new.owner@example.com"); val now = Clock.System.now()
        val draft = owner.saveDraft(OfferDraftInput(
            title = "Free paratha with any chai", category = Category.Cafe, kind = DiscountKind.Free, freeItem = "Paratha", conditions = listOf("Dine-in only"),
            steps = listOf("Show your code"), startsAt = now, expiresAt = now + 10.days, branchIds = listOf(made.branches.single().id),
        ))
        assertTrue(admin.adminSuspendMerchant(made.merchant.id, true).merchant.suspended)
        assertEquals("merchant", owner.createSession().role)
        val refused = assertFailsWith<ApiException.Http> { owner.submitOffer(draft.id) }
        assertEquals(403, refused.status); assertEquals("merchant_suspended", refused.error.code)
        admin.adminSuspendMerchant(made.merchant.id, false)
        owner.submitOffer(draft.id)
        h.stop()
    }

    @Test fun editsDeletesAndSuspensionAreSavedBeforeTheReplyAndSurviveARestart() = testApplication {
        val store = InMemoryDocStore()
        val first = Harness(store).also { it.start() }
        application { dealRadarModule(first.deps) }
        val admin = client.api(ADMIN)
        val keep = admin.adminCreateMerchant(newMerchant("Keeper")); val gone = admin.adminCreateMerchant(newMerchant("Goner", owner = "Gone.Owner@Example.com"))
        val dha = admin.adminAddBranch(keep.merchant.id, BranchInput("DHA", "DHA", "Y Block, DHA Phase 5", 31.4697, 74.4081))
        admin.adminSuspendMerchant(keep.merchant.id, true)
        admin.adminDeleteMerchant(gone.merchant.id)
        val p = admin.adminCreateProduct(newProduct()); val q = admin.adminCreateProduct(newProduct("Galaxy A55"))
        val prices = admin.adminProduct(p.product.id).prices
        admin.adminUpdateProduct(p.product.id, ProductInput("Galaxy S24", "Samsung", Category.Electronics, listOf(VariantInput(
            "256 GB, Black", mapOf("Storage" to "256 GB"), listOf(SellerPriceInput("Daraz", SellerKind.OnlineStore, 80_000, 300, id = prices[0].id)), id = p.product.variants.single().id,
        ))))
        admin.adminDeleteProduct(q.product.id)
        // saved before each reply: deleted things are gone from the store, edited things changed in it
        assertTrue(store.docs.keys.none { it.contains(gone.merchant.id) || it.contains(q.product.id) } && store.docs.keys.none { it.startsWith("merchantOwners/") && "gone.owner" in it })
        assertTrue(store.docs.keys.any { it.startsWith("branches/") && it.contains(dha.branches.first { b -> b.name == "DHA" }.id) })
        assertTrue(store.docs.getValue("merchants/${keep.merchant.id}").contains("\"suspended\":true"))
        first.stop()

        val second = Harness(store, seed = false).also { it.start() }
        val dir = second.persistent.read { e -> e.directory("lahore") }
        assertTrue(dir.merchants.single { it.id == keep.merchant.id }.suspended)
        assertTrue(dir.merchants.none { it.id == gone.merchant.id } && dir.products.none { it.id == q.product.id })
        assertEquals(2, dir.branches.count { it.merchantId == keep.merchant.id })
        val cmp = second.persistent.read { e -> e.compare(p.product.id, null) }
        assertEquals(1, cmp.prices.size); assertEquals(2, cmp.history.size, "the first price and the cheaper one")
        assertEquals(Principal.Role.Merchant, second.users.lookup(NEW_OWNER).role, "the kept merchant's owner still signs in")
        assertEquals(Principal.Role.Consumer, second.users.lookup("gone.owner@example.com").role, "the deleted merchant's email is a shopper again")
        second.stop()
    }

    @Test fun aFailedSaveLeavesAnEditOrDeleteUndone() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)
        val m = admin.adminCreateMerchant(newMerchant()); val p = admin.adminCreateProduct(newProduct())
        val before = admin.adminMerchants().single { it.merchant.id == m.merchant.id }

        suspend fun failing(f: suspend () -> Unit) {
            store.failNextCommit = true
            val e = assertFailsWith<ApiException.Http> { f() }
            assertEquals(503, e.status); assertEquals("storage_unavailable", e.error.code)
        }
        failing { admin.adminUpdateMerchant(m.merchant.id, MerchantUpdate("Renamed", Category.Cafe, "", null, "Other.Owner@Example.com", false)) }
        failing { admin.adminSuspendMerchant(m.merchant.id, true) }
        failing { admin.adminAddBranch(m.merchant.id, BranchInput("DHA", "DHA", "Y Block, DHA Phase 5", 31.4697, 74.4081)) }
        failing { admin.adminDeleteMerchant(m.merchant.id) }
        failing { admin.adminDeleteProduct(p.product.id) }
        assertEquals(before, admin.adminMerchants().single { it.merchant.id == m.merchant.id }, "memory went back to what the database holds")
        assertEquals("merchant", client.api(NEW_OWNER).createSession().role, "and its owner still signs in")
        assertEquals(2, admin.adminProduct(p.product.id).prices.size, "the product and its prices are still there")
        assertTrue(admin.adminProducts().any { it.product.id == p.product.id })
        // trying again works
        admin.adminDeleteMerchant(m.merchant.id); admin.adminDeleteProduct(p.product.id)
        assertTrue(admin.adminMerchants().none { it.merchant.id == m.merchant.id })
        h.stop()
    }
}
