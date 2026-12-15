package com.infiniteroomlabs.yawta.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.cardFrame

/** Test tag of the Settings screen's scrolling list. */
const val SETTINGS_LIST_TAG = "settings-list"

/**
 * What the Settings screen can ask for. The defaults do nothing, so a test names only what it uses.
 *
 * @property onPick open the system document picker to choose a plan file.
 * @property onConfirm the user confirmed the plan that waits.
 * @property onDismiss the user closed a message, a refusal, or the confirmation.
 * @property onCancel the user cancelled a read that is under way.
 * @property onRestoreSample make the bundled sample the active plan.
 * @property onMessageShown the message of this state was shown; it is cleared if still current.
 */
data class ImportActions(
    val onPick: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRestoreSample: () -> Unit = {},
    val onMessageShown: (ImportUiState) -> Unit = {},
)

/**
 * The Settings screen (spec F-13). In this version it holds the plan section only: the plan's
 * name, id, and item count, the buttons that import a plan and restore the sample, and one line
 * that says the other groups arrive later.
 */
@Composable
fun SettingsScreen(
    state: PlanUiState.Ready,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    var confirmRestore by rememberSaveable { mutableStateOf(false) }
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
        item(key = "plan") { PlanSection(state, actions.onPick) { confirmRestore = true } }
        item(key = "later") {
            Text(
                stringResource(R.string.settings_later),
                style = MaterialTheme.typography.bodyLarge,
                color = LocalYawtaColors.current.muted,
            )
        }
    }
    if (confirmRestore) {
        RestoreDialog(
            onConfirm = {
                confirmRestore = false
                actions.onRestoreSample()
            },
            onDismiss = { confirmRestore = false },
        )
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

@Composable
private fun RestoreDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.restore_title)) },
        text = { Text(stringResource(R.string.restore_text)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.restore_action)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.import_cancel)) } },
    )
}

private val MIN_TARGET = 48.dp
