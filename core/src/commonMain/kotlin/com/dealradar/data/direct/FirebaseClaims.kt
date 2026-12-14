package com.dealradar.data.direct

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * What a Firebase ID token says about the person. This only READS the token on the phone, to show the right screens: it does not prove
 * anything (anybody can write a token that says whatever they like). The real check happens in Firestore, whose security rules verify the
 * token's signature and decide what it may read or write.
 */
class FirebaseClaims(val email: String, val provider: String, val expiresAtSeconds: Long) {
    val isSocial: Boolean get() = provider == "google.com" || provider == "apple.com"

    companion object {
        /** Null when [token] is not a Firebase ID token for [projectId], or carries no verified email. */
        @OptIn(ExperimentalEncodingApi::class)
        fun parse(token: String, projectId: String): FirebaseClaims? = try {
            val payload = token.split('.').getOrNull(1) ?: return null
            val o = Json.parseToJsonElement(Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(payload).decodeToString()).jsonObject
            fun str(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            if (str("aud") != projectId || str("iss") != "https://securetoken.google.com/$projectId") null
            else if (o["email_verified"]?.jsonPrimitive?.booleanOrNull != true) null
            else {
                val email = str("email")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                val provider = (o["firebase"] as? JsonObject)?.get("sign_in_provider")?.jsonPrimitive?.contentOrNull ?: ""
                if (email == null) null else FirebaseClaims(email, provider, o["exp"]?.jsonPrimitive?.longOrNull ?: 0L)
            }
        } catch (_: Exception) { null }
    }
}
