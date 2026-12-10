package com.dealradar.art

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hand-drawn food pictures (pizza, burger, fries, coffee ...) as plain data, so a deal for a pizza shows a pizza.
 *
 * They are illustrations, not photographs: nothing is downloaded, licensed or stored, they work offline and they
 * scale to any size. Each picture is a list of [ArtShape]s drawn in order on a 100 x 100 square. The app turns the
 * path strings into Compose paths; [toSvg] writes the same shapes as an SVG, which is how they can be looked at
 * without running the app (see docs/DEVELOPMENT.md, "Looking at the food pictures").
 *
 * Paths use only the absolute SVG commands M L Q C A Z.
 */
data class ArtShape(
    /** SVG path data, absolute commands only, in the 0..100 box. */
    val d: String,
    /** Fill as 0xAARRGGBB, or null for none. */
    val fill: Long? = null,
    val stroke: Long? = null,
    val strokeWidth: Float = 0f,
)

object FoodArt {
    /** Glyph names that have a picture. Every other glyph keeps its simple icon. */
    val names: List<String> get() = pictures.keys.toList()

    fun has(glyph: String) = glyph in pictures

    fun shapes(glyph: String): List<ArtShape>? = pictures[glyph]

    /**
     * The picture that goes with a food or café offer a merchant did not pick one for (the default glyph is "tag"),
     * judging by what the offer says; null when nothing in it names a dish. Offers in other categories are left alone.
     */
    fun suggest(text: String): String? {
        val t = " " + text.lowercase().replace(Regex("[^a-z0-9 ]"), " ") + " "
        // whole words only (so "team" is not "tea" and "chipset" is not "chips"), with a plural allowed
        fun any(vararg w: String) = w.any { " $it " in t || " ${it}s " in t || " ${it}es " in t }
        return when {
            any("pizza") -> "pizza"
            any("burger", "smash", "zinger", "patty", "cheeseburger") -> "burger"
            any("fries", "fry", "nuggets", "chips") -> "fries"
            any("karahi", "handi", "tikka", "bbq", "bar bq", "steak", "grill", "grilled") -> "flame"
            any("biryani", "pulao", "rice", "curry", "daal", "dal", "thali", "buffet", "brunch", "dinner", "lunch") -> "plate"
            any("naan", "roti", "paratha", "bread", "kulcha") -> "bread"
            any("kulfi", "falooda", "ice cream", "icecream", "gelato", "kheer", "sundae") -> "icecream"
            any("cake", "pastry", "pastries", "brownie", "donut", "doughnut", "cupcake", "dessert", "cookies") -> "cake"
            any("wrap", "roll", "shawarma") -> "wrap"
            any("coffee", "latte", "cappuccino", "espresso", "brew", "mocha", "tea", "chai", "frappe") -> "coffee"
            else -> null
        }
    }

    /** The picture to show for [glyph]: its own when it has one, else (for a plain "tag") one suggested from [text]. */
    fun forOffer(glyph: String, text: String): String? = when {
        glyph in pictures -> glyph
        glyph == "tag" || glyph.isBlank() -> suggest(text)
        else -> null
    }

    /** The shapes as a standalone SVG on a soft background, for looking at them in a browser. */
    fun toSvg(glyph: String, size: Int = 200, background: String = "#FF7A18"): String {
        val s = shapes(glyph) ?: error("no picture named $glyph")
        val body = s.joinToString("\n") { sh ->
            val fill = sh.fill?.let { "fill=\"${hex(it)}\"${opacity("fill-opacity", it)}" } ?: "fill=\"none\""
            val stroke = sh.stroke?.let { " stroke=\"${hex(it)}\"${opacity("stroke-opacity", it)} stroke-width=\"${sh.strokeWidth}\" stroke-linecap=\"round\" stroke-linejoin=\"round\"" } ?: ""
            "  <path d=\"${sh.d}\" $fill$stroke/>"
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$size\" height=\"$size\" viewBox=\"0 0 100 100\">\n" +
            "  <rect width=\"100\" height=\"100\" rx=\"14\" fill=\"$background\"/>\n$body\n</svg>"
    }

    private fun hex(c: Long) = "#" + (c and 0xFFFFFF).toString(16).padStart(6, '0')
    private fun opacity(attr: String, c: Long): String {
        val a = ((c shr 24) and 0xFF) / 255.0
        return if (a >= 0.999) "" else " $attr=\"${(a * 1000).toInt() / 1000.0}\""
    }

    // ---------------------------------------------------------------------------------------------------- tiny path helpers

    private fun f(n: Double) = if (n == n.toLong().toDouble()) n.toLong().toString() else ((n * 100).toLong() / 100.0).toString()

    private fun circle(cx: Double, cy: Double, r: Double) = ellipse(cx, cy, r, r)

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double) =
        "M${f(cx - rx)} ${f(cy)} A${f(rx)} ${f(ry)} 0 1 0 ${f(cx + rx)} ${f(cy)} A${f(rx)} ${f(ry)} 0 1 0 ${f(cx - rx)} ${f(cy)} Z"

