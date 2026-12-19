package com.infiniteroomlabs.yawta.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.ui.log.LogScreen
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import com.infiniteroomlabs.yawta.ui.notes.NotesScreen
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanScreen
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.settings.ImportDialogs
import com.infiniteroomlabs.yawta.ui.settings.ImportUi
import com.infiniteroomlabs.yawta.ui.settings.ImportUiState
import com.infiniteroomlabs.yawta.ui.settings.ReminderPromptDialog
import com.infiniteroomlabs.yawta.ui.settings.SettingsScreen
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.timer.TimerBar
import com.infiniteroomlabs.yawta.ui.timer.TimersUi

/**
 * The app shell (spec F-01): the current destination above the bottom navigation, edge to edge.
 * Back from any other destination returns to Plan. The one-shot message of spec section 6 shows
 * as a snackbar, and so does the end of an import or of restoring the sample. The import flow's
 * dialogs (spec F-14) sit above every destination, because a plan can be shared to the app while
 * any of them shows. While a timer is active, the timer bar sits above the navigation bar on every
 * destination (spec F-01, F-10); only the bar reads the timer's state, so the timer changes nothing
 * else on screen.
 *
 * @param planActions what the Plan screen can ask for.
 * @param import what the import flow shows and what it and the Settings screen can ask for, with the
 *   reminders: the Settings group, the one-time question an import brings (shown once no import
 *   dialog is open) and the snackbar when reminders turned on there cannot show, and the taps on a
 *   reminder, each of which brings back the Plan screen (spec F-15; the view model selects today).
 * @param log what the Log screen shows.
 * @param timers the timer bar's timer and the Settings screen's timer group.
 */
@Composable
fun YawtaApp(
    state: PlanUiState,
    planActions: PlanActions,
    import: ImportUi = ImportUi(),
    log: LogUiState = LogUiState.Loading,
    timers: TimersUi = TimersUi(),
) {
    val imports = import.state
    val actions = import.actions
    var destination by rememberSaveable { mutableStateOf(Destination.PLAN) }
    val snackbar = remember { SnackbarHostState() }
    ReminderOverlay(import, snackbar) { destination = Destination.PLAN }
    val recovered = (state as? PlanUiState.Ready)?.showRecoveredMessage == true
    val message = stringResource(R.string.data_reset)
    LaunchedEffect(recovered) {
        if (recovered) {
            snackbar.showSnackbar(message)
            planActions.onRecoveredMessageShown()
        }
    }
    ImportMessage(imports, snackbar, actions.onMessageShown)
    ImportDialogs(imports, actions, import.reminders.settings.enabled)
    BackHandler(enabled = destination != Destination.PLAN) { destination = Destination.PLAN }
    Scaffold(
        containerColor = LocalYawtaColors.current.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { BottomBars(timers, destination) { destination = it } },
    ) { padding ->
        // imePadding on the content only: the keyboard covers the navigation and timer bars, and the
        // content ends above it, so a number input with its refusal under it can be scrolled into the
        // part that shows (edge to edge, the window does not resize by itself).
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            if (state !is PlanUiState.Ready) {
                Loading()
            } else {
                when (destination) {
                    Destination.PLAN -> {
                        PlanScreen(state, planActions)
                    }

                    Destination.NOTES -> {
                        NotesScreen(state.plan)
                    }

                    Destination.LOG -> {
                        LogScreen(log)
                    }

                    Destination.SETTINGS -> {
                        SettingsScreen(
                            state,
                            actions,
                            timers.settings,
                            reminders = import.reminders.settings,
                        )
                    }
                }
            }
        }
    }
}

/** The timer bar above the navigation bar, with [destination] selected; [onSelect] picks another. */
@Composable
private fun BottomBars(
    timers: TimersUi,
    destination: Destination,
    onSelect: (Destination) -> Unit,
) {
    Column {
        // Read here, inside the bar's own scope: a timer that starts or ends recomposes the bar.
        val status by timers.status.collectAsStateWithLifecycle()
        TimerBar(status, timers.now, timers.onStop)
        NavigationBar {
            Destination.entries.forEach { item ->
                NavigationBarItem(
                    selected = item == destination,
                    onClick = { onSelect(item) },
                    icon = { Icon(painterResource(item.icon), contentDescription = null) },
                    label = { NavigationLabel(stringResource(item.label)) },
                )
            }
        }
    }
}

/**
 * A navigation label: its own small style, not the week strip's (the bar took its labels from the
 * theme's `labelMedium`, the week strip's day name, so at font scale 2.0 on a 320 dp screen "Notes"
 * and "Settings" broke inside the word), on one line, and as large as the item has room for: the
 * system's font size scales it, and it steps down only as far as it must to fit.
 */
@Composable
private fun NavigationLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        autoSize =
            TextAutoSize.StepBased(
                minFontSize = NAV_LABEL_MIN,
                maxFontSize = NAV_LABEL_MAX,
                stepSize = NAV_LABEL_STEP,
            ),
    )
}

private val NAV_LABEL_MAX = 12.sp
private val NAV_LABEL_MIN = 6.sp
private val NAV_LABEL_STEP = 0.5.sp

/**
 * The reminders' part of the shell (spec F-15, K-22): the one-time question, once no import dialog
 * is open; a snackbar when reminders turned on there cannot show; and [onToday] for each new tap on a
 * reminder.
 */
@Composable
private fun ReminderOverlay(
    import: ImportUi,
    snackbar: SnackbarHostState,
    onToday: () -> Unit,
) {
    val reminders = import.reminders
    LaunchedEffect(reminders.todayRequests) {
        if (reminders.todayRequests > 0) onToday()
    }
    val notAllowed = stringResource(R.string.reminders_not_allowed)
    LaunchedEffect(reminders.notAllowed) {
        if (reminders.notAllowed) {
            snackbar.showSnackbar(notAllowed)
            reminders.onNotAllowedTold()
        }
    }
    val imports = import.state
    val noImportDialog =
        imports == ImportUiState.Idle || imports is ImportUiState.Imported || imports == ImportUiState.Restored
    ReminderPromptDialog(reminders.asking && noImportDialog, reminders.onAnswer)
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
