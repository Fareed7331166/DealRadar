package com.dealradar.server

import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.EngineDocs
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.LiveDealRadarApi
import com.dealradar.data.remote.Principal
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventIn
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.BidModel
import com.dealradar.domain.model.CampaignInput
import com.dealradar.domain.model.LedgerKind
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PayMethod
import com.google.firebase.auth.FirebaseAuthException
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun rs(n: Long) = Money.rupees(n)

/** Real Firestore and real Firebase Authentication code paths, against Google's emulators. Skipped when they aren't running. */
class EmulatorTests {

    @BeforeTest fun clean() { if (Emulators.available) Emulators.reset() }

    @Test fun firestoreStoreRoundTripsAndKeepsBatchesAtomic() = kotlinx.coroutines.runBlocking {
        Emulators.require()
        val store = FirestoreDocStore(Emulators.firestore(Emulators.app()))
        assertEquals(emptyMap(), store.loadAll())
        store.commit(mapOf("offers/o_1" to """{"a":1}""", "merchants/m_1" to """{"b":2}""", "ledger/led_x" to "{}"), emptyList())
        assertEquals(setOf("offers/o_1", "merchants/m_1", "ledger/led_x"), store.loadAll().keys)
        store.commit(mapOf("offers/o_1" to """{"a":3}"""), listOf("ledger/led_x"))
        val after = store.loadAll()
        assertEquals("""{"a":3}""", after["offers/o_1"]); assertNull(after["ledger/led_x"])
        // a single transaction is limited; an oversized atomic commit is refused instead of half-applied
        val big = (1..500).associate { "offers/o_$it" to "{}" }
        assertFailsWith<IllegalArgumentException> { store.commit(big, emptyList()) }
        assertEquals(2, store.loadAll().size, "nothing from the refused commit was written")
        // the first import may be larger and is split up
        store.commit(big, emptyList(), atomic = false)
        assertEquals(502 - 1, store.loadAll().size)   // 500 offers (o_1 overwritten) + merchants/m_1
    }

    @Test fun theSeedCommandWritesTheSampleCatalogueToFirestoreOnceAndAServerServesIt() = testApplication {
        Emulators.require()
        val db = Emulators.firestore(Emulators.app())
        val store = FirestoreDocStore(db)
        val r = assertIs<DemoSeeding.Outcome.Seeded>(DemoSeeding.seed(store))
        assertTrue(r.total > 50 && (r.perCollection["products"] ?: 0) > 0)
        assertEquals(r.total, store.loadAll().size, "every document is in Firestore")
        assertIs<DemoSeeding.Outcome.NotEmpty>(DemoSeeding.seed(store), "a second run refuses")
        assertEquals(r.total, store.loadAll().size, "and adds nothing")
        val h = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
        application { dealRadarModule(h.deps) }
        assertTrue(client.api(null).directory("lahore").products.isNotEmpty(), "a server over that Firestore serves the products")
        h.stop()
    }

    @Test fun theSampleAdsGoIntoFirestoreOnceAndAServerServesThemAndKeepsTheirBillingAcrossARestart() = testApplication {
        Emulators.require()
        val db = Emulators.firestore(Emulators.app())
        val store = FirestoreDocStore(db)
        assertEquals(DemoSeeding.AdsOutcome.NoCatalogue(0), DemoSeeding.seedAds(store), "an empty Firestore has nothing to boost")
        DemoSeeding.seed(store)
        val seeded = assertIs<DemoSeeding.AdsOutcome.Seeded>(DemoSeeding.seedAds(store))
        assertEquals(8, seeded.campaigns)
        val docs = store.loadAll()
        assertEquals(8, docs.keys.count { it.startsWith("campaigns/") }); assertEquals(16, docs.keys.count { it.startsWith("ledger/") })
        assertEquals(DemoSeeding.AdsOutcome.AdsExist(24), DemoSeeding.seedAds(store), "a second run refuses")
        assertEquals(docs.size, store.loadAll().size, "and adds nothing")

        val first = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
        application { dealRadarModule(first.deps) }
        val ads = client.api(SHOPPER).decideAds(AdRequest(AdPlacement.Home, max = 9)).ads
        assertEquals(AdPolicy.HOME_MAX, ads.size, "a server over that Firestore fills Home with the sample ads")
        // a view is billed and written before the server stops; the next server still has the campaign and its spend
        val viewed = ads[0]
        assertEquals(1, client.api(SHOPPER).recordAdEvents(AdEventBatch("device-1", listOf(AdEventIn(viewed.id, AdEventType.Impression)))).accepted)
        first.stop()
        val second = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
        assertEquals(8, second.persistent.read { it.snapshot().campaigns.size })
        assertEquals(1, second.persistent.read { it.snapshot().campaigns.first { c -> c.id == viewed.campaignId }.impressions }, "the billed view survived the restart")
        assertEquals(Money.rupees(40_000), second.persistent.read { e -> e.snapshot().ledger.filter { it.entry.kind == LedgerKind.TopUp }.fold(Money.ZERO) { a, l -> a + l.entry.amount } })
        second.stop()
    }

