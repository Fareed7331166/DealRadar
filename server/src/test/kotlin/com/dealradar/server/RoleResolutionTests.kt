package com.dealradar.server

import com.dealradar.data.remote.Principal
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How a signed-in phone number becomes a role (docs/PRODUCT_RULES.md section 18). Sign-in proves the number; this decides what it may do,
 * in this order: `ADMIN_PHONES`, then the person's `users/{phone}` document, then the owner number of a merchant an admin added in the
 * app, then "shopper". The Firestore side of the first step is checked against the emulator in `EmulatorTests`.
 */
class RoleResolutionTests {
    private val phoneAdmin = "+923000000000"
    private val phoneMerchant = "+923000000001"
    private val phoneShopper = "+923001111111"
    private val phoneOwner = "+923004444444"

    private val docs = mutableMapOf<String, UserRecord>()
    private val merchants = setOf("m_karahi", "m_brew")
    private val owners = mutableMapOf<String, String>()
    private var clock = 0L

    private fun users(admins: Set<String> = setOf(phoneAdmin)) = ResolvedUsers(
        StaticUserDirectory(docs), admins, merchantExists = { it in merchants }, ownerOf = { owners[it] }, ttlMs = 60_000, nowMs = { clock },
    )

    private fun role(u: ResolvedUsers, phone: String) = runBlocking { u.lookup(phone) }

    @Test fun aNumberInTheAdminListIsAnAdminWhateverItsDocumentSays() {
        docs[phoneAdmin] = UserRecord(Principal.Role.Merchant, "m_karahi")
        owners[phoneAdmin] = "m_brew"
        assertEquals(UserRecord(Principal.Role.Admin), role(users(), phoneAdmin))
    }

    @Test fun aNumberWithNoDocumentAndNoMerchantIsAShopper() {
        assertEquals(UserRecord.CONSUMER, role(users(), phoneShopper))
    }

    @Test fun aDocumentGrantsMerchantOnlyForAMerchantThatExists() {
        docs[phoneMerchant] = UserRecord(Principal.Role.Merchant, "m_karahi")
        assertEquals(UserRecord(Principal.Role.Merchant, "m_karahi"), role(users(), phoneMerchant))
        docs[phoneShopper] = UserRecord(Principal.Role.Merchant, "m_does_not_exist")
        assertEquals(UserRecord.CONSUMER, role(users(), phoneShopper), "a merchant id that names no merchant grants nothing")
        docs["+923002222222"] = UserRecord(Principal.Role.Merchant, null)
        assertEquals(UserRecord.CONSUMER, role(users(), "+923002222222"), "and neither does a missing one")
    }

    @Test fun aDocumentCanMakeAnAdminToo() {
        docs[phoneShopper] = UserRecord(Principal.Role.Admin)
        assertEquals(UserRecord(Principal.Role.Admin), role(users(), phoneShopper))
    }

    @Test fun theOwnerNumberOfAnAdminCreatedMerchantSignsInAsThatMerchant() {
        owners[phoneOwner] = "m_new"
        assertEquals(UserRecord(Principal.Role.Merchant, "m_new"), role(users(), phoneOwner), "no users document is needed")
    }

    @Test fun anOwnerNumberNeverOutranksADocumentOrTheAdminList() {
        owners[phoneAdmin] = "m_new"
        assertEquals(Principal.Role.Admin, role(users(), phoneAdmin).role)
        docs[phoneMerchant] = UserRecord(Principal.Role.Merchant, "m_karahi")
        owners[phoneMerchant] = "m_new"
        assertEquals("m_karahi", role(users(), phoneMerchant).merchantId, "the document wins over the owner list")
    }

    @Test fun theNumberMustMatchTheListExactly() {
        // ADMIN_PHONES is compared as written, so it must be in the +923001234567 form with no spaces, like the number Firebase reports
        assertEquals(UserRecord.CONSUMER, role(users(), "+92 300 0000000"))
        assertEquals(UserRecord.CONSUMER, role(users(), "03000000000"))
        assertEquals(UserRecord.CONSUMER, role(users(setOf("+92 300 0000000")), phoneAdmin))
    }

    @Test fun aChangedDocumentTakesEffectWithinTheCacheTime() {
        val u = users()
        assertEquals(UserRecord.CONSUMER, role(u, phoneMerchant))
        docs[phoneMerchant] = UserRecord(Principal.Role.Merchant, "m_karahi")
        clock += 59_000
        assertEquals(UserRecord.CONSUMER, role(u, phoneMerchant), "still the cached answer a moment before the minute is up")
        clock += 2_000
        assertEquals(Principal.Role.Merchant, role(u, phoneMerchant).role, "and the new role once it is")
    }

    @Test fun forgettingAPersonAppliesTheirNewRoleAtOnce() {
        val u = users()
        assertEquals(UserRecord.CONSUMER, role(u, phoneMerchant))
        docs[phoneMerchant] = UserRecord(Principal.Role.Merchant, "m_brew")
        u.forget(phoneMerchant)
        assertEquals(UserRecord(Principal.Role.Merchant, "m_brew"), role(u, phoneMerchant))
    }
}
