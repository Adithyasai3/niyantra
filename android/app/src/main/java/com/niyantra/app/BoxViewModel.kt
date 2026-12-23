package com.niyantra.app

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.security.SecureRandom

class BoxViewModel(app: Application) : AndroidViewModel(app), BoxLink.Listener {
    private val lock = Lock(app)
    private val prefs = lock.prefs
    private val link = BoxLink(app, this)
    private var session: UnlockSession? = null
    private var started = false
    private var awayWaitStart = 0L
    private var sentMinutes = -1L

    var linkStatus by mutableStateOf("Not connected"); private set
    var ready by mutableStateOf(false); private set
    var paired by mutableStateOf(prefs.getString("secret", null) != null); private set
    var pairing by mutableStateOf(false); private set
    var locked by mutableStateOf(lock.active); private set
    var away by mutableStateOf(lock.away); private set
    var lockLeftMs by mutableStateOf(lock.remainingMs()); private set
    var waiting by mutableStateOf(false); private set
    var awayWaiting by mutableStateOf(false); private set
    var remainingSec by mutableStateOf(0L); private set
    var signal by mutableStateOf<Int?>(null); private set
    var note by mutableStateOf(""); private set
    var waitSec by mutableStateOf(prefs.getInt("waitSec", 300)); private set

    init { if (locked) newSession() }

    /** Called once Bluetooth permission is granted. */
    fun start() {
        if (started) return
        started = true
        LockService.startIfLocked(getApplication())
        if (paired) link.connect(prefs.getString("boxId", null))
    }

    fun startPairing() {
        if (lock.active) return // otherwise pairing another box would be a way out
        pairing = true
        note = "Hold the PAIR button on the box for 3 seconds"
        link.connect(null)
    }

    /** [awayFromBox] is ignored while the box is connected: then the phone is clearly near it. */
    fun lock(minutes: Int, awayFromBox: Boolean) {
        if (!paired || !BlockerService.running || minutes !in 1..MAX_LOCK_MINUTES) return
        lock.start(minutes * 60_000L, awayFromBox && !ready)
        LockService.startIfLocked(getApplication())
        note = if (lock.away) "Away lock" else "To unlock early, press UNLOCK on the box"
        tick()
    }

    fun onBlocked(app: String) {
        if (lock.active && !waiting && !awayWaiting) note = "$app is locked"
    }

    /** Admin setting. Refused while locked, otherwise shortening the wait would be a way out. */
    fun changeWait(seconds: Int) {
        if (lock.active || seconds !in WAIT_CHOICES) return
        waitSec = seconds
        prefs.edit().putInt("waitSec", seconds).apply()
    }

    // ---------- ending an away lock without the box ----------
    fun startAwayWait() {
        if (!lock.away || awayWaiting) return
        awayWaitStart = SystemClock.elapsedRealtime()
        awayWaiting = true
        note = "Keep Niyantra open while you wait"
        tick()
    }

    fun cancelAwayWait() {
        if (!awayWaiting) return
        awayWaiting = false
        if (lock.active) note = "Wait stopped, still locked"
    }

    fun finishAwayWait() {
        if (!awayWaiting || !lock.away || awayLeftMs() > 0) return
        lock.end()
        tick()
    }

    private fun awayLeftMs() = (awayWaitStart + waitSec * 1000L - SystemClock.elapsedRealtime()).coerceAtLeast(0)

    /** Runs a few times a second while the app is open, and picks up locks ended by time or by the admin. */
    fun tick() {
        val nowLocked = lock.active
        lockLeftMs = lock.remainingMs()
        away = lock.away
        if (nowLocked != locked) {
            locked = nowLocked
            awayWaiting = false
            waiting = false
            if (nowLocked) newSession() else {
                session = null
                note = "Unlocked"
            }
            sendStatus()
        } else if (nowLocked && minutesLeft() != sentMinutes) sendStatus()
        remainingSec = ((if (awayWaiting) awayLeftMs() else session?.remainingMs() ?: 0) + 999) / 1000
    }

    private fun newSession() {
        val secret = prefs.getString("secret", null) ?: return
        session = UnlockSession(
            secret, waitSec * 1000L, SystemClock::elapsedRealtime,
            { ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) } }, link::send,
        )
        waiting = false
    }

    private fun minutesLeft() = (lock.remainingMs() + 59_999) / 60_000

    private fun sendStatus() {
        sentMinutes = minutesLeft()
        link.send("STATUS:${if (lock.active) "Locked" else "Unlocked"},$sentMinutes,0")
    }

    private fun refresh() {
        val s = session ?: return
        waiting = s.state == UnlockSession.State.WAITING || s.state == UnlockSession.State.CHALLENGED
        if (s.note.isNotEmpty() && !awayWaiting) note = s.note
        if (s.state == UnlockSession.State.UNLOCKED) lock.end()
        tick()
    }

    override fun onLinkStatus(text: String, ready: Boolean) {
        linkStatus = text
        this.ready = ready
        if (ready) {
            sendStatus()
        } else {
            signal = null
            if (waiting) note = "Connection lost, wait reset"
        }
        // A new connection always starts from zero
        if (locked) newSession()
    }

    override fun onSignal(rssi: Int) {
        signal = rssi
        session?.onRssi(rssi)
        if (waiting) refresh()
    }

    override fun onBoxMessage(msg: String, address: String) {
        if (msg.startsWith("PAIR:")) {
            if (!pairing || lock.active) return
            val (id, secret) = parsePair(msg, address) ?: run { note = "Pairing failed, hold PAIR again"; return }
            prefs.edit().putString("boxId", id).putString("secret", secret).apply()
            paired = true
            pairing = false
            note = "Paired. Only this box can unlock the phone"
            return
        }
        if (msg == "UNLOCK_REQ" && session == null) {
            note = "Nothing is locked"
            return
        }
        session?.onMessage(msg)
        refresh()
    }

    override fun onCleared() = link.close()

    companion object {
        /** Seconds to wait before unlocking early. 30 s is for testing and demos only. */
        val WAIT_CHOICES = listOfNotNull(30.takeIf { BuildConfig.DEBUG }, 60, 120, 300, 600, 900, 1800)

        /** Lock lengths in minutes. 2 minutes is for testing and demos only. */
        const val MAX_LOCK_MINUTES = 12 * 60
        val LOCK_CHOICES = listOfNotNull(2.takeIf { BuildConfig.DEBUG }, 30, 60, 120, 180, 480)
    }
}