    @Test fun aServerRestartOverFirestoreKeepsMoneyCampaignsAndCodes() = testApplication {
        Emulators.require()
        val db = Emulators.firestore(Emulators.app())
        val first = Harness(FirestoreDocStore(db)).also { it.start() }
        application { dealRadarModule(first.deps) }
        val admin = client.api(ADMIN); val merchant = client.api(MERCHANT)
        admin.adminCredit(AdminCreditRequest("m_karahi", rs(5000), PayMethod.BankTransfer, "FS-1"))
        val c = merchant.createCampaign(CampaignInput("o_karahi_family", BidModel.Cpm, rs(250), rs(2000), rs(500), 7))
        val red = client.api(SHOPPER).requestRedemption("o_karahi_family", null)
        first.stop()

        val second = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
        assertTrue(second.persistent.read { it.snapshot().campaigns.any { x -> x.id == c.id } })
        assertTrue(second.persistent.read { it.snapshot().redemptions.any { x -> x.redemption.code == red.code } })
        val balance = second.persistent.read { e -> e.merchantWallet(Principal(Principal.Role.Merchant, MERCHANT, "m_karahi")).balance }
        assertEquals(rs(3000), balance)
        // the stored documents are exactly the ones the engine writes
        val stored = FirestoreDocStore(db).loadAll()
        assertEquals(EngineDocs.encode(second.persistent.read { it.snapshot() }), stored)
        second.stop()
    }

    @Test fun userRolesComeFromFirestoreAndCannotBeSelfGranted() = testApplication {
        Emulators.require()
        val app = Emulators.app(); val db = Emulators.firestore(app)
        db.collection("users").document(MERCHANT).set(mapOf("role" to "merchant", "merchantId" to "m_karahi")).get()
        db.collection("users").document(SHOPPER_2).set(mapOf("role" to "merchant", "merchantId" to "m_does_not_exist")).get()
        val h = Harness().also { it.start() }
        val users = ResolvedUsers(FirestoreUserDirectory(db), setOf(ADMIN), merchantExists = { id -> h.persistent.read { e -> e.directory("").merchants.any { it.id == id } } })
        application { dealRadarModule(ServerDeps(h.persistent, FakeVerifier, users)) }
        assertEquals("merchant", client.api(MERCHANT).createSession().role)
        assertEquals("consumer", client.api(SHOPPER).createSession().role, "no users document: just a shopper")
        assertEquals("consumer", client.api(SHOPPER_2).createSession().role, "a merchant id that names no merchant grants nothing")
        assertEquals("admin", client.api(ADMIN).createSession().role)
        h.stop()
    }

    @Test fun deletingAnAccountRemovesTheFirebaseUserTheRoleDocumentAndTheRecordsInFirestore() = testApplication {
        Emulators.require()
        val app = Emulators.app(); val db = Emulators.firestore(app); val auth = Emulators.auth(app)
        val phone = "+923005550104"
        db.collection("users").document(phone).set(mapOf("role" to "consumer")).get()   // a role document: it names the person, so it must go too
        val h = Harness(FirestoreDocStore(db)).also { it.start(); it.verifier = FirebaseTokenVerifier(auth) }
        val users = ResolvedUsers(FirestoreUserDirectory(db), setOf("+923005550199"), { true })
        application { dealRadarModule(ServerDeps(h.persistent, h.verifier, users, FirebaseAccountEraser(auth, db) { users.forget(it) })) }

        val phoneAuth = EmulatorPhoneAuth()
        val api = LiveDealRadarApi(KtorDealRadarApi(client, token = { phoneAuth.idToken() }), phoneAuth)
        api.requestOtp(phone); api.verifyOtp(phone, phoneAuth.smsCodeFor(phone))
        val code = api.requestRedemption("o_brew_bogo", null)
        val uid = auth.getUserByPhoneNumber(phone).uid
        assertTrue(FirestoreDocStore(db).loadAll().any { phone in it.value }, "her number is in Firestore before")

        val erased = api.deleteMyAccount()
        assertEquals(1, erased.codesRemoved)
        assertFailsWith<FirebaseAuthException> { auth.getUser(uid) }
        assertFalse(db.collection("users").document(phone).get().get().exists(), "the role document is deleted")
        val stored = FirestoreDocStore(db).loadAll()
        assertTrue(stored.none { phone in it.key || phone in it.value }, "no stored document mentions her number")
        assertTrue(stored.keys.none { code.code in it }, "and her code's document is deleted from Firestore itself")

        // erasing again, as a retry would if the person's token still verified, finds the Firebase user already gone and counts that as done
        FirebaseAccountEraser(auth, db).erase(uid, phone)

        // the same number can join again as a brand new person
        val again = EmulatorPhoneAuth()
        val api2 = LiveDealRadarApi(KtorDealRadarApi(client, token = { again.idToken() }), again)
        api2.requestOtp(phone)
        assertEquals("consumer", api2.verifyOtp(phone, again.smsCodeFor(phone)).role)
        h.stop()
    }