    private fun rrect(x: Double, y: Double, w: Double, h: Double, r: Double): String {
        val rr = minOf(r, w / 2, h / 2)
        return "M${f(x + rr)} ${f(y)} L${f(x + w - rr)} ${f(y)} A${f(rr)} ${f(rr)} 0 0 1 ${f(x + w)} ${f(y + rr)} L${f(x + w)} ${f(y + h - rr)} " +
            "A${f(rr)} ${f(rr)} 0 0 1 ${f(x + w - rr)} ${f(y + h)} L${f(x + rr)} ${f(y + h)} A${f(rr)} ${f(rr)} 0 0 1 ${f(x)} ${f(y + h - rr)} " +
            "L${f(x)} ${f(y + rr)} A${f(rr)} ${f(rr)} 0 0 1 ${f(x + rr)} ${f(y)} Z"
    }

    private fun line(x1: Double, y1: Double, x2: Double, y2: Double) = "M${f(x1)} ${f(y1)} L${f(x2)} ${f(y2)}"

    private fun fill(d: String, c: Long) = ArtShape(d, fill = c)
    private fun stroke(d: String, c: Long, w: Float) = ArtShape(d, stroke = c, strokeWidth = w)
    private fun shadow(cx: Double, cy: Double, rx: Double, ry: Double) = fill(ellipse(cx, cy, rx, ry), 0x2E000000)

    private class Blob(val x: Double, val y: Double, val rx: Double, val ry: Double, val color: Long)

    // colours
    private const val WHITE = 0xFFFFFFFFL
    private fun white(a: Int) = (a.toLong() shl 24) or 0xFFFFFFL
    private fun black(a: Int) = (a.toLong() shl 24)

    // ---------------------------------------------------------------------------------------------------- the pictures

    private val pizza: List<ArtShape> = buildList {
        add(shadow(51.0, 56.0, 44.0, 40.0))
        add(fill(circle(50.0, 50.0, 44.0), 0xFFE0953A))                 // crust
        add(stroke(circle(50.0, 50.0, 41.0), 0xFFF2BE6F, 2.2f))         // crust highlight
        add(fill(circle(50.0, 50.0, 37.0), 0xFFD9472B))                 // sauce
        add(fill(circle(50.0, 50.0, 34.0), 0xFFFFCF55))                 // cheese
        for ((x, y, rx, ry) in listOf(listOf(30.0, 40.0, 5.0, 3.0), listOf(63.0, 33.0, 6.0, 3.5), listOf(44.0, 70.0, 6.0, 3.0), listOf(70.0, 60.0, 5.0, 3.0)))
            add(fill(ellipse(x, y, rx, ry), 0xFFFFE08A))                 // melted cheese
        for (a in listOf(0.0, 60.0, 120.0)) {                           // slice cuts
            val r = a * PI / 180.0
            add(stroke(line(50 - 36 * cos(r), 50 - 36 * sin(r), 50 + 36 * cos(r), 50 + 36 * sin(r)), 0x99D9A03A, 1.3f))
        }
        for ((x, y) in listOf(35.0 to 34.0, 60.0 to 30.0, 70.0 to 50.0, 57.0 to 67.0, 33.0 to 62.0, 48.0 to 49.0, 73.0 to 38.0, 40.0 to 78.0)) {
            add(fill(circle(x, y, 6.4), 0xFFA82A2A))                    // pepperoni
            add(fill(circle(x, y, 5.0), 0xFFC73C36))
            add(fill(circle(x - 1.6, y - 1.8, 1.4), white(90)))
        }
        for ((x, y) in listOf(22.0 to 51.0, 52.0 to 21.0, 80.0 to 56.0, 64.0 to 76.0)) {
            add(fill(circle(x, y, 3.1), 0xFF3A2D2D))                    // olive rings
            add(fill(circle(x, y, 1.3), 0xFFFFCF55))
        }
        for ((x, y) in listOf(43.0 to 56.0, 62.0 to 47.0, 25.0 to 30.0, 56.0 to 40.0))
            add(fill(ellipse(x, y, 2.6, 1.4), 0xFF3F9B4F))               // basil
        add(stroke("M14 38 A38 38 0 0 1 36 14", white(80), 2.4f))        // light on the crust
    }

