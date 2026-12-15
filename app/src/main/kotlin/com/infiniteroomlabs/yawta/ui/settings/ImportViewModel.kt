package com.infiniteroomlabs.yawta.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.data.ImportCheck
import com.infiniteroomlabs.yawta.data.PlanCandidate
import com.infiniteroomlabs.yawta.data.PlanImporter
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.UnreadableReason
import com.infiniteroomlabs.yawta.domain.plan.PlanError
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/** What the import flow shows (spec F-14); the Settings screen's plan section starts it. */
sealed interface ImportUiState {
    /** Nothing is happening and nothing is shown. */
    data object Idle : ImportUiState

    /** A file is being read and checked; the user can cancel. */
    data object Reading : ImportUiState

    /**
     * The file is not a plan this app reads; the current plan is unchanged.
     *
     * @property first the first reason. Show text chosen by its rule, never its `message`.
     * @property count how many reasons were found, at most [PlanRules.MAX_ERRORS].
     */
    data class Refused(
        val first: PlanError,
        val count: Int,
    ) : ImportUiState {
        /** Whether the file has more problems than were counted. */
        val atLeast: Boolean get() = count >= PlanRules.MAX_ERRORS
    }

    /**
     * No file could be read from the source; the current plan is unchanged.
     *
     * @property reason what failed.
     */
    data class Unreadable(
        val reason: UnreadableReason,
    ) : ImportUiState

    /**
     * The file is a valid plan and waits for the user's confirmation.
     *
     * @property name the plan's name.
     * @property trainingDays the weekdays with at least one item.
     * @property items the items in the plan.
     */
    data class Confirm(
        val name: String,
        val trainingDays: Int,
        val items: Int,
    ) : ImportUiState

    /** The plan or the sample is being written. */
    data object Saving : ImportUiState

    /**
     * The plan was imported; the user is told once.
     *
     * @property name the plan's name.
     */
    data class Imported(
        val name: String,
    ) : ImportUiState

    /** The plan passed but could not be saved; the current plan is unchanged. */
    data object SaveFailed : ImportUiState

    /** The sample plan is active again; the user is told once. */
    data object Restored : ImportUiState

    /** The sample plan could not be restored; the current plan is unchanged. */
    data object RestoreFailed : ImportUiState
}

/**
 * The import flow (spec F-14), one for both entry points: the document picker and the share
 * sheet each hand it a source of bytes. It reads and checks off the main thread, shows the result,
 * and replaces the active plan only when the user confirms. It also restores the sample plan.
 *
 * One rule decides what happens when things overlap: the latest request wins what is on screen.
 * A new file replaces whatever is shown or being read, a file that arrives while one is waiting
 * for confirmation replaces it (the first was not imported), and the same file twice in a row is
 * read twice and asked about once. A write that has started always finishes; if a newer request
 * arrived meanwhile, the newer one keeps the screen.
 *
 * @param store the plan store that is written.
 * @param io where files are read and written.
 */
class ImportViewModel(
    private val store: PlanStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)

    /** What to show. */
    val state: StateFlow<ImportUiState> = mutableState.asStateFlow()

    // Touched on the main thread only.
    private var candidate: PlanCandidate? = null
    private var generation = 0
    private var reading: Job? = null

    /**
     * Starts importing from [source], which returns the file's stream, or null for none. It is
     * opened and read off the main thread, at most one byte more than a plan may have.
     */
    fun import(source: () -> InputStream?) {
        val mine = supersede()
        mutableState.value = ImportUiState.Reading
        reading =
            viewModelScope.launch {
                val check = withContext(io) { PlanImporter.check(source) }
                if (mine == generation) show(check)
            }
    }

    /** The user confirmed the plan that waits; it becomes the active plan. */
    fun confirm() {
        val waiting = candidate
        if (waiting != null && mutableState.value is ImportUiState.Confirm) {
            val mine = generation
            candidate = null
            mutableState.value = ImportUiState.Saving
            viewModelScope.launch {
                val saved = write { store.replace(waiting) }
                val done = if (saved) ImportUiState.Imported(waiting.plan.name) else ImportUiState.SaveFailed
                if (mine == generation) mutableState.value = done
            }
        }
    }

    /** Makes the bundled sample the active plan; progress is not touched. */
    fun restoreSample() {
        val mine = supersede()
        mutableState.value = ImportUiState.Saving
        viewModelScope.launch {
            val done = if (write { store.restoreSample() }) ImportUiState.Restored else ImportUiState.RestoreFailed
            if (mine == generation) mutableState.value = done
        }
    }

    /** The user cancelled a read that is under way. */
    fun cancel() {
        if (mutableState.value == ImportUiState.Reading) {
            supersede()
            mutableState.value = ImportUiState.Idle
        }
    }

    /** The user dismissed a message, a refusal, or the confirmation (which imports nothing). */
    fun dismiss() {
        val busy = mutableState.value.let { it == ImportUiState.Reading || it == ImportUiState.Saving }
        if (!busy) {
            candidate = null
            mutableState.value = ImportUiState.Idle
        }
    }

    /** Ends what came before: a read stops mattering, a waiting candidate is dropped. Returns the new generation. */
    private fun supersede(): Int {
        reading?.cancel()
        candidate = null
        return ++generation
    }

    private fun show(check: ImportCheck) {
        mutableState.value =
            when (check) {
                is ImportCheck.Accepted -> {
                    candidate = check.candidate
                    val plan = check.candidate.plan
                    ImportUiState.Confirm(plan.name, plan.trainingDays, plan.itemCount)
                }

                is ImportCheck.Refused -> {
                    ImportUiState.Refused(check.errors.first(), check.errors.size)
                }

                is ImportCheck.Unreadable -> {
                    ImportUiState.Unreadable(check.reason)
                }
            }
    }

    /** Runs [action] on [io]; whether it finished without an I/O failure. */
    private suspend fun write(action: () -> Unit): Boolean =
        withContext(io) {
            try {
                action()
                true
            } catch (ignored: IOException) {
                false
            } catch (ignored: RuntimeException) {
                false
            }
        }

    /** How the activity makes one. */
    companion object {
        /** A factory that takes the plan store from [container] and works on [io]. */
        fun factory(
            container: AppContainer,
            io: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ImportViewModel(container.planStore, io) }
            }
    }
}