    @Test fun phoneSignInWithARealOneTimeCodeWorksEndToEnd() = testApplication {
        Emulators.require()
        val app = Emulators.app(); val db = Emulators.firestore(app)
        db.collection("users").document("+923005550101").set(mapOf("role" to "merchant", "merchantId" to "m_karahi")).get()
        val h = Harness().also { it.start(); it.verifier = FirebaseTokenVerifier(Emulators.auth(app)) }
        val users = ResolvedUsers(FirestoreUserDirectory(db), setOf("+923005550199"), { true })
        application { dealRadarModule(ServerDeps(h.persistent, h.verifier, users)) }

        val phoneAuth = EmulatorPhoneAuth()
        val api = LiveDealRadarApi(KtorDealRadarApi(client, token = { phoneAuth.idToken() }), phoneAuth)

        // before sign-in the app is an ordinary anonymous visitor
        assertTrue(api.feed("lahore", null, null, 10).offers.isNotEmpty())
        assertEquals(401, assertFailsWith<ApiException.Http> { api.merchantOffers() }.status)

        // a wrong code is refused by Firebase, and the app's error is something a person can read
        api.requestOtp("+923005550101")
        val wrong = assertFailsWith<ApiException.Http> { api.verifyOtp("+923005550101", "000000") }
        assertEquals("invalid_code", wrong.error.code)

        // the real code works: the token Firebase issued is accepted by the server, which says this phone is a merchant
        val session = api.verifyOtp("+923005550101", phoneAuth.smsCodeFor("+923005550101"))
        assertEquals("merchant", session.role); assertEquals("m_karahi", session.merchantId)
        assertTrue(api.merchantOffers().isNotEmpty())
        assertEquals(403, assertFailsWith<ApiException.Http> { api.adminQueue() }.status)

        // a different phone gets a shopper account and can redeem
        val shopper = EmulatorPhoneAuth()
        val shopperApi = LiveDealRadarApi(KtorDealRadarApi(client, token = { shopper.idToken() }), shopper)
        shopperApi.requestOtp("+923005550102")
        assertEquals("consumer", shopperApi.verifyOtp("+923005550102", shopper.smsCodeFor("+923005550102")).role)
        assertNotNull(shopperApi.requestRedemption("o_brew_bogo", null).code)

        // the bootstrap admin from ADMIN_PHONES
        val boss = EmulatorPhoneAuth()
        val bossApi = LiveDealRadarApi(KtorDealRadarApi(client, token = { boss.idToken() }), boss)
        bossApi.requestOtp("+923005550199")
        assertEquals("admin", bossApi.verifyOtp("+923005550199", boss.smsCodeFor("+923005550199")).role)
        bossApi.adminQueue()

        // signing out ends it
        phoneAuth.signOut()
        assertEquals(401, assertFailsWith<ApiException.Http> { api.merchantOffers() }.status)
        h.stop()
    }