    private val burger: List<ArtShape> = buildList {
        add(shadow(50.0, 92.0, 38.0, 4.5))
        add(fill("M14 77 L86 77 L86 82 A8 8 0 0 1 78 90 L22 90 A8 8 0 0 1 14 82 Z", 0xFFD9953F))   // bottom bun
        add(fill("M14 85 L86 85 L86 82 A8 8 0 0 1 78 90 L22 90 A8 8 0 0 1 14 82 Z", 0x1F000000))
        add(fill(rrect(9.0, 65.0, 82.0, 13.0, 6.5), 0xFF5B3A29))        // patty
        add(fill(rrect(12.0, 66.5, 76.0, 3.2, 1.6), 0xFF7E5238))
        for (x in listOf(20.0, 33.0, 47.0, 60.0, 74.0)) add(fill(circle(x, 73.0, 1.2), 0xFF3E281C))
        add(fill("M11 63 L89 63 L89 68 L72 68 L66 77 L60 68 L11 68 Z", 0xFFFFC93C))                   // cheese melting
        add(fill("M11 63 L89 63 L89 64.6 L11 64.6 Z", white(70)))
        add(fill(rrect(12.0, 56.0, 76.0, 9.0, 4.5), 0xFFE5453A))        // tomato
        add(fill(rrect(15.0, 57.2, 22.0, 2.4, 1.2), white(60)))
        add(fill(                                                       // lettuce, frilled, hanging out below the bun
            "M6 52 Q9 62 14 57 Q19 66 24 58 Q29 66 34 58 Q39 66 44 58 Q49 66 54 58 Q59 66 64 58 Q69 66 74 58 Q79 66 84 58 Q89 62 94 52 L50 46 Z", 0xFF63B941))
        add(fill("M6 52 Q9 59 14 55 Q19 62 24 56 Q29 62 34 56 Q39 62 44 56 Q49 62 54 56 Q59 62 64 56 Q69 62 74 56 Q79 62 84 56 Q89 59 94 52 L50 46 Z", 0xFF86DA60))
        add(fill("M9 52 C9 21 28 10 50 10 C72 10 91 21 91 52 Q91 54 87 54 L13 54 Q9 54 9 52 Z", 0xFFE8A24B))     // top bun
        add(fill("M9 52 Q9 54 13 54 L87 54 Q91 54 91 52 L91 49 L9 49 Z", 0x1A000000))
        add(fill("M17 40 C20 26 32 17 46 15 C34 21 26 29 22 44 Z", white(70)))                                // shine
        for ((x, y) in listOf(36.0 to 25.0, 50.0 to 21.0, 64.0 to 26.0, 28.0 to 37.0, 44.0 to 33.0, 58.0 to 36.0, 72.0 to 39.0, 52.0 to 44.0, 34.0 to 46.0, 79.0 to 30.0))
            add(fill(ellipse(x, y, 2.9, 1.5), 0xFFFFF1D0))              // sesame
    }

