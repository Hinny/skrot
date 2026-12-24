package dev.hinny.skrot.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.hinny.skrot.R

/**
 * Catches the back gesture while an editor holds a draft that has not been
 * applied, and asks what to do with it instead of dropping it silently.
 *
 * The draft lives in the editor's ViewModel, which goes when the screen does:
 * leaving without Apply used to throw away a new program day, or every
 * exercise just added to one, with nothing to say it had happened.
 *
 * @param onSave apply the draft, then leave
 * @param onDiscard drop the draft, then leave
 */
@Composable
fun UnsavedChangesGuard(
    hasPendingChanges: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    BackHandler(enabled = hasPendingChanges) { asking = true }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.unsaved_changes_title)) },
        text = { Text(stringResource(R.string.unsaved_changes_body)) },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                onSave()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    asking = false
                    onDiscard()
                }) { Text(stringResource(R.string.discard)) }
                TextButton(onClick = { asking = false }) {
                    Text(stringResource(R.string.keep_editing))
                }
            }
        },
    )
}
