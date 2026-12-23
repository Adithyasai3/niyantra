package com.niyantra.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun AdminScreen(admin: AdminViewModel, box: BoxViewModel, close: () -> Unit) {
    var changingPin by remember { mutableStateOf(false) }
    val leave = { if (changingPin) { changingPin = false; admin.clearError() } else { admin.signOut(); close() } }
    BackHandler(onBack = leave)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Admin", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(leave) { Text(if (admin.signedIn && !changingPin) "Sign out" else "Back") }
        }
        if (!admin.hasPin || changingPin) NewPin(admin) { changingPin = false }
        else if (!admin.signedIn) SignIn(admin)
        else Controls(admin, box, { changingPin = true }, close)
    }
}

@Composable
private fun PinField(value: String, label: String, admin: AdminViewModel, change: (String) -> Unit) = OutlinedTextField(
    value, { new -> admin.clearError(); change(new.filter { it in '0'..'9' }.take(8)) },
    Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = admin.error.isNotEmpty(),
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
)

@Composable
private fun NewPin(admin: AdminViewModel, done: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choose an admin PIN of 4 to 8 digits. Anyone who knows it can change what gets blocked.")
        PinField(pin, "New PIN", admin) { pin = it }
        PinField(repeat, "Repeat PIN", admin) { repeat = it }
        if (admin.error.isNotEmpty()) Text(admin.error, color = MaterialTheme.colorScheme.error)
        Button({ admin.setPin(pin, repeat, done) }, Modifier.fillMaxWidth(), enabled = !admin.busy) { Text("Save PIN") }
    }
}

@Composable
private fun SignIn(admin: AdminViewModel) {
    var pin by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PinField(pin, "Admin PIN", admin) { pin = it }
        if (admin.error.isNotEmpty()) Text(admin.error, color = MaterialTheme.colorScheme.error)
        Button({ admin.signIn(pin) { pin = "" } }, Modifier.fillMaxWidth(), enabled = !admin.busy) { Text("Sign in") }
    }
}

@Composable
private fun Controls(admin: AdminViewModel, box: BoxViewModel, changePin: () -> Unit, close: () -> Unit) {
    var search by remember { mutableStateOf("") }
    val shown = remember(search, admin.choices) { admin.choices.filter { it.label.contains(search.trim(), true) } }
    val canEdit = !box.locked
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!canEdit) {
                    Text("The phone is locked for ${timeLeft(box.lockLeftMs)}. Unlock it to change these settings.")
                    Button(admin::unlockPhone, Modifier.fillMaxWidth()) { Text("Unlock phone now") }
                }
                Text("Wait before unlocking early", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxViewModel.WAIT_CHOICES.forEach { sec ->
                        FilterChip(
                            selected = box.waitSec == sec, onClick = { box.changeWait(sec) }, enabled = canEdit,
                            label = { Text(if (sec < 60) "$sec s (test)" else "${sec / 60} min") },
                        )
                    }
                }
                OutlinedButton({ box.startPairing(); admin.signOut(); close() }, Modifier.fillMaxWidth(), enabled = canEdit) {
                    Text("Pair a different box")
                }
                OutlinedButton(changePin, Modifier.fillMaxWidth()) { Text("Change PIN") }
                Text("Apps to block", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                Text(
                    "Calls, messages, alarms and Settings always work.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search apps") }, singleLine = true)
            }
        }
        if (search.isBlank()) item { Choice("YouTube Shorts only", admin.shorts, canEdit, admin::blockShorts) }
        items(shown, key = { it.packageName }) { app ->
            Choice(app.label, app.packageName in admin.blocked, canEdit) { admin.setBlocked(app.packageName, it) }
        }
        if (shown.isEmpty()) item { Text("No app with that name", Modifier.padding(vertical = 16.dp)) }
    }
}

@Composable
private fun Choice(label: String, on: Boolean, enabled: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Checkbox, onValueChange = change).padding(vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f))
    Checkbox(on, null, enabled = enabled)
}