    private val fries: List<ArtShape> = buildList {
        add(shadow(50.0, 92.0, 30.0, 4.0))
        for ((x1, y1, x2, y2) in listOf(
            listOf(28.0, 54.0, 20.0, 24.0), listOf(36.0, 54.0, 32.0, 14.0), listOf(44.0, 54.0, 44.0, 10.0), listOf(52.0, 54.0, 55.0, 12.0),
            listOf(60.0, 54.0, 66.0, 16.0), listOf(68.0, 54.0, 78.0, 26.0), listOf(32.0, 54.0, 38.0, 22.0), listOf(56.0, 54.0, 49.0, 20.0), listOf(64.0, 54.0, 62.0, 26.0),
        )) {
            add(stroke(line(x1, y1, x2, y2), 0xFFE0A526, 8.2f))
            add(stroke(line(x1 - 0.4, y1, x2 - 0.4, y2), 0xFFFFD54A, 6.0f))
        }
        add(fill("M20 52 L80 52 L74 90 Q73.5 93 70 93 L30 93 Q26.5 93 26 90 Z", 0xFFE53935))     // carton
        add(fill("M20 52 L80 52 L79.2 57 L20.8 57 Z", 0xFFB71C1C))
        add(fill("M50 62 C41 62 41 72 50 76 C59 72 59 62 50 62 Z", 0xFFFFD54A))                   // a bold "tag" on the carton
        add(fill(circle(50.0, 68.0, 3.0), 0xFFE53935))
        add(fill("M26 90 L74 90 L73.6 92 Q73 93 70 93 L30 93 Q27 93 26.4 92 Z", 0x30000000))
        add(fill("M24 56 L29 91 L31 91 L27 56 Z", white(55)))
    }

    private val coffee: List<ArtShape> = buildList {
        add(shadow(50.0, 88.0, 40.0, 6.0))
        add(fill(ellipse(50.0, 84.0, 40.0, 8.0), 0xFFF3ECE2))                                     // saucer
        add(fill(ellipse(50.0, 83.0, 30.0, 5.0), 0xFFE3D9CB))
        add(stroke("M74 46 C94 42 94 68 70 68", 0xFFFFFFFF, 5.5f))                                // handle
        add(fill("M22 38 L78 38 L72 74 Q71 83 61 83 L39 83 Q29 83 28 74 Z", 0xFFFFFFFF))        // cup
        add(fill("M62 38 L78 38 L72 74 Q71 83 61 83 L56 83 Q64 78 64 64 Z", 0x1A5B3A1E))
        add(fill(ellipse(50.0, 38.0, 28.0, 6.5), 0xFFE6DCCD))                                    // rim
        add(fill(ellipse(50.0, 38.5, 25.0, 5.2), 0xFF6B4527))                                    // coffee
        add(fill("M50 42 C43 38 43 34.4 46.5 34.4 C48.4 34.4 49.6 35.4 50 36.6 C50.4 35.4 51.6 34.4 53.5 34.4 C57 34.4 57 38 50 42 Z", 0xFFEBCFA7))   // latte heart
        add(fill("M30 52 L33 72 Q33.6 78 38 78 L36 52 Z", white(60)))
        for (x in listOf(37.0, 50.0, 63.0)) add(stroke("M$x 30 C${x - 6} 24 ${x + 6} 18 $x 10", white(210), 3.2f))   // steam
    }

