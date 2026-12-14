package com.dealradar.server

import com.dealradar.data.remote.ApiException
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How an account is named: a phone number, or the email address Google or Apple verified. Never a bare, unverified claim. */
class AccountKeysTests {
    @Test fun aPhoneSignInIsNamedByItsNumber() {
        assertEquals("+923001112223", AccountKeys.of("+923001112223", null, "phone", false))
        assertEquals("+923001112223", VerifiedUser("u", "+923001112223").account)
    }

    @Test fun aGoogleOrAppleEmailCountsOnlyWhenTheProviderVerifiedIt() {
        assertEquals("ana@example.com", AccountKeys.of(null, "Ana@Example.com", "google.com", true))
        assertEquals("ana@example.com", AccountKeys.of(null, " ana@example.com ", "apple.com", true))
        assertNull(AccountKeys.of(null, "ana@example.com", "google.com", false), "an address the provider did not vouch for proves nothing")
        assertNull(AccountKeys.of(null, "ana@example.com", "apple.com", false))
    }

    @Test fun otherSignInMethodsNeverNameAnAccountByEmail() {
        // An email/password sign-up (or any provider we did not choose) lets anyone type someone else's address, so it must never count:
        // an admin listed by email would otherwise go to whoever typed it first.
        for (provider in listOf("password", "facebook.com", "github.com", "anonymous", "custom", "microsoft.com", "", null))
            assertNull(AccountKeys.of(null, "ana@example.com", provider, true), "provider=$provider")
    }

    @Test fun aPhoneWinsOverAnEmailOnTheSameToken() {
        assertEquals("+923001112223", AccountKeys.of("+923001112223", "ana@example.com", "google.com", true))
    }

    @Test fun nothingUsableMeansNoAccount() {
        assertNull(AccountKeys.of(null, null, "google.com", true))
        assertNull(AccountKeys.of("  ", null, null, false))
        assertNull(VerifiedUser("u", null).account)
    }

    @Test fun emailsAreTrimmedLowerCasedAndChecked() {
        assertEquals("a.b+c@sub.example.co", AccountKeys.email("  A.B+C@Sub.Example.CO "))
        for (bad in listOf("", "  ", "a", "a@b", "@b.com", "a@.com", "a b@c.com", "a@b@c.com", "a/b@c.com", "a@b/c.com", "a@b.c", "x".repeat(250) + "@b.com", null))
            assertNull(AccountKeys.email(bad), "'$bad'")
        assertTrue(AccountKeys.isEmail("a@b.com") && !AccountKeys.isEmail("+923001112223"))
    }

    @Test fun adminEmailsInTheEnvironmentAreNormalisedAndJunkIsDropped() {
        val c = ServerConfig.fromEnv(mapOf("FIREBASE_PROJECT_ID" to "p", "ADMIN_PHONES" to "+923009990000", "ADMIN_EMAILS" to " Boss@Example.com, nonsense, ,two@example.com "))
        assertEquals(setOf("boss@example.com", "two@example.com"), c.adminEmails)
        assertEquals(setOf("+923009990000", "boss@example.com", "two@example.com"), c.adminAccounts)
        assertEquals(emptySet(), ServerConfig.fromEnv(mapOf("FIREBASE_PROJECT_ID" to "p")).adminEmails)
    }
}

/** A Google or Apple sign-in through the real HTTP routes, with roles decided by the server exactly as for a phone number. */
class SocialSignInRouteTests {
    private val boss = "boss@example.com"

