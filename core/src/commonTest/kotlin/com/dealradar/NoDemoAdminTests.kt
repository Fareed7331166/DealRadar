package com.dealradar

import com.dealradar.data.remote.ApiCall
import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiRouter
import com.dealradar.data.remote.AppJson
import com.dealradar.data.remote.EngineConfig
import com.dealradar.data.remote.MockBackend
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app's demo server has no admin account: nobody becomes an admin by signing in to it, whatever number and code they use.
 * (Tests that exercise the admin rules turn a test-only admin on with [TestAccounts]; nothing in the app can.)
 */
class NoDemoAdminTests {
    /** The demo server exactly as the app ships it: default settings. */
    private val demo = MockBackend({ NOW })

    private val formerDemoAdminNumbers = listOf("+92 300 0000000", "+923000000000", "0300 0000000", "03000000000", "92 300 0000000")

    @Test fun noSettingsListAnAdminAndNoNumberSignsInAsOne() {
        assertEquals(emptySet(), EngineConfig().demoAdminPhones, "the demo's default settings list no admin")
        assertEquals(emptySet(), EngineConfig.Production.demoAdminPhones, "and neither do a real server's")
        for (phone in formerDemoAdminNumbers) {
            val session = demo.verifyOtp(phone, MockBackend.DEMO_OTP)
            assertEquals("consumer", session.role, "$phone is just a shopper in the demo")
        }
    }

    @Test fun thatShopperTokenOpensNothingOfTheTeams() {
        val principal = demo.principalFor(demo.verifyOtp("+92 300 0000000", MockBackend.DEMO_OTP).token)
        for (path in listOf("admin/review-queue", "admin/revenue", "admin/audit", "admin/merchants", "admin/products")) {
            val reply = ApiRouter.route(demo, ApiCall("GET", path.split('/'), emptyMap(), "", principal, "test-client")) ?: error("no route for $path")
            assertEquals(403, reply.status, "GET /v1/$path")
            assertEquals("forbidden", reply.body?.let { AppJson.decodeFromString<ApiError>(it).code }, "GET /v1/$path")
        }
    }

    @Test fun onlyTheTestSwitchTurnsAnAdminOn() {
        val withAdmin = MockBackend({ NOW }, config = TestAccounts.config)
        assertEquals("admin", withAdmin.verifyOtp(TestAccounts.ADMIN_PHONE, MockBackend.DEMO_OTP).role, "the test fixture works, so the checks above are meaningful")
        assertTrue(withAdmin.config.demoAdminPhones.isNotEmpty())
        // the demo merchant is the one demo account that remains
        assertEquals("merchant", demo.verifyOtp(MockBackend.DEMO_MERCHANT_PHONE, MockBackend.DEMO_OTP).role)
    }
}
