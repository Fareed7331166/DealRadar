package com.dealradar.server

import com.dealradar.data.remote.ApiException
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.OfferReport
import com.dealradar.domain.model.RedemptionStatus
import com.dealradar.domain.model.ReportReason
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun InMemoryDocStore.mentions(phone: String) = docs.entries.any { phone in it.key || phone in it.value }

/** Deleting an account on the real server: what is erased, what the host removes, and what happens when something fails halfway. */
class AccountDeletionServerTests {

    @Test fun deletingAnAccountErasesItsRecordsFromTheDatabaseAndAsksFirebaseToRemoveTheSignIn() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val offers = client.api(null).feed("lahore", null, null, 50).offers
        val ana = client.api(SHOPPER); val bilal = client.api(SHOPPER_2)
        val anaCode = ana.requestRedemption(offers[0].id, null); val bilalCode = bilal.requestRedemption(offers[0].id, null)
        ana.report(OfferReport(offers[1].id, ReportReason.Other, "x")); bilal.report(OfferReport(offers[1].id, ReportReason.Other, "x"))
        h.persistent.flushNow()
        assertTrue(store.mentions(SHOPPER) && store.mentions(SHOPPER_2))

        val erased = ana.deleteMyAccount()
        assertEquals(1, erased.codesRemoved); assertEquals(1, erased.reportsRemoved); assertNull(erased.merchantSuspended)
        assertFalse(store.mentions(SHOPPER), "her number is in no stored document, key or value: saved before the reply")
        assertFalse(store.docs.keys.any { anaCode.code in it }, "and her code's document is deleted")
        assertTrue(store.mentions(SHOPPER_2) && store.docs.keys.any { bilalCode.code in it }, "while the other shopper's records are untouched")
        assertEquals(listOf("uid-$SHOPPER" to SHOPPER), h.eraser.calls, "Firebase was asked to remove exactly this person")
        assertEquals(RedemptionStatus.Active, bilal.redemptionStatus(bilalCode.code).status)
        h.stop()
    }

    @Test fun ifRemovingTheSignInFailsTheRecordsAreAlreadyGoneAndTryingAgainFinishesTheJob() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val ana = client.api(SHOPPER)
        ana.requestRedemption(client.api(null).feed("lahore", null, null, 50).offers.first().id, null)

        h.eraser.failures = 1
        val e = assertFailsWith<ApiException.Http> { ana.deleteMyAccount() }
        assertEquals(502, e.status); assertEquals("erase_incomplete", e.error.code)
        assertFalse(store.mentions(SHOPPER), "the server's own records were already erased and saved")
        assertTrue(h.eraser.calls.isEmpty())

        val again = ana.deleteMyAccount()   // the token is still valid, the work is repeated safely
        assertEquals(0, again.codesRemoved)
        assertEquals(listOf("uid-$SHOPPER" to SHOPPER), h.eraser.calls)
        h.stop()
    }

    @Test fun ifTheDatabaseCannotSaveNothingIsDeletedAndFirebaseIsLeftAlone() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val ana = client.api(SHOPPER)
        val code = ana.requestRedemption(client.api(null).feed("lahore", null, null, 50).offers.first().id, null)
        h.persistent.flushNow()

        store.failNextCommit = true
        val e = assertFailsWith<ApiException.Http> { ana.deleteMyAccount() }
        assertEquals(503, e.status); assertEquals("storage_unavailable", e.error.code)
        assertTrue(h.eraser.calls.isEmpty(), "the Firebase user is not deleted when the server's own records could not be")
        assertEquals(RedemptionStatus.Active, ana.redemptionStatus(code.code).status, "memory went back to what the database holds")
        assertEquals(1, ana.deleteMyAccount().codesRemoved, "and trying again works")
        h.stop()
    }

    @Test fun signedOutAndForgedCallersCannotDeleteAnything() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        assertEquals(401, assertFailsWith<ApiException.Http> { client.api(null).deleteMyAccount() }.status)
        val forged = client.delete("/v1/me") { header(HttpHeaders.Authorization, "Bearer not-a-real-token") }
        assertEquals(HttpStatusCode.Unauthorized, forged.status)
        assertTrue(h.eraser.calls.isEmpty())
        h.stop()
    }

    @Test fun aMerchantOwnerWhoDeletesTheirAccountLeavesTheBusinessSuspendedAndTheSignInGoesAtOnce() = testApplication {
        val store = InMemoryDocStore()
        val first = Harness(store).also { it.start() }
        application { dealRadarModule(first.deps) }
        val made = client.api(ADMIN).adminCreateMerchant(newMerchant())
        assertEquals("merchant", client.api(NEW_OWNER).createSession().role)

        val erased = client.api(NEW_OWNER).deleteMyAccount()
        assertEquals(made.merchant.name, erased.merchantSuspended)
        assertEquals("consumer", client.api(NEW_OWNER).createSession().role, "the number is no longer a merchant sign-in, with no waiting for a cache")
        assertFalse(store.mentions("3007770001"), "the owner's number is gone from the database")
        assertTrue(store.docs.keys.none { it.startsWith("merchantOwners/") })
        first.stop()

        val second = Harness(store, seed = false).also { it.start() }
        val view = second.persistent.read { e -> e.adminMerchants(com.dealradar.data.remote.Principal(com.dealradar.data.remote.Principal.Role.Admin, ADMIN)).single { it.merchant.id == made.merchant.id } }
        assertTrue(view.merchant.suspended, "after a restart it is still suspended"); assertEquals(emptyList(), view.ownerPhones)
        second.stop()
    }
}