    @Test fun googleAndAppleUsersGetShopperAccountsTheServerAccepts() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        assertEquals("consumer", client.apiWithToken("google:ana@example.com").createSession().role)
        assertEquals("consumer", client.apiWithToken("apple:ana@icloud.com").createSession().role)
        assertEquals(403, status { client.apiWithToken("google:ana@example.com").merchantOffers() }, "an ordinary shopper, not a merchant")
        h.stop()
    }

    @Test fun anEmailListedAsAdminIsAnAdminOnlyWhenGoogleOrAppleVouchedForIt() = testApplication {
        val h = Harness(adminEmails = setOf(boss)).also { it.start() }
        application { dealRadarModule(h.deps) }
        assertEquals("admin", client.apiWithToken("google:$boss").createSession().role)
        assertEquals("admin", client.apiWithToken("google:Boss@Example.COM").createSession().role, "capitalisation does not matter")
        assertEquals("admin", client.apiWithToken("apple:$boss").createSession().role)
        client.apiWithToken("google:$boss").adminQueue()   // and the admin routes open

        // the same address without the provider's verification, or from a sign-up method anyone can fill in, is nobody
        for (token in listOf("unverified:$boss", "password:$boss"))
            assertEquals(401, status { client.apiWithToken(token).createSession() }, token)
        for (token in listOf("unverified:$boss", "password:$boss"))
            assertEquals(401, status { client.apiWithToken(token).adminQueue() }, "$token must not reach the admin routes")
        h.stop()
    }

    @Test fun aShopperWhoIsNotListedCannotReachTheAdminRoutes() = testApplication {
        val h = Harness(adminEmails = setOf(boss)).also { it.start() }
        application { dealRadarModule(h.deps) }
        val other = client.apiWithToken("google:other@example.com")
        assertEquals(403, status { other.adminQueue() })
        assertEquals(403, status { other.merchantOffers() })
        h.stop()
    }

    @Test fun publicPagesStillWorkAndProtectedOnesAnswer401ForAnUntrustedToken() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val untrusted = client.apiWithToken("password:ana@example.com")
        assertTrue(untrusted.feed("lahore", null, null, 50).offers.isNotEmpty(), "browsing needs no account")
        assertEquals(401, status { untrusted.requestRedemption("o_karahi_family", null) })
        assertEquals(401, status { untrusted.deleteMyAccount() })
        assertEquals(401, status { client.apiWithToken("forged").createSession() })
        h.stop()
    }

    @Test fun aMerchantCanBeGrantedToAnEmailThroughTheUsersDirectory() = testApplication {
        val h = Harness(extraMerchants = mapOf("shop@example.com" to "m_karahi")).also { it.start() }
        application { dealRadarModule(h.deps) }
        client.apiWithToken("google:Shop@Example.com").createSession().let { assertEquals("merchant", it.role); assertEquals("m_karahi", it.merchantId) }
        assertTrue(client.apiWithToken("google:shop@example.com").merchantOffers().isNotEmpty())
        h.stop()
    }

    @Test fun aSocialAccountOwnsItsCodesAndDeletingItErasesThemAndTheSignIn() = testApplication {
        val store = InMemoryDocStore()
        val h = Harness(store).also { it.start() }
        application { dealRadarModule(h.deps) }
        val offer = client.api(null).feed("lahore", null, null, 50).offers.first()
        val ana = client.apiWithToken("google:Ana@Example.com")   // mixed case on purpose: the account key is the lower-case address
        val bilal = client.apiWithToken("apple:bilal@example.com")
        val anaCode = ana.requestRedemption(offer.id, null)
        val bilalCode = bilal.requestRedemption(offer.id, null)
        h.persistent.flushNow()
        assertTrue(store.docs.values.any { "ana@example.com" in it }, "her records are stored under the lower-case address")

        val erased = ana.deleteMyAccount()
        assertEquals(1, erased.codesRemoved)
        assertEquals(listOf("uid-g-Ana@Example.com" to "ana@example.com"), h.eraser.calls, "Firebase is asked to remove her user, and her users/ document is named by the lower-case address")
        assertTrue(store.docs.keys.none { anaCode.code in it } && store.docs.values.none { "ana@example.com" in it })
        assertEquals(com.dealradar.domain.model.RedemptionStatus.Active, bilal.redemptionStatus(bilalCode.code).status, "the other person is untouched")
        h.stop()
    }

    @Test fun aPhoneAccountAndAnEmailAccountAreDifferentAccounts() = testApplication {
        val h = Harness().also { it.start() }
        application { dealRadarModule(h.deps) }
        val offer = client.api(null).feed("lahore", null, null, 50).offers.first()
        client.api(SHOPPER).requestRedemption(offer.id, null)
        assertEquals(0, client.apiWithToken("google:ana@example.com").deleteMyAccount().codesRemoved, "nothing links a phone number to an email address")
        assertEquals(1, client.api(SHOPPER).deleteMyAccount().codesRemoved)
        h.stop()
    }

    private suspend fun status(block: suspend () -> Unit): Int = try { block(); 200 } catch (e: ApiException.Http) { e.status }
}
