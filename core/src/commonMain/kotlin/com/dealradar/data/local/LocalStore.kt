package com.dealradar.data.local

import com.dealradar.data.remote.AppJson
import com.dealradar.db.DealRadarDb
import com.dealradar.domain.model.AlertEvent
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.Redemption
import com.dealradar.domain.model.WatchItem
import kotlinx.serialization.KSerializer

/**
 * Typed, synchronous wrapper over the SQLDelight database. Domain objects are stored as JSON blobs.
 * Repositories are the only writers and re-publish a StateFlow after each write; the data set is small (hundreds of
 * rows), so synchronous access is fine. Move reads behind an IO dispatcher if it ever grows.
 */
class LocalStore(db: DealRadarDb) {
    private val database = db
    val q = db.dealRadarDbQueries

    fun <T> transaction(body: () -> T): T = database.transactionWithResult { body() }

    // ---- key/value ------------------------------------------------------------------------------------------

    fun kvGet(key: String): String? = q.selectKv(key).executeAsOneOrNull()
    fun kvPut(key: String, value: String) = q.upsertKv(key, value)
    fun kvRemove(key: String) = q.deleteKv(key)

    fun <T> getJson(key: String, serializer: KSerializer<T>): T? =
        kvGet(key)?.let { runCatching { AppJson.decodeFromString(serializer, it) }.getOrNull() }

    fun <T> putJson(key: String, value: T, serializer: KSerializer<T>) = kvPut(key, AppJson.encodeToString(serializer, value))

    // ---- entity cache (offline feed) ------------------------------------------------------------------------

    fun <T> cached(kind: String, serializer: KSerializer<T>): List<Pair<T, Long>> =
        q.selectEntities(kind).executeAsList().mapNotNull { row ->
            runCatching { AppJson.decodeFromString(serializer, row.json) to row.cached_at }.getOrNull()
        }

    fun <T> replaceCache(kind: String, items: List<Pair<String, T>>, serializer: KSerializer<T>, at: Long) = transaction {
        q.deleteEntities(kind)
        items.forEach { (id, v) -> q.upsertEntity(kind, id, AppJson.encodeToString(serializer, v), at) }
    }

    fun <T> putCache(kind: String, id: String, value: T, serializer: KSerializer<T>, at: Long) =
        q.upsertEntity(kind, id, AppJson.encodeToString(serializer, value), at)

    fun <T> getCache(kind: String, id: String, serializer: KSerializer<T>): T? =
        q.selectEntities(kind).executeAsList().firstOrNull { it.id == id }
            ?.let { runCatching { AppJson.decodeFromString(serializer, it.json) }.getOrNull() }

    // ---- saved offers ---------------------------------------------------------------------------------------

    fun savedAll(): List<Pair<Offer, Long>> = q.selectSaved().executeAsList().mapNotNull { r ->
        runCatching { AppJson.decodeFromString(Offer.serializer(), r.snapshot_json) to r.saved_at }.getOrNull()
    }
    fun savedPut(offer: Offer, at: Long) = q.upsertSaved(offer.id, at, AppJson.encodeToString(Offer.serializer(), offer))
    fun savedRemove(id: String) = q.deleteSaved(id)

    // ---- watchlist ---------------------------------------------------------------------------------------------

    fun watchAll(): List<WatchItem> = q.selectWatch().executeAsList().mapNotNull { r ->
        runCatching { AppJson.decodeFromString(WatchItem.serializer(), r.json) }.getOrNull()
    }
    fun watchPut(item: WatchItem) = q.upsertWatch(item.id, AppJson.encodeToString(WatchItem.serializer(), item), item.createdAt.toEpochMilliseconds())
    fun watchRemove(id: String) = q.deleteWatch(id)

    // ---- recent searches ------------------------------------------------------------------------------------

    fun recentAll(): List<String> = q.selectRecentSearches().executeAsList()
    fun recentPut(query: String, at: Long) = q.upsertRecentSearch(query, at)
    fun recentRemove(query: String) = q.deleteRecentSearch(query)
    fun recentClear() = q.deleteAllRecentSearches()

    // ---- redemptions ------------------------------------------------------------------------------------------

    fun redemptionsAll(): List<Redemption> = q.selectRedemptions().executeAsList().mapNotNull { r ->
        runCatching { AppJson.decodeFromString(Redemption.serializer(), r.json) }.getOrNull()
    }
    fun redemptionPut(r: Redemption) = q.upsertRedemption(r.id, AppJson.encodeToString(Redemption.serializer(), r), r.createdAt.toEpochMilliseconds())

    // ---- alert inbox -----------------------------------------------------------------------------------------------

    fun alertsAll(): List<AlertEvent> = q.selectAlerts().executeAsList().mapNotNull { r ->
        runCatching { AppJson.decodeFromString(AlertEvent.serializer(), r.json).copy(read = r.is_read != 0L) }.getOrNull()
    }
    fun alertInsert(e: AlertEvent) = q.insertAlert(e.id, AppJson.encodeToString(AlertEvent.serializer(), e), e.createdAt.toEpochMilliseconds())
    fun alertMarkRead(id: String) = q.markAlertRead(id)
    fun alertMarkAllRead() = q.markAllAlertsRead()

    /** Account deletion / "reset demo": removes every user-owned row (the server-side cache is kept). */
    fun wipeUserData() = transaction {
        q.deleteAllSaved(); q.deleteAllWatch(); q.deleteAllRecentSearches(); q.deleteAllRedemptions(); q.deleteAllAlerts(); q.deleteAllKv()
    }
}
