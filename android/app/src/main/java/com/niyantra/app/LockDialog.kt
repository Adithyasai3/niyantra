package com.niyantra.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private fun lengthText(minutes: Int) = when {
    minutes == 2 -> "2 min (test)"
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} hr"
    else -> "${minutes / 60} hr ${minutes % 60} min"
}

@Composable
fun LockDialog(m: BoxViewModel, close: () -> Unit) {
    var preset by remember { mutableIntStateOf(60) }
    var custom by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf("") }
    var mins by remember { mutableStateOf("") }
    val minutes = if (custom) (hours.toIntOrNull() ?: 0) * 60 + (mins.toIntOrNull() ?: 0) else preset
    val valid = minutes in 1..BoxViewModel.MAX_LOCK_MINUTES
    var away by remember { mutableStateOf<Boolean?>(null) }
    val near = m.ready // the box is connected, so there is nothing to ask
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Lock the phone") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("For how long?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxViewModel.LOCK_CHOICES.forEach {
                        FilterChip(!custom && preset == it, { custom = false; preset = it }, label = { Text(lengthText(it)) })
                    }
                    FilterChip(custom, { custom = true }, label = { Text("My own time") })
                }
                if (custom) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberField(hours, "Hours", Modifier.weight(1f)) { hours = it }
                        NumberField(mins, "Minutes", Modifier.weight(1f)) { mins = it }
                    }
                    if (minutes > BoxViewModel.MAX_LOCK_MINUTES) {
                        Text("The longest lock is 12 hours", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (near) Text("Your box is connected. You need it to unlock early.")
                else {
                    Text("Are you near your Chaabi box?")
                    Option("Yes, near the box", "Only the box can unlock early", away == false) { away = false }
                    Option("No, I'm away", "You can unlock early by waiting in the app", away == true) { away = true }
                }
            }
        },
        confirmButton = {
            Button({ m.lock(minutes, away == true); close() }, enabled = valid && (near || away != null)) {
                Text(if (valid) "Lock for ${lengthText(minutes)}" else "Lock")
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun NumberField(value: String, label: String, modifier: Modifier, change: (String) -> Unit) = OutlinedTextField(
    value, { new -> change(new.filter { it in '0'..'9' }.take(3)) }, modifier, label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)

@Composable
private fun Option(title: String, detail: String, selected: Boolean, choose: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = choose).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, null)
    Column {
        Text(title)
        Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}
