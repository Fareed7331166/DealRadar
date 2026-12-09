package com.dealradar

import com.dealradar.domain.logic.QrCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Structural checks. Whether real phone scanners accept the symbols was verified separately by decoding generated
 * matrices with an independent decoder (zxing-cpp); see the README's "Verification" section.
 */
class QrCodeTests {
    private fun m(text: String) = QrCode.encode(text)

    @Test fun sizeGrowsWithPayloadAndStaysSquare() {
        assertEquals(21, m("DR-ABCD-1234").size)         // 12 bytes -> version 1
        assertEquals(25, m("x".repeat(15)).size)         // -> version 2
        assertEquals(29, m("x".repeat(30)).size)         // -> version 3
        m("DR-ABCD-1234").forEach { assertEquals(21, it.size) }
    }

    @Test fun finderAndTimingPatternsArePresent() {
        val q = m("DR-ABCD-1234"); val n = q.size
        val finder = listOf("1111111", "1000001", "1011101", "1011101", "1011101", "1000001", "1111111")
        for ((ox, oy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) for (y in 0 until 7) for (x in 0 until 7)
            assertEquals(finder[y][x] == '1', q[oy + y][ox + x], "finder at ($ox,$oy) module ($x,$y)")
        for (i in 8 until n - 8) { assertEquals(i % 2 == 0, q[6][i]); assertEquals(i % 2 == 0, q[i][6]) }
        assertTrue(q[n - 8][8], "the always-dark module")
    }

    @Test fun deterministicAndDistinct() {
        assertEquals(m("DR-ABCD-1234").map { it.toList() }, m("DR-ABCD-1234").map { it.toList() })
        assertTrue(m("DR-ABCD-1234").map { it.toList() } != m("DR-ABCD-1235").map { it.toList() })
    }

    @Test fun rejectsPayloadsThatDoNotFit() {
        assertFailsWith<QrCode.TooLong> { QrCode.encode("x".repeat(QrCode.MAX_BYTES + 1)) }
        m("x".repeat(QrCode.MAX_BYTES))
    }
}
