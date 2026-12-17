package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.alerts.NotificationAccess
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
    GuardedQuestion(
        key = PROMPT_KEY,
        title = R.string.reminder_prompt_title,
        yes = Answer(R.string.reminder_prompt_yes) { onAnswer(true) },
        no = Answer(R.string.reminder_prompt_no) { onAnswer(false) },
        text = { Text(stringResource(R.string.reminder_prompt_text)) },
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
 * @property notAllowed whether to say that the reminders just turned on on the question will not
 *   show, since notifications are not allowed; [onNotAllowedTold] once it was said.
 * @property onNotAllowedTold the user was told.
 */
class RemindersUi(
    val settings: ReminderSettingsUi = ReminderSettingsUi(),
    val asking: Boolean = false,
    val onAnswer: (Boolean) -> Unit = {},
    val todayRequests: Int = 0,
    val notAllowed: Boolean = false,
    val onNotAllowedTold: () -> Unit = {},
)

/**
 * The reminders' part of the shell from the process's [choices], what [access] says about the
 * notification permission for the reminders and its button ([onPermission]), and the count of taps
 * on a reminder ([todayRequests]).
 */
@Composable
fun remindersUi(
    choices: ReminderChoices,
    access: NotificationAccess,
    todayRequests: StateFlow<Int>,
    onPermission: () -> Unit,
): RemindersUi {
    val stored by choices.stored.collectAsStateWithLifecycle()
    val asking by choices.asking.collectAsStateWithLifecycle()
    val today by todayRequests.collectAsStateWithLifecycle()
    val permission by access.reminderPermission.collectAsStateWithLifecycle()
    val notAllowed by access.remindersNotAllowed.collectAsStateWithLifecycle()
    val settings =
        ReminderSettingsUi(
            enabled = stored.enabled,
            chosenLead = stored.leadMinutes,
            permission = permission,
            onEnabled = choices::setEnabled,
            onLead = choices::setLead,
            onPermission = onPermission,
        )
    return RemindersUi(settings, asking, choices::answer, today, notAllowed, access::notAllowedTold)
}
