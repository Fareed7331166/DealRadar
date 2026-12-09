package com.dealradar.server

import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuthException
import org.junit.jupiter.api.Assumptions
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Admin SDK in its real (non-emulator) mode, which checks signatures against Google's published keys. A token that
 * looks perfect (right project, right claims, a phone number) but was signed with someone else's key must be refused.
 * Runs only when the emulators are NOT configured, because the SDK relaxes signature checks in emulator mode.
 */
class ProductionModeTests {
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private fun part(json: String) = b64.encodeToString(json.toByteArray())

    private fun forged(project: String, alg: String, sign: Boolean): String {
        val now = System.currentTimeMillis() / 1000
        val header = part("""{"alg":"$alg","typ":"JWT","kid":"forged-key"}""")
        val body = part("""{"iss":"https://securetoken.google.com/$project","aud":"$project","sub":"attacker","iat":${now - 10},"exp":${now + 3000},"auth_time":${now - 10},"phone_number":"+923000000000","firebase":{"sign_in_provider":"phone"}}""")
        if (!sign) return "$header.$body."
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val sig = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update("$header.$body".toByteArray()) }.sign()
        return "$header.$body.${b64.encodeToString(sig)}"
    }

    @Test fun tokensSignedWithAnyoneElsesKeyAreRefused() = kotlinx.coroutines.runBlocking {
        Assumptions.assumeTrue(!Emulators.available, "emulator mode relaxes signature checks")
        val auth = Emulators.auth(Emulators.app("dealradar-prod"))
        val verifier = FirebaseTokenVerifier(auth)
        // unsigned ("alg": "none") and self-signed tokens, both claiming to be the admin's phone
        assertNull(verifier.verify(forged("dealradar-prod", "none", sign = false)))
        assertNull(verifier.verify(forged("dealradar-prod", "RS256", sign = true)))
        // and for the record: the SDK says why, so a network failure can't pass for a security check
        val e = runCatching { auth.verifyIdToken(forged("dealradar-prod", "RS256", sign = true)) }.exceptionOrNull() as? FirebaseAuthException
        Assumptions.assumeTrue(e != null && e.authErrorCode != AuthErrorCode.CERTIFICATE_FETCH_FAILED, "Google's public keys could not be fetched here")
        assertEquals(AuthErrorCode.INVALID_ID_TOKEN, e!!.authErrorCode)
    }
}
