package com.niyantra.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AdminViewModel(app: Application) : AndroidViewModel(app) {
    private val list = BlockList(app)
    private val prefs = list.prefs
    private val lock = Lock(app)

    var hasPin by mutableStateOf(prefs.contains(PIN)); private set
    var signedIn by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set
    var blocked by mutableStateOf(list.apps); private set
    var shorts by mutableStateOf(list.shorts); private set
    var choices by mutableStateOf<List<AppEntry>>(emptyList()); private set

    private val locked get() = lock.active

    /** First time, or changing the PIN while signed in. */
    fun setPin(pin: String, repeat: String, done: () -> Unit) {
        if (busy || (hasPin && !signedIn)) return
        error = when {
            !AdminPin.isValid(pin) -> "Use 4 to 8 digits"
            pin != repeat -> "The PINs don't match"
            else -> ""
        }
        if (error.isNotEmpty()) return
        run {
            val stored = withContext(Dispatchers.Default) { AdminPin.create(pin) }
            prefs.edit().putString(PIN, stored).apply()
            hasPin = true
            open()
            done()
        }
    }

    fun signIn(pin: String, done: () -> Unit) {
        val stored = prefs.getString(PIN, null) ?: return
        if (busy) return
        val waitMs = prefs.getLong(BLOCKED_UNTIL, 0) - System.currentTimeMillis()
        if (waitMs in 1..PAUSE_MS) { error = "Too many tries. Wait ${waitMs / 1000 + 1} s"; return }
        run {
            if (withContext(Dispatchers.Default) { AdminPin.matches(pin, stored) }) {
                prefs.edit().remove(FAILS).apply()
                error = ""
                open()
                done()
            } else {
                val fails = prefs.getInt(FAILS, 0) + 1
                val edit = prefs.edit().putInt(FAILS, fails)
                if (fails % 5 == 0) edit.putLong(BLOCKED_UNTIL, System.currentTimeMillis() + PAUSE_MS)
                edit.apply()
                error = "Wrong PIN"
            }
        }
    }

    fun signOut() { signedIn = false; error = "" }

    fun clearError() { error = "" }

    fun setBlocked(packageName: String, on: Boolean) {
        if (!signedIn || locked) return
        blocked = if (on) blocked + packageName else blocked - packageName
        list.apps = blocked
    }

    /** For emergencies: works during a lock and without the box. */
    fun unlockPhone() { if (signedIn) lock.end() }

    fun blockShorts(on: Boolean) {
        if (!signedIn || locked) return
        shorts = on
        list.shorts = on
    }

    private suspend fun open() {
        choices = withContext(Dispatchers.Default) { list.choices() }
        signedIn = true
    }

    private fun run(work: suspend () -> Unit) {
        busy = true
        viewModelScope.launch { try { work() } finally { busy = false } }
    }

    private companion object {
        const val PIN = "adminPin"
        const val FAILS = "adminFails"
        const val BLOCKED_UNTIL = "adminBlockedUntil"
        const val PAUSE_MS = 60_000L
    }
}
