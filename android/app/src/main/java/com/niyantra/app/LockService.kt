package com.niyantra.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log

/**
 * Runs only during a lock. Shows the countdown, saves the time left, ends the lock on time,
 * and alerts the user if the phone stops the blocking service.
 */
class LockService : Service() {
    private lateinit var lock: Lock
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private var checks = 0
    private var alerted = false

    // Kept in a field because Android only holds a weak reference to it
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Lock.REMAINING && !lock.exists) finish() // unlocked early
    }

    override fun onCreate() {
        super.onCreate()
        lock = Lock(this)
        manager.createNotificationChannel(channel(RUNNING, "Lock countdown", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(channel(DONE, "Lock finished", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(channel(ALERT, "Blocking stopped", NotificationManager.IMPORTANCE_HIGH))
        lock.prefs.registerOnSharedPreferenceChangeListener(onChange)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(RUNNING_ID, countdown())
        handler.removeCallbacks(check)
        if (!lock.active) check.run() else schedule()
        return START_STICKY
    }

    private val check: Runnable = Runnable {
        if (!lock.active) {
            if (lock.exists) {
                manager.notify(DONE_ID, note(DONE, "Lock finished", "Your apps are open again.", openApp()).build())
                lock.end()
            }
            finish()
            return@Runnable
        }
        if (++checks % 4 == 0) lock.checkpoint()
        if (BlockerService.running) {
            alerted = false
            manager.cancel(ALERT_ID)
        } else if (!alerted) {
            alerted = true
            val text = "Your phone stopped Niyantra. Tap, then turn \"Niyantra blocking\" off and on again."
            val settings = PendingIntent.getActivity(
                this, 1, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), PendingIntent.FLAG_IMMUTABLE,
            )
            manager.notify(
                ALERT_ID,
                note(ALERT, "Apps are not being blocked", text, settings).setStyle(Notification.BigTextStyle().bigText(text)).build(),
            )
        }
        schedule()
    }

    private fun schedule() {
        handler.postDelayed(check, (lock.remainingMs() + 200).coerceAtMost(15_000))
    }

    private fun finish() {
        handler.removeCallbacks(check)
        manager.cancel(ALERT_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun countdown() = note(RUNNING, "Phone is locked", "Ends by itself when the timer runs out.", openApp())
        .setOngoing(true).setAutoCancel(false).setShowWhen(true)
        .setWhen(System.currentTimeMillis() + lock.remainingMs())
        .setUsesChronometer(true).setChronometerCountDown(true).build()

    private fun openApp() =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun note(channel: String, title: String, text: String, tap: PendingIntent) =
        Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_notification).setAutoCancel(true)
            .setContentTitle(title).setContentText(text).setContentIntent(tap)

    private fun channel(id: String, name: String, importance: Int) = NotificationChannel(id, name, importance)

    override fun onDestroy() {
        handler.removeCallbacks(check)
        lock.prefs.unregisterOnSharedPreferenceChangeListener(onChange)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        private const val RUNNING = "running"
        private const val DONE = "lock"
        private const val ALERT = "alert"
        private const val RUNNING_ID = 2
        private const val DONE_ID = 1
        private const val ALERT_ID = 3

        /** Does nothing when there is no lock. The lock itself still counts down if Android refuses. */
        fun startIfLocked(context: Context) {
            if (!Lock(context).exists) return
            runCatching { context.startForegroundService(Intent(context, LockService::class.java)) }
                .onFailure { Log.w("Niyantra", "Could not start the lock service", it) }
        }
    }
}

/** Carries on with a lock after a restart or an app update. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = LockService.startIfLocked(context)
}
