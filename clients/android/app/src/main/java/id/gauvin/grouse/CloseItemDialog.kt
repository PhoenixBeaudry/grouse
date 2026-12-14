// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The reason chips under "Not real". The labels are sent as-is and the assistant
 *  counts them (assistant-state `feedback.REASONS` lists the same four). */
val NOT_REAL_REASONS = listOf("Not mine", "Already handled", "Just a notification", "Spam or marketing")

/** What goes to `state_close` as the resolution: the chip, the note, both joined by
 *  " — ", or nothing. The server reads the same separator back. */
fun closeResolution(chip: String?, note: String): String {
    val n = note.trim()
    return when {
        chip.isNullOrBlank() -> n
        n.isEmpty() -> chip
        else -> "$chip — $n"
    }
}

/** Closing an item: no typing needed. Done closes on "Close it"; Not real closes on
 *  any reason chip or on "Drop it". The note is optional either way, and the assistant
 *  learns from the verdict, the chip and the note. */
@Composable
fun CloseItemDialog(
    title: String,
    state: String,
    onClose: (resolution: String) -> Unit,
    onCancel: () -> Unit,
) {
    var note by rememberSaveable { mutableStateOf("") }
    val isDone = state == "done"
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (isDone) "Done: ${title.take(60)}" else "Not real: ${title.take(60)}") },
        text = {
            Column {
                if (!isDone) {
                    NOT_REAL_REASONS.forEach { chip ->
                        OutlinedButton(
                            onClick = { onClose(closeResolution(chip, note)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(chip) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (isDone) "What happened (optional)" else "Anything else (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "The assistant learns from this.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onClose(closeResolution(null, note)) }) {
                Text(if (isDone) "Close it" else "Drop it")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
