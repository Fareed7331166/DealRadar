package com.dealradar.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/**
 * One line of the admin activity log: who changed what, and when. Written by the server for every admin action that changes something
 * (catalogue changes, suspensions, review decisions, recorded payments); never for reads and never for refused requests.
 */
@Serializable
data class AuditEntry(
    val id: String,
    /** Counts up by one for every entry, so the order is exact even when two happen in the same millisecond. */
    val seq: Long,
    val at: Instant,
    /** The admin's phone number, `"system"` for something the server did by itself, or [FORMER_MEMBER] once that person deleted their account. */
    val actor: String,
    /** Machine-readable, for example `merchant.suspend`. */
    val action: String,
    /** What it was done to, for example `merchant:m_brew`. */
    val target: String,
    /** A sentence a person can read, with names rather than ids. It never contains a phone number. */
    val summary: String,
) {
    companion object {
        const val SYSTEM = "system"
        const val FORMER_MEMBER = "former team member"
    }
}

/** A page of the log, newest first. [hasMore] says whether older entries exist: ask again with `before` = the last entry's [AuditEntry.seq]. */
@Serializable
data class AuditPage(val entries: List<AuditEntry>, val hasMore: Boolean)

/** What deleting an account removed, so the app can tell the person what happened. */
@Serializable
data class AccountErasure(
    /** Unused and expired redemption codes that were deleted. */
    val codesRemoved: Int,
    /** Codes that were already used at a shop: kept for the merchant's records, no longer linked to the person. */
    val usedCodesUnlinked: Int,
    val reportsRemoved: Int,
    /** The merchant that was suspended because this was its only sign-in number, or null. */
    val merchantSuspended: String? = null,
)
