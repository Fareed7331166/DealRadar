package com.dealradar.server

import com.dealradar.data.remote.EngineConfig

/** Everything the server needs from its environment. No secrets live here: credentials come from the platform (Application Default Credentials). */
data class ServerConfig(
    val port: Int = 8080,
    /** The Firebase project; tokens are only accepted when issued for it. */
    val projectId: String,
    /** Phone numbers (E.164) that are always admins. Everyone else's role comes from their `users/{account}` document. */
    val adminPhones: Set<String> = emptySet(),
    /** Email addresses that are always admins when they sign in with Google or Apple (lower case). Never put these in the repository: it is public. */
    val adminEmails: Set<String> = emptySet(),
    /** Load the made-up Lahore sample data when the database is empty. For a staging project only. */
    val seedDemoData: Boolean = false,
    /** How often changes that don't need to be durable before answering (ad metering) are written. */
    val flushIntervalMs: Long = 2_000,
    /** Who runs the service, and what the privacy-policy and delete-account pages need. */
    val site: SiteConfig = SiteConfig(),
) {
    /** Every account that is always an admin: phone numbers and email addresses together. */
    val adminAccounts: Set<String> get() = adminPhones + adminEmails

    /** The rules the engine runs with: production settings, and the admin numbers can't be handed to a new merchant as its sign-in. */
    fun engineConfig(): EngineConfig =
        EngineConfig.Production.copy(reservedOwnerPhones = adminPhones.map { p -> p.filter { it.isDigit() } }.toSet())

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            val project = env["FIREBASE_PROJECT_ID"]?.trim().orEmpty()
            require(project.isNotEmpty()) { "FIREBASE_PROJECT_ID is not set. Set it to your Firebase project id (see docs/BACKEND.md)." }
            return ServerConfig(
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                projectId = project,
                adminPhones = env["ADMIN_PHONES"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                adminEmails = env["ADMIN_EMAILS"].orEmpty().split(',').mapNotNull { AccountKeys.email(it) }.toSet(),
                seedDemoData = env["SEED_DEMO_DATA"].equals("true", ignoreCase = true),
                flushIntervalMs = env["FLUSH_INTERVAL_MS"]?.toLongOrNull() ?: 2_000,
                site = SiteConfig.fromEnv(env, project),
            )
        }
    }
}
