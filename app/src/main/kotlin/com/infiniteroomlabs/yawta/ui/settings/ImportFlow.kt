package com.infiniteroomlabs.yawta.ui.settings

import com.infiniteroomlabs.yawta.data.ImportCheck
import com.infiniteroomlabs.yawta.data.PlanCandidate
import com.infiniteroomlabs.yawta.data.PlanImporter
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.UnreadableReason
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanError
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
     * @property fromShare whether the file arrived through another app's share rather than the picker.
     * @property sameIdAs the name of the active plan when the file has that plan's id and another
     *   name: the stored progress is kept by plan id, so it will be shown for this plan (spec section
     *   6, Phase 10); null otherwise.
     */
    data class Confirm(
        val name: String,
        val trainingDays: Int,
        val items: Int,
        val fromShare: Boolean = false,
        val sameIdAs: String? = null,
    ) : ImportUiState

    /**
     * The user asked to make the bundled sample the active plan again and is asked to confirm
     * (spec F-13). It is a question of the flow like the import confirmation, so the same rule
     * decides what happens when it and a share overlap: the latest request wins.
     */
    data object ConfirmRestore : ImportUiState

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
 * and replaces the active plan only when the user confirms. It also asks whether to restore the
 * sample plan and restores it.
 *
 * One rule decides what happens when things overlap: the latest request wins what is on screen.
 * A new file replaces whatever is shown or being read, a file that arrives while one is waiting
 * for confirmation replaces it (the first was not imported), and the same file twice in a row is
 * read twice and asked about once. A write that has started always finishes; if a newer request
 * arrived meanwhile, the newer one keeps the screen.
 *
 * There is one flow for the whole process, not one for each activity: a file manager starts a new
 * task for every share (its intent asks for a new document), so a share that arrives while the app
 * is open can well start a second activity, and both show this one flow.
 * It must be used on the main thread.
 *
 * @param store the plan store that is written.
 * @param io where files are written.
 * @param scope the main-thread scope its work runs in; the process lives as long as the flow does.
 * @param readIo where a file is opened and read. A small view of the background threads in the
 *   app: an open that never returns cannot be ended, and parks its thread for good.
 * @param readTimeoutMs how long a read may take (see [READ_TIMEOUT_MS]).
 * @param onImported called on [scope] with the plan an import made active, once it is written (the
 *   one-time reminder question, spec section 7, K-22).
 */
