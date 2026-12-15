package com.infiniteroomlabs.yawta.ui.plan

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.data.DataStoreProgressStore
import com.infiniteroomlabs.yawta.data.DataStoreSettingsStore
import com.infiniteroomlabs.yawta.data.PlanCandidate
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.StoreFiles
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.StoreScopes
import com.infiniteroomlabs.yawta.data.StoredProgress
import com.infiniteroomlabs.yawta.data.ValuesFiles
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.LoggedProgress
import com.infiniteroomlabs.yawta.domain.progress.LoggedValue
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.log.LogRow
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random

/**
 * What the view model tests share: the Plan and Notes view model over the real stores (the plan
 * store with the bundled asset read through the Android asset manager, and the progress and
 * settings stores on DataStore files, all in a temporary directory) and a fake clock. The state
 * stores answer on their own threads, so a test waits for the state it expects ([await]) while the
 * main looper runs.
 */
abstract class PlanViewModelFixture {
    protected val folder = TemporaryFolder()
    protected val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    protected val context = ApplicationProvider.getApplicationContext<Context>()

    // Wednesday 2026-12-16, 09:30 in UTC.
    protected var clock: Clock = Clock.fixed(Instant.parse("2026-12-16T09:30:00Z"), ZoneId.of("UTC"))

    protected val resets = StoreResets()

    // Lazy: the temporary folder exists only once its rule has started.
    protected val store by lazy {
        PlanStore(folder.root, { clock }) { context.assets.open("sample.plan.json").use { it.readBytes() } }
    }
    protected val progressFile: File get() = File(folder.root, "datastore/progress.json")
    protected val settingsFile: File get() = File(folder.root, "datastore/settings.json")
    protected var progress: DataStoreProgressStore? = null
    protected var settings: DataStoreSettingsStore? = null

    /** The state stores of one process; [endProcess] ends them as process death would. */
    protected fun stateStores(): Pair<DataStoreProgressStore, DataStoreSettingsStore> {
        val scope = scopes.newScope()
        val made =
            (progress ?: DataStoreProgressStore.create(progressFile, scope, resets)) to
                (settings ?: DataStoreSettingsStore.create(settingsFile, scope, resets))
        progress = made.first
        settings = made.second
        return made
    }

    protected fun endProcess() {
        scopes.end()
        progress = null
        settings = null
    }

    protected fun viewModel(io: CoroutineDispatcher = Dispatchers.Unconfined): PlanViewModel {
        val (progress, settings) = stateStores()
        return PlanViewModel(store, progress, settings, resets, { clock }, io)
    }

    /** Waits until the state is ready and [condition] holds, running the main looper meanwhile. */
    protected fun PlanViewModel.await(
        what: String = "the state",
        condition: (PlanUiState.Ready) -> Boolean = { true },
    ): PlanUiState.Ready {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            val ready = state.value as? PlanUiState.Ready
            if (ready != null && condition(ready)) return ready
            check(System.nanoTime() < deadline) { "timed out waiting for $what; the state is ${state.value}" }
            Thread.sleep(POLL_MS)
        }
    }

    protected fun PlanViewModel.ready(): PlanUiState.Ready = await()

    /**
     * Waits until [file] holds text for which [condition] holds. DataStore shows a new value in
     * memory (and so on screen) before it renames the written file into place, so a test that
     * reads the file waits for the file, not for the state.
     */
    protected fun awaitFile(
        file: File,
        what: String,
        condition: (String) -> Boolean,
    ): String {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (true) {
            val text =
                try {
                    file.readText()
                } catch (ignored: IOException) {
                    null
                }
            if (text != null && condition(text)) return text
            check(System.nanoTime() < deadline) { "timed out waiting for $what in $file: $text" }
            Thread.sleep(POLL_MS)
        }
    }

    protected fun item(id: String): Item = PlanFixtures.samplePlan.item(id)

    protected fun PlanUiState.Ready.countOn(
        date: LocalDate,
        id: String,
    ): Int = progressOf(date).countOf(item(id))

    protected fun candidate(name: String): PlanCandidate =
        candidateOf(PlanFixtures.bytesOf(PlanFixtures.renamed("imported-plan", name)))

    /** The dates and waits the tests share. */
    companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        val THURSDAY: LocalDate = LocalDate.of(2026, 12, 17)
        const val TIMEOUT_NS = 10_000_000_000L
        const val POLL_MS = 5L
    }
}
