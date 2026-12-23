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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val colors = darkColorScheme(
    primary = Color(0xFFFCA311), onPrimary = Color(0xFF14213D),
    background = Color(0xFF0B1326), onBackground = Color(0xFFF1F3F8),
    surface = Color(0xFF0B1326), onSurface = Color(0xFFF1F3F8), onSurfaceVariant = Color(0xFFB4BCCF),
)

class MainActivity : ComponentActivity() {
    private val model: BoxViewModel by viewModels()
    private var allowed by mutableStateOf(false)
    private var blocking by mutableStateOf(false)

    private val permissions =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check() }

    private fun check() {
        allowed = permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) model.start()
        blocking = BlockerService.isOn(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) showBlocked(intent)
        setContent {
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { 
                    Screen(model, allowed, blocking, { ask.launch(permissions) }) {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); check() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); showBlocked(intent) }

    private fun showBlocked(intent: Intent) {
        intent.getStringExtra(BLOCKED_APP)?.let(model::onBlocked)
    }

    companion object { const val BLOCKED_APP = "blockedApp" }
}

@Composable
private fun Screen(
    m: BoxViewModel, allowed: Boolean, blocking: Boolean, askPermission: () -> Unit, openAccessibility: () -> Unit,
) {
    LaunchedEffect(Unit) { while (true) { m.tick(); delay(250) } }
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
                if (m.waiting) "%02d:%02d".format(m.remainingSec / 60, m.remainingSec % 60)
                else if (m.locked) "Locked" else "Unlocked",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (m.waiting && m.remainingSec == 0L) Text("Press UNLOCK on the box again")
            else if (m.note.isNotEmpty()) Text(m.note)
        }
        HorizontalDivider()
        Info("Box", m.linkStatus)
        Info("Paired", if (m.paired) "Yes" else "No")
        m.signal?.let { Info("Signal", "$it dBm, ${if (it >= UnlockSession.MIN_RSSI) "beside the box" else "too far"}") }
        Info("Blocking", if (blocking) "Instagram and YouTube Shorts" else "Off")
        if (!blocking) {
            Text(
                "Turn on \"Niyantra blocking\" in Accessibility. It lets Niyantra see when Instagram or Shorts " +
                    "is open so it can close them. It only looks at Instagram and YouTube, and nothing leaves your phone.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(openAccessibility, Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
        HorizontalDivider()
        if (m.paired) Button(m::lock, Modifier.fillMaxWidth(), enabled = !m.locked) { Text("Lock now") }
        OutlinedButton(m::startPairing, Modifier.fillMaxWidth(), enabled = !m.locked) {
            Text(if (m.paired) "Pair a different box" else "Pair with box")
        }
        HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Admin settings", style = MaterialTheme.typography.titleMedium)
            Text(
                if (m.locked) "Unlock with the box to change these." else "How long to wait beside the box to unlock",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoxViewModel.WAIT_CHOICES.forEach { sec ->
                    FilterChip(
                        selected = m.waitSec == sec, onClick = { m.changeWait(sec) }, enabled = !m.locked,
                        label = { Text(if (sec < 60) "$sec s (test)" else "${sec / 60} min") },
                    )
                }
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.width(88.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value)
}
