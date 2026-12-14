package com.dealradar.domain.logic

/**
 * Email handling shared by the server (who someone is) and merchant onboarding (who may sign in as a merchant), so both agree on what an
 * address is. People sign in with Google or Apple, so a merchant's owner is the email their Google or Apple account uses.
 */
object Emails {
    private val SHAPE = Regex("^[^\\s@/]{1,64}@[^\\s@/]{1,190}\\.[^\\s@/]{2,63}$")

    /** "  Name@Gmail.com " -> "name@gmail.com"; null when it does not look like an email address. */
    fun normalize(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { it.length <= 254 && SHAPE.matches(it) }
}