    @Test fun aMerchantAddedByTheTeamIsSavedInFirestoreAndItsOwnerSignsInWithARealCode() {
        Emulators.require()
        val app = Emulators.app(); val db = Emulators.firestore(app)
        lateinit var made: com.dealradar.domain.model.AdminMerchant
        lateinit var product: com.dealradar.domain.model.AdminProduct

        // 1st server: the team adds a merchant and a product
        testApplication {
            val first = Harness(FirestoreDocStore(db)).also { it.start() }
            application { dealRadarModule(first.deps) }
            made = client.api(ADMIN).adminCreateMerchant(newMerchant("Emulator Cafe", owner = "Emu.Owner@Example.com"))
            product = client.api(ADMIN).adminCreateProduct(newProduct("Emulator Phone"))
            first.stop()
        }

        // 2nd server (a restart, nothing seeded): reads them back from Firestore, and the owner signs in with a Google token the Firebase emulator issued
        testApplication {
            // the documents are really in Firestore, including the owner mapping that grants the merchant role
            val stored = FirestoreDocStore(db).loadAll()
            assertTrue(stored.keys.any { it.startsWith("merchants/${made.merchant.id}") })
            assertTrue(stored.keys.any { it.startsWith("merchantOwners/") })
            assertTrue(stored.keys.any { it.startsWith("products/${product.product.id}") })

            val second = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
            second.verifier = FirebaseTokenVerifier(Emulators.auth(app))
            assertEquals(EngineDocs.encode(second.persistent.read { it.snapshot() }), stored, "what was read back is exactly what was written")
            val users = ResolvedUsers(
                FirestoreUserDirectory(db), setOf(ADMIN), { id -> second.persistent.read { e -> e.directory("").merchants.any { it.id == id } } },
                ownerOf = { phone -> second.persistent.read { e -> e.merchantOwnedBy(phone) } },
            )
            application { dealRadarModule(ServerDeps(second.persistent, second.verifier, users)) }
            // the owner signs in with Google (the emulator stands in for Google's sheet) using the email the admin typed, in any case
            val api = KtorDealRadarApi(client, token = { Emulators.signInWithIdp("google.com", "g-emu-owner", "emu.owner@example.com", true) })
            val session = api.createSession()
            assertEquals("merchant", session.role); assertEquals(made.merchant.id, session.merchantId)
            assertEquals(403, assertFailsWith<ApiException.Http> { api.adminMerchants() }.status, "owning a merchant doesn't make anyone an admin")
            second.stop()
        }
    }

    @Test fun editsAndDeletesReachFirestoreAndNothingComesBackAfterARestart() = testApplication {
        Emulators.require()
        val db = Emulators.firestore(Emulators.app())
        val first = Harness(FirestoreDocStore(db)).also { it.start() }
        application { dealRadarModule(first.deps) }
        val admin = client.api(ADMIN)
        val keep = admin.adminCreateMerchant(newMerchant("Emulator Keep", owner = "emu.keep@example.com"))
        val gone = admin.adminCreateMerchant(newMerchant("Emulator Gone", owner = "emu.gone@example.com"))
        val extra = admin.adminAddBranch(keep.merchant.id, com.dealradar.domain.model.BranchInput("DHA", "DHA", "Y Block, DHA Phase 5", 31.4697, 74.4081))
        val p = admin.adminCreateProduct(newProduct("Emulator Phone")); val q = admin.adminCreateProduct(newProduct("Emulator Tablet"))
        admin.adminUpdateMerchant(keep.merchant.id, com.dealradar.domain.model.MerchantUpdate("Emulator Kept", com.dealradar.domain.model.Category.Cafe, "", null, "", true))
        admin.adminSuspendMerchant(keep.merchant.id, true)
        admin.adminDeleteBranch(extra.branches.first { it.name == "DHA" }.id)
        admin.adminDeleteMerchant(gone.merchant.id)
        admin.adminDeleteProduct(q.product.id)
        first.stop()

        // what Firestore holds is exactly what the engine says, with the deleted documents really gone
        val stored = FirestoreDocStore(db).loadAll()
        assertTrue(stored.keys.none { it.contains(gone.merchant.id) || it.contains(q.product.id) } && stored.keys.none { it.startsWith("merchantOwners/") && "emu.gone" in it })
        assertTrue(stored.getValue("merchants/${keep.merchant.id}").contains("Emulator Kept") && stored.getValue("merchants/${keep.merchant.id}").contains("\"suspended\":true"))

        val second = Harness(FirestoreDocStore(db), seed = false).also { it.start() }
        val dir = second.persistent.read { it.directory("lahore") }
        assertTrue(dir.merchants.any { it.id == keep.merchant.id && it.suspended } && dir.merchants.none { it.id == gone.merchant.id })
        assertTrue(dir.products.any { it.id == p.product.id } && dir.products.none { it.id == q.product.id })
        assertEquals(1, dir.branches.count { it.merchantId == keep.merchant.id })
        assertEquals(EngineDocs.encode(second.persistent.read { it.snapshot() }), stored)
        second.stop()
    }

    @Test fun forgedAndForeignTokensAreRejectedByTheAdminSdk() = kotlinx.coroutines.runBlocking {
        Emulators.require()
        val phoneAuth = EmulatorPhoneAuth()
        phoneAuth.sendCode("+923005550103"); phoneAuth.confirmCode(phoneAuth.smsCodeFor("+923005550103"))
        val token = phoneAuth.idToken()!!
        val mine = FirebaseTokenVerifier(Emulators.auth(Emulators.app()))
        assertEquals("+923005550103", mine.verify(token)?.phone)
        assertNull(mine.verify("garbage"))
        // a token issued for another Firebase project must not work here
        val other = FirebaseTokenVerifier(Emulators.auth(Emulators.app("some-other-project")))
        assertNull(other.verify(token))
    }
}
