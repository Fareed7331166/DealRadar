package com.dealradar

import com.dealradar.data.remote.BackendEngine
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.domain.model.Offer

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