    private val plate: List<ArtShape> = buildList {
        add(shadow(50.0, 91.0, 40.0, 5.0))
        add(fill(rrect(34.0, 84.0, 32.0, 7.0, 3.5), 0xFFD9D2C5))                                  // foot
        add(fill("M10 52 L90 52 Q90 84 50 84 Q10 84 10 52 Z", 0xFFF5F0E6))                         // bowl
        add(fill("M10 52 L90 52 Q90 60 86 67 Q50 74 14 67 Q10 60 10 52 Z", 0x1F000000))
        add(fill("M14 60 Q13 70 24 77 L26 76 Q18 69 18 60 Z", white(200)))
        add(fill("M16 52 C16 18 84 18 84 52 Z", 0xFFF0B93A))                                       // rice
        add(fill("M16 52 C16 40 24 30 34 26 C26 34 24 44 28 52 Z", white(60)))
        for ((x, y) in listOf(30.0 to 40.0, 42.0 to 30.0, 58.0 to 28.0, 70.0 to 38.0, 50.0 to 40.0, 36.0 to 48.0, 64.0 to 48.0, 78.0 to 48.0, 24.0 to 48.0))
            add(fill(ellipse(x, y, 4.0, 1.5), white(150)))                                         // grains
        for ((x, y, r) in listOf(Triple(40.0, 38.0, 6.0), Triple(60.0, 36.0, 6.5), Triple(50.0, 26.0, 5.5), Triple(72.0, 46.0, 5.0), Triple(30.0, 46.0, 5.0))) {
            add(fill(circle(x, y, r), 0xFF9A3F1C)); add(fill(circle(x - 1.2, y - 1.4, r * 0.55), 0xFFB9582A))   // meat
        }
        for ((x, y) in listOf(46.0 to 46.0, 56.0 to 46.0, 36.0 to 30.0, 66.0 to 30.0, 52.0 to 30.0)) add(fill(circle(x, y, 1.9), 0xFF3C9B4C))   // coriander
        add(fill(ellipse(81.0, 51.0, 5.0, 2.0), 0xFFD7322B))                                       // chilli
        add(fill(rrect(8.0, 49.0, 84.0, 5.0, 2.5), 0xFFE4DCCD))                                    // rim
        add(fill(rrect(8.0, 49.0, 84.0, 1.8, 0.9), white(160)))
        for (x in listOf(38.0, 52.0, 66.0)) add(stroke("M$x 19 C${x - 5} 15 ${x + 5} 10 $x 5", white(170), 2.6f))
    }

    private val karahi: List<ArtShape> = buildList {
        add(shadow(50.0, 93.0, 38.0, 3.5))
        add(fill("M30 74 C26 80 28 90 34 92 C36 86 38 80 38 76 Z", 0xFFFF9F1C))                    // flames behind the pan
        add(fill("M50 72 C42 80 44 92 50 96 C56 92 58 80 50 72 Z", 0xFFFF6B1A))
        add(fill("M50 82 C46 87 47 92 50 94 C53 92 54 87 50 82 Z", 0xFFFFD166))
        add(fill("M70 74 C74 80 72 90 66 92 C64 86 62 80 62 76 Z", 0xFFFF9F1C))
        add(fill("M12 44 L88 44 Q88 74 50 74 Q12 74 12 44 Z", 0xFF2B2B33))                         // iron pan
        add(fill("M12 44 L88 44 Q88 52 85 58 Q50 66 15 58 Q12 52 12 44 Z", 0x26000000))
        add(fill("M16 50 Q16 66 28 70 L30 68 Q22 62 22 50 Z", white(40)))
        add(fill(rrect(0.0, 40.0, 15.0, 7.0, 3.5), 0xFF3A3A44))                                    // handles
        add(fill(rrect(85.0, 40.0, 15.0, 7.0, 3.5), 0xFF3A3A44))
        add(fill(ellipse(50.0, 44.0, 40.0, 8.0), 0xFF444450))                                      // rim
        add(fill(ellipse(50.0, 44.5, 36.0, 6.2), 0xFFC4381A))                                      // masala
        add(fill(ellipse(40.0, 43.0, 14.0, 2.4), 0x40FF8A5C))
        for ((x, y) in listOf(30.0 to 45.0, 46.0 to 47.0, 60.0 to 43.0, 72.0 to 46.0)) add(fill(circle(x, y, 3.4), 0xFF8C3A1B))   // meat
        for ((x, y) in listOf(38.0 to 42.0, 54.0 to 46.0, 66.0 to 45.0)) add(fill(ellipse(x, y, 3.8, 1.3), 0xFF5DB04A))          // green chilli
        for ((x, y) in listOf(36.0 to 46.0, 50.0 to 42.0, 62.0 to 47.0)) add(stroke(line(x - 3, y, x + 3, y - 1), 0xFFFFD36B, 1.2f))   // ginger
        for (x in listOf(38.0, 50.0, 62.0)) add(stroke("M$x 34 C${x - 5} 28 ${x + 5} 22 $x 16", white(190), 2.8f))
    }

