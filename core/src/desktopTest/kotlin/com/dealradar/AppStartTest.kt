package com.dealradar

import app.cash.sqldelight.db.SqlDriver
import com.dealradar.data.repo.PrefsRepository
import com.dealradar.di.createAppKoin
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.Route
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The two-step startup every platform entry point relies on: onboarding shows on the first launch only. */
class AppStartTest {
    @Test
    fun onboardingShowsOnFirstLaunchOnly() {
        val driver = Env.newDriver()                                   // one "device": the database survives app restarts
        val sameDevice = listOf(module { single<SqlDriver> { driver } })

        val firstRun = createAppKoin(sameDevice)
        assertEquals(Route.Onboarding, firstRun.get<Navigator>().top)

        firstRun.get<PrefsRepository>().update { it.copy(onboardingDone = true) }

        val secondRun = createAppKoin(sameDevice)                      // "relaunch"
        assertNull(secondRun.get<Navigator>().top)
    }
}
