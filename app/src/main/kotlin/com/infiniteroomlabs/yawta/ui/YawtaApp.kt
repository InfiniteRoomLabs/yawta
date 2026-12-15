package com.infiniteroomlabs.yawta.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.ui.notes.NotesScreen
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanScreen
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.settings.ImportActions
import com.infiniteroomlabs.yawta.ui.settings.ImportDialogs
import com.infiniteroomlabs.yawta.ui.settings.ImportUiState
import com.infiniteroomlabs.yawta.ui.settings.SettingsScreen
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors

/**
 * The app shell (spec F-01): the current destination above the bottom navigation, edge to edge.
 * Back from any other destination returns to Plan. The one-shot message of spec section 6 shows
 * as a snackbar, and so does the end of an import or of restoring the sample. The import flow's
 * dialogs (spec F-14) sit above every destination, because a plan can be shared to the app while
 * any of them shows.
 *
 * @param planActions what the Plan screen can ask for.
 * @param imports what the import flow shows.
 * @param actions what the import flow and the Settings screen can ask for.
 */
@Composable
fun YawtaApp(
    state: PlanUiState,
    planActions: PlanActions,
    onRecoveredMessageShown: () -> Unit,
    imports: ImportUiState = ImportUiState.Idle,
    actions: ImportActions = ImportActions(),
) {
    var destination by rememberSaveable { mutableStateOf(Destination.PLAN) }
    val snackbar = remember { SnackbarHostState() }
    val recovered = (state as? PlanUiState.Ready)?.showRecoveredMessage == true
    val message = stringResource(R.string.data_reset)
    LaunchedEffect(recovered) {
        if (recovered) {
            snackbar.showSnackbar(message)
            onRecoveredMessageShown()
        }
    }
    ImportMessage(imports, snackbar, actions.onMessageShown)
    ImportDialogs(imports, actions)
    BackHandler(enabled = destination != Destination.PLAN) { destination = Destination.PLAN }
    Scaffold(
        containerColor = LocalYawtaColors.current.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = item == destination,
                        onClick = { destination = item },
                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
                        label = { Text(stringResource(item.label)) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (state !is PlanUiState.Ready) {
                Loading()
            } else {
                when (destination) {
                    Destination.PLAN -> PlanScreen(state, planActions)
                    Destination.NOTES -> NotesScreen(state.plan)
                    Destination.LOG -> Placeholder(R.string.log_placeholder)
                    Destination.SETTINGS -> SettingsScreen(state, actions)
                }
            }
        }
    }
}

/** Shows the end of an import or of restoring the sample as a snackbar, then clears it. */
@Composable
private fun ImportMessage(
    imports: ImportUiState,
    snackbar: SnackbarHostState,
    onShown: (ImportUiState) -> Unit,
) {
    val text =
        when (imports) {
            is ImportUiState.Imported -> stringResource(R.string.import_done, isolate(imports.name))
            ImportUiState.Restored -> stringResource(R.string.restored)
            else -> null
        }
    LaunchedEffect(imports) {
        if (text != null) {
            snackbar.showSnackbar(text)
            // Clears this message only: a newer state, perhaps shown by another activity, stays.
            onShown(imports)
        }
    }
}

@Composable
private fun Loading() {
    val description = stringResource(R.string.loading_plan)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = description })
    }
}

/** A destination that arrives in a later version, saying so. */
@Composable
private fun Placeholder(
    @StringRes text: Int,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = LocalYawtaColors.current.muted)
    }
}
