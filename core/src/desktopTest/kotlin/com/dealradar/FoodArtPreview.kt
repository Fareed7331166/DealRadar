package com.dealradar

import com.dealradar.art.FoodArt
import java.io.File
import kotlin.test.Test

/**
 * Writes every food picture as an SVG, plus one contact sheet, so they can be looked at in a browser without running the app.
 * Only when DEALRADAR_ART_DIR names a folder: `DEALRADAR_ART_DIR=/tmp/art ./gradlew :core:desktopTest --tests '*FoodArtPreview*'`.
 */
class FoodArtPreview {
    @Test fun writeTheSvgs() {
        val dir = System.getenv("DEALRADAR_ART_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        val backgrounds = listOf("#FF7A18", "#8E54E9", "#11998E", "#FC5C7D", "#00B4DB", "#C79081")
        val sheet = StringBuilder("<!doctype html><meta charset=utf-8><body style='margin:0;padding:16px;background:#14161c;font:14px sans-serif;color:#ddd'><div style='display:flex;flex-wrap:wrap;gap:16px'>")
        FoodArt.names.forEachIndexed { i, name ->
            val svg = FoodArt.toSvg(name, 240, backgrounds[i % backgrounds.size])
            File(dir, "$name.svg").writeText(svg)
            sheet.append("<figure style='margin:0;text-align:center'>$svg<figcaption>$name</figcaption></figure>")
        }
        sheet.append("</div>")
        File(dir, "sheet.html").writeText(sheet.toString())
    }
}
