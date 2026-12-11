package com.dealradar.server

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The limits on WhatsApp codes. Each message costs money and can be used to bother a stranger, so every one of these is deliberate. */
data class CodeLimits(
    /** How long a code can be used after it is sent. The approved WhatsApp template says the same number of minutes. */
    val ttlMs: Long = 5 * 60_000,
    /** Wait this long before asking for another code for the same number. */
    val resendCooldownMs: Long = 60_000,
    /** At most this many codes to one number in any hour. */
    val sendsPerHourPerPhone: Int = 5,
    /** A code is burned after this many wrong guesses. */
    val wrongAttemptsPerCode: Int = 5,
    /** At most this many wrong guesses on one number in any hour, across all its codes (stops a slow guess-and-resend attack). */
    val wrongAttemptsPerHourPerPhone: Int = 10,
    /** At most this many codes sent in a day, for the whole server: the ceiling on a bill if someone abuses it. */
    val dailyCap: Int = 3_000,
)

sealed interface CodeSend {
    data class Sent(val resendInSeconds: Int, val expiresInSeconds: Int) : CodeSend

    /** Asked too soon or too often for this number. */
    data class Wait(val retryAfterSeconds: Int) : CodeSend

    /** The server-wide daily cap is reached: nothing more goes out until tomorrow. */
    data object DailyCapReached : CodeSend
    data object NotOnWhatsApp : CodeSend
    data object Unavailable : CodeSend
}

sealed interface CodeCheck {
    data object Ok : CodeCheck
    data class Wrong(val attemptsLeft: Int) : CodeCheck
    data object Expired : CodeCheck

    /** No code is waiting for this number (none was asked for, or it was already used). Treated like an expired one. */
    data object NoCode : CodeCheck
    data class Locked(val retryAfterSeconds: Int) : CodeCheck
}

/**
 * Creates, sends and checks the one-time codes. State is held in memory, which is correct because the server runs as exactly one instance
 * (docs/BACKEND.md); a restart forgets codes that are waiting, and the person just asks for a new one. Codes are random six-digit numbers
 * from the platform's secure generator; only a keyed hash of each is kept, and it is compared in constant time.
 */
class WhatsAppCodes(
    private val sender: WhatsAppSender,
    private val limits: CodeLimits = CodeLimits(),
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val log: (String) -> Unit = {},
) {
    private class Pending(val hash: ByteArray, val expiresAt: Long, var attemptsLeft: Int)

    private val lock = Any()
    private val pending = HashMap<String, Pending>()
    private val sentAt = HashMap<String, ArrayDeque<Long>>()
    private val wrongAt = HashMap<String, ArrayDeque<Long>>()
    private var day = ""
    private var sentToday = 0
    private val key = ByteArray(32).also(random::nextBytes)

    /** Sends a new code to [phone] (E.164), unless a limit says to wait. */
    suspend fun send(phone: String): CodeSend {
        val code: String
        val now: Long
        synchronized(lock) {
            now = nowMs()
            rollDay(now)
            val sends = sentAt.getOrPut(phone) { ArrayDeque() }.also { prune(it, now) }
            sends.lastOrNull()?.let { last ->
                val wait = last + limits.resendCooldownMs - now
                if (wait > 0) return CodeSend.Wait(secondsUp(wait))
            }
            if (sends.size >= limits.sendsPerHourPerPhone) return CodeSend.Wait(secondsUp(sends.first() + HOUR - now))
            if (sentToday >= limits.dailyCap) return CodeSend.DailyCapReached
            code = "%06d".format(random.nextInt(1_000_000))
            // Reserved before the network call, so two quick requests can't both slip under a limit.
            sends.addLast(now)
            sentToday++
            pending[phone] = Pending(hash(phone, code), now + limits.ttlMs, limits.wrongAttemptsPerCode)
        }
        val outcome = try {
            sender.sendCode(phone, code)
        } catch (e: kotlinx.coroutines.CancellationException) {
            refund(phone, now); throw e
        } catch (e: Exception) {
            SendOutcome.Failed("the sender threw ${e.javaClass.simpleName}")
        }
        return when (outcome) {
            SendOutcome.Sent -> CodeSend.Sent((limits.resendCooldownMs / 1000).toInt(), (limits.ttlMs / 1000).toInt())
            SendOutcome.NotOnWhatsApp -> { refund(phone, now); CodeSend.NotOnWhatsApp }
            is SendOutcome.Failed -> { refund(phone, now); log("WhatsApp send failed: ${outcome.reason}"); CodeSend.Unavailable }
        }
    }

    /** Checks a code the person typed. A right code is used up: it can't be used twice. */
    fun check(phone: String, code: String): CodeCheck = synchronized(lock) {
        val now = nowMs()
        val wrong = wrongAt.getOrPut(phone) { ArrayDeque() }.also { prune(it, now) }
        if (wrong.size >= limits.wrongAttemptsPerHourPerPhone) return CodeCheck.Locked(secondsUp(wrong.first() + HOUR - now))
        val p = pending[phone] ?: return CodeCheck.NoCode
        if (now >= p.expiresAt) { pending.remove(phone); return CodeCheck.Expired }
        val ok = MessageDigest.isEqual(p.hash, hash(phone, code.trim()))
        if (ok) { pending.remove(phone); wrong.clear(); return CodeCheck.Ok }
        wrong.addLast(now)
        p.attemptsLeft--
        if (p.attemptsLeft <= 0) { pending.remove(phone); return CodeCheck.Wrong(0) }
        CodeCheck.Wrong(p.attemptsLeft)
    }

    /** Takes back a reservation when nothing was sent, so a failure on our side doesn't use up the person's allowance or the daily cap. */
    private fun refund(phone: String, at: Long) = synchronized(lock) {
        pending.remove(phone)
        sentAt[phone]?.remove(at)
        if (sentToday > 0) sentToday--
    }

    private fun hash(phone: String, code: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal("$phone:$code".toByteArray())

    private fun prune(q: ArrayDeque<Long>, now: Long) { while (q.isNotEmpty() && now - q.first() >= HOUR) q.removeFirst() }

    private fun rollDay(now: Long) {
        val today = (now / DAY).toString()
        if (today != day) { day = today; sentToday = 0 }
    }

    private fun secondsUp(ms: Long): Int = ((ms + 999) / 1000).toInt().coerceAtLeast(1)

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 86_400_000L
    }
}
