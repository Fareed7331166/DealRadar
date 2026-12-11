package com.dealradar.data.remote

import kotlinx.serialization.Serializable

/**
 * The wire types for signing in with a code sent through WhatsApp (real backend only; the demo build has no WhatsApp). Both the server
 * (`:server`) and the app use them, so the two cannot drift apart.
 *
 *   GET  /v1/auth/channels            -> AuthChannels          (what this server can send codes through)
 *   POST /v1/auth/whatsapp/send       WhatsAppSendRequest   -> WhatsAppSendReply
 *   POST /v1/auth/whatsapp/verify     WhatsAppVerifyRequest -> WhatsAppTokens
 *   POST /v1/auth/whatsapp/refresh    WhatsAppRefreshRequest-> WhatsAppTokens
 */
@Serializable data class AuthChannels(val whatsapp: Boolean = false)

@Serializable data class WhatsAppSendRequest(val phone: String)

/** The code was sent. [resendInSeconds] is when another may be asked for; [expiresInSeconds] is how long this one is good for. */
@Serializable data class WhatsAppSendReply(val resendInSeconds: Int, val expiresInSeconds: Int)

@Serializable data class WhatsAppVerifyRequest(val phone: String, val code: String)

/**
 * A Firebase sign-in the server completed on the person's behalf: an ID token for every request (valid [expiresInSeconds]) and a
 * refresh token to get the next one. [newAccount] is true when this number had no account before this sign-in, false for a returning
 * user. It is only ever told to someone who has just proved they hold the number.
 */
@Serializable data class WhatsAppTokens(
    val idToken: String,
    val refreshToken: String,
    val expiresInSeconds: Int,
    val newAccount: Boolean = false,
)

@Serializable data class WhatsAppRefreshRequest(val refreshToken: String)
