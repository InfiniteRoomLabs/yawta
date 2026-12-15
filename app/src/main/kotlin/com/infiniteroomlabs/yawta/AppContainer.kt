package com.infiniteroomlabs.yawta

import android.content.Context
import com.infiniteroomlabs.yawta.data.DataStoreProgressStore
import com.infiniteroomlabs.yawta.data.DataStoreSettingsStore
import com.infiniteroomlabs.yawta.data.DataStoreTimerStore
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.ui.settings.ImportFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    /**
     * The current time (spec K-05). A new system clock on each call, so it carries the device's
     * time zone of that moment and a zone change is seen on the next read.
     */
    val clock: () -> Clock = { Clock.systemDefaultZone() }

    /** The active plan, read from the app's private files, or the bundled sample. */
    val planStore: PlanStore =
        PlanStore(filesDir, clock) { context.assets.open(SAMPLE_PLAN_ASSET).use { it.readBytes() } }

    /**
     * The plan import flow of the whole process (spec F-14). Every activity shows this one, so a
     * share that starts a second activity asks about the same file in both.
     */
    val importFlow: ImportFlow =
        ImportFlow(
            planStore,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            // Opens that never return cannot be closed; at most this many threads wait on them.
            readIo = Dispatchers.IO.limitedParallelism(IMPORT_READ_THREADS),
        )

    /** Whether a state store was reset because it could not be read; the user is told once (spec section 6). */
    val storeResets: StoreResets = StoreResets()

    // The state stores' scope lives as long as the process: DataStore allows one active store per
    // file, and a write a screen started finishes even when the screen is gone.
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The progress store (spec section 6, F-17), `files/datastore/progress.json`. Made on first use,
     * so a container nobody reads progress from never opens the file.
     */
    val progressStore: ProgressStore by lazy {
        DataStoreProgressStore.create(File(filesDir, PROGRESS_FILE), storeScope, storeResets)
    }

    /** The settings store (spec section 6, F-11), `files/datastore/settings.json`, made on first use. */
    val settingsStore: SettingsStore by lazy {
        DataStoreSettingsStore.create(File(filesDir, SETTINGS_FILE), storeScope, storeResets)
    }

    /** The timer store (spec section 6, F-10), `files/datastore/timer.json`, made on first use. */
    val timerStore: TimerStore by lazy {
        DataStoreTimerStore.create(File(filesDir, TIMER_FILE), storeScope, storeResets)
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
    }
}