    private val bread: List<ArtShape> = buildList {
        add(shadow(51.0, 66.0, 44.0, 30.0))
        add(fill(ellipse(50.0, 58.0, 44.0, 31.0), 0xFFD79A52))                                     // naan edge
        add(fill(ellipse(50.0, 56.0, 41.0, 28.0), 0xFFEDC183))
        add(fill(ellipse(40.0, 46.0, 24.0, 12.0), white(70)))
        for ((x, y, rx, ry) in listOf(listOf(26.0, 56.0, 6.0, 3.6), listOf(40.0, 68.0, 7.0, 3.6), listOf(62.0, 66.0, 6.0, 3.2), listOf(72.0, 50.0, 6.0, 3.6), listOf(58.0, 44.0, 5.0, 3.0), listOf(34.0, 40.0, 4.0, 2.6)))
            add(fill(ellipse(x, y, rx, ry), 0xFFC98A3F))                                           // blisters
        for ((x, y) in listOf(25.0 to 55.0, 41.0 to 68.0, 64.0 to 65.0, 72.0 to 49.0)) add(fill(ellipse(x, y, 3.0, 1.5), 0xFF7A4A1E))   // char
        for ((x, y) in listOf(30.0 to 50.0, 48.0 to 62.0, 56.0 to 52.0, 66.0 to 58.0, 36.0 to 58.0, 70.0 to 62.0, 46.0 to 36.0, 60.0 to 34.0, 52.0 to 70.0))
            add(fill(circle(x, y, 1.1), 0xFF3A2A1C))                                               // nigella seeds
        add(fill(rrect(41.0, 46.0, 20.0, 14.0, 4.0), 0xFFFFE27A))                                  // butter
        add(fill(rrect(41.0, 46.0, 20.0, 4.0, 2.0), white(140)))
        add(fill(rrect(41.0, 57.0, 20.0, 3.0, 1.5), 0x26000000))
    }

    private val icecream: List<ArtShape> = buildList {
        add(shadow(50.0, 95.0, 14.0, 2.5))
        add(fill("M31 52 L69 52 L50 95 Z", 0xFFD9964A))                                            // cone
        add(stroke("M36 61 L58 85 M43 54 L62 77 M64 61 L42 85 M57 54 L38 77", 0xFFB5782F, 1.5f))
        add(fill(circle(50.0, 45.0, 20.0), 0xFFF57FA6))                                            // strawberry scoop
        add(fill("M30 46 Q32 58 36 52 Q39 63 44 54 Q48 64 52 54 Q57 63 60 53 Q65 60 69 50 L69 46 Z", 0xFFF57FA6))
        add(fill(circle(50.0, 26.0, 15.0), 0xFFFFF0C4))                                            // vanilla scoop
        add(fill("M36 28 Q38 38 42 32 Q46 40 50 33 Q55 41 58 32 Q62 38 64 28 Z", 0xFFFFF0C4))
        add(fill(ellipse(41.0, 20.0, 5.0, 3.0), white(160)))
        add(fill(ellipse(42.0, 38.0, 6.0, 3.5), white(110)))
        for ((x, y) in listOf(44.0 to 27.0, 56.0 to 24.0, 52.0 to 33.0, 40.0 to 50.0, 58.0 to 46.0, 49.0 to 54.0)) add(fill(ellipse(x, y, 2.3, 1.0), 0xFF3AA0E8))
        add(stroke("M50 11 C50 6 54 4 58 3", 0xFF6B4527, 1.6f))
        add(fill(circle(50.0, 11.0, 4.2), 0xFFD7263D))                                             // cherry
        add(fill(circle(48.6, 9.6, 1.2), white(200)))
    }