class ImportFlow(
    private val store: PlanStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope,
    private val readIo: CoroutineDispatcher = io,
    private val readTimeoutMs: Long = READ_TIMEOUT_MS,
    private val onImported: (Plan) -> Unit = {},
) {
    private val mutableState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)

    /** What to show. */
    val state: StateFlow<ImportUiState> = mutableState.asStateFlow()

    // Touched on the main thread only.
    private var candidate: PlanCandidate? = null
    private var generation = 0
    private var reading: Job? = null
    private var open: OpenSource? = null

    /**
     * The stream a read has opened, so that the read can be ended from outside: closing a stream
     * wakes a thread blocked in reading it, which then fails with an IOException (an outcome).
     */
    private class OpenSource {
        private val stream = AtomicReference<InputStream?>()
        private val ended = AtomicBoolean(false)

        fun opened(value: InputStream) {
            stream.set(value)
            if (ended.get()) end()
        }

        fun end() {
            ended.set(true)
            stream.getAndSet(null)?.let { closing ->
                try {
                    closing.close()
                } catch (ignored: IOException) {
                    // Already failing; the read ends either way.
                }
            }
        }
    }

    /**
     * Starts importing from [source], which returns the file's stream, or null for none. It is
     * opened and read off the main thread, at most one byte more than a plan may have. A read
     * that has not ended after [readTimeoutMs], or that a newer request supersedes, is ended by
     * closing its stream, so a source that never answers does not keep a thread.
     */
    fun import(
        source: () -> InputStream?,
        fromShare: Boolean = false,
    ) {
        val mine = supersede()
        mutableState.value = ImportUiState.Reading
        val handle = OpenSource()
        open = handle
        reading =
            scope.launch {
                val work = async(readIo) { PlanImporter.check { source()?.also(handle::opened) } }
                val check = withTimeoutOrNull(readTimeoutMs) { work.await() } ?: endedByDeadline(work, handle::end)
                // The active plan's id and name, read off the main thread, for the confirmation's one extra line.
                val sameIdAs =
                    (check as? ImportCheck.Accepted)?.candidate?.plan?.let { incoming ->
                        withContext(io) { runCatching { store.current() }.getOrNull() }
                            ?.takeIf { it.id == incoming.id && it.name != incoming.name }
                            ?.name
                    }
                if (mine == generation) show(check, fromShare, sameIdAs)
            }
    }

    /** The user confirmed the plan that waits; it becomes the active plan. */
    fun confirm() {
        val waiting = candidate
        if (waiting != null && mutableState.value is ImportUiState.Confirm) {
            val mine = generation
            candidate = null
            mutableState.value = ImportUiState.Saving
            scope.launch {
                val saved = write { store.replace(waiting) }
                val done = if (saved) ImportUiState.Imported(waiting.plan.name) else ImportUiState.SaveFailed
                if (mine == generation) mutableState.value = done
                if (saved) onImported(waiting.plan)
            }
        }
    }

    /**
     * The user asked to restore the sample plan: the question replaces whatever is shown or being
     * read, as a new file would (a file waiting for confirmation is not imported).
     */
    fun askRestore() {
        supersede()
        mutableState.value = ImportUiState.ConfirmRestore
    }

    /**
     * The user confirmed the restore question: the bundled sample becomes the active plan;
     * progress is not touched. Only the question on screen is answered, so a confirmation that
     * arrives after a share replaced it does nothing.
     */
    fun restoreSample() {
        if (mutableState.value != ImportUiState.ConfirmRestore) return
        val mine = supersede()
        mutableState.value = ImportUiState.Saving
        scope.launch {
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

    /**
     * The message [shown] ([ImportUiState.Imported] or [ImportUiState.Restored]) has been shown; it
     * is cleared only if it is still the current state, so a message that ends in an activity in
     * the background never closes a newer question another activity shows.
     */
    fun messageShown(shown: ImportUiState) {
        if (mutableState.value === shown) mutableState.value = ImportUiState.Idle
    }

    /** Ends what came before: a read stops mattering, a waiting candidate is dropped. Returns the new generation. */
    private fun supersede(): Int {
        reading?.cancel()
        open?.end()
        open = null
        candidate = null
        return ++generation
    }

    private fun show(
        check: ImportCheck,
        fromShare: Boolean,
        sameIdAs: String?,
    ) {
        mutableState.value =
            when (check) {
                is ImportCheck.Accepted -> {
                    candidate = check.candidate
                    val plan = check.candidate.plan
                    ImportUiState.Confirm(plan.name, plan.trainingDays, plan.itemCount, fromShare, sameIdAs)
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

    /** The time bounds of a read. */
    companion object {
        /**
         * How long a read may take before its stream is closed. A plan is at most 256 KiB, so a
         * read that takes this long is a provider that is waiting on something (a cloud file that
         * has to be fetched, a sender that never answers); the user can cancel earlier.
         */
        const val READ_TIMEOUT_MS = 30_000L

        /** How long a read whose stream was closed may take to say so, before it is given up on. */
        const val CLOSE_GRACE_MS = 2_000L
    }
}

/**
 * A read has not ended in time: [endRead] closes its stream, which wakes a thread blocked in
 * reading it, and the read gets [ImportFlow.CLOSE_GRACE_MS] to say so. A source whose open never
 * returns has no stream to close; the read is given up on and its thread, in the flow's small
 * view of the background threads, waits for ever.
 */
private suspend fun endedByDeadline(
    work: Deferred<ImportCheck>,
    endRead: () -> Unit,
): ImportCheck {
    endRead()
    val late = withTimeoutOrNull(ImportFlow.CLOSE_GRACE_MS) { work.await() }
    work.cancel()
    return late ?: ImportCheck.Unreadable(UnreadableReason.READ_FAILED)
}
