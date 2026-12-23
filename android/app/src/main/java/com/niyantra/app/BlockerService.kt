package com.niyantra.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Closes the chosen apps while locked. Android only sends it events from those apps. */
class BlockerService : AccessibilityService() {
    private lateinit var list: BlockList
    private lateinit var lock: Lock
    private val handler = Handler(Looper.getMainLooper())
    private var apps = emptySet<String>()
    private var shortsBlocked = false

    // Kept in a field because Android only holds a weak reference to it
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == BlockList.APPS || key == BlockList.SHORTS) loadList()
        if (key == Lock.REMAINING) schedule()
    }

    /** Saves the time left every minute, and tells the user when the lock is over. */
    private val minute = Runnable {
        if (lock.active) lock.checkpoint()
        else if (lock.exists) {
            lock.end()
            notifyOver()
        }
        schedule()
    }

    private fun schedule() {
        handler.removeCallbacks(minute)
        if (lock.exists) handler.postDelayed(minute, (lock.remainingMs() + 200).coerceAtMost(60_000))
    }

    private fun notifyOver() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("lock", "Lock finished", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            1,
            Notification.Builder(this, "lock").setSmallIcon(R.drawable.ic_notification).setAutoCancel(true)
                .setContentTitle("Lock finished").setContentText("Your apps are open again.").setContentIntent(open).build(),
        )
    }

    private fun loadList() {
        apps = list.apps
        shortsBlocked = list.shorts
        // An empty list would mean "every app", so always include our own
        val watched = apps + packageName + listOfNotNull(YOUTUBE.takeIf { shortsBlocked })
        serviceInfo = serviceInfo.apply { packageNames = watched.toTypedArray() }
    }

    private var lastAction = 0L
    private var backPresses = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!running || !lock.active) return
        val sinceLast = SystemClock.elapsedRealtime() - lastAction
        if (sinceLast < 700) return // give the last action time to finish

        // Apps still send events just after closing, so check what is really on screen
        val root = rootInActiveWindow ?: return
        val app = root.packageName?.toString() ?: return
        when {
            app in apps -> {
                acted()
                performGlobalAction(GLOBAL_ACTION_HOME)
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.BLOCKED_APP, list.label(app)),
                )
            }
            app == YOUTUBE && shortsBlocked -> {
                val shorts = SHORTS_IDS.any { id ->
                    root.findAccessibilityNodeInfosByViewId("$YOUTUBE:id/$id").any { it.isVisibleToUser }
                }
                if (!shorts) return
                // Back closes the Shorts player. If it keeps coming back, leave YouTube.
                backPresses = if (sinceLast < 3000) backPresses + 1 else 1
                acted()
                performGlobalAction(if (backPresses > 2) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
                if (backPresses == 1) Toast.makeText(this, "Shorts is locked for ${timeLeft(lock.remainingMs())}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun acted() { lastAction = SystemClock.elapsedRealtime() }

    override fun onServiceConnected() {
        list = BlockList(this)
        lock = Lock(this)
        loadList()
        schedule()
        list.prefs.registerOnSharedPreferenceChangeListener(onChange)
        running = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
        handler.removeCallbacks(minute)
        list.prefs.unregisterOnSharedPreferenceChangeListener(onChange)
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit

    companion object {
        // Checked on YouTube 21.51. Update these if YouTube renames them.
        private val SHORTS_IDS = listOf("reel_watch_fragment_root", "reel_recycler")

        /** True while Android has the service running. The screen updates as soon as it changes. */
        var running by mutableStateOf(false)
            private set
    }
}
