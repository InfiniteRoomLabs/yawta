package com.infiniteroomlabs.yawta.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.cardFrame
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings

/** Test tag of the Settings screen's scrolling list. */
const val SETTINGS_LIST_TAG = "settings-list"

/**
 * What the Settings screen can ask for. The defaults do nothing, so a test names only what it uses.
 *
 * @property onPick open the system document picker to choose a plan file.
 * @property onConfirm the user confirmed the plan that waits.
 * @property onDismiss the user closed a message, a refusal, or the confirmation.
 * @property onCancel the user cancelled a read that is under way.
 * @property onRestoreSample the user asked to make the bundled sample the active plan; the flow asks first.
 * @property onConfirmRestore the user confirmed the restore question.
 * @property onMessageShown the message of this state was shown; it is cleared if still current.
 */
data class ImportActions(
    val onPick: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRestoreSample: () -> Unit = {},
    val onConfirmRestore: () -> Unit = {},
    val onMessageShown: (ImportUiState) -> Unit = {},
)

/**
 * What the import flow shows, and what it and the Settings screen can ask for.
 *
 * @property state what the import flow shows.
 * @property actions what the import flow and the Settings screen can ask for.
 */
data class ImportUi(
    val state: ImportUiState = ImportUiState.Idle,
    val actions: ImportActions = ImportActions(),
)

/**
 * The Settings screen (spec F-13). In this version it holds the plan section, the timers section
 * (the alert sound, and the notification permission with a button that asks for it or opens the
 * system settings), and one line that says the reminders and About arrive later. Restoring the
 * sample asks first; the question is the import flow's ([ImportUiState.ConfirmRestore]), shown by
 * [ImportDialogs].
 */
@Composable
fun SettingsScreen(
    state: PlanUiState.Ready,
    actions: ImportActions,
    timers: TimerSettings,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(SETTINGS_LIST_TAG),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "title") {
            Text(
                stringResource(R.string.settings_title),
                style = MaterialTheme.typography.displaySmall,
                color = LocalYawtaColors.current.ink,
                modifier = Modifier.semantics { heading() },
            )
        }
        item(key = "plan") { PlanSection(state, actions.onPick, actions.onRestoreSample) }
        item(key = "timers") { TimersSection(timers) }
        item(key = "later") {
            Text(
                stringResource(R.string.settings_later),
                style = MaterialTheme.typography.bodyLarge,
                color = LocalYawtaColors.current.muted,
            )
        }
    }
}

@Composable
private fun PlanSection(
    state: PlanUiState.Ready,
    onPick: () -> Unit,
    onRestore: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    Column(
        modifier = Modifier.cardFrame(colors.surface, colors.line).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.settings_plan_heading),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        val source =
            if (state.isSample) R.string.settings_plan_source_sample else R.string.settings_plan_source_imported
        LabelledValue(R.string.settings_plan_name, state.plan.name)
        LabelledValue(R.string.settings_plan_id, state.plan.id)
        LabelledValue(R.string.settings_plan_items, state.plan.itemCount.toString())
        LabelledValue(R.string.settings_plan_source, stringResource(source))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onPick, modifier = Modifier.heightIn(min = MIN_TARGET)) {
                Text(stringResource(R.string.settings_import_plan))
            }
            OutlinedButton(
                onClick = onRestore,
                enabled = !state.isSample,
                modifier = Modifier.heightIn(min = MIN_TARGET),
            ) {
                Text(stringResource(R.string.settings_restore_sample))
            }
        }
    }
}

/**
 * The timers section (spec F-13): the alert sound switch (off by default), and whether the app may
 * post the timer's notifications, with a button that asks for the permission or opens the system
 * settings, and what happens without it.
 */
@Composable
private fun TimersSection(timers: TimerSettings) {
    val colors = LocalYawtaColors.current
    Column(
        modifier = Modifier.cardFrame(colors.surface, colors.line).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.settings_timers_heading),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = MIN_TARGET)
                    .toggleable(value = timers.sound, role = Role.Switch, onValueChange = timers.onSound),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.settings_timer_sound),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                )
                Text(
                    stringResource(R.string.settings_timer_sound_detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }
            // The row is the control; the switch only shows its state.
            Switch(checked = timers.sound, onCheckedChange = null)
        }
        NotificationState(timers.permission, timers.onPermission)
    }
}

/** Whether the timer's notifications may be posted and, when not, what that means and how to change it. */
@Composable
private fun NotificationState(
    permission: NotificationPermission,
    onPermission: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    val allowed = permission == NotificationPermission.ALLOWED
    val state = if (allowed) R.string.settings_notifications_allowed else R.string.settings_notifications_denied
    LabelledValue(R.string.settings_notifications, stringResource(state))
    if (!allowed) {
        Text(
            stringResource(R.string.settings_notifications_without),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        val label =
            if (permission == NotificationPermission.ASK) {
                R.string.settings_notifications_ask
            } else {
                R.string.settings_notifications_open
            }
        OutlinedButton(onClick = onPermission, modifier = Modifier.heightIn(min = MIN_TARGET)) {
            Text(stringResource(label))
        }
    }
}

/** One labelled value of the plan section. The value is plan content, shown as written. */
@Composable
private fun LabelledValue(
    @StringRes label: Int,
    value: String,
) {
    val colors = LocalYawtaColors.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
    }
}

private val MIN_TARGET = 48.dp
