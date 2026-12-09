package com.dealradar.server

import com.dealradar.data.remote.AdminCreditRequest
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.liveHttpClient
import com.dealradar.domain.model.Money
import com.dealradar.domain.model.PayMethod
import io.ktor.client.engine.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Production's server engine (Netty) on a real port, called by the app's own client code with the desktop HTTP engine (CIO). */
class RealHttpTests {
    @Test fun theAppsClientTalksToTheRealServerOverTcp() = runBlocking {
        val h = Harness().also { it.start() }
        val server = embeddedServer(Netty, port = 0) { dealRadarModule(h.deps) }.start(wait = false)
        try {
            val port = server.engine.resolvedConnectors().first().port
            val http = liveHttpClient("http://127.0.0.1:$port", CIO.create())
            fun api(phone: String?) = KtorDealRadarApi(http, token = { phone?.let { "tok:$it" } })

            assertTrue(api(null).feed("lahore", null, null, 20).offers.isNotEmpty())
            assertEquals(401, assertFailsWith<ApiException.Http> { api(null).merchantWallet() }.status)
            assertEquals(Money.rupees(1500), api(ADMIN).adminCredit(AdminCreditRequest("m_karahi", Money.rupees(1500), PayMethod.BankTransfer, "TCP-1")).balance)
            assertEquals(Money.rupees(1500), api(MERCHANT).merchantWallet().balance)
            assertEquals("merchant", api(MERCHANT).createSession().role)
            // a server that isn't there looks like "offline" to the app, not a crash
            http.close()
            val dead = KtorDealRadarApi(liveHttpClient("http://127.0.0.1:1", CIO.create()), token = { null })
            assertTrue(assertFailsWith<ApiException> { dead.feed("lahore", null, null, 5) }.isOffline)
        } finally {
            server.stop(100, 500); h.stop()
        }
    }
}
