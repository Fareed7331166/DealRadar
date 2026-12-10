package com.dealradar

import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.EngineConfig
import com.dealradar.domain.model.Offer

/**
 * The test-only admin account. The app's demo has **no** admin account ([EngineConfig.demoAdminPhones] is empty by default), so tests that
 * exercise the admin rules through the demo sign-in turn one on with [config]. Nothing in the app can do that.
 */
object TestAccounts {
    const val ADMIN_PHONE = "+92 300 0000000"
    val config = EngineConfig(demoAdminPhones = setOf("923000000000"))
}

/**
 * Every live offer in a city, following the feed's pages. The feed returns at most 50 offers at a time and the sample
 * catalogue is bigger than that, so a test that asks "is this offer live?" must read every page, not just the first.
 */
fun BackendEngine.allLiveOffers(city: String = "lahore"): List<Offer> {
    val out = mutableListOf<Offer>(); var cursor: String? = null
    do { val page = feed(city, null, cursor, 50); out += page.offers; cursor = page.nextCursor } while (cursor != null)
    return out
}

suspend fun DealRadarApi.allLiveOffers(city: String = "lahore"): List<Offer> {
    val out = mutableListOf<Offer>(); var cursor: String? = null
    do { val page = feed(city, null, cursor, 50); out += page.offers; cursor = page.nextCursor } while (cursor != null)
    return out
}
