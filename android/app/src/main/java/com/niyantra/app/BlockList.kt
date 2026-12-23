package com.niyantra.app

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager

const val YOUTUBE = "com.google.android.youtube"
private const val INSTAGRAM = "com.instagram.android"

class AppEntry(val packageName: String, val label: String)

/** Which apps get blocked. The blocking service listens to these settings and follows changes. */
class BlockList(private val context: Context) {
    val prefs = context.getSharedPreferences("niyantra", Context.MODE_PRIVATE)

    var apps: Set<String>
        get() = prefs.getStringSet(APPS, null)?.toSet() ?: setOf(INSTAGRAM)
        set(value) = prefs.edit().putStringSet(APPS, value).apply()

    var shorts: Boolean
        get() = prefs.getBoolean(SHORTS, true)
        set(value) = prefs.edit().putBoolean(SHORTS, value).apply()

    /** Apps with an icon in the launcher, without the ones that must always work. */
    fun choices(): List<AppEntry> {
        val pm = context.packageManager
        val never = alwaysAllowed()
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName !in never }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun label(packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault("This app")

    /** Calls, SMS, alarms, the home screen, Settings and Niyantra itself are never blocked. */
    private fun alwaysAllowed(): Set<String> {
        val pm = context.packageManager
        fun handler(intent: Intent) = pm.resolveActivity(intent, 0)?.activityInfo?.packageName
        return setOfNotNull(
            context.packageName,
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
            Telephony.Sms.getDefaultSmsPackage(context),
            handler(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)),
            handler(Intent(Settings.ACTION_SETTINGS)),
            handler(Intent(AlarmClock.ACTION_SHOW_ALARMS)),
        )
    }

    companion object {
        const val APPS = "blockedApps"
        const val SHORTS = "blockShorts"
    }
}
