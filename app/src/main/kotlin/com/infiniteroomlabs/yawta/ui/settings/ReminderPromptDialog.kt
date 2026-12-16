package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import kotlinx.coroutines.flow.StateFlow

/**
 * The one-time question whether to turn reminders on (spec section 7, K-22), while [asking]. Turning
 * them on asks for the notification permission next, so like the import confirmation its Turn on
 * button answers only after the question has been on screen for a moment ([CONFIRM_ARM_MS]) and it
 * takes no touch that another window covers. Not now, the back button, or a tap outside answers no.
 *
 * @param asking whether the question shows.
 * @param onAnswer the user's answer: true to turn reminders on.
 */
@Composable
fun ReminderPromptDialog(
    asking: Boolean,
    onAnswer: (Boolean) -> Unit,
) {
    if (!asking) return
    val armed = armedAfterAMoment(PROMPT_KEY)
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(stringResource(R.string.reminder_prompt_title)) },
        text = {
            Column {
                IgnoreObscuredTouches()
                Text(stringResource(R.string.reminder_prompt_text))
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, enabled = armed) {
                Text(stringResource(R.string.reminder_prompt_yes))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onAnswer(false) },
            ) { Text(stringResource(R.string.reminder_prompt_no)) }
        },
    )
}

private const val PROMPT_KEY = "reminder-prompt"

/**
 * What the app shell shows of the reminders and what it can do with them (spec F-13, F-15, K-22).
 * The defaults do nothing.
 *
 * @property settings the Settings screen's reminders group.
 * @property asking whether the one-time question shows.
 * @property onAnswer the answer to the question: true to turn reminders on.
 * @property todayRequests how many times a tap on a reminder asked for today (spec F-15); each new
 *   count brings the Plan screen back, on today.
 */
class RemindersUi(
    val settings: ReminderSettingsUi = ReminderSettingsUi(),
    val asking: Boolean = false,
    val onAnswer: (Boolean) -> Unit = {},
    val todayRequests: Int = 0,
)

/**
 * The reminders' part of the shell from the process's [choices], the notification [permission] and
 * its button ([onPermission]), and the count of taps on a reminder ([todayRequests]).
 */
@Composable
fun remindersUi(
    choices: ReminderChoices,
    permission: NotificationPermission,
    todayRequests: StateFlow<Int>,
    onPermission: () -> Unit,
): RemindersUi {
    val stored by choices.stored.collectAsStateWithLifecycle()
    val asking by choices.asking.collectAsStateWithLifecycle()
    val today by todayRequests.collectAsStateWithLifecycle()
    val settings =
        ReminderSettingsUi(
            enabled = stored.enabled,
            chosenLead = stored.leadMinutes,
            permission = permission,
            onEnabled = choices::setEnabled,
            onLead = choices::setLead,
            onPermission = onPermission,
        )
    return RemindersUi(settings, asking, choices::answer, today)
}
