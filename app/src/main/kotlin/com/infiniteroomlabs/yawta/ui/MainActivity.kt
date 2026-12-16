package com.infiniteroomlabs.yawta.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import com.infiniteroomlabs.yawta.alerts.ReminderIntents
import com.infiniteroomlabs.yawta.alerts.SystemReminderNotices
import com.infiniteroomlabs.yawta.alerts.notificationsGranted
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.plan.PlanViewModel
import com.infiniteroomlabs.yawta.ui.settings.ImportActions
import com.infiniteroomlabs.yawta.ui.settings.ImportFlow
import com.infiniteroomlabs.yawta.ui.settings.ImportUi
import com.infiniteroomlabs.yawta.ui.settings.SharedPlan
import com.infiniteroomlabs.yawta.ui.settings.isAcceptableSource
import com.infiniteroomlabs.yawta.ui.settings.remindersUi
import com.infiniteroomlabs.yawta.ui.settings.sharedPlanOf
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings
import com.infiniteroomlabs.yawta.ui.timer.TimersUi
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The only activity: the launcher entry point that hosts the Compose UI, and the target of the
 * share sheet for a plan file (spec F-14, section 7). It is `singleTop`, which helps a sender that
 * starts the share with `FLAG_ACTIVITY_NEW_TASK` (and neither `NEW_DOCUMENT` nor `MULTIPLE_TASK`)
 * while this activity is the top of the app's own task: the share then reaches it through
 * [onNewIntent]. A sender that does not set `NEW_TASK` gets a new instance in its own task, and the
 * Files app always starts a new task; every instance shows the process-wide flow.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: PlanViewModel by viewModels {
        PlanViewModel.factory(container)
    }

    private val container: AppContainer get() = (application as YawtaApplication).container

    private val importFlow: ImportFlow get() = container.importFlow

    // How many taps on a reminder this activity has seen; each brings back the Plan screen on today.
    private val todayRequests = MutableStateFlow(0)

    // The system's question about notifications (spec section 7); the answer is read back on start.
    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            updateNotificationState()
            container.notificationAccess.answered()
        }

    // The system document picker; a null result is a cancelled pick, which imports nothing.
    private val pickPlan =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importPicked(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A share is consumed once: an activity that is recreated (rotation, process death) has a
        // saved state and its intent is the one that was already handled.
        if (savedInstanceState == null) handle(intent)
        // Spec F-02, F-16: while the activity is visible the screen follows a change of the local
        // date at once (midnight, a time zone change, a clock change); when it becomes visible
        // again it reads the clock, so a change while it was away shows before it is resumed.
        lifecycle.addObserver(DateChangeObserver(applicationContext, viewModel::refreshToday))
        // Spec section 7: the stored timer is read once for the process and resumes, or is cleared.
        val timers = container.timers
        timers.resume()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val imports by importFlow.state.collectAsStateWithLifecycle()
            val actions =
                ImportActions(
                    onPick = { pickPlan.launch(PICKER_TYPES) },
                    onConfirm = importFlow::confirm,
                    onDismiss = importFlow::dismiss,
                    onCancel = importFlow::cancel,
                    onRestoreSample = importFlow::askRestore,
                    onConfirmRestore = importFlow::restoreSample,
                    onMessageShown = importFlow::messageShown,
                )
            val planActions =
                PlanActions(
                    onSelectDay = viewModel::selectDay,
                    // Spec F-07: the rest starts once the tap that asked for it is stored, and not
                    // over a timer the user started after the tap.
                    onTapSet = { item, circle -> viewModel.tapSet(item, circle, timers.restAfterTap()) },
                    onToggleCheck = viewModel::toggleCheck,
                    onChooseSets = viewModel::chooseSets,
                    onSetValue = viewModel::setValue,
                    onRecoveredMessageShown = viewModel::recoveredMessageShown,
                    onStartTimer = { timer -> timers.start(timer.label, timer.seconds) },
                )
            val log by viewModel.log.collectAsStateWithLifecycle()
            val sound by viewModel.timerSound.collectAsStateWithLifecycle()
            val permission by container.notificationAccess.permission.collectAsStateWithLifecycle()
            val question by container.notificationAccess.pendingQuestion.collectAsStateWithLifecycle()
            // Spec section 7: asked in context, at the first timer or when reminders are turned on.
            LaunchedEffect(question) {
                if (question && container.notificationAccess.claimQuestion()) askForNotifications()
            }
            val access = container.notificationAccess
            val timersUi =
                TimersUi(
                    status = timers.status,
                    now = container.elapsedTime,
                    onStop = timers::stop,
                    settings =
                        TimerSettings(sound, viewModel::setTimerSound, permission) {
                            notificationButton(access.permission.value)
                        },
                )
            val reminders =
                remindersUi(container.reminderChoices, access, todayRequests) {
                    notificationButton(access.reminderPermission.value)
                }
            YawtaTheme {
                YawtaApp(state, planActions, ImportUi(imports, actions, reminders), log, timersUi)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The user may have changed the permission in the system settings meanwhile.
        updateNotificationState()
    }

    /**
     * Tells the app what the system says about its notifications; only an activity can read the
     * rationale. The reminder is then brought in step (spec F-15): this runs when the app starts,
     * whenever it comes back (the user may have changed the permission meanwhile), and after the
     * answer to the system's question.
     */
    private fun updateNotificationState() {
        val newer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val rationale = newer && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        container.notificationAccess.update(
            enabled = NotificationManagerCompat.from(this).areNotificationsEnabled(),
            granted = notificationsGranted(this),
            rationale = rationale,
            reminderChannel = SystemReminderNotices.channelOn(this),
        )
        container.reminders.sync()
    }

    /** Shows the system's question; the app does not ask again in this session. */
    private fun askForNotifications() {
        container.notificationAccess.asking()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * A button of Settings (spec F-13), for the [state] its section shows: the system's question while
     * it can still show, else the system settings.
     */
    private fun notificationButton(state: NotificationPermission) {
        when (state) {
            NotificationPermission.ALLOWED -> {}

            NotificationPermission.ASK -> {
                askForNotifications()
            }

            NotificationPermission.SETTINGS -> {
                val intent =
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                try {
                    startActivity(intent)
                } catch (ignored: ActivityNotFoundException) {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null),
                        ),
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /**
     * Starts the import flow for a plan shared to the app, or shows today for a tap on a reminder
     * (its action only; nothing else of the intent is read); anything else is not ours to handle.
     */
    private fun handle(intent: Intent?) {
        if (intent?.action == ReminderIntents.ACTION_SHOW_TODAY) {
            // A tap on a reminder (spec F-15): the Plan screen on today, whatever was shown before.
            viewModel.refreshToday()
            (viewModel.state.value as? PlanUiState.Ready)?.let { viewModel.selectDay(it.today) }
            todayRequests.value += 1
            return
        }
        when (val shared = sharedPlanOf(intent, packageName, ::providerPackageOf)) {
            SharedPlan.None -> Unit
            SharedPlan.Unusable -> importFlow.import({ null }, fromShare = true)
            is SharedPlan.File -> importFrom(shared.uri, fromShare = true)
        }
    }

    /**
     * The document picker's result goes through the same check as a share: any app might answer
     * the picker's intent, and `file:` or a provider of the app's own must not be read.
     */
    private fun importPicked(uri: Uri) {
        if (isAcceptableSource(uri, packageName, ::providerPackageOf)) {
            importFrom(uri, fromShare = false)
        } else {
            importFlow.import({ null })
        }
    }

    private fun importFrom(
        uri: Uri,
        fromShare: Boolean,
    ) {
        // The application's resolver, so the source that the flow keeps while it reads does not
        // hold on to the activity.
        val resolver = applicationContext.contentResolver
        importFlow.import({ resolver.openInputStream(uri) }, fromShare)
    }

    /** The package whose provider answers [authority], or null when none does (or it is not visible). */
    private fun providerPackageOf(authority: String): String? =
        try {
            packageManager.resolveContentProvider(authority, 0)?.packageName
        } catch (ignored: RuntimeException) {
            null
        }

    private companion object {
        // The picker lists every file; whether it is a plan is decided by parsing it, not by the
        // type a file manager declares (spec fact X-12).
        val PICKER_TYPES = arrayOf("*/*")
    }
}
