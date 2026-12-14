package com.dealradar

import com.dealradar.data.direct.DirectCache
import com.dealradar.data.direct.LocalDirectCache
import com.dealradar.data.local.LocalStore
import com.dealradar.db.DealRadarDb
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone's copy of the catalogue, in the real local database. */
class DirectCacheTests {
    private val store = LocalStore(DealRadarDb(Env.newDriver()))
    private val cache = LocalDirectCache(store)

    private fun docs(n: Int, size: Int = 3000) = (1..n).associate { "offers/o$it" to "{\"n\":$it,\"pad\":\"" + "x".repeat(size) + "\"}" }

    @Test fun nothingIsKeptUntilSomethingIsSaved() = runTest { assertNull(cache.load()) }

    @Test fun aBigCatalogueRoundTripsInPiecesSmallEnoughForAndroid() = runTest {
        val d = docs(600)                                           // about 1.8 MB, like the sample catalogue
        cache.save("2026-12-10T09:00:00.000001Z", d)
        val back = assertNotNull(cache.load())
        assertEquals("2026-12-10T09:00:00.000001Z", back.stamp); assertEquals(d, back.docs)
        val pieces = store.kvGet("direct.catalogue.chunks")!!.toInt()
        assertTrue(pieces >= 8, "$pieces pieces")
        for (i in 0 until pieces) assertTrue(store.kvGet("direct.catalogue.chunk.$i")!!.length < 400_000, "piece $i is far below Android's 2 MB row limit")
    }

    @Test fun savingAgainReplacesTheOldCopyAndLeavesNoLeftovers() = runTest {
        cache.save("a", docs(600)); val before = store.kvGet("direct.catalogue.chunks")!!.toInt()
        cache.save("b", docs(10))
        val back = assertNotNull(cache.load())
        assertEquals("b", back.stamp); assertEquals(10, back.docs.size)
        assertTrue(store.kvGet("direct.catalogue.chunks")!!.toInt() < before)
        for (i in 1 until before) assertNull(store.kvGet("direct.catalogue.chunk.$i"), "piece $i of the old copy is gone")
    }

    @Test fun aDamagedCopyIsNoCopy() = runTest {
        cache.save("a", docs(200))
        store.kvRemove("direct.catalogue.chunk.1")
        assertNull(cache.load(), "a missing piece")
        cache.save("a", docs(200)); store.kvPut("direct.catalogue.chunk.0", "not json")
        assertNull(cache.load(), "a piece that cannot be read")
        cache.save("a", docs(200)); store.kvPut("direct.catalogue.stamp", "")
        assertNull(cache.load(), "no marker")
        cache.save("a", docs(200)); store.kvPut("direct.catalogue.chunks", "many")
        assertNull(cache.load(), "no piece count")
    }

    @Test fun aSignOutWipeDoesNotBreakTheNextStart() = runTest {
        cache.save("a", docs(5)); store.q.deleteAllKv()
        assertNull(cache.load())
        cache.save("b", docs(5)); assertEquals("b", cache.load()!!.stamp)
    }

    @Test fun theInterfaceIsWhatTheBackendUses() = runTest {
        val c: DirectCache = cache
        c.save("z", mapOf("offers/o1" to "{}")); assertEquals(mapOf("offers/o1" to "{}"), c.load()!!.docs)
    }
}
