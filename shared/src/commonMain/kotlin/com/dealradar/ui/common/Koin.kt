package com.dealradar.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import com.dealradar.platform.AppClock
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf

val LocalKoin = staticCompositionLocalOf<Koin> { error("Koin is not provided. Wrap the UI in DealRadarApp(koin).") }

/**
 * Creates a view-model whose coroutine scope is tied to this composition: it is cancelled when the screen leaves.
 * [args] become Koin parameters after the scope and also act as `remember` keys.
 */
@Composable
inline fun <reified T : Any> koinVm(vararg args: Any?): T {
    val koin = LocalKoin.current
    val scope = rememberCoroutineScope()
    return remember(*args) { koin.get<T> { parametersOf(scope, *args) } }
}

@Composable
inline fun <reified T : Any> koinGet(): T = LocalKoin.current.let { remember(it) { it.get<T>() } }

/** Trusted time that ticks, so countdowns and "ended" labels update live (the clock is the server-corrected one). */
@Composable
fun rememberNow(periodMs: Long = 1000): State<Instant> {
    val clock = koinGet<AppClock>()
    return produceState(clock.now(), clock, periodMs) {
        while (true) { delay(periodMs); value = clock.now() }
    }
}
