package com.niyantra.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * Time left on a lock. [now] and [checkpoint] are time since the phone started, so changing the clock does nothing.
 * After a restart that count begins again at 0, so only the time since the restart is taken off.
 */
fun lockRemaining(saved: Long, checkpoint: Long, savedBoot: Int, now: Long, boot: Int): Long {
    val restarted = boot != savedBoot || now < checkpoint
    return (saved - if (restarted) now else now - checkpoint).coerceAtLeast(0)
}

/** "1h 42m", "12m", or "45s" in the last minute. */
fun timeLeft(ms: Long): String {
    if (ms <= 60_000) return "${(ms + 999) / 1000}s"
    val min = (ms + 59_999) / 60_000
    return if (min >= 60) "${min / 60}h ${"%02d".format(min % 60)}m" else "${min}m"
}

/** Live timer: "1:42:07", or "42:07" under an hour. */
fun timerText(ms: Long): String {
    val s = (ms + 999) / 1000
    val minSec = "%02d:%02d".format(s / 60 % 60, s % 60)
    return if (s >= 3600) "${s / 3600}:$minSec" else minSec
}

/** The one place that knows whether the phone is locked and for how long. */
class Lock(context: Context) {
    val prefs = context.getSharedPreferences("niyantra", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    init {
        // Locks from version 0.1 had no end time
        if (prefs.contains("locked")) {
            val wasLocked = prefs.getBoolean("locked", false)
            prefs.edit().remove("locked").apply()
            if (wasLocked) start(30 * 60_000L, away = false)
        }
    }

    val exists get() = prefs.contains(REMAINING)
    val active get() = remainingMs() > 0

    /** Started away from the box, so it may also be ended by waiting in the app. */
    val away get() = active && prefs.getBoolean(AWAY, false)

    fun remainingMs(): Long = if (!exists) 0 else lockRemaining(
        prefs.getLong(REMAINING, 0), prefs.getLong(CHECKPOINT, 0), prefs.getInt(BOOT, 0),
        SystemClock.elapsedRealtime(), boot,
    )

    fun start(ms: Long, away: Boolean) {
        if (active) return // a running lock can't be replaced by a shorter one
        prefs.edit().putBoolean(AWAY, away).apply()
        save(ms)
    }

    /** Called about once a minute, so a restart loses at most that much. */
    fun checkpoint() { if (active) save(remainingMs()) }

    fun end() = prefs.edit().remove(REMAINING).remove(CHECKPOINT).remove(BOOT).remove(AWAY).apply()

    private fun save(ms: Long) = prefs.edit()
        .putLong(REMAINING, ms).putLong(CHECKPOINT, SystemClock.elapsedRealtime()).putInt(BOOT, boot).apply()

    companion object {
        const val REMAINING = "lockRemaining"
        private const val CHECKPOINT = "lockCheckpoint"
        private const val BOOT = "lockBoot"
        private const val AWAY = "lockAway"
    }
}
