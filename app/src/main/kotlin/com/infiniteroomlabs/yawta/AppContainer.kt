package com.infiniteroomlabs.yawta

import android.content.Context
import com.infiniteroomlabs.yawta.alerts.AppForeground
import com.infiniteroomlabs.yawta.alerts.ClockSetReceiver
import com.infiniteroomlabs.yawta.alerts.NotificationAccess
import com.infiniteroomlabs.yawta.alerts.ReminderScheduler
import com.infiniteroomlabs.yawta.alerts.SystemEndAlarm
import com.infiniteroomlabs.yawta.alerts.SystemReminderAlarm
import com.infiniteroomlabs.yawta.alerts.SystemReminderNotices
import com.infiniteroomlabs.yawta.alerts.SystemTimerNotices
import com.infiniteroomlabs.yawta.alerts.TimerController
import com.infiniteroomlabs.yawta.alerts.TimerDevice
import com.infiniteroomlabs.yawta.alerts.systemBootCount
import com.infiniteroomlabs.yawta.alerts.systemElapsedTime
import com.infiniteroomlabs.yawta.alerts.vibrateOnce
import com.infiniteroomlabs.yawta.data.DataStoreProgressStore
import com.infiniteroomlabs.yawta.data.DataStoreSettingsStore
import com.infiniteroomlabs.yawta.data.DataStoreTimerStore
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.ui.settings.ImportFlow
import com.infiniteroomlabs.yawta.ui.settings.ReminderChoices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock

/**
 * The app's dependency container (spec K-07): every long-lived object is built
 * here, once per process, and handed to its users through their constructors.
 *
 * @param context the application context.
 */
class AppContainer(
    context: Context,
) {
    private val filesDir: File = context.filesDir
    private val appContext: Context = context.applicationContext ?: context

    /**
     * The current time (spec K-05). A new system clock on each call, so it carries the device's
     * time zone of that moment and a zone change is seen on the next read.
     */
    val clock: () -> Clock = { Clock.systemDefaultZone() }

    /** The active plan, read from the app's private files, or the bundled sample. */
    val planStore: PlanStore =
        PlanStore(filesDir, clock) { context.assets.open(SAMPLE_PLAN_ASSET).use { it.readBytes() } }

    /**
     * The user's reminder choices (spec F-13, section 7, K-22) for the whole process, like the import
     * flow that brings the one-time question: the Settings switch and lead, and that question.
     * Turning reminders on asks for the notification permission in context.
     */
    val reminderChoices: ReminderChoices by lazy {
        ReminderChoices(settingsStore, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) { onQuestion ->
            notificationAccess.remindersTurnedOn(onQuestion)
        }
    }

    /**
     * The plan import flow of the whole process (spec F-14). Every activity shows this one, so a
     * share that starts a second activity asks about the same file in both. A plan it imports may
     * bring the one-time reminder question.
     */
    val importFlow: ImportFlow =
        ImportFlow(
            planStore,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            // Opens that never return cannot be closed; at most this many threads wait on them.
            readIo = Dispatchers.IO.limitedParallelism(IMPORT_READ_THREADS),
            onImported = { plan -> reminderChoices.imported(plan) },
        )

    /** Whether a state store was reset because it could not be read; the user is told once (spec section 6). */
    val storeResets: StoreResets = StoreResets(File(filesDir, RESET_FILE))

    // The state stores' scope lives as long as the process: DataStore allows one active store per
    // file, and a write a screen started finishes even when the screen is gone.
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A state store's file; a directory in its place is removed first and the user is told (spec section 6). */
    private fun storeFile(name: String): File = File(filesDir, name).also(storeResets::clearDirectoryAt)

    /**
     * The progress store (spec section 6, F-17), `files/datastore/progress.json`. Made on first use,
     * so a container nobody reads progress from never opens the file.
     */
    val progressStore: ProgressStore by lazy {
        DataStoreProgressStore.create(storeFile(PROGRESS_FILE), storeScope, storeResets)
    }

    /** The settings store (spec section 6, F-11), `files/datastore/settings.json`, made on first use. */
    val settingsStore: SettingsStore by lazy {
        DataStoreSettingsStore.create(storeFile(SETTINGS_FILE), storeScope, storeResets)
    }

    /** The timer store (spec section 6, F-10), `files/datastore/timer.json`, made on first use. */
    val timerStore: TimerStore by lazy {
        DataStoreTimerStore.create(storeFile(TIMER_FILE), storeScope, storeResets)
    }

    /** The elapsed time since boot, which the timer's end is on (spec K-05). */
    val elapsedTime: ElapsedTime = systemElapsedTime

    /** Whether the app is in the foreground (spec section 7); the application registers it with itself. */
    val foreground: AppForeground = AppForeground()

    /** The notification permission's state and the in-context question (spec section 7, F-13). */
    val notificationAccess: NotificationAccess = NotificationAccess()

    // The timer's operations run on the main thread for as long as the process lives.
    private val timerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * The one timer of the process (spec F-10, section 7), made on first use: by the activity, or
     * by the timer's receiver when its alarm or its Stop action starts the process.
     */
    val timers: TimerController by lazy {
        val device =
            TimerDevice(
                alarm = SystemEndAlarm(appContext),
                notices = SystemTimerNotices(appContext, elapsedTime) { clock().millis() },
                vibrate = { vibrateOnce(appContext) },
                elapsed = elapsedTime,
                bootCount = systemBootCount(appContext.contentResolver),
            )
        TimerController(timerStore, settingsStore, device, foreground.isForeground, timerScope) {
            appContext.getString(R.string.timer_rest)
        }.also { controller ->
            // The first timer the user starts asks for the notification permission (spec section 7).
            timerScope.launch { controller.started.collect { notificationAccess.timerStarted() } }
            ClockSetReceiver.register(appContext, controller::onClockSet)
        }
    }

    // The reminders' work reads files and waits for the stores, off the main thread.
    private val reminderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The session reminders (spec F-15, section 7), made on first use: by the activity when it starts,
     * or by a receiver when an alarm or a system event starts the process. Once made, it also brings
     * the reminder in step whenever the active plan changes (an import, a restore of the sample, a bad
     * file set aside) or the reminder settings change, the first values included.
     */
    val reminders: ReminderScheduler by lazy {
        ReminderScheduler(
            plan = planStore::current,
            settings = settingsStore,
            alarm = SystemReminderAlarm(appContext),
            notices = SystemReminderNotices(appContext),
            clock = clock,
            scope = reminderScope,
        ).also { scheduler ->
            val reminderSettings = settingsStore.settings.map { it.reminders }.distinctUntilChanged()
            reminderScope.launch {
                combine(planStore.revision, planStore.setAsides, reminderSettings) { _, _, _ -> }
                    .collect { scheduler.syncNow() }
            }
        }
    }

    private companion object {
        /** The bundled sample plan, byte for byte `docs/reference/sample.plan.json`. */
        const val SAMPLE_PLAN_ASSET = "sample.plan.json"

        /** Threads that may wait on a provider whose open never returns (security finding 2). */
        const val IMPORT_READ_THREADS = 4

        /** Where the state stores live, as DataStore's own `dataStoreFile` names them. */
        const val PROGRESS_FILE = "datastore/progress.json"
        const val SETTINGS_FILE = "datastore/settings.json"
        const val TIMER_FILE = "datastore/timer.json"

        /** There while a reset of one of them was not told to the user. */
        const val RESET_FILE = "datastore/reset"
    }
}
