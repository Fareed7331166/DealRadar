package com.dealradar.server

import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val READY = SiteConfig(
    operatorName = "Acme Deals (Pvt) Ltd", contactEmail = "privacy@acme.example", firebaseWebApiKey = "AIzaSyTestKey",
    authDomain = "acme-deals.firebaseapp.com", projectId = "acme-deals",
)

private fun ApplicationTestBuilder.pagesFor(site: SiteConfig) {
    application { dealRadarModule(ServerDeps(Harness(seed = false).persistent, FakeVerifier, StaticUserDirectory(emptyMap()), site = site)) }
}

private suspend fun ApplicationTestBuilder.page(path: String): HttpResponse = client.get(path)

/** The privacy policy and the web "delete my account" page that Google Play links to. */
class LegalPagesTests {

    @Test fun thePrivacyPolicyIsPublicAndNamesWhoRunsDealRadarAndHowToReachThem() = testApplication {
        pagesFor(READY)
        val r = page("/privacy")
        assertEquals(HttpStatusCode.OK, r.status)
        assertTrue(r.headers[HttpHeaders.ContentType]!!.startsWith("text/html"))
        val html = r.bodyAsText()
        assertTrue("Acme Deals (Pvt) Ltd" in html)
        assertTrue("""<a href="mailto:privacy@acme.example">privacy@acme.example</a>""" in html)
        assertTrue("Last updated ${LegalPages.POLICY_UPDATED}" in html)
        assertFalse("{{" in html, "every placeholder was filled")
        assertFalse("unset" in html.substringAfter("<main>"), "nothing is left as a red 'not set' marker when configured")
        assertNull(r.headers["X-Robots-Tag"], "a configured policy may be indexed")
        assertFalse("noindex" in html)
    }

