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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import kotlinx.coroutines.delay

/**
 * The dialogs of the import flow (spec F-14) for [state]: reading, the confirmation, a refusal,
 * and the failures. A message that needs no answer ([ImportUiState.Imported],
 * [ImportUiState.Restored]) is a snackbar the app shell shows, not a dialog. Every text is one of
 * the app's own resources; what the file says, apart from the plan's name in the confirmation,
 * never reaches the screen.
 *
 * @param remindersOn whether session reminders are on: the confirmation then says that they will
 *   follow the new plan, whose words they show.
 */
@Composable
fun ImportDialogs(
    state: ImportUiState,
    actions: ImportActions,
    remindersOn: Boolean = false,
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
            ConfirmDialog(state, actions, remindersOn)
        }

        ImportUiState.ConfirmRestore -> {
            RestoreDialog(state, actions)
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

/**
 * Whether the question [state] has been on screen for [CONFIRM_ARM_MS]. The moment starts again
 * for each question: a share that replaces a question (the same layout, the button in the same
 * place) cannot be answered by a tap that was meant for the one before.
 */
@Composable
private fun armedAfterAMoment(state: Any): Boolean {
    var armed by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state) {
        delay(CONFIRM_ARM_MS)
        armed = true
    }
    return armed
}

@Composable
private fun ConfirmDialog(
    state: ImportUiState.Confirm,
    actions: ImportActions,
    remindersOn: Boolean,
) {
    GuardedQuestion(
        key = state,
        title = R.string.import_confirm_title,
        yes = Answer(R.string.import_confirm_action, actions.onConfirm),
        no = Answer(R.string.import_cancel, actions.onDismiss),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // The plan's name is the file's own text, shown as written inside its own line.
                Text(state.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(pluralStringResource(R.plurals.import_training_days, state.trainingDays, state.trainingDays))
                Text(pluralStringResource(R.plurals.import_item_count, state.items, state.items))
                if (state.fromShare) Text(stringResource(R.string.import_confirm_from_share))
                Text(stringResource(R.string.import_confirm_replaces), modifier = Modifier.padding(top = 6.dp))
                // The old plan's name is plan text as well: shown as written, in an isolate of the app's sentence.
                state.sameIdAs?.let { Text(stringResource(R.string.import_confirm_same_id, isolate(it))) }
                if (remindersOn) Text(stringResource(R.string.import_confirm_reminders))
            }
        },
    )
}

/** One answer to a [GuardedQuestion]: its button's [label] and what it does. */
internal class Answer(
    @param:StringRes val label: Int,
    val onClick: () -> Unit,
)

/**
 * A question whose [yes] changes something of the user's: it answers only after the question [key]
 * has been on screen for [CONFIRM_ARM_MS], and the dialog takes no touch that another window covers.
 * The back button and a tap outside answer [no].
 */
@Composable
internal fun GuardedQuestion(
    key: Any,
    @StringRes title: Int,
    yes: Answer,
    no: Answer,
    text: @Composable () -> Unit,
) {
    val armed = armedAfterAMoment(key)
    AlertDialog(
        onDismissRequest = no.onClick,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                IgnoreObscuredTouches()
                text()
            }
        },
        confirmButton = {
            TextButton(onClick = yes.onClick, enabled = armed) { Text(stringResource(yes.label)) }
        },
        dismissButton = { TextButton(onClick = no.onClick) { Text(stringResource(no.label)) } },
    )
}

/**
 * The restore question (spec F-13): the sample becomes the active plan and the imported plan is
 * removed, progress is kept. It removes the user's plan, so like the import confirmation it answers
 * only after a moment on screen and takes no touch that another window covers.
 */
@Composable
private fun RestoreDialog(
    state: ImportUiState,
    actions: ImportActions,
) {
    GuardedQuestion(
        key = state,
        title = R.string.restore_title,
        yes = Answer(R.string.restore_action, actions.onConfirmRestore),
        no = Answer(R.string.import_cancel, actions.onDismiss),
        text = { Text(stringResource(R.string.restore_text)) },
    )
}

/**
 * A touch that another window covers does not reach the dialog this is placed in. It must be
 * called inside the dialog's own content, where the current view's parent knows the dialog's
 * window. The flag goes on that window's root view: Compose's own view handles touches without
 * the platform's obscured-touch check, so the flag on it would do nothing (Phase 5 fix round).
 */
@Composable
private fun IgnoreObscuredTouches() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    DisposableEffect(window) {
        window?.decorView?.filterTouchesWhenObscured = true
        onDispose { }
    }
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

/** How long a confirmation is on screen before its Import button answers (spec F-14). */
internal const val CONFIRM_ARM_MS = 700L
