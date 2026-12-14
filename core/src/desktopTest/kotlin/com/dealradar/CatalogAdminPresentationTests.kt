package com.dealradar

import com.dealradar.data.repo.AuthRepository
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.SellerKind
import com.dealradar.data.repo.MerchantRepository
import com.dealradar.presentation.AdminAuditViewModel
import com.dealradar.presentation.AdminMerchantFormViewModel
import com.dealradar.presentation.AdminMerchantViewModel
import com.dealradar.presentation.PendingAction
import com.dealradar.presentation.AdminMerchantsViewModel
import com.dealradar.presentation.AdminProductFormViewModel
import com.dealradar.presentation.AdminProductsViewModel
import com.dealradar.presentation.AdminSampleDataViewModel
import com.dealradar.presentation.MerchantEditorViewModel
import com.dealradar.domain.model.OfferState
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The DealRadar team's forms for adding merchants and products, from typing to the server's answer. */
class CatalogAdminPresentationTests {
    private val limit = 60.seconds

    private fun AdminMerchantFormViewModel.fillValid(name: String = "Chai Wala", owner: String = "Chai.Owner@Example.com") {
        onName(name); onCategory(Category.Cafe); onTagline("Tea and parathas"); onOwnerEmail(owner)
        onBranchName("Gulberg"); onArea("Gulberg"); onAddress("Main Boulevard, Gulberg III"); useCityCentre()
    }

    private fun AdminProductFormViewModel.fillValid(name: String = "Galaxy S24") {
        onName(name); onBrand("Samsung"); onCategory(Category.Electronics)
        updateVariant(0) { copy(label = "256 GB, Black", specs = "RAM: 8 GB, Storage: 256 GB") }
        updatePrice(0, 0) { copy(seller = "Daraz", price = "90000", delivery = "300") }
    }

