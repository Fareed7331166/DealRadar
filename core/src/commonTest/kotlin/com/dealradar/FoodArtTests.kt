package com.dealradar

import com.dealradar.art.FoodArt
import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.Principal
import com.dealradar.data.remote.SeedData
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.DiscountKind
import com.dealradar.domain.model.OfferArt
import com.dealradar.domain.model.OfferDraftInput
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/** The drawn food pictures are data: what can be checked without a screen is that the data is well formed, and which picture an offer gets. */
class FoodArtTests {
    private val arity = mapOf('M' to 2, 'L' to 2, 'Q' to 4, 'C' to 6, 'A' to 7, 'Z' to 0)

    @Test fun everyPictureIsMadeOfWellFormedShapesInsideTheBox() {
        assertTrue(FoodArt.names.size >= 10)
        for (name in FoodArt.names) {
            val shapes = FoodArt.shapes(name)!!
            assertTrue(shapes.size >= 8, "$name has enough shapes to look like something")
            for (sh in shapes) {
                assertTrue(sh.fill != null || sh.stroke != null, "$name: a shape that draws nothing")
                if (sh.stroke != null) assertTrue(sh.strokeWidth > 0f, "$name: a stroke needs a width")
                for (c in listOfNotNull(sh.fill, sh.stroke)) assertTrue(c in 0L..0xFFFFFFFFL, "$name: a colour must be 0xAARRGGBB")
                val cmds = Regex("([MLQCAZ])([^MLQCAZ]*)").findAll(sh.d).toList()
                assertEquals(sh.d.replace(" ", ""), cmds.joinToString("") { it.value.replace(" ", "") }, "$name: only M L Q C A Z in ${sh.d}")
                assertTrue(sh.d.trim().startsWith("M"), "$name: starts with a move: ${sh.d}")
                for (m in cmds) {
                    val letter = m.groupValues[1][0]
                    val nums = m.groupValues[2].trim().split(Regex("[ ,]+")).filter { it.isNotEmpty() }.map { it.toDouble() }
                    val k = arity.getValue(letter)
                    if (k == 0) assertTrue(nums.isEmpty(), "$name: Z takes nothing") else assertTrue(nums.isNotEmpty() && nums.size % k == 0, "$name: $letter needs groups of $k in ${sh.d}")
                    if (letter == 'A') nums.chunked(7).forEach { a -> assertTrue(a[3] in listOf(0.0, 1.0) && a[4] in listOf(0.0, 1.0), "$name: arc flags in ${sh.d}") }
                    // every point stays near the 100 x 100 box (shapes may touch its edge, a stroke may stick out a little)
                    val points = if (letter == 'A') nums.chunked(7).flatMap { listOf(it[5], it[6]) } else nums
                    for (v in points) assertTrue(v in -2.0..102.0, "$name: $v is outside the box in ${sh.d}")
                }
            }
        }
    }

    @Test fun theSvgHasOneElementPerShapeAndNothingBroken() {
        for (name in FoodArt.names) {
            val svg = FoodArt.toSvg(name)
            assertTrue(svg.startsWith("<svg ") && svg.trim().endsWith("</svg>"))
            assertEquals(FoodArt.shapes(name)!!.size, Regex("<path ").findAll(svg).count(), name)
            assertFalse("NaN" in svg || "Infinity" in svg, name)
        }
        assertFalse(FoodArt.has("shirt")); assertNull(FoodArt.shapes("shirt"))
    }

    @Test fun anOfferWithNoPictureChosenGetsTheDishItNames() {
        val cases = mapOf(
            "Large pizza + 2 drinks for Rs 1,499" to "pizza", "Two Pizzas for Rs 999" to "pizza",
            "Double smash burger + fries for Rs 1,299" to "burger", "Buy 1 Get 1 Zinger burgers" to "burger",
            "Free loaded fries with any 2 wraps" to "fries", "Flat 30% off Family Karahi" to "flame", "Bar BQ platter for two" to "flame",
            "Sunday brunch buffet" to "plate", "Chicken biryani lunch" to "plate", "Buy 1 Get 1 Naan Platter" to "bread",
            "25% off Kulfa Falooda" to "icecream", "15% off weekday pastries" to "cake", "Birthday cake of the month" to "cake",
            "Buy 1 Get 1 on all lattes" to "coffee", "Cold brew for Rs 350" to "coffee", "Free chai with any paratha" to "bread",
            "Chicken shawarma wrap" to "wrap",
        )
        for ((text, picture) in cases) assertEquals(picture, FoodArt.suggest(text), text)
    }

    @Test fun aWordThatOnlyContainsADishNameIsNotTheDish() {
        for (text in listOf("Team building day", "Tealight candles", "Intel chipset laptop", "Summer lawn sale", "Steam room access", "Brewing kit", "Rolling luggage", "Flat 20% off")) {
            assertNull(FoodArt.suggest(text), text)
        }
    }

    // ---- what a merchant's draft is saved with
    private val admin = Principal(Principal.Role.Admin, "+920000000000", null)
    private val owner = Principal(Principal.Role.Merchant, "+923000000001", "m_karahi")
    private fun engine() = BackendEngine({ NOW }, SeedData.build(NOW), EngineConfig.Production, idGen = { "${it}_art" }, rnd = Random(3))
    private fun draft(title: String, category: Category = Category.Food, art: OfferArt = OfferArt(2, "tag"), subtitle: String = "") = OfferDraftInput(
        title = title, subtitle = subtitle, category = category, kind = DiscountKind.Percent, percent = 20, conditions = listOf("Dine-in"), steps = listOf("Show your code"),
        startsAt = NOW, expiresAt = NOW + 5.days, branchIds = listOf("b_karahi_g3"), art = art,
    )

    @Test fun theServerPicksThePictureOnlyWhenTheMerchantLeftTheDefaultAndTheOfferIsFood() {
        val e = engine()
        assertEquals("burger", e.saveDraft(owner, draft("Triple stack burger night")).art.glyph, "a burger offer with the default icon gets a burger")
        assertEquals(2, e.saveDraft(owner, draft("Triple stack burger night")).art.palette, "the colour the merchant chose is kept")
        assertEquals("pizza", e.saveDraft(owner, draft("Two for one", subtitle = "Any large pizza")).art.glyph, "the subtitle counts too")
        assertEquals("tag", e.saveDraft(owner, draft("Weekend special")).art.glyph, "nothing names a dish, so the icon stays")
        assertEquals("flame", e.saveDraft(owner, draft("Burger night", art = OfferArt(2, "flame"))).art.glyph, "a picture the merchant chose is never changed")
        assertEquals("shirt", e.saveDraft(owner, draft("Burger night", art = OfferArt(2, "shirt"))).art.glyph)
        assertEquals("tag", e.saveDraft(owner, draft("Pizza print kurta", category = Category.Fashion)).art.glyph, "only food and café offers are judged by their words")
        assertNotNull(admin)
    }
}
