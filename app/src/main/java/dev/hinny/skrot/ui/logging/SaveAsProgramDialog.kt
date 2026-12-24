package dev.hinny.skrot.ui.logging

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.hinny.skrot.R

/**
 * Names the program a from-scratch workout is saved as, and its one day.
 * Shared by the workout screen's menu and the summary.
 */
@Composable
fun SaveAsProgramDialog(
    onDismiss: () -> Unit,
    onSave: (programName: String, dayName: String) -> Unit,
) {
    val defaultDay = stringResource(R.string.default_day_name)
    var programName by remember { mutableStateOf("") }
    var dayName by remember { mutableStateOf(defaultDay) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_as_program)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.save_as_program_body),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = programName,
                    onValueChange = { programName = it },
                    label = { Text(stringResource(R.string.program_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = dayName,
                    onValueChange = { dayName = it },
                    label = { Text(stringResource(R.string.day_name)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = programName.isNotBlank(),
                onClick = { onSave(programName.trim(), dayName.trim().ifBlank { defaultDay }) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
