package com.infiniteroomlabs.yawta.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.ui.plan.isolate

/**
 * The dialogs of the import flow (spec F-14) for [state]: reading, the confirmation, a refusal,
 * and the failures. A message that needs no answer ([ImportUiState.Imported],
 * [ImportUiState.Restored]) is a snackbar the app shell shows, not a dialog. Every text is one of
 * the app's own resources; what the file says, apart from the plan's name in the confirmation,
 * never reaches the screen.
 */
@Composable
fun ImportDialogs(
    state: ImportUiState,
    actions: ImportActions,
) {
    when (state) {
        ImportUiState.Idle, is ImportUiState.Imported, ImportUiState.Restored -> {
            // Nothing to ask: the app shell shows the message of the last two as a snackbar.
        }

        ImportUiState.Reading -> {
            Busy(R.string.import_reading, onCancel = actions.onCancel)
        }

        ImportUiState.Saving -> {
            Busy(R.string.import_saving, onCancel = null)
        }

        is ImportUiState.Confirm -> {
            ConfirmDialog(state, actions)
        }

        is ImportUiState.Refused -> {
            RefusedDialog(state, actions.onDismiss)
        }

        is ImportUiState.Unreadable -> {
            Notice(R.string.import_unreadable_title, stringResource(R.string.import_unreadable_text), actions.onDismiss)
        }

        ImportUiState.SaveFailed -> {
            Notice(R.string.import_save_failed_title, null, actions.onDismiss)
        }

        ImportUiState.RestoreFailed -> {
            Notice(R.string.restore_failed_title, null, actions.onDismiss)
        }
    }
}

/** A progress dialog; [onCancel] null means the work cannot be cancelled. */
@Composable
private fun Busy(
    @StringRes text: Int,
    onCancel: (() -> Unit)?,
) {
    AlertDialog(
        onDismissRequest = { onCancel?.invoke() },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = {},
        dismissButton =
            onCancel?.let { cancel ->
                { TextButton(onClick = cancel) { Text(stringResource(R.string.import_cancel)) } }
            },
    )
}

@Composable
private fun ConfirmDialog(
    state: ImportUiState.Confirm,
    actions: ImportActions,
) {
    AlertDialog(
        onDismissRequest = actions.onDismiss,
        title = { Text(stringResource(R.string.import_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // The plan's name is the file's own text, shown as written inside its own line.
                Text(state.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(pluralStringResource(R.plurals.import_training_days, state.trainingDays, state.trainingDays))
                Text(pluralStringResource(R.plurals.import_item_count, state.items, state.items))
                Text(stringResource(R.string.import_confirm_replaces), modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = actions.onConfirm,
            ) { Text(stringResource(R.string.import_confirm_action)) }
        },
        dismissButton = { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.import_cancel)) } },
    )
}

@Composable
private fun RefusedDialog(
    state: ImportUiState.Refused,
    onDismiss: () -> Unit,
) {
    val problem = problemText(state.first.known)
    val where = displayPath(state.first.path).ifEmpty { stringResource(R.string.import_where_file) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_refused_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (state.atLeast) {
                        stringResource(R.string.import_problem_count_at_least, state.count)
                    } else {
                        pluralStringResource(R.plurals.import_problem_count, state.count, state.count)
                    },
                )
                Text(
                    stringResource(
                        R.string.import_first_problem,
                        problem.number?.let { stringResource(problem.id, it) } ?: stringResource(problem.id),
                    ),
                )
                Text(stringResource(R.string.import_where, isolate(where)))
                Text(stringResource(R.string.import_unchanged))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.import_ok)) } },
    )
}

/** A dialog with a title, an optional line, and the note that the plan is unchanged. */
@Composable
private fun Notice(
    @StringRes title: Int,
    line: String?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                line?.let { Text(it) }
                Text(stringResource(R.string.import_unchanged))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.import_ok)) } },
    )
}
