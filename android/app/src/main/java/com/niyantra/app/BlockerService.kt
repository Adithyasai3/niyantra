package com.niyantra.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Closes Instagram and YouTube Shorts while locked. blocker.xml limits it to those two apps. */
class BlockerService : AccessibilityService() {
    private val prefs by lazy { getSharedPreferences("niyantra", Context.MODE_PRIVATE) }
    private var lastAction = 0L
    private var backPresses = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!prefs.getBoolean("locked", false)) return
        val sinceLast = SystemClock.elapsedRealtime() - lastAction
        if (sinceLast < 700) return // give the last action time to finish

        // Apps still send events just after closing, so check what is really on screen
        val root = rootInActiveWindow ?: return
        when (root.packageName?.toString()) {
            INSTAGRAM -> {
                acted()
                performGlobalAction(GLOBAL_ACTION_HOME)
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.BLOCKED_APP, "Instagram"),
                )
            }
            YOUTUBE -> {
                val shorts = SHORTS_IDS.any { id ->
                    root.findAccessibilityNodeInfosByViewId("$YOUTUBE:id/$id").any { it.isVisibleToUser }
                }
                if (!shorts) return
                // Back closes the Shorts player. If it keeps coming back, leave YouTube.
                backPresses = if (sinceLast < 3000) backPresses + 1 else 1
                acted()
                performGlobalAction(if (backPresses > 2) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
                if (backPresses == 1) Toast.makeText(this, "Shorts is locked by Niyantra", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun acted() { lastAction = SystemClock.elapsedRealtime() }

    override fun onServiceConnected() { running = true }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val INSTAGRAM = "com.instagram.android"
        private const val YOUTUBE = "com.google.android.youtube"

        // Checked on YouTube 21.51. Update these if YouTube renames them.
        private val SHORTS_IDS = listOf("reel_watch_fragment_root", "reel_recycler")

        /** True while Android has the service running. The screen updates as soon as it changes. */
        var running by mutableStateOf(false)
            private set
    }
}
