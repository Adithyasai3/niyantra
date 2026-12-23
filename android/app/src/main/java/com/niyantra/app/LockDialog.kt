package com.niyantra.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private fun lengthText(minutes: Int) = when {
    minutes == 2 -> "2 min (test)"
    minutes < 60 -> "$minutes min"
    else -> "${minutes / 60} hr"
}

@Composable
fun LockDialog(m: BoxViewModel, close: () -> Unit) {
    var minutes by remember { mutableIntStateOf(60) }
    var away by remember { mutableStateOf<Boolean?>(null) }
    val near = m.ready // the box is connected, so there is nothing to ask
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Lock the phone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("For how long?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxViewModel.LOCK_CHOICES.forEach {
                        FilterChip(minutes == it, { minutes = it }, label = { Text(lengthText(it)) })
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
            Button({ m.lock(minutes, away == true); close() }, enabled = near || away != null) {
                Text("Lock for ${lengthText(minutes)}")
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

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