    @Test fun thePolicyCoversWhatPlayAsksForAndLinksToTheDeletionPage() = testApplication {
        pagesFor(READY)
        val html = page("/privacy").bodyAsText()
        for (topic in listOf("What we collect", "Who handles your information", "How long we keep it", "Your choices", "Security", "Children", "Changes to this policy", "Contact")) {
            assertTrue(topic in html, "the policy has a section on: $topic")
        }
        for (data in listOf("Your email address", "A mobile number, if you signed in with one in an earlier version", "Redemption codes", "Offers you report", "Your location", "Technical information")) assertTrue(data in html, "it says what it does with: $data")
        assertTrue("""href="/delete-account"""" in html, "it links to the web deletion page")
        assertTrue("Me &rarr; Delete my data" in html, "and to the in-app route")
    }

    @Test fun beforeItIsConfiguredThePagesShowRedPlaceholdersAndStayOutOfSearchResults() = testApplication {
        pagesFor(SiteConfig())
        for (path in listOf("/privacy", "/delete-account")) {
            val r = page(path)
            val html = r.bodyAsText()
            assertTrue("""<mark class="unset">[operator name not set]</mark>""" in html, "$path: who runs it is visibly missing")
            assertTrue("""<mark class="unset">[contact email not set]</mark>""" in html, "$path: the contact address is visibly missing")
            assertEquals("noindex", r.headers["X-Robots-Tag"])
            assertTrue("""<meta name="robots" content="noindex">""" in html)
        }
    }

    @Test fun startUpTellsTheOwnerExactlyWhatIsStillMissing() {
        assertEquals(3, SiteConfig().problems().size)
        assertTrue(SiteConfig().problems().any { "OPERATOR_NAME" in it } && SiteConfig().problems().any { "CONTACT_EMAIL" in it } && SiteConfig().problems().any { "FIREBASE_WEB_API_KEY" in it })
        assertEquals(emptyList(), READY.problems())
    }

    @Test fun whatTheOwnerTypesIsEscapedSoItCanNeverInjectMarkup() = testApplication {
        pagesFor(READY.copy(operatorName = """<script>alert(1)</script> & "Co" 'x'""", contactEmail = """me"><img src=x onerror=alert(1)>"""))
        for (path in listOf("/privacy", "/delete-account")) {
            val html = page(path).bodyAsText()
            assertFalse("<script>alert(1)" in html, "$path: the operator name is escaped")
            assertTrue("&lt;script&gt;alert(1)&lt;/script&gt; &amp; &quot;Co&quot; &#39;x&#39;" in html)
            assertFalse("<img src=x" in html, "$path: so is a hostile contact address")
            assertFalse("mailto:" in html.substringAfter("<main>"), "and something that is not an email address never becomes a mailto link")
        }
    }

    @Test fun theDeletePageLoadsTheFirebaseSignInAndHandsItTheProjectsWebConfig() = testApplication {
        pagesFor(READY)
        val r = page("/delete-account")
        assertEquals(HttpStatusCode.OK, r.status)
        val html = r.bodyAsText()
        val json = html.substringAfter("""id="dr-config">""").substringBefore("</script>")
        assertEquals("""{"firebase":{"apiKey":"AIzaSyTestKey","authDomain":"acme-deals.firebaseapp.com","projectId":"acme-deals"},"authEmulator":null}""", json)
        val sdk = "https://www.gstatic.com/firebasejs/${LegalPages.FIREBASE_JS_VERSION}"
        assertTrue("""<script defer src="$sdk/firebase-app-compat.js"></script>""" in html)
        assertTrue("""<script defer src="$sdk/firebase-auth-compat.js"></script>""" in html)
        assertTrue("""<script defer src="/assets/delete-account.js"></script>""" in html)
        assertTrue("""<section id="flow" >""" in html, "the form is shown")
        assertTrue("""id="unavailable" hidden""" in html, "and the 'not working' notice is not")
        assertTrue("Can't sign in with Google?" in html && "privacy@acme.example" in html, "people who can't use it are told to email")
    }

    @Test fun theDeletePageExplainsExactlyWhatDeletionDoesAndTheSameWordsAreInThePolicy() = testApplication {
        pagesFor(READY)
        val del = page("/delete-account").bodyAsText(); val pol = page("/privacy").bodyAsText()
        val effects = listOf("Your sign-in", "Redemption codes you haven't used", "Codes you already used", "Reports you filed", "If you manage a merchant")
        for (e in effects) { assertTrue(e in del, "delete page: $e"); assertTrue(e in pol, "policy: $e") }
        assertTrue("cannot be undone" in del.lowercase())
        assertTrue("Me &rarr; Delete my data" in del, "it says the phone's own data needs the in-app step")
    }

    @Test fun theDeletePageOffersGoogleAndThePolicyDisclosesTheEmailAndTheAppleAndGoogleSignIns() = testApplication {
        pagesFor(READY)
        val del = page("/delete-account").bodyAsText(); val pol = page("/privacy").bodyAsText()
        assertTrue("""<button type="button" id="google">Continue with Google</button>""" in del, "people who signed in with Google can delete without a phone")
        assertTrue("Apple" in del && "Me &rarr; Delete my data" in del, "Apple accounts are sent to the in-app step")
        assertTrue("Your email address" in pol, "the table of what is collected has a row for the email")
        assertTrue("Apple" in pol && "private relay" in pol.lowercase(), "Apple's hidden address is explained")
        assertTrue("Continue with Google" in pol || "Google or Apple" in pol, "the policy says where the email comes from")
        // no phone flow any more: no number box, no code step, no reCAPTCHA
        for (gone in listOf("""id="phone"""", "step-code", "recaptcha", "Send me a code")) assertFalse(gone in del, "the delete page has no phone step: $gone")
        assertTrue("does not ask for a mobile number" in pol, "the policy says sign-in needs no phone number")
        // the page's script wires the button, and a closed pop-up is not shown as an error
        val js = page("/assets/delete-account.js").bodyAsText()
        assertTrue("signInWithPopup" in js && "GoogleAuthProvider" in js)
        assertTrue("auth/popup-closed-by-user" in js)
        assertFalse("signInWithPhoneNumber" in js || "RecaptchaVerifier" in js, "the script has no phone sign-in")
    }

    @Test fun anAuthEmulatorIsOnlyEverPassedToThePageWhenOneIsConfigured() = testApplication {
        pagesFor(READY.copy(authEmulatorHost = "127.0.0.1:9099"))
        assertTrue(""""authEmulator":"http://127.0.0.1:9099"""" in page("/delete-account").bodyAsText())
    }

    @Test fun aHostileConfigValueCannotCloseTheScriptElementItSitsIn() = testApplication {
        pagesFor(READY.copy(firebaseWebApiKey = """k</script><img src=x onerror=alert(1)>"""))
        val html = page("/delete-account").bodyAsText()
        assertFalse("<img src=x" in html)
        assertTrue("\\u003c/script>" in html.substringAfter("""id="dr-config">""").substringBefore("</script>"))
    }

    @Test fun withoutAWebApiKeyTheDeletePageOnlyOffersTheEmailRouteAndLoadsNoScripts() = testApplication {
        pagesFor(READY.copy(firebaseWebApiKey = ""))
        val html = page("/delete-account").bodyAsText()
        assertFalse("gstatic" in html || "dr-config" in html || "delete-account.js" in html)
        assertTrue("""<section id="flow" hidden>""" in html, "the form is hidden")
        assertFalse("""id="unavailable" hidden""" in html, "and the notice is shown")
        assertTrue("privacy@acme.example" in html)
    }

    @Test fun theScriptIsServedAsJavaScriptAndCallsTheSameRouteTheApiServes() = testApplication {
        pagesFor(READY)
        val r = page("/assets/delete-account.js")
        assertEquals(HttpStatusCode.OK, r.status)
        assertTrue(r.headers[HttpHeaders.ContentType]!!.startsWith("application/javascript"))
        assertEquals("nosniff", r.headers["X-Content-Type-Options"])
        val js = r.bodyAsText()
        assertTrue("""method: "DELETE"""" in js && "/v1/me" in js && "Bearer " in js)
    }

    @Test fun everyPageIsCacheableButCanNeverBeFramedByAnotherSite() = testApplication {
        pagesFor(READY)
        for (path in listOf("/privacy", "/delete-account", "/assets/delete-account.js")) {
            val r = page(path)
            assertTrue(r.headers[HttpHeaders.CacheControl]!!.startsWith("public"), "$path is cacheable (it holds no personal data)")
            assertEquals("DENY", r.headers["X-Frame-Options"], "$path")
            assertEquals("frame-ancestors 'none'", r.headers["Content-Security-Policy"], "$path: a page with a delete button must not be framed")
            assertEquals("nosniff", r.headers["X-Content-Type-Options"])
            assertEquals("no-referrer", r.headers["Referrer-Policy"])
        }
    }

    @Test fun theApiStillAnswersNextToThePagesAndTheirPathsAreNotApiRoutes() = testApplication {
        pagesFor(READY)
        assertEquals("ok", client.get("/healthz").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/privacy").status, "pages live outside /v1")
        assertEquals(HttpStatusCode.NotFound, client.get("/delete-account/x").status)
    }

    @Test fun templatesFillInOnePassAndAMissingValueIsAnErrorNotABlank() {
        assertEquals("a {{b}} c", LegalPages.fill("a {{x}} c", mapOf("x" to "{{b}}")), "braces inside a value are not expanded again")
        val e = assertFailsWith<IllegalStateException> { LegalPages.fill("hello {{nobody}}", emptyMap()) }
        assertNotNull(e.message); assertTrue("nobody" in e.message!!)
    }

    // ---- the policy must say whether the app has Google's ad software in it ---------------------------------------------------------

    @Test fun withoutAdMobThePolicySaysTheAppHasNoThirdPartyAdvertisingSoftware() = testApplication {
        pagesFor(READY) // ADMOB_ENABLED not set
        val html = page("/privacy").bodyAsText()
        assertTrue("no advertising or analytics software from other companies" in html)
        assertTrue("doesn't use your phone's advertising ID" in html)
        assertTrue("we don't use advertising networks" in html)
        assertFalse("AdMob" in html, "no mention of a network the app doesn't have")
        assertFalse("<!--" in html.substringAfter("<main>"), "no template marker is left in the page")
    }

    @Test fun withAdMobThePolicyDisclosesGoogleAdsAndStopsClaimingThereAreNone() = testApplication {
        pagesFor(READY.copy(adNetwork = true))
        val html = page("/privacy").bodyAsText()
        assertTrue("Google AdMob" in html && "non-personalised" in html)
        assertTrue("What Google's ad software collects" in html, "it has a row in the table of what is collected")
        assertTrue("advertising ID" in html && "Settings" in html, "it says the Android advertising ID may be used and how to reset it")
        assertTrue("policies.google.com" in html, "it points to Google's own explanation")
        // the sentences that would now be false are gone
        assertFalse("no advertising or analytics software from other companies" in html)
        assertFalse("doesn't use your phone's advertising ID" in html)
        assertFalse("we don't use advertising networks" in html)
        assertTrue("We don't sell or rent your information." in html, "what is still true stays")
        assertFalse("<!--" in html.substringAfter("<main>"), "no template marker is left in the page")
        assertFalse("{{" in html)
    }

    @Test fun adNetworkBlocksAreKeptOrDroppedWholeAndOnlyOnce() {
        val t = "a<!--if-admob-->B<!--end-if-->c<!--if-no-admob-->D<!--end-if-->e"
        assertEquals("aBce", LegalPages.applyAdNetwork(t, enabled = true))
        assertEquals("acDe", LegalPages.applyAdNetwork(t, enabled = false))
        assertEquals("plain", LegalPages.applyAdNetwork("plain", enabled = true), "text with no markers is untouched")
        val multi = "<!--if-admob-->x\ny<!--end-if-->"
        assertEquals("x\ny", LegalPages.applyAdNetwork(multi, true), "a block may span lines")
    }

    @Test fun theAdMobSettingComesFromTheEnvironmentAndDefaultsToOff() {
        assertFalse(SiteConfig.fromEnv(emptyMap(), "p").adNetwork, "off unless the owner says the published app has AdMob")
        for (v in listOf("true", "TRUE", " 1 ", "yes")) assertTrue(SiteConfig.fromEnv(mapOf("ADMOB_ENABLED" to v), "p").adNetwork, "'$v' turns it on")
        for (v in listOf("false", "0", "", "no", "enabled")) assertFalse(SiteConfig.fromEnv(mapOf("ADMOB_ENABLED" to v), "p").adNetwork, "'$v' leaves it off")
    }

    @Test fun theSiteSettingsComeFromTheEnvironmentWithSensibleDefaults() {
        val s = SiteConfig.fromEnv(mapOf("OPERATOR_NAME" to "  Acme  ", "CONTACT_EMAIL" to "a@b.example", "FIREBASE_WEB_API_KEY" to "key", "FIREBASE_AUTH_EMULATOR_HOST" to "127.0.0.1:9099"), "acme-deals")
        assertEquals("Acme", s.operatorName); assertEquals("a@b.example", s.contactEmail); assertEquals("key", s.firebaseWebApiKey)
        assertEquals("acme-deals.firebaseapp.com", s.authDomain, "the Firebase default sign-in domain")
        assertEquals("127.0.0.1:9099", s.authEmulatorHost)
        assertEquals("login.acme.example", SiteConfig.fromEnv(mapOf("FIREBASE_AUTH_DOMAIN" to "login.acme.example"), "p").authDomain, "a custom auth domain wins")
        val bare = ServerConfig.fromEnv(mapOf("FIREBASE_PROJECT_ID" to "p"))
        assertEquals("p.firebaseapp.com", bare.site.authDomain); assertFalse(bare.site.identified); assertFalse(bare.site.webDeletionReady)
    }
}
