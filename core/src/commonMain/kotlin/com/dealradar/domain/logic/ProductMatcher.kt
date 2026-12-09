package com.dealradar.domain.logic

import com.dealradar.domain.model.ProductVariant

/**
 * Conservative product matching for price feeds. The product spec says "do not merge near-identical models or
 * variants", so this only returns [Match.Same] when model, storage/RAM and colour all agree; anything ambiguous is
 * reported as a different variant/model and must go to a human review queue instead of being silently merged.
 */
object ProductMatcher {
    enum class Match { Same, DifferentVariant, DifferentModel }

    data class Parsed(val model: Set<String>, val storage: String?, val ram: String?, val color: String?)

    private val noise = setOf(
        "new", "original", "official", "genuine", "sealed", "box", "pack", "free", "delivery", "brand", "warranty",
        "pta", "approved", "non", "with", "and", "the", "for", "by", "in", "pk", "pakistan", "official", "dual", "sim",
        "year", "years", "yr", "months", "month", "ram", "ssd", "storage", "rom", "gb", "tb", "bonus", "gift",
    )
    private val colors = setOf(
        "black", "white", "blue", "green", "red", "silver", "gold", "grey", "gray", "graphite", "midnight", "starlight",
        "pink", "purple", "titanium", "orange", "yellow", "navy", "violet", "lavender",
    )
    private val sizeRe = Regex("(\\d{1,4})\\s?(gb|tb)")

    fun parse(title: String): Parsed {
        var s = TextUtil.normalize(title)
        val sizes = sizeRe.findAll(s).map { m ->
            val n = m.groupValues[1].toInt()
            val gb = if (m.groupValues[2] == "tb") n * 1024 else n
            gb
        }.toList()
        s = sizeRe.replace(s, " ")
        var ram: Int? = null
        var storage: Int? = null
        when (sizes.size) {
            0 -> Unit
            1 -> if (sizes[0] >= 64) storage = sizes[0] else ram = sizes[0]
            else -> { ram = sizes.min(); storage = sizes.max() }
        }
        val toks = s.split(' ').filter { it.isNotEmpty() }
        val color = toks.firstOrNull { it in colors }
        val model = toks.filter { it !in noise && it !in colors && !(it.all(Char::isDigit) && it.length >= 3) }.toSet()
        return Parsed(model, storage?.toString(), ram?.toString(), color)
    }

    fun match(a: String, b: String): Match {
        val pa = parse(a)
        val pb = parse(b)
        if (pa.model != pb.model) return Match.DifferentModel
        return if (pa.storage == pb.storage && pa.ram == pb.ram && pa.color == pb.color) Match.Same else Match.DifferentVariant
    }

    /** Returns the one variant that is provably the same product, or null (=> route to manual review). */
    fun assign(variants: List<ProductVariant>, feedTitle: String): ProductVariant? =
        variants.filter { match(it.label, feedTitle) == Match.Same }.singleOrNull()
}
