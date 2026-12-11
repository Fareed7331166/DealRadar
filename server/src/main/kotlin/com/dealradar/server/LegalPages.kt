package com.dealradar.server

import io.ktor.http.ContentType
import io.ktor.http.withCharset
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Who runs the service and how to reach it (shown on the privacy policy), plus what the web "delete my account" page needs to
 * confirm a phone number. All of it comes from the environment (see docs/BACKEND.md); none of it is secret: the Firebase web API key
 * identifies the project to the browser and is public by design.
 */
data class SiteConfig(
    /** The person or business running DealRadar, as it should appear in the policy. */
    val operatorName: String = "",
    val contactEmail: String = "",
    /** The API key of the Firebase *web* app (Project settings -> Your apps -> Web). Without it the web page only shows the email route. */
    val firebaseWebApiKey: String = "",
    val authDomain: String = "",
    val projectId: String = "",
    /** `host:port` of the Auth emulator, set only when developing on a machine (the same variable the Firebase tools use). */
    val authEmulatorHost: String = "",
    /** The "Last updated" date on the policy. Change it whenever the policy text changes. */
    val updated: String = LegalPages.POLICY_UPDATED,
    /**
     * Set `ADMOB_ENABLED=true` when the app version you publish includes Google AdMob. The policy then says so (and what Google's ad
     * software collects); without it the policy says the app has no third-party advertising software. The server can't see which app
     * build a shopper has, so keep this matching the build you have published.
     */
    val adNetwork: Boolean = false,
    /** True when this server sends sign-in codes through WhatsApp: the policy then names WhatsApp (Meta) as a service that receives the number. */
    val whatsAppCodes: Boolean = false,
) {
    val identified: Boolean get() = operatorName.isNotBlank() && contactEmail.isNotBlank()
    val webDeletionReady: Boolean get() = firebaseWebApiKey.isNotBlank() && projectId.isNotBlank()

    /** What is still missing before the pages can be published, in plain words (logged at start-up). */
    fun problems(): List<String> = buildList {
        if (operatorName.isBlank()) add("OPERATOR_NAME is not set: the privacy policy shows a red placeholder instead of who runs DealRadar.")
        if (contactEmail.isBlank()) add("CONTACT_EMAIL is not set: the privacy policy and the delete page show a red placeholder instead of a contact address.")
        if (firebaseWebApiKey.isBlank()) add("FIREBASE_WEB_API_KEY is not set: the delete page can only tell people to email you, so it does not meet Google Play's account-deletion rule yet.")
    }

    companion object {
        fun fromEnv(env: Map<String, String>, projectId: String) = SiteConfig(
            operatorName = env["OPERATOR_NAME"].orEmpty().trim(),
            contactEmail = env["CONTACT_EMAIL"].orEmpty().trim(),
            firebaseWebApiKey = env["FIREBASE_WEB_API_KEY"].orEmpty().trim(),
            authDomain = env["FIREBASE_AUTH_DOMAIN"]?.trim()?.takeIf { it.isNotEmpty() } ?: "$projectId.firebaseapp.com",
            projectId = projectId,
            authEmulatorHost = env["FIREBASE_AUTH_EMULATOR_HOST"].orEmpty().trim(),
            adNetwork = env["ADMOB_ENABLED"].orEmpty().trim().lowercase() in setOf("1", "true", "yes"),
        )
    }
}

class Page(val body: String, val contentType: ContentType = ContentType.Text.Html.withCharset(Charsets.UTF_8), val indexable: Boolean = true)

/** The privacy policy and the "delete my account" page: plain HTML from `resources/web`, filled in from [SiteConfig]. */
object LegalPages {
    /** Bump when the policy text changes. */
    const val POLICY_UPDATED = "11 December 2026"

    /** The Firebase JS SDK served by Google. Bump to a current release from https://firebase.google.com/support/release-notes/js */
    const val FIREBASE_JS_VERSION = "11.10.0"

    private fun resource(name: String): String =
        (LegalPages::class.java.getResourceAsStream("/web/$name") ?: error("Missing resource web/$name")).use { it.readBytes().decodeToString() }

    private val layout = resource("layout.html")
    private val css = resource("site.css")
    private val privacyBody = resource("privacy.html")
    private val deleteBody = resource("delete-account.html")
    private val deletionEffects = resource("deletion-effects.html")
    val deleteScript: String = resource("delete-account.js")

