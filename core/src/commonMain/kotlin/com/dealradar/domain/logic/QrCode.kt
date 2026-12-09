package com.dealradar.domain.logic

/**
 * Minimal QR Code (ISO/IEC 18004) encoder: byte mode, error-correction level M, versions 1-3 (up to 42 bytes).
 * That is enough for a redemption code like "DR-ABCD-1234" and keeps the implementation small enough to audit.
 * Verified by decoding generated symbols with an independent decoder (see QrCodeTests / README).
 *
 * Structure follows the standard's steps: data bits -> Reed-Solomon codewords -> function patterns -> zig-zag placement ->
 * best of the 8 masks (penalty rules N1-N4) -> format information.
 */
object QrCode {
    class TooLong(val maxBytes: Int) : IllegalArgumentException("Payload is longer than $maxBytes bytes")

    private class Spec(val version: Int, val dataCodewords: Int, val ecCodewords: Int, val alignment: Int?)
    private val specs = listOf(Spec(1, 16, 10, null), Spec(2, 28, 16, 18), Spec(3, 44, 26, 22))
    const val MAX_BYTES = 42

    /** @return a square matrix, `true` = dark module. No quiet zone is included: draw 4 light modules around it. */
    fun encode(text: String): List<BooleanArray> {
        val bytes = text.encodeToByteArray()
        val spec = specs.firstOrNull { bytes.size <= it.dataCodewords - 2 } ?: throw TooLong(MAX_BYTES)
        val codewords = withErrorCorrection(dataCodewords(bytes, spec), spec)
        val size = 17 + 4 * spec.version

        val isFunction = Array(size) { BooleanArray(size) }
        val base = Array(size) { BooleanArray(size) }
        drawFunctionPatterns(base, isFunction, spec, size)
        placeData(base, isFunction, codewords, size)

        var best: Array<BooleanArray>? = null
        var bestPenalty = Int.MAX_VALUE
        var bestMask = 0
        for (mask in 0..7) {
            val m = Array(size) { base[it].copyOf() }
            applyMask(m, isFunction, mask, size)
            drawFormat(m, mask, size)
            val p = penalty(m, size)
            if (p < bestPenalty) { bestPenalty = p; best = m; bestMask = mask }
        }
        check(best != null && bestMask in 0..7)
        return best.map { it }
    }

    // ---- data ---------------------------------------------------------------------------------------------------

