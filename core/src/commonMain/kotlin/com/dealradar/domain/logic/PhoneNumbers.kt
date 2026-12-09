package com.dealradar.domain.logic

/** Phone number handling shared by sign-in (device) and merchant onboarding (server), so both agree on what a number is. */
object PhoneNumbers {
    /** "0300 1234567", "+92 300 1234567", "923001234567" -> "+923001234567"; null if it is not a Pakistani mobile number. */
    fun normalizePk(raw: String): String? {
        val d = raw.filter { it.isDigit() }
        val national = when {
            d.startsWith("92") && d.length == 12 -> d.drop(2)
            d.startsWith("0") && d.length == 11 -> d.drop(1)
            d.length == 10 -> d
            else -> return null
        }
        return if (national.startsWith("3") && national.length == 10) "+92$national" else null
    }
}