    private val token = Regex("""\{\{(\w+)}}""")
    private val adNetworkOn = Regex("""<!--if-admob-->(.*?)<!--end-if-->""", RegexOption.DOT_MATCHES_ALL)
    private val adNetworkOff = Regex("""<!--if-no-admob-->(.*?)<!--end-if-->""", RegexOption.DOT_MATCHES_ALL)
    private val whatsAppOn = Regex("""<!--if-whatsapp-->(.*?)<!--end-if-->""", RegexOption.DOT_MATCHES_ALL)

    /** Keeps the `<!--if-admob-->` blocks of a template when [enabled] and the `<!--if-no-admob-->` blocks otherwise, and drops the rest. */
    internal fun applyAdNetwork(template: String, enabled: Boolean): String =
        template.replace(adNetworkOn) { if (enabled) it.groupValues[1] else "" }.replace(adNetworkOff) { if (enabled) "" else it.groupValues[1] }

    /** Keeps the `<!--if-whatsapp-->` blocks of a template when [enabled] and drops them otherwise. */
    internal fun applyWhatsApp(template: String, enabled: Boolean): String = template.replace(whatsAppOn) { if (enabled) it.groupValues[1] else "" }

    /** Replaces every `{{name}}` in one pass (so a value that itself contains braces is never expanded), and fails on a name with no value. */
    internal fun fill(template: String, values: Map<String, String>): String =
        token.replace(template) { m -> values[m.groupValues[1]] ?: error("Template has {{${m.groupValues[1]}}} but no value was given for it") }

    internal fun esc(s: String): String = buildString(s.length) {
        for (c in s) when (c) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(c) }
    }

    private val emailShape = Regex("""[^\s@<>"'&]+@[^\s@<>"'&]+\.[^\s@<>"'&]+""")

    private fun unset(what: String) = """<mark class="unset">[$what not set]</mark>"""
    private fun operator(site: SiteConfig) = if (site.operatorName.isBlank()) unset("operator name") else esc(site.operatorName)
    private fun contact(site: SiteConfig): String = when {
        site.contactEmail.isBlank() -> unset("contact email")
        emailShape.matches(site.contactEmail) -> """<a href="mailto:${esc(site.contactEmail)}">${esc(site.contactEmail)}</a>"""
        else -> esc(site.contactEmail)
    }

    private fun common(site: SiteConfig) = mapOf(
        "operator" to operator(site), "contact" to contact(site), "updated" to esc(site.updated), "deletion_effects" to deletionEffects.trimEnd(),
    )

    private fun page(site: SiteConfig, title: String, description: String, body: String, scripts: String = "", current: String): Page {
        val inner = fill(body, common(site) + mapOf("flow_hidden" to (if (site.webDeletionReady) "" else "hidden"), "unavailable_hidden" to (if (site.webDeletionReady) "hidden" else "")))
        val html = fill(layout, common(site) + mapOf(
            "title" to esc(title), "description" to esc(description), "css" to css, "body" to inner, "scripts" to scripts,
            "robots" to (if (site.identified) "" else """<meta name="robots" content="noindex">""" + "\n"),
            "nav_privacy" to (if (current == "privacy") """ aria-current="page"""" else ""),
            "nav_delete" to (if (current == "delete") """ aria-current="page"""" else ""),
        ))
        return Page(html, indexable = site.identified)
    }

    fun privacy(site: SiteConfig): Page = page(
        site, "Privacy policy", "What the DealRadar app and website do with your information, and how to delete your account.",
        applyWhatsApp(applyAdNetwork(privacyBody, site.adNetwork), site.whatsAppCodes), current = "privacy",
    )

    fun deleteAccount(site: SiteConfig): Page {
        val scripts = if (!site.webDeletionReady) "" else {
            val firebase = JsonObject(mapOf("apiKey" to JsonPrimitive(site.firebaseWebApiKey), "authDomain" to JsonPrimitive(site.authDomain), "projectId" to JsonPrimitive(site.projectId)))
            val cfg = JsonObject(mapOf(
                "firebase" to firebase,
                "authEmulator" to if (site.authEmulatorHost.isBlank()) JsonNull else JsonPrimitive("http://${site.authEmulatorHost}"),
            ))
            // The JSON sits inside a <script> element, so "<" is written as <: nothing in it can close the element.
            val json = cfg.toString().replace("<", "\\u003c")
            val sdk = "https://www.gstatic.com/firebasejs/$FIREBASE_JS_VERSION"
            """<script type="application/json" id="dr-config">$json</script>
<script defer src="$sdk/firebase-app-compat.js"></script>
<script defer src="$sdk/firebase-auth-compat.js"></script>
<script defer src="/assets/delete-account.js"></script>
"""
        }
        return page(site, "Delete your account", "Delete your DealRadar account and the information we hold about it, without installing the app.", deleteBody, scripts, current = "delete")
    }
}