    private fun dataCodewords(bytes: ByteArray, spec: Spec): ByteArray {
        val bits = ArrayList<Boolean>()
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += ((value ushr i) and 1) == 1 }
        put(0b0100, 4)                      // byte mode
        put(bytes.size, 8)                  // character count (versions 1-9 use 8 bits)
        bytes.forEach { put(it.toInt() and 0xFF, 8) }
        val capacityBits = spec.dataCodewords * 8
        repeat(minOf(4, capacityBits - bits.size)) { bits += false }   // terminator
        while (bits.size % 8 != 0) bits += false
        val out = ByteArray(spec.dataCodewords)
        for (i in 0 until bits.size / 8) {
            var v = 0; for (b in 0 until 8) v = (v shl 1) or (if (bits[i * 8 + b]) 1 else 0)
            out[i] = v.toByte()
        }
        var pad = 0xEC
        for (i in bits.size / 8 until out.size) { out[i] = pad.toByte(); pad = if (pad == 0xEC) 0x11 else 0xEC }
        return out
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor (((y ushr i) and 1) * x) }
        return z
    }

    private fun divisor(degree: Int): IntArray {
        val result = IntArray(degree); result[degree - 1] = 1
        var root = 1
        repeat(degree) {
            for (j in result.indices) {
                result[j] = gfMultiply(result[j], root)
                if (j + 1 < result.size) result[j] = result[j] xor result[j + 1]
            }
            root = gfMultiply(root, 0x02)
        }
        return result
    }

    private fun withErrorCorrection(data: ByteArray, spec: Spec): ByteArray {
        val div = divisor(spec.ecCodewords)
        val rem = IntArray(spec.ecCodewords)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            for (i in 0 until rem.size - 1) rem[i] = rem[i + 1]
            rem[rem.size - 1] = 0
            for (i in rem.indices) rem[i] = rem[i] xor gfMultiply(div[i], factor)
        }
        return data + ByteArray(rem.size) { rem[it].toByte() }
    }

    // ---- matrix -------------------------------------------------------------------------------------------------

    private fun set(m: Array<BooleanArray>, f: Array<BooleanArray>, x: Int, y: Int, dark: Boolean) { m[y][x] = dark; f[y][x] = true }

    private fun drawFunctionPatterns(m: Array<BooleanArray>, f: Array<BooleanArray>, spec: Spec, size: Int) {
        for (i in 0 until size) { set(m, f, 6, i, i % 2 == 0); set(m, f, i, 6, i % 2 == 0) }
        fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx; val y = cy + dy
                if (x in 0 until size && y in 0 until size) { val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)); set(m, f, x, y, d != 2 && d != 4) }
            }
        }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
        spec.alignment?.let { c -> for (dy in -2..2) for (dx in -2..2) set(m, f, c + dx, c + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1) }
        // reserve the format areas (real bits are written per mask) and the always-dark module
        drawFormat(m, 0, size, reserveOnly = f)
    }

    private fun drawFormat(m: Array<BooleanArray>, mask: Int, size: Int, reserveOnly: Array<BooleanArray>? = null) {
        val data = (0 shl 3) or mask                       // error-correction level M has format bits 00
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val bits = ((data shl 10) or rem) xor 0x5412
        fun bit(i: Int) = ((bits ushr i) and 1) == 1
        fun put(x: Int, y: Int, dark: Boolean) { if (reserveOnly != null) { m[y][x] = dark; reserveOnly[y][x] = true } else m[y][x] = dark }
        for (i in 0..5) put(8, i, bit(i))
        put(8, 7, bit(6)); put(8, 8, bit(7)); put(7, 8, bit(8))
        for (i in 9..14) put(14 - i, 8, bit(i))
        for (i in 0..7) put(size - 1 - i, 8, bit(i))
        for (i in 8..14) put(8, size - 15 + i, bit(i))
        put(8, size - 8, true)
    }

    private fun placeData(m: Array<BooleanArray>, f: Array<BooleanArray>, codewords: ByteArray, size: Int) {
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) for (j in 0..1) {
                val x = right - j
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) size - 1 - vert else vert
                if (!f[y][x] && i < codewords.size * 8) {
                    m[y][x] = ((codewords[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) == 1
                    i++
                }
            }
            right -= 2
        }
        check(i == codewords.size * 8) { "all codeword bits must be placed" }
    }

    private fun applyMask(m: Array<BooleanArray>, f: Array<BooleanArray>, mask: Int, size: Int) {
        for (y in 0 until size) for (x in 0 until size) {
            if (f[y][x]) continue
            val invert = when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }
            if (invert) m[y][x] = !m[y][x]
        }
    }

    // ---- mask penalty (spec section 7.8.3) -----------------------------------------------------------------------

    private fun penalty(m: Array<BooleanArray>, size: Int): Int {
        var total = 0
        // N1: runs of >= 5 same-colour modules in a row or column
        for (pass in 0..1) for (a in 0 until size) {
            var run = 1
            for (b in 1 until size) {
                val cur = if (pass == 0) m[a][b] else m[b][a]; val prev = if (pass == 0) m[a][b - 1] else m[b - 1][a]
                if (cur == prev) { run++; if (run == 5) total += 3 else if (run > 5) total += 1 } else run = 1
            }
        }
        // N2: 2x2 blocks of one colour
        for (y in 0 until size - 1) for (x in 0 until size - 1) {
            val c = m[y][x]; if (m[y][x + 1] == c && m[y + 1][x] == c && m[y + 1][x + 1] == c) total += 3
        }
        // N3: finder-like 1:1:3:1:1 patterns with a 4-module light border
        val pat1 = booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false)
        val pat2 = booleanArrayOf(false, false, false, false, true, false, true, true, true, false, true)
        for (pass in 0..1) for (a in 0 until size) for (b in 0..size - 11) {
            var m1 = true; var m2 = true
            for (k in 0 until 11) {
                val v = if (pass == 0) m[a][b + k] else m[b + k][a]
                if (v != pat1[k]) m1 = false
                if (v != pat2[k]) m2 = false
            }
            if (m1) total += 40
            if (m2) total += 40
        }
        // N4: balance of dark and light modules
        val dark = m.sumOf { row -> row.count { it } }
        val percent = dark * 100 / (size * size)
        total += (kotlin.math.abs(percent - 50) / 5) * 10
        return total
    }
}
