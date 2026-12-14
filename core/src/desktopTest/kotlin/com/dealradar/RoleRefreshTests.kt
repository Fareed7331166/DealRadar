package com.dealradar

import com.dealradar.data.remote.ApiError
import com.dealradar.data.remote.ApiException
import com.dealradar.data.remote.DealRadarApi
import com.dealradar.data.remote.KtorDealRadarApi
import com.dealradar.data.remote.PhoneAuth
import com.dealradar.data.remote.Session
import com.dealradar.data.remote.mockHttpClient
import com.dealradar.data.repo.AuthRepository
import com.dealradar.data.repo.SessionHolder
import kotlinx.coroutines.test.runTest
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

private class QuietPhoneAuth : PhoneAuth {
    override suspend fun sendCode(phoneE164: String) {}
    override suspend fun confirmCode(code: String) {}
    override suspend fun idToken(): String? = null
    override fun signOut() {}
}

/** What the backend currently says about the signed-in person, and how many times the app asked. */
private class Roles(var role: String = "consumer", var failure: ApiException? = null) { var asked = 0 }

/**
 * The role shown on Me ("Signed in · admin") used to be written once, at sign-in. An admin document created afterwards, or a first lookup that
 * failed, left it saying "consumer" until the person signed out and in again. These pin the refresh that replaced that.
 */
class RoleRefreshTests {
    private val limit = 60.seconds
    private val now = longArrayOf(1_000_000L)

    private fun env(roles: Roles, withFirebase: Boolean = true) = Env(extraModule = module {
        if (withFirebase) single<PhoneAuth> { QuietPhoneAuth() }
        single<DealRadarApi> {
            val base = KtorDealRadarApi(mockHttpClient(get(), get()), token = { get<SessionHolder>().token() })
            object : DealRadarApi by base {
                override suspend fun currentSession(): Session? {
                    roles.asked++
                    roles.failure?.let { throw it }
                    return Session("fresh", roles.role)
                }
            }
        }
        single { AuthRepository(get(), get(), get(), if (withFirebase) get<PhoneAuth>() else null, emptyList(), nowMs = { now[0] }) }
    })

    private fun Env.signedInAs(role: String) { get<SessionHolder>().set(Session("tok", role)) }
    private fun Env.role() = get<SessionHolder>().session.value?.role

    @Test fun anAdminRoleGivenAfterSignInShowsUpWithoutSigningInAgain() = runTest(timeout = limit) {
        val roles = Roles(); val e = env(roles); e.signedInAs("consumer")
        assertNull(e.get<AuthRepository>().refreshRole(force = true)); assertEquals("consumer", e.role())
        roles.role = "admin"; now[0] += 16_000
        assertNull(e.get<AuthRepository>().refreshRole(force = true))
        assertEquals("admin", e.role(), "the stored role follows the backend")
        roles.role = "consumer"; now[0] += 16_000
        e.get<AuthRepository>().refreshRole(force = true)
        assertEquals("consumer", e.role(), "and so does taking it away")
    }

    @Test fun whenFirebaseWillNotShowTheRoleThePersonIsToldWhyAndTheOldRoleIsKept() = runTest(timeout = limit) {
        val roles = Roles(failure = ApiException.Http(503, ApiError("role_unavailable", "Publish the security rules.")))
        val e = env(roles); e.signedInAs("consumer")
        assertEquals("Publish the security rules.", e.get<AuthRepository>().refreshRole(force = true))
        assertEquals("consumer", e.role())
        roles.failure = null; roles.role = "admin"
        assertNull(e.get<AuthRepository>().refreshRole(force = true), "a failure is retried at once, not after the waiting time")
        assertEquals("admin", e.role())
    }

    @Test fun beingOfflineOrSignedOutIsNotWorthAMessage() = runTest(timeout = limit) {
        val roles = Roles(); val e = env(roles); e.signedInAs("admin")
        roles.failure = ApiException.Network(RuntimeException("no network"))
        assertNull(e.get<AuthRepository>().refreshRole(force = true)); assertEquals("admin", e.role(), "offline keeps what was known")
        now[0] += 16_000; roles.failure = ApiException.Http(401, ApiError("unauthenticated", "Please sign in again."))
        assertNull(e.get<AuthRepository>().refreshRole(force = true)); assertEquals("admin", e.role())
    }

    @Test fun itAsksAtMostEveryFiveMinutesAndAForcedCheckWaitsFifteenSeconds() = runTest(timeout = limit) {
        val roles = Roles(); val e = env(roles); e.signedInAs("consumer"); val auth = e.get<AuthRepository>()
        auth.refreshRole(); auth.refreshRole(); assertEquals(1, roles.asked, "the second is skipped")
        now[0] += 5 * 60_000 + 1; auth.refreshRole(); assertEquals(2, roles.asked)
        auth.refreshRole(force = true); assertEquals(2, roles.asked, "opening Me twice in a row does not ask twice")
        now[0] += 16_000; auth.refreshRole(force = true); assertEquals(3, roles.asked)
    }

    @Test fun theDemoBuildAndASignedOutPersonNeverAsk() = runTest(timeout = limit) {
        val demo = Roles(); val d = env(demo, withFirebase = false); d.signedInAs("consumer")
        assertNull(d.get<AuthRepository>().refreshRole(force = true)); assertEquals(0, demo.asked)
        val out = Roles(); val e = env(out)
        assertNull(e.get<AuthRepository>().refreshRole(force = true)); assertEquals(0, out.asked, "nobody is signed in")
    }
}
