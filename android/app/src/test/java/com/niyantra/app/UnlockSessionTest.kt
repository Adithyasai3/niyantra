package com.niyantra.app

import org.junit.Assert.*
import org.junit.Test

class UnlockSessionTest {
    private val secret = "0123456789abcdef0123456789abcdef"
    private var time = 1_000L
    private val sent = mutableListOf<String>()
    private val s = UnlockSession(secret, 300_000, { time }, { "nonce${sent.size}" }, { sent.add(it) })

    private fun near() = repeat(3) { s.onRssi(-50) }
    private fun lastNonce() = sent.last { it.startsWith("CHAL:") }.substring(5)

    @Test fun hmacMatchesRfc4231() = assertEquals(
        "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
        hmacHex("Jefe", "what do ya want for nothing?"),
    )

    @Test fun fullWaitAndRightAnswerUnlocks() {
        near(); s.onMessage("UNLOCK_REQ")
        assertEquals("COUNTDOWN:300", sent.last())
        time += 300_000
        s.onMessage("UNLOCK_READY")
        s.onMessage("RESP:" + hmacHex(secret, lastNonce()))
        assertEquals(UnlockSession.State.UNLOCKED, s.state)
        assertEquals("DONE", sent.last())
    }

    @Test fun boxCannotSkipTheWait() {
        near(); s.onMessage("UNLOCK_REQ")
        time += 299_000
        s.onMessage("UNLOCK_READY")
        assertFalse(sent.any { it.startsWith("CHAL:") })
        assertEquals(UnlockSession.State.WAITING, s.state)
    }

    @Test fun fakeBoxIsRejected() {
        near(); s.onMessage("UNLOCK_REQ"); time += 300_000; s.onMessage("UNLOCK_READY")
        s.onMessage("RESP:" + hmacHex("f".repeat(32), lastNonce()))
        assertEquals(UnlockSession.State.IDLE, s.state)
        assertEquals("RESET", sent.last())
    }

    @Test fun unaskedAnswerIsIgnored() {
        near(); s.onMessage("RESP:" + hmacHex(secret, ""))
        assertEquals(UnlockSession.State.IDLE, s.state)
    }

    @Test fun walkingAwayResets() {
        near(); s.onMessage("UNLOCK_REQ"); repeat(3) { s.onRssi(-85) }
        assertEquals(UnlockSession.State.IDLE, s.state)
        assertEquals("RESET", sent.last())
    }

    @Test fun oneWeakReadingDoesNotReset() {
        near(); s.onMessage("UNLOCK_REQ"); s.onRssi(-80)
        assertEquals(UnlockSession.State.WAITING, s.state)
    }

    @Test fun farPhoneCannotStart() {
        repeat(3) { s.onRssi(-85) }; s.onMessage("UNLOCK_REQ")
        assertEquals(listOf("RESET"), sent)
    }

    @Test fun cancelKeepsLock() {
        near(); s.onMessage("UNLOCK_REQ"); s.onMessage("CANCEL"); time += 300_000; s.onMessage("UNLOCK_READY")
        assertEquals(UnlockSession.State.IDLE, s.state)
    }

    @Test fun pairMessageIsChecked() {
        val a = "AA:BB:CC:DD:EE:FF"
        assertEquals("aa:bb:cc:dd:ee:ff" to secret, parsePair("PAIR:aa:bb:cc:dd:ee:ff,$secret", a))
        assertNull(parsePair("PAIR:11:22:33:44:55:66,$secret", a))
        assertNull(parsePair("PAIR:aa:bb:cc:dd:ee:ff,0123", a))
    }
}
