package com.dealradar.server

import java.security.SecureRandom

/** Random ids and redemption codes must not be guessable, and must not repeat after a restart. */
internal val secure = SecureRandom()

internal fun randomId(prefix: String): String = prefix + "_" + java.math.BigInteger(64, secure).toString(36)