    private val cake: List<ArtShape> = buildList {
        add(shadow(50.0, 91.0, 42.0, 4.5))
        add(fill(rrect(10.0, 62.0, 80.0, 27.0, 7.0), 0xFF7A4A2E))                                  // bottom sponge
        add(fill(rrect(14.0, 40.0, 72.0, 24.0, 7.0), 0xFF8E5937))                                  // top sponge
        add(fill(rrect(10.0, 56.0, 80.0, 8.0, 4.0), 0xFFFFF3E0))
        add(fill(rrect(14.0, 40.0, 72.0, 5.0, 2.5), 0x26000000))
        add(fill("M12 38 Q12 26 28 26 L72 26 Q88 26 88 38 L88 41 Q88 45 84 45 Q82 54 78 45 Q74 41 70 46 Q67 55 63 46 Q58 42 54 46 Q51 53 47 46 Q42 42 38 46 Q35 55 31 46 Q26 42 22 46 Q18 52 15 45 Q12 44 12 41 Z", 0xFFF78FB3))   // pink icing
        add(fill("M18 33 Q30 28 60 28 Q40 30 22 38 Z", white(110)))
        for ((x, y, c) in listOf(Triple(30.0, 34.0, 0xFFFFE066), Triple(44.0, 32.0, 0xFF7ED6DF), Triple(58.0, 35.0, 0xFFFFFFFF), Triple(72.0, 33.0, 0xFFFFE066), Triple(37.0, 38.0, 0xFF7ED6DF), Triple(66.0, 38.0, 0xFFFFFFFF)))
            add(fill(circle(x, y, 1.6), c))
        add(fill(circle(50.0, 18.0, 6.5), 0xFFD7263D))                                             // cherry
        add(fill(circle(48.0, 16.0, 1.8), white(210)))
        add(stroke("M50 12 C50 8 54 6 58 5", 0xFF4E7A2B, 1.8f))
        add(fill(rrect(18.0, 70.0, 6.0, 14.0, 3.0), white(40)))
    }

    private val wrap: List<ArtShape> = buildList {
        add(shadow(50.0, 84.0, 42.0, 5.0))
        add(fill(rrect(10.0, 30.0, 80.0, 46.0, 23.0), 0xFFE7C07F))                                 // tortilla
        add(fill(rrect(30.0, 32.0, 52.0, 8.0, 4.0), white(80)))
        add(fill(ellipse(84.0, 53.0, 8.5, 21.0), 0xFFF6E7C3))                                      // open end
        add(fill(ellipse(84.0, 53.0, 6.0, 18.0), 0xFFD9C08E))
        for (b in listOf(
            Blob(83.0, 40.0, 5.0, 3.5, 0xFF63B941), Blob(85.0, 47.0, 4.5, 3.2, 0xFFE5453A), Blob(82.0, 54.0, 5.2, 3.6, 0xFFB5733A),
            Blob(85.0, 61.0, 4.5, 3.2, 0xFFF3F0D2), Blob(83.0, 67.0, 4.6, 3.0, 0xFF63B941),
        )) add(fill(ellipse(b.x, b.y, b.rx, b.ry), b.color))
        // the paper it is wrapped in: torn along the right edge
        add(fill("M33 30 L56 30 L60 36 L56 42 L60 48 L56 54 L60 60 L56 66 L60 72 L56 76 L33 76 Q10 76 10 53 Q10 30 33 30 Z", 0xFFFFFFFF))
        add(fill("M33 30 L56 30 L60 36 L56 42 L60 48 L56 54 L60 60 L56 66 L60 72 L56 76 L52 76 L52 30 Z", 0x14000000))
        add(fill("M24 30 L32 30 L32 76 L24 76 Z", 0xFFE53935))                                     // red band
        add(fill("M36 30 L40 30 L40 76 L36 76 Z", 0xFFE53935))
        add(fill("M12 40 Q12 32 22 31 L48 31 L48 34 L22 34 Q15 34 14 42 Z", white(200)))
    }

    private val pictures: Map<String, List<ArtShape>> = linkedMapOf(
        "pizza" to pizza, "burger" to burger, "fries" to fries, "coffee" to coffee, "plate" to plate,
        "flame" to karahi, "bread" to bread, "icecream" to icecream, "cake" to cake, "wrap" to wrap,
    )
}
