package com.dealradar.presentation

import com.dealradar.data.remote.ApiException
import com.dealradar.domain.logic.DealScore
import com.dealradar.domain.logic.DealScorer
import com.dealradar.domain.logic.Geo
import com.dealradar.data.repo.Catalog
import com.dealradar.data.repo.UserLocation
import com.dealradar.domain.model.Offer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.Instant

/**
 * Minimal view-model base. It owns nothing but a [scope]: the UI creates one scope per screen (cancelled when the screen
 * leaves composition) and tests pass a TestScope. No Android/iOS lifecycle types leak into shared code.
 */
abstract class ViewModel(protected val scope: CoroutineScope) {
    fun dispose() = scope.cancel()

    protected fun <T> Flow<T>.asState(initial: T): StateFlow<T> = stateIn(scope, SharingStarted.Eagerly, initial)
}

/** One-shot events (navigation, sheets) that must not be replayed after rotation or recomposition. */
class Effects<T> {
    private val flow = MutableSharedFlow<T>(extraBufferCapacity = 16)
    val events: SharedFlow<T> = flow.asSharedFlow()
    fun emit(e: T) { flow.tryEmit(e) }
}

/** Emits immediately, then every [periodMs]. Drives countdowns and "ended" recomputation. */
fun ticker(periodMs: Long): Flow<Unit> = flow { while (true) { emit(Unit); delay(periodMs) } }

/** Turns a failure into a sentence a person can act on. Cancellation is never swallowed. */
fun Throwable.userMessage(): String {
    if (this is CancellationException) throw this
    return when (this) {
        is ApiException.Network -> "You're offline. Showing what we saved last time."
        is ApiException.Http -> when (status) {
            // A wrong-code lockout has its own wording ("ask for a new code"); other 429s are plain rate limits
            429 -> if (error.code == "too_many_attempts") error.message else "Too many tries. Please wait a minute."
            401 -> "Please sign in again."
            403 -> "You don't have access to that."
            else -> error.message
        }
        else -> "Something went wrong. Please try again."
    }
}

/** A deal as the list/cards UI needs it: the offer plus everything derived from it (distance, score, merchant). */
data class DealCard(
    val offer: Offer,
    val merchantName: String,
    val merchantVerified: Boolean,
    val area: String?,
    val distanceMeters: Double?,
    val score: DealScore,
    val saved: Boolean,
) {
    val id get() = offer.id
    val distanceLabel get() = distanceMeters?.let { Geo.formatDistance(it) }
}

object DealCards {
    fun build(offer: Offer, catalog: Catalog, loc: UserLocation, savedIds: Set<String>, now: Instant): DealCard {
        val merchant = catalog.merchantOf(offer)
        val nearest = catalog.branchesOf(offer).minByOrNull { Geo.distanceMeters(loc.point, it.geo) }
        val dist = nearest?.let { Geo.distanceMeters(loc.point, it.geo) }
        return DealCard(offer, merchant?.name ?: "Merchant", merchant?.verified == true, nearest?.area, dist,
            DealScorer.score(offer, now, if (loc.precise) dist else null), offer.id in savedIds)
    }
}
