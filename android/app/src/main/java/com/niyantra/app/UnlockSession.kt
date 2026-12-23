package com.niyantra.app

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HMAC-SHA256 as lowercase hex, the same calculation the box does. */
fun hmacHex(secret: String, message: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
    return mac.doFinal(message.toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * Decides whether the phone may unlock. No Android code here, so it can be unit tested.
 * The box is never trusted on time: this class keeps its own clock and checks the box's HMAC.
 */
class UnlockSession(
    private val secret: String,
    private val waitMs: Long,
    private val now: () -> Long,
    private val newNonce: () -> String,
    private val send: (String) -> Unit,
) {
    enum class State { IDLE, WAITING, CHALLENGED, UNLOCKED }

    var state = State.IDLE
        private set
    var note = ""
        private set
    private var startedAt = 0L
    private var nonce = ""
    private val readings = ArrayDeque<Int>()

    /** Average of the last 3 readings, or null until there are 3. */
    val signal: Int? get() = if (readings.size < 3) null else readings.sum() / readings.size

    fun remainingMs(): Long =
        if (state == State.WAITING || state == State.CHALLENGED) (startedAt + waitMs - now()).coerceAtLeast(0) else 0

    fun onRssi(rssi: Int) {
        readings.addLast(rssi)
        if (readings.size > 3) readings.removeFirst()
        val s = signal ?: return
        if ((state == State.WAITING || state == State.CHALLENGED) && s < MIN_RSSI) {
            reset("Phone moved away, wait reset")
        }
    }

    fun onMessage(msg: String) {
        when {
            msg == "UNLOCK_REQ" && state != State.UNLOCKED -> {
                val s = signal
                if (s == null || s < MIN_RSSI) return reset("Bring the phone closer to the box")
                startedAt = now()
                nonce = ""
                state = State.WAITING
                note = "Stay beside the box"
                send("COUNTDOWN:${waitMs / 1000}")
            }
            msg == "CANCEL" && state != State.UNLOCKED -> { state = State.IDLE; note = "Cancelled, still locked" }
            msg == "UNLOCK_READY" && (state == State.WAITING || state == State.CHALLENGED) -> {
                if (remainingMs() > 0) { note = "Too early, keep waiting"; return }
                nonce = newNonce()
                state = State.CHALLENGED
                send("CHAL:$nonce")
            }
            msg.startsWith("RESP:") && state == State.CHALLENGED -> {
                val expected = hmacHex(secret, nonce).toByteArray()
                nonce = ""
                if (MessageDigest.isEqual(expected, msg.substring(5).toByteArray())) {
                    state = State.UNLOCKED
                    note = "Unlocked"
                    send("DONE")
                } else reset("Wrong answer: this is not your box")
            }
        }
    }

    private fun reset(why: String) {
        state = State.IDLE
        nonce = ""
        note = why
        send("RESET")
    }

    companion object { const val MIN_RSSI = -65 }
}

/** Reads PAIR:<id>,<secret>. Returns null unless it is well formed and comes from the connected box. */
fun parsePair(msg: String, connectedAddress: String): Pair<String, String>? {
    val parts = msg.removePrefix("PAIR:").split(",")
    if (!msg.startsWith("PAIR:") || parts.size != 2) return null
    val (id, secret) = parts
    if (!id.equals(connectedAddress, ignoreCase = true) || !Regex("[0-9a-f]{32}").matches(secret)) return null
    return id to secret
}
