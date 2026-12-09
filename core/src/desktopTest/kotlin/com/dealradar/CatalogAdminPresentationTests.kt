package com.dealradar

import com.dealradar.data.repo.AuthRepository
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.SellerKind
import com.dealradar.presentation.AdminMerchantFormViewModel
import com.dealradar.presentation.AdminMerchantsViewModel
import com.dealradar.presentation.AdminProductFormViewModel
import com.dealradar.presentation.AdminProductsViewModel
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

    private fun AdminMerchantFormViewModel.fillValid(name: String = "Chai Wala", owner: String = "0300 1234567") {
        onName(name); onCategory(Category.Cafe); onTagline("Tea and parathas"); onOwnerPhone(owner)
        onBranchName("Gulberg"); onArea("Gulberg"); onAddress("Main Boulevard, Gulberg III"); useCityCentre()
    }

    private fun AdminProductFormViewModel.fillValid(name: String = "Galaxy S24") {
        onName(name); onBrand("Samsung"); onCategory(Category.Electronics)
        updateVariant(0) { copy(label = "256 GB, Black", specs = "RAM: 8 GB, Storage: 256 GB") }
        updatePrice(0, 0) { copy(seller = "Daraz", price = "90000", delivery = "300") }
    }

    @Test fun shoppersAreAskedToSignInAndOneTapDoesItInTheDemo() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        assertFalse(vm.state.value.signedIn)
        assertTrue(vm.state.value.demo)
        vm.signInDemo()
        assertTrue(vm.state.first { it.signedIn }.signedIn)
        assertFalse(env.vm<AdminProductsViewModel>(backgroundScope).state.value.let { !it.signedIn }, "the session is shared by every admin screen")
    }

    @Test fun theMerchantFormExplainsWhatIsWrongAndSendsNothingUntilItIsRight() = runTest(timeout = limit) {
        val env = Env()
        val vm = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        vm.signInDemo(); vm.state.first { it.signedIn }
        vm.create()
        val empty = vm.state.value
        assertNull(empty.created); assertTrue(empty.errors.any { it.startsWith("Merchant name") } && empty.errors.any { it.startsWith("Owner's mobile number") })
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
        vm.signInDemo(); vm.state.first { it.signedIn }
        vm.fillValid()
        vm.create()
        val made = vm.state.first { it.created != null }.created!!
        assertEquals("Chai Wala", made.merchant.name)
        assertEquals(listOf("+923001234567"), made.ownerPhones)

        val list = env.vm<AdminMerchantsViewModel>(backgroundScope).state.first { it.signedIn && !it.loading && it.items.isNotEmpty() }
        assertTrue(list.items.any { it.merchant.id == made.merchant.id })

        // the same number again is turned away with the server's own words, and the form stays open to fix
        val again = env.vm<AdminMerchantFormViewModel>(backgroundScope)
        again.fillValid(name = "Another Place")
        again.create()
        assertTrue(again.state.first { it.error != null }.error!!.contains("already signs in"))
        assertNull(again.state.value.created)

        // and the owner really can sign in as that merchant (demo code)
        val auth = env.get<AuthRepository>()
        auth.signOut()
        auth.requestOtp("+923001234567")
        val session = auth.verify("+923001234567", "123456")
        assertEquals("merchant", session.role); assertEquals(made.merchant.id, session.merchantId)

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
        val vm = env.vm<AdminProductFormViewModel>(backgroundScope)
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
        val vm = env.vm<AdminProductFormViewModel>(backgroundScope)
        vm.signInDemo(); vm.state.first { it.signedIn }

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
        val again = env.vm<AdminProductFormViewModel>(backgroundScope)
        again.fillValid(name = "  galaxy   s24 ")
        again.create()
        assertTrue(again.state.first { it.error != null }.error!!.contains("already in the catalogue"))
    }
}
