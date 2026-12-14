package com.dealradar.server

import com.dealradar.data.remote.Principal
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An in-memory `users` collection that records every write. */
private class FakeUsers(initial: Map<String, Map<String, Any?>> = emptyMap()) : UserRoleStore {
    val docs = initial.mapValues { it.value.toMutableMap() }.toMutableMap()
    val writes = mutableListOf<Pair<String, Map<String, Any?>>>()
    override suspend fun read(account: String): Map<String, Any?>? = docs[account]?.toMap()
    override suspend fun merge(account: String, fields: Map<String, Any?>) {
        writes += account to fields
        docs.getOrPut(account) { mutableMapOf() }.putAll(fields)
    }
}

/** The `set-admin` command: it writes the same `users/{phone or email}` document you could add by hand in the Firebase console. */
class AdminCommandTests {
    private val me = "+923001112223"

    @Test fun aNumberWrittenAnyCommonWayBecomesTheAdminDocumentKeyedByTheE164Form() = runBlocking {
        for (typed in listOf("03001112223", "+923001112223", "923001112223", "0300 1112223", "+92 300 1112223", "300-1112223")) {
            val store = FakeUsers()
            val r = assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, typed), "typed as '$typed'")
            assertEquals(me, r.account)
            assertEquals(listOf(me to mapOf<String, Any?>("role" to "admin")), store.writes, "exactly one write, to users/$me, of role = admin and nothing else")
            assertNull(r.before)
        }
    }

    @Test fun aNumberThatIsNotAPakistaniMobileWritesNothing() = runBlocking {
        for (typed in listOf("", "   ", "12345", "+1 202 555 0100", "030011122", "042 1234567", "+923001112223999", "abc")) {
            val store = FakeUsers()
            assertEquals(AdminCommand.Outcome.InvalidNumber, AdminCommand.setAdmin(store, typed), "'$typed'")
            assertTrue(store.writes.isEmpty(), "nothing written for '$typed'")
        }
    }

    @Test fun anAdminIsLeftAloneSoRunningItTwiceIsHarmless() = runBlocking {
        val store = FakeUsers(mapOf(me to mapOf("role" to "Admin")))   // the server accepts any capitalisation
        assertEquals(AdminCommand.Outcome.AlreadyAdmin(me), AdminCommand.setAdmin(store, "03001112223"))
        assertTrue(store.writes.isEmpty())
        val fresh = FakeUsers()
        assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(fresh, me))
        assertEquals(AdminCommand.Outcome.AlreadyAdmin(me), AdminCommand.setAdmin(fresh, me), "the second run finds the first one's document")
        assertEquals(1, fresh.writes.size)
    }

    @Test fun aMerchantNumberIsNotTurnedIntoAnAdminUnlessYouSayForce() = runBlocking {
        val store = FakeUsers(mapOf(me to mapOf("role" to "merchant", "merchantId" to "m_karahi")))
        val refused = assertIs<AdminCommand.Outcome.IsMerchant>(AdminCommand.setAdmin(store, me))
        assertEquals("m_karahi", refused.merchantId)
        assertTrue(store.writes.isEmpty(), "nothing is written without --force")
        assertEquals("merchant", store.docs[me]!!["role"])

        val forced = assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, me, force = true))
        assertEquals("merchant", forced.before, "it reports what the number used to be")
        assertEquals("admin", store.docs[me]!!["role"])
        assertEquals("m_karahi", store.docs[me]!!["merchantId"], "merging keeps the other fields")
    }

    @Test fun aShopperDocumentIsPromotedAndItsOtherFieldsAreKept() = runBlocking {
        val store = FakeUsers(mapOf(me to mapOf("role" to "consumer", "note" to "kept")))
        val r = assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, me))
        assertEquals("consumer", r.before)
        assertEquals<Map<String, Any?>?>(mapOf("role" to "admin", "note" to "kept"), store.docs[me]?.toMap())
        assertFalse(store.docs.containsKey("+923009999999"), "no other number is touched")
    }

    @Test fun theDocumentItWritesIsExactlyWhatTheServerReadsAsAnAdmin() = runBlocking {
        Emulators.require()
        Emulators.reset()
        val db = Emulators.firestore(Emulators.app())
        val store = FirestoreUserRoleStore(db)
        val directory = FirestoreUserDirectory(db)
        assertEquals(Principal.Role.Consumer, directory.lookup(me).role, "before: an ordinary shopper")

        assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, "03001112223"))
        assertEquals("admin", store.read(me)!!["role"])
        assertEquals(Principal.Role.Admin, directory.lookup(me).role, "after: the server's own reader says admin")
        assertEquals(Principal.Role.Consumer, directory.lookup("+923009999999").role, "and nobody else changed")
        assertEquals(AdminCommand.Outcome.AlreadyAdmin(me), AdminCommand.setAdmin(store, me))

        // a merchant document in Firestore is refused, then forced
        val merchant = "+923004445556"
        db.collection("users").document(merchant).set(mapOf("role" to "merchant", "merchantId" to "m_x")).get()
        assertIs<AdminCommand.Outcome.IsMerchant>(AdminCommand.setAdmin(store, merchant))
        assertEquals(Principal.Role.Merchant, directory.lookup(merchant).role, "refused: still a merchant")
        assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, merchant, force = true))
        assertEquals(Principal.Role.Admin, directory.lookup(merchant).role, "forced: now an admin")
    }

    private val boss = "boss@example.com"

    @Test fun anEmailBecomesTheAdminDocumentKeyedByItsLowerCaseForm() = runBlocking {
        for (typed in listOf("boss@example.com", "Boss@Example.COM", "  boss@example.com  ")) {
            val store = FakeUsers()
            val r = assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(store, typed), "typed as '$typed'")
            assertEquals(boss, r.account)
            assertEquals(listOf(boss to mapOf<String, Any?>("role" to "admin")), store.writes, "one write, to users/$boss, of role = admin and nothing else")
        }
    }

    @Test fun somethingWithAnAtSignThatIsNotAUsableEmailWritesNothing() = runBlocking {
        for (typed in listOf("boss@", "@example.com", "boss@example", "bo ss@example.com", "boss@exa mple.com", "a@b@c.com", "boss/x@example.com", "boss@@example.com")) {
            val store = FakeUsers()
            assertEquals(AdminCommand.Outcome.InvalidEmail, AdminCommand.setAdmin(store, typed), "'$typed'")
            assertTrue(store.writes.isEmpty(), "nothing written for '$typed'")
        }
    }

    @Test fun anEmailAdminIsLeftAloneAndAnEmailMerchantNeedsForce() = runBlocking {
        val admin = FakeUsers(mapOf(boss to mapOf("role" to "admin")))
        assertEquals(AdminCommand.Outcome.AlreadyAdmin(boss), AdminCommand.setAdmin(admin, "BOSS@example.com"))
        assertTrue(admin.writes.isEmpty())
        val merchant = FakeUsers(mapOf(boss to mapOf("role" to "merchant", "merchantId" to "m_karahi")))
        assertIs<AdminCommand.Outcome.IsMerchant>(AdminCommand.setAdmin(merchant, boss))
        assertTrue(merchant.writes.isEmpty())
        assertIs<AdminCommand.Outcome.Set>(AdminCommand.setAdmin(merchant, boss, force = true))
        assertEquals("admin", merchant.docs[boss]!!["role"])
        assertEquals("m_karahi", merchant.docs[boss]!!["merchantId"], "other fields are kept")
    }
}
