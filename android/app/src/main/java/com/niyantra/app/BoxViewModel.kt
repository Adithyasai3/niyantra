package com.niyantra.app

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.security.SecureRandom

class BoxViewModel(app: Application) : AndroidViewModel(app), BoxLink.Listener {
    private val prefs = app.getSharedPreferences("niyantra", Context.MODE_PRIVATE)
    private val link = BoxLink(app, this)
    private var session: UnlockSession? = null
    private var started = false

    var linkStatus by mutableStateOf("Not connected"); private set
    var ready by mutableStateOf(false); private set
    var paired by mutableStateOf(prefs.getString("secret", null) != null); private set
    var pairing by mutableStateOf(false); private set
    var locked by mutableStateOf(prefs.getBoolean("locked", false)); private set
    var waiting by mutableStateOf(false); private set
    var remainingSec by mutableStateOf(0L); private set
    var signal by mutableStateOf<Int?>(null); private set
    var note by mutableStateOf(""); private set
    var waitSec by mutableStateOf(prefs.getInt("waitSec", 300)); private set

    /** Called once Bluetooth permission is granted. */
    fun start() {
        if (started) return
        started = true
        if (paired) link.connect(prefs.getString("boxId", null))
    }

    fun startPairing() {
        if (locked) return // otherwise pairing another box would be a way out
        pairing = true
        note = "Hold the PAIR button on the box for 3 seconds"
        link.connect(null)
    }

    fun lock() {
        if (!paired) return
        saveLocked(true)
        newSession()
        note = "To unlock, press UNLOCK on the box"
        sendStatus()
    }

    fun onBlocked(app: String) {
        if (locked && !waiting) note = "$app is locked. Go to the box and press UNLOCK"
    }

    /** Admin setting. Refused while locked, otherwise shortening the wait would be a way out. */
    fun changeWait(seconds: Int) {
        if (locked || seconds !in WAIT_CHOICES) return
        waitSec = seconds
        prefs.edit().putInt("waitSec", seconds).apply()
    }

    fun tick() {
        remainingSec = ((session?.remainingMs() ?: 0) + 999) / 1000
    }

    private fun newSession() {
        val secret = prefs.getString("secret", null) ?: return
        session = UnlockSession(
            secret, waitSec * 1000L, SystemClock::elapsedRealtime,
            { ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) } }, link::send,
        )
        waiting = false
    }

    private fun saveLocked(on: Boolean) {
        locked = on
        prefs.edit().putBoolean("locked", on).apply()
    }

    private fun sendStatus() = link.send("STATUS:${if (locked) "Locked" else "Unlocked"},0,0")

    private fun refresh() {
        val s = session ?: return
        waiting = s.state == UnlockSession.State.WAITING || s.state == UnlockSession.State.CHALLENGED
        if (s.note.isNotEmpty()) note = s.note
        if (s.state == UnlockSession.State.UNLOCKED) {
            saveLocked(false)
            session = null
            sendStatus()
        }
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
        refresh()
    }

    override fun onBoxMessage(msg: String, address: String) {
        if (msg.startsWith("PAIR:")) {
            if (!pairing) return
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
        /** Seconds to wait beside the box. 30 s is for testing and demos only. */
        val WAIT_CHOICES = listOfNotNull(30.takeIf { BuildConfig.DEBUG }, 60, 120, 300, 600, 900, 1800)
    }
}