    @Test fun shoppersAreAskedToSignInAndAnAdminSignInOpensEveryAdminScreen() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        assertFalse(vm.state.value.signedIn)
        assertTrue(vm.state.value.demo)
        env.signInAsAdmin()
        assertTrue(vm.state.first { it.signedIn }.signedIn)
        assertFalse(env.vm<AdminProductsViewModel>(backgroundScope).state.value.let { !it.signedIn }, "the session is shared by every admin screen")
    }

    @Test fun noOneIsAnAdminByDefaultAndOnlyAnAdminSignInUnlocksTheAdminScreens() = runTest(timeout = limit) {
        val env = Env()
        // Every admin screen's view-model, on a fresh device: the demo build has no button that signs anyone in as an admin.
        class Screen(val name: String, val signedIn: () -> Boolean, val waitUntilOpen: suspend () -> Unit)
        fun <S> screen(name: String, state: kotlinx.coroutines.flow.StateFlow<S>, open: (S) -> Boolean) =
            Screen(name, { open(state.value) }, { state.first { open(it) } })
        val screens = listOf(
            env.vm<com.dealradar.presentation.AdminViewModel>(backgroundScope).let { screen("review queue", it.state) { s -> s.signedIn } },
            env.vm<com.dealradar.presentation.AdminRevenueViewModel>(backgroundScope).let { screen("ad revenue", it.state) { s -> s.signedIn } },
            env.vm<AdminMerchantsViewModel>(backgroundScope).let { screen("merchants", it.state) { s -> s.signedIn } },
            env.vm<AdminProductsViewModel>(backgroundScope).let { screen("products", it.state) { s -> s.signedIn } },
            env.vm<AdminAuditViewModel>(backgroundScope).let { screen("activity log", it.state) { s -> s.signedIn } },
            env.vm<AdminMerchantFormViewModel>(backgroundScope).let { screen("merchant form", it.state) { s -> s.signedIn } },
            env.vm<AdminProductFormViewModel>(backgroundScope, null).let { screen("product form", it.state) { s -> s.signedIn } },
            env.vm<AdminMerchantViewModel>(backgroundScope, "m_brew").let { screen("merchant page", it.state) { s -> s.signedIn } },
        )
        for (sc in screens) assertFalse(sc.signedIn(), "${sc.name} is locked on a fresh device")
        assertNull(env.get<AuthRepository>().session.value, "a fresh device is signed out")

        // Signing in as a merchant (the demo still offers that one-tap path for trying merchant screens) unlocks nothing of the team's.
        env.get<MerchantRepository>().signInDemoMerchant()
        assertEquals("merchant", env.get<AuthRepository>().session.first { it != null }!!.role)
        // Give every screen real time to react to the new session (they follow it asynchronously), so "still locked" is a result and not just "not updated yet".
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(400) }
        for (sc in screens) assertFalse(sc.signedIn(), "${sc.name} stays locked for a merchant")

        // Only a real admin sign-in (number and code, through the session) opens them, all at once.
        env.signInAsAdmin()
        assertEquals("admin", env.get<AuthRepository>().session.first { it?.role == "admin" }!!.role)
        for (sc in screens) { sc.waitUntilOpen(); assertTrue(sc.signedIn(), "${sc.name} opens for an admin") }
    }

    @Test fun theDemoAppHasNoAdminAccountSoSigningInWithTheOldDemoNumberUnlocksNothing() = runTest(timeout = limit) {
        val env = Env(shippedDemo = true)          // the demo server exactly as the app ships it
        val queue = env.vm<com.dealradar.presentation.AdminViewModel>(backgroundScope)
        val merchants = env.vm<AdminMerchantsViewModel>(backgroundScope)
        val revenue = env.vm<com.dealradar.presentation.AdminRevenueViewModel>(backgroundScope)
        val auth = env.get<AuthRepository>()
        auth.requestOtp("+92 300 0000000")
        assertEquals("consumer", auth.verify("+92 300 0000000", com.dealradar.data.remote.MockBackend.DEMO_OTP).role, "the old demo admin number is a shopper now")
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(400) }   // let every screen react to the new session
        assertFalse(queue.state.value.signedIn); assertFalse(merchants.state.value.signedIn); assertFalse(revenue.state.value.signedIn)
        // and the test-only admin of the other test servers does not leak into the shipped one
        assertEquals("consumer", auth.verify("+92 300 0000000", com.dealradar.data.remote.MockBackend.DEMO_OTP).role)
    }

    @Test fun theMerchantFormExplainsWhatIsWrongAndSendsNothingUntilItIsRight() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        env.signInAsAdmin(); vm.state.first { it.signedIn }
        vm.create()
        val empty = vm.state.value
        assertNull(empty.created); assertTrue(empty.errors.any { it.startsWith("Merchant name") } && empty.errors.any { it.startsWith("Owner's email") })
        assertTrue(empty.errors.any { it.startsWith("Latitude") } && empty.errors.any { it.startsWith("Longitude") }, "numbers that aren't numbers")
        assertFalse(empty.errors.any { it.startsWith("Location") }, "no second complaint about a place that can't be judged yet")

        vm.onLat("74.3587"); vm.onLon("31.5204")   // swapped
        vm.fillValid(); vm.onLat("74.3587"); vm.onLon("31.5204")
        vm.create()
        assertTrue(vm.state.value.errors.any { it.startsWith("Location") })
        assertEquals(0, env.vm<AdminMerchantsViewModel>(backgroundScope).state.first { !it.loading }.items.count { it.merchant.name == "Chai Wala" }, "nothing was sent")

        vm.useCityCentre()
        assertTrue(vm.state.value.errors.isEmpty(), "typing clears the old complaints")
    }

    @Test fun anAddedMerchantAppearsInTheListAndItsOwnerCanSignInAsIt() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        env.signInAsAdmin(); vm.state.first { it.signedIn }
        vm.fillValid()
        vm.create()
        val made = vm.state.first { it.created != null }.created!!
        assertEquals("Chai Wala", made.merchant.name)
        assertEquals(listOf("chai.owner@example.com"), made.ownerEmails)

        val list = env.vm<AdminMerchantsViewModel>(backgroundScope).state.first { it.signedIn && !it.loading && it.items.isNotEmpty() }
        assertTrue(list.items.any { it.merchant.id == made.merchant.id })

        // the same email again is turned away with the server's own words, and the form stays open to fix
        val again = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        again.fillValid(name = "Another Place")
        again.create()
        assertTrue(again.state.first { it.error != null }.error!!.contains("already signs in"))
        assertNull(again.state.value.created)

        // and that email is what signs in as the merchant (the server decides the role from the Google or Apple email)
        assertEquals(made.merchant.id, env.get<com.dealradar.data.remote.MockBackend>().merchantOwnedBy("Chai.Owner@Example.com"))

        // "add another" gives a clean form but keeps the person signed in
        vm.another()
        assertEquals("", vm.state.value.name); assertNull(vm.state.value.created)
    }

    @Test fun specsAreReadFromPlainText() {
        assertEquals(emptyMap(), AdminProductFormViewModel.parseSpecs("  "))
        assertEquals(mapOf("RAM" to "8 GB", "Storage" to "256 GB"), AdminProductFormViewModel.parseSpecs("RAM: 8 GB, Storage = 256 GB"))
        assertEquals(mapOf("A" to "1", "B" to "2", "C" to "3"), AdminProductFormViewModel.parseSpecs("A: 1\nB: 2; C:3"))
        assertEquals(mapOf("Size" to "6.2: inch"), AdminProductFormViewModel.parseSpecs("Size: 6.2: inch"), "only the first colon splits")
        assertNull(AdminProductFormViewModel.parseSpecs("just words"))
        assertNull(AdminProductFormViewModel.parseSpecs("RAM:"))
        assertNull(AdminProductFormViewModel.parseSpecs(": 8 GB"))
    }

    @Test fun theProductFormGrowsAndShrinksWithinItsLimits() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminProductFormViewModel>(backgroundScope, null)
        assertEquals(1, vm.state.value.variants.size); assertEquals(1, vm.state.value.variants[0].prices.size)
        vm.removeVariant(0); vm.removePrice(0, 0)
        assertEquals(1, vm.state.value.variants.size, "always at least one variant"); assertEquals(1, vm.state.value.variants[0].prices.size, "and one price")
        repeat(20) { vm.addVariant() }
        assertEquals(8, vm.state.value.variants.size)
        repeat(20) { vm.addPrice(2) }
        assertEquals(10, vm.state.value.variants[2].prices.size)
        vm.removeVariant(0)
        assertEquals(7, vm.state.value.variants.size)
        assertEquals(10, vm.state.value.variants[1].prices.size, "removing one variant leaves the others as they were")
        vm.updatePrice(1, 3) { copy(seller = "Mall", kind = SellerKind.LocalShop, condition = ItemCondition.Used, inStock = false) }
        val p = vm.state.value.variants[1].prices[3]
        assertEquals("Mall", p.seller); assertEquals(SellerKind.LocalShop, p.kind); assertFalse(p.inStock)
        assertEquals("", vm.state.value.variants[1].prices[2].seller)
    }

    @Test fun theProductFormExplainsWhatIsWrongThenAddsTheProduct() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminProductFormViewModel>(backgroundScope, null)
        env.signInAsAdmin(); vm.state.first { it.signedIn }

        vm.create()
        assertNull(vm.state.value.created)
        assertTrue(vm.state.value.errors.any { it.startsWith("Product name") } && vm.state.value.errors.any { it.contains("Variant 1 label") })

        vm.fillValid()
        vm.updatePrice(0, 0) { copy(price = "ninety") }
        vm.create()
        assertTrue(vm.state.value.errors.single().contains("price: enter whole rupees"), vm.state.value.errors.toString())
        vm.updatePrice(0, 0) { copy(price = "90000") }
        vm.updateVariant(0) { copy(specs = "no colon here") }
        vm.create()
        assertTrue(vm.state.value.errors.single().contains("specs"))
        vm.updateVariant(0) { copy(specs = "RAM: 8 GB, Storage: 256 GB") }

        vm.addPrice(0)
        vm.updatePrice(0, 1) { copy(seller = "Telemart", price = "88500", fees = "250", inStock = true) }
        vm.addVariant()
        vm.updateVariant(1) { copy(label = "512 GB, Black") }
        vm.updatePrice(1, 0) { copy(seller = "Daraz", price = "110000", url = "https://www.daraz.pk/s24") }
        vm.create()
        val made = vm.state.first { it.created != null }.created!!
        assertEquals("Samsung", made.product.brand); assertEquals(2, made.product.variants.size); assertEquals(3, made.sellerPrices)
        assertEquals(mapOf("RAM" to "8 GB", "Storage" to "256 GB"), made.product.variants[0].attributes)

        val list = env.vm<AdminProductsViewModel>(backgroundScope).state.first { it.signedIn && !it.loading && it.items.isNotEmpty() }
        assertNotNull(list.items.firstOrNull { it.product.id == made.product.id })

        // the same product again is refused with the server's words
        val again = env.vm<AdminProductFormViewModel>(backgroundScope, null)
        again.fillValid(name = "  galaxy   s24 ")
        again.create()
        assertTrue(again.state.first { it.error != null }.error!!.contains("already in the catalogue"))
    }

    // ---- changing what is already there ------------------------------------------------------------------------------

    /** Signs in the demo admin and adds a merchant through the real form, so there is something to change. */
    private suspend fun kotlinx.coroutines.test.TestScope.addMerchant(env: Env, name: String = "Chai Wala", owner: String = "Chai.Owner@Example.com"): String {
        val form = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        env.signInAsAdmin(); form.state.first { it.signedIn }
        form.fillValid(name, owner); form.create()
        return form.state.first { it.created != null }.created!!.merchant.id
    }

    @Test fun theMerchantScreenLoadsTheMerchantAndSavesChangesOrExplainsWhatIsWrong() = runTest(timeout = limit) {
        val env = Env()
        val id = addMerchant(env)
        val vm = env.vm<AdminMerchantViewModel>(backgroundScope, id)
        val loaded = vm.state.first { it.merchant != null }
        assertEquals("Chai Wala", loaded.name); assertEquals("", loaded.ownerEmail, "the email is only filled in to change it")
        assertEquals(listOf("chai.owner@example.com"), loaded.merchant!!.ownerEmails)

        vm.onName(" "); vm.save()
        assertTrue(vm.state.value.errors.any { it.startsWith("Merchant name") }, "nothing is sent while the form is wrong")
        assertEquals("Chai Wala", env.get<MerchantRepository>().adminMerchants().first { it.merchant.id == id }.merchant.name)

        vm.onName("Chai Wala Gold"); vm.onVerified(true); vm.onTagline("Now with samosas"); vm.save()
        val saved = vm.state.first { !it.busy && it.merchant?.merchant?.name == "Chai Wala Gold" }
        assertTrue(saved.merchant!!.merchant.verified); assertEquals("Now with samosas", saved.tagline); assertTrue(saved.errors.isEmpty())

        vm.onOwnerEmail("New.Owner@Example.com"); vm.save()
        assertEquals(listOf("new.owner@example.com"), vm.state.first { !it.busy && it.merchant?.ownerEmails == listOf("new.owner@example.com") }.merchant!!.ownerEmails)
        assertEquals("", vm.state.value.ownerEmail, "the box empties once the email has changed")

        vm.onOwnerEmail("not an email"); vm.save()
        assertTrue(vm.state.first { it.errors.isNotEmpty() }.errors.any { it.startsWith("Owner's email") }, "nothing is sent while the email is wrong")
        assertEquals(listOf("new.owner@example.com"), vm.state.value.merchant!!.ownerEmails)
    }

    @Test fun suspendingAndReinstatingAndTheBranchesOfAMerchant() = runTest(timeout = limit) {
        val env = Env()
        val id = addMerchant(env)
        val vm = env.vm<AdminMerchantViewModel>(backgroundScope, id)
        vm.state.first { it.merchant != null }

        vm.setSuspended(true)
        assertTrue(vm.state.first { it.merchant?.merchant?.suspended == true }.merchant!!.merchant.suspended)
        vm.setSuspended(false)
        assertFalse(vm.state.first { it.merchant?.merchant?.suspended == false && !it.busy }.merchant!!.merchant.suspended)

        vm.addBranch()
        assertNotNull(vm.state.value.branch)
        vm.saveBranch()
        assertTrue(vm.state.value.branchErrors.any { it.startsWith("Branch name") } && vm.state.value.branchErrors.any { it.startsWith("Latitude") }, "an empty branch is explained, not sent")
        vm.onBranchName("DHA"); vm.onBranchArea("DHA Phase 5"); vm.onBranchAddress("Y Block, DHA Phase 5"); vm.useCityCentre()
        vm.onBranchLat("0"); vm.onBranchLon("0")
        vm.saveBranch()
        assertTrue(vm.state.value.branchErrors.any { it.startsWith("Location") })
        vm.useCityCentre(); vm.saveBranch()
        val two = vm.state.first { it.branch == null && !it.busy && it.merchant?.branches?.size == 2 }
        assertEquals(listOf("DHA", "Gulberg"), two.merchant!!.branches.map { it.name })

        val dha = two.merchant!!.branches.first { it.name == "DHA" }
        vm.editBranch(dha.id)
        assertEquals("DHA", vm.state.value.branch!!.name); assertEquals(dha.id, vm.state.value.branch!!.id)
        vm.onBranchName("DHA Phase 6"); vm.saveBranch()
        assertEquals(listOf("DHA Phase 6", "Gulberg"), vm.state.first { it.branch == null && !it.busy && it.merchant?.branches?.any { b -> b.name == "DHA Phase 6" } == true }.merchant!!.branches.map { it.name })
        vm.addBranch(); vm.cancelBranch(); assertNull(vm.state.value.branch)

        // removing asks first, and can be called off
        vm.askRemoveBranch(dha.id)
        assertEquals(PendingAction.RemoveBranch(dha.id, "DHA Phase 6"), vm.state.value.pending)
        vm.cancelPending(); assertNull(vm.state.value.pending)
        assertEquals(2, vm.state.value.merchant!!.branches.size)
        vm.askRemoveBranch(dha.id); vm.confirm()
        assertEquals(1, vm.state.first { it.pending == null && !it.busy && it.merchant?.branches?.size == 1 }.merchant!!.branches.size)

        // the last branch stays, and the server says why
        vm.askRemoveBranch(vm.state.value.merchant!!.branches.single().id); vm.confirm()
        val refused = vm.state.first { it.error != null }
        assertTrue(refused.error!!.contains("at least one branch")); assertNull(refused.pending)
        assertEquals(1, refused.merchant!!.branches.size)
    }

    @Test fun deletingAMerchantAsksTwiceAndAMerchantWithHistoryIsRefusedInPlainWords() = runTest(timeout = limit) {
        val env = Env()
        val id = addMerchant(env)
        val vm = env.vm<AdminMerchantViewModel>(backgroundScope, id)
        vm.state.first { it.merchant != null }
        vm.confirm()   // pressing the confirm button with nothing asked does nothing
        assertFalse(vm.state.value.deleted)
        vm.askDeleteMerchant(); assertEquals(PendingAction.DeleteMerchant, vm.state.value.pending)
        vm.cancelPending(); assertFalse(vm.state.value.deleted)
        vm.askDeleteMerchant(); vm.confirm()
        assertTrue(vm.state.first { it.deleted }.deleted)
        assertTrue(env.vm<AdminMerchantsViewModel>(backgroundScope).state.first { it.signedIn && !it.loading }.items.none { it.merchant.id == id })

        // a demo merchant with ad money can't be deleted
        val brew = env.vm<AdminMerchantViewModel>(backgroundScope, "m_brew")
        brew.state.first { it.merchant != null }
        brew.askDeleteMerchant(); brew.confirm()
        val refused = brew.state.first { it.error != null }
        assertFalse(refused.deleted); assertNull(refused.pending)
        assertTrue(refused.error!!.contains("Suspend it instead"), refused.error)
    }

    @Test fun anAdminWhoIsNotSignedInSeesNothingOfAMerchantOrAProduct() = runTest(timeout = limit) {
        val env = Env()
        val m = env.vm<AdminMerchantViewModel>(backgroundScope, "m_brew")
        val p = env.vm<AdminProductFormViewModel>(backgroundScope, "p_nova")
        assertFalse(m.state.value.signedIn); assertNull(m.state.value.merchant); assertFalse(m.state.value.loading)
        assertFalse(p.state.value.signedIn); assertEquals("", p.state.value.name); assertFalse(p.state.value.loading)
        env.signInAsAdmin()
        assertEquals("Brew & Co", m.state.first { it.merchant != null }.name)
        assertEquals("Nova", p.state.first { it.signedIn }.let { p.state.first { s -> s.name.isNotEmpty() } }.name.take(4))
    }

    @Test fun theProductScreenFillsFromTheStoredProductSavesPriceChangesAndDeletes() = runTest(timeout = limit) {
        val env = Env()
        val create = env.vm<AdminProductFormViewModel>(backgroundScope, null)
        env.signInAsAdmin(); create.state.first { it.signedIn }
        create.fillValid(); create.addPrice(0); create.updatePrice(0, 1) { copy(seller = "Telemart", price = "88500", fees = "250") }
        create.create()
        val id = create.state.first { it.created != null }.created!!.product.id

        val vm = env.vm<AdminProductFormViewModel>(backgroundScope, id)
        val loaded = vm.state.first { it.editing && !it.loading && it.name.isNotEmpty() }
        assertEquals("Galaxy S24", loaded.name); assertEquals("Samsung", loaded.brand)
        val v = loaded.variants.single()
        assertNotNull(v.id); assertEquals("RAM: 8 GB, Storage: 256 GB", v.specs); assertEquals(2, v.prices.size)
        val daraz = v.prices.first { it.seller == "Daraz" }
        assertEquals("90000", daraz.price); assertEquals("300", daraz.delivery); assertEquals("", daraz.fees); assertNotNull(daraz.id); assertNotNull(daraz.checkedAt)
        assertEquals("250", v.prices.first { it.seller == "Telemart" }.fees)

        // a mistake is explained and nothing is sent
        vm.updatePrice(0, 0) { copy(price = "") }
        vm.save()
        assertTrue(vm.state.value.errors.any { it.contains("price") && it.contains("between") }, vm.state.value.errors.toString())
        // a price change is saved; the form shows what the server now holds, with the same ids
        vm.updatePrice(0, 0) { copy(price = "85000") }
        vm.addPrice(0); vm.updatePrice(0, 2) { copy(seller = "Mall", price = "91000") }
        vm.save()
        val after = vm.state.first { st -> !st.busy && st.variants.single().prices.let { ps -> ps.size == 3 && ps.all { p -> p.id != null } } }   // after the save, not before it
        assertEquals(v.id, after.variants.single().id)
        assertEquals("85000", after.variants.single().prices.first { it.id == daraz.id }.price)
        assertTrue(after.variants.single().prices.all { it.id != null }, "the new row has an id now")
        val reopened = env.vm<AdminProductFormViewModel>(backgroundScope, id).state.first { it.name.isNotEmpty() }
        assertEquals(3, reopened.variants.single().prices.size, "a fresh screen sees the same")

        // deleting asks twice
        vm.delete()
        assertFalse(vm.state.value.deleted, "no delete without the question being asked first")
        vm.askDelete(); vm.cancelDelete(); assertFalse(vm.state.value.confirmDelete)
        vm.askDelete(); vm.delete()
        assertTrue(vm.state.first { it.deleted }.deleted)
        assertTrue(env.vm<AdminProductsViewModel>(backgroundScope).state.first { it.signedIn && !it.loading }.items.none { it.product.id == id })
    }

    @Test fun theActivityLogShowsWhatTheTeamDidNewestFirstAndPagesBack() = runTest(timeout = limit) {
        val env = Env()
        val log = env.vm<AdminAuditViewModel>(backgroundScope)
        assertFalse(log.state.value.signedIn, "a visitor who isn't an admin sees nothing")
        assertEquals(emptyList(), log.state.value.entries)

        val id = addMerchant(env)   // signs the demo admin in and adds a merchant: the first entry
        log.reload()
        val signedIn = log.state.first { it.signedIn && !it.loading && it.entries.isNotEmpty() }
        assertEquals(listOf("merchant.create"), signedIn.entries.map { it.action })
        assertEquals("Added the merchant “Chai Wala”.", signedIn.entries.single().summary)
        assertFalse(signedIn.hasMore)

        val repo = env.get<MerchantRepository>()
        repeat(55) { repo.setMerchantSuspended(id, it % 2 == 0) }   // 55 more entries: 56 in all
        log.reload()
        val first = log.state.first { !it.loading && it.entries.size == 50 }
        assertTrue(first.hasMore); assertEquals(56L, first.entries.first().seq, "newest first")
        log.loadMore()
        val all = log.state.first { !it.loadingMore && it.entries.size == 56 }
        assertFalse(all.hasMore)
        assertEquals((56L downTo 1L).toList(), all.entries.map { it.seq }, "every entry once, in order, with no gaps")
        log.loadMore()   // nothing older: harmless
        assertEquals(56, log.state.value.entries.size)
    }

    @Test fun anAdminPostsAnOfferForAMerchantItGoesLiveAndCanBePausedAndResumed() = runTest(timeout = limit) {
        val env = Env(); env.signInAsAdmin()
        val page = env.vm<AdminMerchantViewModel>(backgroundScope, "m_brew")
        val before = page.state.first { it.signedIn && !it.loading && it.merchant != null && it.offers.isNotEmpty() }
        val branches = before.merchant!!.branches
        assertTrue(branches.isNotEmpty())

        val editor = env.vm<MerchantEditorViewModel>(backgroundScope, null, "m_brew")
        editor.state.first { it.branches.isNotEmpty() }
        assertTrue(editor.state.value.branches.all { it.merchantId == "m_brew" }, "only this merchant's branches can be picked")
        editor.edit { it.copy(title = "Admin posted flat white deal", percent = 20, conditions = listOf("Dine-in only"), steps = listOf("Show your code")) }
        editor.toggleBranch(branches.first().id)
        editor.setSchedule(startInDays = 0, durationDays = 14)
        assertTrue(editor.state.value.readyToSubmit, editor.state.value.errors.toString())
        editor.submit()
        val posted = editor.state.first { it.done }.savedOffer!!
        assertEquals(OfferState.Active, posted.state, "an admin's post is live at once, with no second reviewer")

        page.loadOffers()
        val live = page.state.first { s -> s.offers.any { it.id == posted.id } }
        assertEquals(OfferState.Active, live.offers.first { it.id == posted.id }.state)

        page.setOfferPaused(posted.id, true)
        assertEquals(OfferState.Paused, page.state.first { s -> s.offers.firstOrNull { it.id == posted.id }?.state == OfferState.Paused && s.offerBusyId == null }.offers.first { it.id == posted.id }.state)
        page.setOfferPaused(posted.id, false)
        page.state.first { s -> s.offers.firstOrNull { it.id == posted.id }?.state == OfferState.Active && s.offerBusyId == null }
    }

    @Test fun postingForAMerchantNeedsAnAdminAndTheSampleDataButtonExistsOnlyWithoutAServer() = runTest(timeout = limit) {
        val env = Env()
        val editor = env.vm<MerchantEditorViewModel>(backgroundScope, null, "m_brew")
        editor.edit { it.copy(title = "Not allowed", percent = 20, conditions = listOf("x"), steps = listOf("y")) }
        editor.toggleBranch("b_brew_dha"); editor.setSchedule(0, 14)
        val told = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { env.get<com.dealradar.data.repo.MessageBus>().messages.first() }
        editor.submit()
        assertEquals(com.dealradar.data.repo.UiMessage.Kind.Error, told.await().kind, "the refusal is shown")
        assertFalse(editor.state.value.done, "nobody is signed in as an admin, so nothing is posted")
        assertTrue(env.get<com.dealradar.data.remote.MockBackend>().allLiveOffers().none { it.title == "Not allowed" })
        assertFalse(env.vm<AdminSampleDataViewModel>(backgroundScope).state.value.available, "the built-in demo and a server both have their own data")
    }
}
