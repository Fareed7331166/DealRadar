package com.dealradar.server

import com.dealradar.data.remote.EngineConfig

/** Everything the server needs from its environment. No secrets live here: credentials come from the platform (Application Default Credentials). */
data class ServerConfig(
    val port: Int = 8080,
    /** The Firebase project; tokens are only accepted when issued for it. */
    val projectId: String,
    /** Phone numbers (E.164) that are always admins. Everyone else's role comes from their `users/{phone}` document. */
    val adminPhones: Set<String> = emptySet(),
    /** Load the made-up Lahore sample data when the database is empty. For a staging project only. */
    val seedDemoData: Boolean = false,
    /** How often changes that don't need to be durable before answering (ad metering) are written. */
    val flushIntervalMs: Long = 2_000,
    /** Who runs the service, and what the privacy-policy and delete-account pages need. */
    val site: SiteConfig = SiteConfig(),
    /** Sign-in codes through WhatsApp; off unless configured (see [WhatsAppConfig]). */
    val whatsApp: WhatsAppConfig = WhatsAppConfig(),
) {
    /** The rules the engine runs with: production settings, and the admin numbers can't be handed to a new merchant as its sign-in. */
    fun engineConfig(): EngineConfig =
        EngineConfig.Production.copy(reservedOwnerPhones = adminPhones.map { p -> p.filter { it.isDigit() } }.toSet())

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            val project = env["FIREBASE_PROJECT_ID"]?.trim().orEmpty()
            require(project.isNotEmpty()) { "FIREBASE_PROJECT_ID is not set. Set it to your Firebase project id (see docs/BACKEND.md)." }
            val whatsApp = WhatsAppConfig.fromEnv(env)
            return ServerConfig(
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                projectId = project,
                adminPhones = env["ADMIN_PHONES"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                seedDemoData = env["SEED_DEMO_DATA"].equals("true", ignoreCase = true),
                flushIntervalMs = env["FLUSH_INTERVAL_MS"]?.toLongOrNull() ?: 2_000,
                site = SiteConfig.fromEnv(env, project).let { site -> site.copy(whatsAppCodes = whatsApp.enabled && site.firebaseWebApiKey.isNotBlank()) },
                whatsApp = whatsApp,
            )
        }
    }
}

/**
 * Sign-in codes through WhatsApp. All settings come from the environment (docs/BACKEND.md). [meta] is set only when the three required
 * `WHATSAPP_*` values are present; `WHATSAPP_ACCESS_TOKEN` is a secret, so pass it with `--set-secrets`, not `--set-env-vars`.
 */
data class WhatsAppConfig(
    val meta: MetaConfig? = null,
    /** Development only: write the code to the server log instead of sending it. Honoured only when the Firebase emulators are in use. */
    val devLogCodes: Boolean = false,
    val limits: CodeLimits = CodeLimits(),
    /** Names of `WHATSAPP_*` settings that are set while others that go with them are not, for the start-up warning. */
    val missing: List<String> = emptyList(),
) {
    val enabled: Boolean get() = meta != null || devLogCodes

    companion object {
        private val required = listOf("WHATSAPP_PHONE_NUMBER_ID", "WHATSAPP_ACCESS_TOKEN", "WHATSAPP_TEMPLATE_NAME")

        fun fromEnv(env: Map<String, String>): WhatsAppConfig {
            fun v(k: String) = env[k].orEmpty().trim()
            val set = required.filter { v(it).isNotEmpty() }
            val meta = if (set.size == required.size) MetaConfig(
                phoneNumberId = v("WHATSAPP_PHONE_NUMBER_ID"), accessToken = v("WHATSAPP_ACCESS_TOKEN"), templateName = v("WHATSAPP_TEMPLATE_NAME"),
                templateLanguage = v("WHATSAPP_TEMPLATE_LANG").ifEmpty { "en_US" }, graphVersion = v("WHATSAPP_GRAPH_VERSION").ifEmpty { "v23.0" },
            ) else null
            val emulated = v("FIREBASE_AUTH_EMULATOR_HOST").isNotEmpty() || v("FIRESTORE_EMULATOR_HOST").isNotEmpty()
            return WhatsAppConfig(
                meta = meta,
                devLogCodes = meta == null && emulated && v("WHATSAPP_DEV_LOG_CODES").lowercase() in setOf("1", "true", "yes"),
                limits = CodeLimits(dailyCap = v("WHATSAPP_DAILY_CAP").toIntOrNull()?.takeIf { it > 0 } ?: CodeLimits().dailyCap),
                missing = if (set.isNotEmpty() && set.size < required.size) required - set.toSet() else emptyList(),
            )
        }
    }
}
