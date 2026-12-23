package com.niyantra.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val colors = darkColorScheme(
    primary = Color(0xFFFCA311), onPrimary = Color(0xFF14213D),
    background = Color(0xFF0B1326), onBackground = Color(0xFFF1F3F8),
    surface = Color(0xFF0B1326), onSurface = Color(0xFFF1F3F8), onSurfaceVariant = Color(0xFFB4BCCF),
)

class MainActivity : ComponentActivity() {
    private val model: BoxViewModel by viewModels()
    private val admin: AdminViewModel by viewModels()
    private var showAdmin by mutableStateOf(false)
    private var allowed by mutableStateOf(false)

    private val permissions =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check() }

    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private fun check() {
        allowed = permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) model.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) showBlocked(intent)
        setContent {
            MaterialTheme(colorScheme = colors) {
                LaunchedEffect(Unit) { while (true) { model.tick(); delay(250) } }
                Surface(Modifier.fillMaxSize()) { 
                    if (showAdmin) AdminScreen(admin, model) { showAdmin = false }
                    else Screen(
                        model, allowed, BlockerService.running, { ask.launch(permissions) },
                        { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, { showAdmin = true },
                        { if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    )
                }
            }
        }
    }

    override fun onStop() { super.onStop(); admin.signOut(); model.cancelAwayWait() }

    override fun onResume() { super.onResume(); check() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); showBlocked(intent) }

    private fun showBlocked(intent: Intent) {
        val app = intent.getStringExtra(BLOCKED_APP) ?: return
        showAdmin = false
        model.onBlocked(app)
    }

    companion object { const val BLOCKED_APP = "blockedApp" }
}

@Composable
private fun Screen(
    m: BoxViewModel, allowed: Boolean, blocking: Boolean, askPermission: () -> Unit, openAccessibility: () -> Unit,
    openAdmin: () -> Unit, askNotifications: () -> Unit,
) {
    var choosingLock by remember { mutableStateOf(false) }
    if (choosingLock) LockDialog(m) { choosingLock = false }

    // The screen turning off would stop an away wait and weaken Bluetooth
    val view = LocalView.current
    val keepOn = m.waiting || m.awayWaiting
    DisposableEffect(keepOn) { view.keepScreenOn = keepOn; onDispose { view.keepScreenOn = false } }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Niyantra", style = MaterialTheme.typography.titleLarge)
        if (!allowed) {
            Text("Niyantra needs Bluetooth to talk to your Chaabi box.")
            Button(askPermission) { Text("Allow Bluetooth") }
            return@Column
        }
        Column {
            Text(
                if (keepOn) "%02d:%02d".format(m.remainingSec / 60, m.remainingSec % 60)
                else if (m.locked) timerText(m.lockLeftMs) else "Unlocked",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (m.locked && !keepOn) Text("left on this lock. It ends by itself.")
            if (m.waiting && m.remainingSec == 0L) Text("Press UNLOCK on the box again")
            else if (m.note.isNotEmpty()) Text(m.note)
        }
        HorizontalDivider()
        Info("Box", m.linkStatus)
        Info("Paired", if (m.paired) "Yes" else "No")
        m.signal?.let { Info("Signal", "$it dBm, ${if (it >= UnlockSession.MIN_RSSI) "beside the box" else "too far"}") }
        Info("Blocking", if (blocking) "On" else "Off")
        if (!blocking) {
            Text(
                if (m.locked) "Your apps are NOT being blocked. Turn \"Niyantra blocking\" off and on again."
                else "You can lock the phone once blocking is on.",
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                "Turn on \"Niyantra blocking\" in Accessibility. It lets Niyantra see when a blocked app " +
                    "is open so it can close it. It only looks at the apps chosen in Admin, and nothing leaves your phone.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(openAccessibility, Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
        HorizontalDivider()
        if (m.away) {
            if (m.awayWaiting) {
                Button(m::finishAwayWait, Modifier.fillMaxWidth(), enabled = m.remainingSec == 0L) { Text("Unlock") }
                OutlinedButton(m::cancelAwayWait, Modifier.fillMaxWidth()) { Text("Stay locked") }
            } else OutlinedButton(m::startAwayWait, Modifier.fillMaxWidth()) { Text("Unlock early") }
        }
        if (m.paired) { if (!m.locked) Button(
            { askNotifications(); choosingLock = true }, Modifier.fillMaxWidth(), enabled = blocking,
        ) { Text("Lock now") } }
        else OutlinedButton(m::startPairing, Modifier.fillMaxWidth()) { Text("Pair with box") }
        OutlinedButton(openAdmin, Modifier.fillMaxWidth()) { Text("Admin") }
    }
}

@Composable
private fun Info(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.width(88.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value)
}
