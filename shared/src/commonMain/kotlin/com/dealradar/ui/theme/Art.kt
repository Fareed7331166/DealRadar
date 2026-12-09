package com.dealradar.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.LocalPizza
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.OfferArt

/**
 * Procedural artwork: every offer carries a palette index + a glyph name, so the app needs no bundled or remote images
 * (nothing to license, nothing to load, works offline). Swap [ArtBox] for an image loader when real photos exist.
 */
object ArtPalettes {
    val list: List<Pair<Color, Color>> = listOf(
        Color(0xFFFF7A18) to Color(0xFFFFB347), Color(0xFF8E54E9) to Color(0xFF4776E6), Color(0xFFF7971E) to Color(0xFFFF3D3D),
        Color(0xFF11998E) to Color(0xFF38EF7D), Color(0xFFFC5C7D) to Color(0xFF6A82FB), Color(0xFF00B4DB) to Color(0xFF0083B0),
        Color(0xFF654EA3) to Color(0xFFEAAFC8), Color(0xFF56AB2F) to Color(0xFFA8E063), Color(0xFF8E2DE2) to Color(0xFF4A00E0),
        Color(0xFFC79081) to Color(0xFFDFA579), Color(0xFFFF9966) to Color(0xFFFF5E62), Color(0xFF43C6AC) to Color(0xFF191654),
    )

    fun pair(i: Int) = list[((i % list.size) + list.size) % list.size]
    fun brush(i: Int): Brush = pair(i).let { Brush.linearGradient(listOf(it.first, it.second), Offset.Zero, Offset(900f, 900f)) }
    fun dominant(i: Int): Color = pair(i).first
}

fun glyphIcon(name: String): ImageVector = when (name) {
    "pizza" -> Icons.Rounded.LocalPizza
    "coffee" -> Icons.Rounded.LocalCafe
    "shirt" -> Icons.Rounded.Checkroom
    "dumbbell" -> Icons.Rounded.FitnessCenter
    "gamepad" -> Icons.Rounded.SportsEsports
    "phone" -> Icons.Rounded.Smartphone
    "laptop" -> Icons.Rounded.Laptop
    "headphones" -> Icons.Rounded.Headphones
    "leaf" -> Icons.Rounded.Eco
    "cake" -> Icons.Rounded.Cake
    "bread" -> Icons.Rounded.BakeryDining
    "icecream" -> Icons.Rounded.Icecream
    "wrap" -> Icons.Rounded.LunchDining
    "sofa" -> Icons.Rounded.Weekend
    "sparkle" -> Icons.Rounded.AutoAwesome
    "bag" -> Icons.Rounded.ShoppingBag
    "bolt" -> Icons.Rounded.Bolt
    "flame" -> Icons.Rounded.LocalFireDepartment
    "plate", "bottle" -> Icons.Rounded.Restaurant
    else -> Icons.Rounded.LocalOffer
}

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.Food -> Icons.Rounded.Restaurant
    Category.Cafe -> Icons.Rounded.LocalCafe
    Category.Fashion -> Icons.Rounded.Checkroom
    Category.Electronics -> Icons.Rounded.Smartphone
    Category.Beauty -> Icons.Rounded.Spa
    Category.Grocery -> Icons.Rounded.ShoppingBag
    Category.Fitness -> Icons.Rounded.FitnessCenter
    Category.Entertainment -> Icons.Rounded.SportsEsports
    Category.Home -> Icons.Rounded.Weekend
}

fun storeIcon() = Icons.Rounded.Storefront

/** Gradient tile with an oversized, faint glyph and soft highlights. [content] is drawn on top. */
@Composable
fun ArtBox(art: OfferArt, modifier: Modifier = Modifier, shape: Shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), glyphSize: Dp = 120.dp, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(shape).background(ArtPalettes.brush(art.palette))) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.White.copy(alpha = 0.14f), radius = size.minDimension * 0.55f, center = Offset(size.width * 0.95f, size.height * 0.05f))
            drawCircle(Color.Black.copy(alpha = 0.10f), radius = size.minDimension * 0.45f, center = Offset(size.width * 0.05f, size.height * 1.0f))
        }
        Icon(glyphIcon(art.glyph), null, tint = Color.White.copy(alpha = 0.28f), modifier = Modifier.align(Alignment.BottomEnd).size(glyphSize).offset(x = glyphSize * 0.18f, y = glyphSize * 0.12f))
        content()
    }
}
