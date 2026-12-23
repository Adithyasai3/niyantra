package com.niyantra.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.SharedPreferences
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
    private var apps = emptySet<String>()
    private var shortsBlocked = false

    // Kept in a field because Android only holds a weak reference to it
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == BlockList.APPS || key == BlockList.SHORTS) loadList()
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
        list.prefs.registerOnSharedPreferenceChangeListener(onChange)
        running = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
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