/** The admin activity log on the real server. */
class AdminAuditServerTests {

    @Test fun theLogIsAdminOnlySavedBeforeTheReplyAndSurvivesARestart() {
        val store = InMemoryDocStore()
        lateinit var madeId: String
        lateinit var before: com.dealradar.domain.model.AuditPage
        testApplication {
            val first = Harness(store).also { it.start() }
            application { dealRadarModule(first.deps) }
            val admin = client.api(ADMIN)
            for ((who, status) in listOf(null to 401, SHOPPER to 403, MERCHANT to 403))
                assertEquals(status, assertFailsWith<ApiException.Http> { client.api(who).adminAudit() }.status, "as $who")

            val made = admin.adminCreateMerchant(newMerchant()); madeId = made.merchant.id
            assertTrue(store.docs.keys.any { it.startsWith("audit/") }, "written with the change itself, not on a timer")
            admin.adminSuspendMerchant(made.merchant.id, true)
            before = admin.adminAudit()
            assertEquals(listOf("merchant.suspend", "merchant.create"), before.entries.map { it.action })
            assertTrue(before.entries.all { it.actor == ADMIN } && !before.hasMore)
            first.stop()
        }
        testApplication {   // a second server over the same database
            val second = Harness(store, seed = false).also { it.start() }
            application { dealRadarModule(second.deps) }
            assertEquals(before, client.api(ADMIN).adminAudit(), "the same log, in the same order, after a restart")
            client.api(ADMIN).adminSuspendMerchant(madeId, false)
            assertEquals(3L, client.api(ADMIN).adminAudit().entries.first().seq, "and the numbering carries on")
            second.stop()
        }
    }

    @Test fun aRefusedOrFailedChangeLeavesNoEntry() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val admin = client.api(ADMIN)
        admin.adminCreateMerchant(newMerchant())
        assertEquals(409, assertFailsWith<ApiException.Http> { admin.adminCreateMerchant(newMerchant()) }.status)   // duplicate
        store.failNextCommit = true
        assertEquals(503, assertFailsWith<ApiException.Http> { admin.adminCreateProduct(newProduct()) }.status)      // not saved: rolled back, entry and all
        assertEquals(listOf("merchant.create"), admin.adminAudit().entries.map { it.action })
        h.stop()
    }

    @Test fun aTeamMemberWhoDeletesTheirAccountBecomesAFormerMemberInTheLog() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        client.api(ADMIN).adminCreateMerchant(newMerchant())
        assertTrue(store.mentions(ADMIN))
        client.api(ADMIN).deleteMyAccount()
        assertFalse(store.mentions(ADMIN), "the number is gone from the log's stored documents")
        // the operator's number is still an admin (it comes from the server's settings), and sees the entry, now unnamed
        assertEquals(listOf(AuditEntry.FORMER_MEMBER), client.api(ADMIN).adminAudit().entries.map { it.actor })
        h.stop()
    }
}
