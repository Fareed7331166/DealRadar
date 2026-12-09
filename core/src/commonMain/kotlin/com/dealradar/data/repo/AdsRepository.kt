package com.dealradar.data.repo

import com.dealradar.data.local.LocalStore
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.domain.logic.AdPolicy
import com.dealradar.domain.model.AdDecision
import com.dealradar.domain.model.AdEventBatch
import com.dealradar.domain.model.AdEventIn
import com.dealradar.domain.model.AdEventType
import com.dealradar.domain.model.AdPlacement
import com.dealradar.domain.model.AdRequest
import com.dealradar.domain.model.Category
import com.dealradar.platform.AppClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.random.Random

@Serializable private data class AdFreq(val day: String, val counts: Map<String, Int> = emptyMap())

/**
 * The consumer side of ads. It asks the server for contextual ads, remembers what this device has hidden or already seen enough
 * of today, and reports impressions and taps. It sends no identity: only a random per-install id used for abuse limits.
 *
 * Failing quietly is deliberate: if ads can't load (offline, server error) the screen simply shows no ads. Ads are never cached
 * for later, because an ad that is shown must be an ad that can be billed and that is still live.
 */
class AdsRepository(
    private val api: DealRadarApi,
    private val store: LocalStore,
    private val clock: AppClock,
    private val prefs: PrefsRepository,
) {
    private val flushLock = Mutex()

    // ---- per-device state (all in the key/value table, so "delete my data" clears it) ---------------------------------

    private fun deviceId(): String =
        store.kvGet(KEY_DEVICE) ?: ("dev_" + Random.nextLong(0, Long.MAX_VALUE).toString(36)).also { store.kvPut(KEY_DEVICE, it) }

    fun hiddenIds(): Set<String> = store.getJson(KEY_HIDDEN, ListSerializer(String.serializer()))?.toSet().orEmpty()

    fun hide(campaignId: String) = store.putJson(KEY_HIDDEN, (hiddenIds() + campaignId).toList(), ListSerializer(String.serializer()))

    fun unhideAll() = store.kvRemove(KEY_HIDDEN)

    private fun freq(): AdFreq {
        val today = AdPolicy.dayKey(clock.now())
        return store.getJson(KEY_FREQ, AdFreq.serializer())?.takeIf { it.day == today } ?: AdFreq(today)
    }

    /** Campaigns this device has already shown [AdPolicy.DEVICE_VIEWS_PER_CAMPAIGN_PER_DAY] times today. */
    fun cappedIds(): Set<String> = freq().counts.filterValues { it >= AdPolicy.DEVICE_VIEWS_PER_CAMPAIGN_PER_DAY }.keys

    private fun bump(campaignId: String) {
        val f = freq()
        store.putJson(KEY_FREQ, f.copy(counts = f.counts + (campaignId to (f.counts[campaignId] ?: 0) + 1)), AdFreq.serializer())
    }

    // ---- delivery -------------------------------------------------------------------------------------------------------

    /** Contextual only: the city, the words typed into search, and the category filter. Returns an empty list on any failure. */
    suspend fun decide(placement: AdPlacement, query: String = "", categories: Set<Category> = emptySet()): List<AdDecision> =
        try {
            val resp = api.decideAds(AdRequest(placement, prefs.value.city, query.trim(), categories, hiddenIds() + cappedIds(), AdPolicy.maxFor(placement)))
            flush()
            resp.ads
        } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    // ---- metering -------------------------------------------------------------------------------------------------------

    /** Call once an ad has really been on screen for [AdPolicy.VIEW_DWELL_MS]. */
    suspend fun recordView(d: AdDecision) { bump(d.campaignId); enqueue(AdEventIn(d.id, AdEventType.Impression)); flush() }

    suspend fun recordTap(d: AdDecision) { enqueue(AdEventIn(d.id, AdEventType.Click)); flush() }

    private fun queue(): List<AdEventIn> = store.getJson(KEY_QUEUE, ListSerializer(AdEventIn.serializer())).orEmpty()
    private fun saveQueue(q: List<AdEventIn>) = store.putJson(KEY_QUEUE, q.takeLast(MAX_QUEUE), ListSerializer(AdEventIn.serializer()))
    private suspend fun enqueue(e: AdEventIn) = flushLock.withLock { saveQueue(queue() + e) }

    /** Sends queued events. They stay queued while offline; a server rejection drops them (they would be rejected again). */
    suspend fun flush() = flushLock.withLock {
        val q = queue()
        if (q.isEmpty()) return@withLock
        try {
            api.recordAdEvents(AdEventBatch(deviceId(), q))
            saveQueue(emptyList())
        } catch (e: CancellationException) { throw e }
        catch (e: ApiException.Network) { /* keep for next time */ }
        catch (e: Exception) { saveQueue(emptyList()) }
    }

    fun pendingEvents(): Int = queue().size

    private companion object {
        const val KEY_DEVICE = "ads.device"
        const val KEY_HIDDEN = "ads.hidden"
        const val KEY_FREQ = "ads.freq"
        const val KEY_QUEUE = "ads.queue"
        const val MAX_QUEUE = 200
    }
}
