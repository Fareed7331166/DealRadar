package com.dealradar.di

import com.dealradar.data.repo.PrefsRepository
import com.dealradar.platform.platformModule
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication

/**
 * Builds the app's dependency graph without touching global state; every platform entry point calls this once and
 * hands the result to `DealRadarApp(koin)`. The navigator needs to know whether onboarding is still pending, which
 * lives in the saved preferences, so the graph is built in two steps.
 */
fun createAppKoin(overrides: List<Module> = emptyList()): Koin {
    val koin = koinApplication {
        allowOverride(true)
        modules(listOf(coreModule(), platformModule()) + overrides)
    }.koin
    val onboarded = koin.get<PrefsRepository>().value.onboardingDone
    koin.loadModules(listOf(presentationModule(startOnboarding = !onboarded)), allowOverride = true)
    return koin
}
