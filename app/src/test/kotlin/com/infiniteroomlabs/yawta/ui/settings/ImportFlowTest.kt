package com.infiniteroomlabs.yawta.ui.settings

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.UnreadableReason
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.data.fixedClock
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanRule
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * The import flow's state machine (spec F-14) over the real plan store and a dispatcher the test
 * drives by hand, so each overlap of two requests is made to happen in a chosen order.
 */
@RunWith(AndroidJUnit4::class)
class ImportFlowTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val io = QueueDispatcher()

    private val sample = PlanFixtures.sampleBytes
    private val other = PlanFixtures.bytesOf(PlanFixtures.renamed("other-plan", "Other Plan"))
    private val third = PlanFixtures.bytesOf(PlanFixtures.renamed("third-plan", "Third Plan"))

    /** A store with the app's own move. */
    private fun store(): PlanStore = PlanStore(folder.root, fixedClock) { PlanFixtures.sampleBytes }

    /** A store whose move a test plants. */
    private fun store(commit: (File, File) -> Unit): PlanStore =
        PlanStore(folder.root, fixedClock, commit = commit) { PlanFixtures.sampleBytes }

    private fun model(store: PlanStore = store()) = ImportFlow(store, io, CoroutineScope(Dispatchers.Main.immediate))

    private fun source(bytes: ByteArray): () -> InputStream? = { ByteArrayInputStream(bytes) }

    /** Runs the queued background work, and the main-thread work it wakes, until none is left. */
    private fun pump() {
        do {
            io.runAll()
            shadowOf(Looper.getMainLooper()).idle()
        } while (io.pending > 0)
    }

    private fun ImportFlow.shown(): ImportUiState = state.value

    @Test
    fun happy_a_valid_file_waits_for_confirmation_and_then_becomes_the_active_plan() {
        val store = store()
        val model = model(store)

        model.import(source(other))
        assertEquals(ImportUiState.Reading, model.shown())
        pump()
        assertEquals(ImportUiState.Confirm("Other Plan", trainingDays = 5, items = SAMPLE_ITEMS), model.shown())
        assertFalse("nothing is written before the user confirms", store.activeFile.exists())

        model.confirm()
        assertEquals(ImportUiState.Saving, model.shown())
        pump()

        assertEquals(ImportUiState.Imported("Other Plan"), model.shown())
        assertEquals("other-plan", store.read().plan.id)
        assertEquals(1, store.revision.value)
        model.dismiss()
        assertEquals(ImportUiState.Idle, model.shown())
    }

    @Test
    fun sad_a_refused_file_shows_the_first_error_and_the_count_and_changes_nothing() {
        val store = store()
        store.replace(candidateOf(other))
        val broken =
            PlanFixtures.bytesOf(
                PlanFixtures
                    .sample()
                    .edit("/week/monday", str("nope"))
                    .edit("/week/tuesday", str("nope")),
            )
        val model = model(store)

        model.import(source(broken))
        pump()

        val refused = model.shown() as ImportUiState.Refused
        assertEquals(2, refused.count)
        assertFalse(refused.atLeast)
        assertEquals("/week/monday", refused.first.path)
        assertEquals(PlanRule.V01, refused.first.known)
        assertEquals("other-plan", store.read().plan.id)
        model.confirm()
        assertTrue("there is nothing to confirm", model.shown() is ImportUiState.Refused)
        model.dismiss()
        assertEquals(ImportUiState.Idle, model.shown())
    }

    @Test
    fun sad_a_file_with_many_problems_counts_up_to_the_limit_and_says_at_least() {
        val noisy = "{" + (1..100).joinToString(",") { "\"extra$it\":1" } + "}"
        val model = model()

        model.import(source(noisy.encodeToByteArray()))
        pump()

        val refused = model.shown() as ImportUiState.Refused
        assertEquals(PlanRules.MAX_ERRORS, refused.count)
        assertTrue(refused.atLeast)
    }

    @Test
    fun sad_a_source_that_cannot_be_read_is_reported_and_changes_nothing() {
        val store = store()
        val model = model(store)

        model.import({ null })
        pump()
        assertEquals(ImportUiState.Unreadable(UnreadableReason.NO_ACCESS), model.shown())
        model.dismiss()
        model.import({ throw SecurityException("planted") })
        pump()

        assertEquals(ImportUiState.Unreadable(UnreadableReason.NO_ACCESS), model.shown())
        assertFalse(store.activeFile.exists())
    }

    @Test
    fun sad_a_plan_that_cannot_be_saved_is_reported_and_the_old_plan_stays() {
        val healthy = store()
        healthy.replace(candidateOf(other))
        val failing = store { _, _ -> throw IOException("planted") }
        val model = model(failing)

        model.import(source(third))
        pump()
        model.confirm()
        pump()

        assertEquals(ImportUiState.SaveFailed, model.shown())
        assertEquals("other-plan", healthy.read().plan.id)
        model.dismiss()
        assertEquals(ImportUiState.Idle, model.shown())
    }

    @Test
    fun happy_restoring_the_sample_asks_first_then_removes_the_imported_plan_and_says_so_once() {
        val store = store()
        store.replace(candidateOf(other))
        val model = model(store)

        model.askRestore()
        assertEquals(ImportUiState.ConfirmRestore, model.shown())
        assertFalse("nothing is removed before the user confirms", store.read().isSample)
        model.restoreSample()
        assertEquals(ImportUiState.Saving, model.shown())
        pump()

        assertEquals(ImportUiState.Restored, model.shown())
        assertTrue(store.read().isSample)
        model.dismiss()
        assertEquals(ImportUiState.Idle, model.shown())
    }

    @Test
    fun sad_declining_the_restore_question_changes_nothing() {
        val store = store()
        store.replace(candidateOf(other))
        val model = model(store)

        model.askRestore()
        model.dismiss()
        pump()

        assertEquals(ImportUiState.Idle, model.shown())
        assertFalse(store.read().isSample)
    }

    @Test
    fun raging_a_restore_that_was_not_asked_on_screen_does_nothing() {
        val store = store()
        store.replace(candidateOf(other))
        val model = model(store)

        // Idle, and then a confirmation question for a file: neither is the restore question.
        model.restoreSample()
        model.import(source(third))
        pump()
        model.restoreSample()
        pump()

        assertEquals(ImportUiState.Confirm("Third Plan", 5, SAMPLE_ITEMS), model.shown())
        assertFalse(store.read().isSample)
    }

    @Test
    fun corner_a_share_replaces_the_restore_question_and_a_late_restore_does_nothing() {
        val store = store()
        store.replace(candidateOf(other))
        val model = model(store)
        model.askRestore()

        model.import(source(third), fromShare = true)
        pump()
        // The tap meant for the restore question arrives after the share replaced it.
        model.restoreSample()
        pump()

        assertEquals(ImportUiState.Confirm("Third Plan", 5, SAMPLE_ITEMS, fromShare = true), model.shown())
        assertFalse(store.read().isSample)
    }

    @Test
    fun corner_asking_to_restore_replaces_an_import_question_and_drops_its_file() {
        val store = store()
        val model = model(store)
        model.import(source(third))
        pump()

        model.askRestore()
        model.confirm()
        pump()

        assertEquals(ImportUiState.ConfirmRestore, model.shown())
        assertFalse("the file that waited is not imported", store.activeFile.exists())
    }

    @Test
    fun sad_a_sample_that_cannot_be_restored_is_reported() {
        val store = store()
        File(store.activeFile, "inside").mkdirs()
        val model = model(store)

        model.askRestore()
        model.restoreSample()
        pump()

        assertEquals(ImportUiState.RestoreFailed, model.shown())
        assertTrue(store.activeFile.isDirectory)
    }

    @Test
    fun sad_cancelling_a_read_returns_to_idle_and_its_late_result_is_ignored() {
        val store = store()
        val model = model(store)
        model.import(source(other))

        model.cancel()
        assertEquals(ImportUiState.Idle, model.shown())
        pump()

        assertEquals(ImportUiState.Idle, model.shown())
        model.confirm()
        pump()
        assertFalse(store.activeFile.exists())
    }

    @Test
    fun edge_confirm_dismiss_and_cancel_with_nothing_going_on_change_nothing() {
        val store = store()
        val model = model(store)

        model.confirm()
        model.dismiss()
        model.cancel()
        pump()

        assertEquals(ImportUiState.Idle, model.shown())
        assertFalse(store.activeFile.exists())
    }

    @Test
    fun edge_dismissing_while_reading_or_saving_is_ignored() {
        val model = model()
        model.import(source(other))
        model.dismiss()
        assertEquals(ImportUiState.Reading, model.shown())
        pump()
        model.confirm()
        model.dismiss()

        assertEquals(ImportUiState.Saving, model.shown())
        pump()
        assertTrue(model.shown() is ImportUiState.Imported)
    }

    @Test
    fun edge_confirming_twice_writes_once() {
        val store = store()
        val model = model(store)
        model.import(source(other))
        pump()

        model.confirm()
        model.confirm()
        pump()

        assertEquals(1, store.revision.value)
        assertTrue(model.shown() is ImportUiState.Imported)
    }

    @Test
    fun edge_dismissing_the_confirmation_imports_nothing() {
        val store = store()
        val model = model(store)
        model.import(source(other))
        pump()

        model.dismiss()
        model.confirm()
        pump()

        assertEquals(ImportUiState.Idle, model.shown())
        assertFalse(store.activeFile.exists())
        assertEquals(0, store.revision.value)
    }

    @Test
    fun corner_a_share_that_arrives_while_a_confirmation_is_open_replaces_it() {
        val store = store()
        val model = model(store)
        model.import(source(other))
        pump()

        model.import(source(third))
        assertEquals("the first file is no longer asked about", ImportUiState.Reading, model.shown())
        model.confirm()
        pump()
        assertEquals("a confirm during the read does nothing", 0, store.revision.value)
        assertEquals(ImportUiState.Confirm("Third Plan", 5, SAMPLE_ITEMS), model.shown())
        model.confirm()
        pump()

        assertEquals("third-plan", store.read().plan.id)
        assertEquals(1, store.revision.value)
    }

    @Test
    fun corner_two_shares_in_a_row_show_only_the_second_one() {
        val store = store()
        val model = model(store)

        model.import(source(other))
        model.import(source(third))
        pump()

        assertEquals(ImportUiState.Confirm("Third Plan", 5, SAMPLE_ITEMS), model.shown())
        model.confirm()
        pump()
        assertEquals("third-plan", store.read().plan.id)
    }

    @Test
    fun corner_the_same_file_twice_in_a_row_asks_once_and_imports_once() {
        val store = store()
        val model = model(store)

        model.import(source(other))
        model.import(source(other))
        pump()
        assertEquals(ImportUiState.Confirm("Other Plan", 5, SAMPLE_ITEMS), model.shown())
        model.confirm()
        pump()

        assertEquals(1, store.revision.value)
        assertEquals(ImportUiState.Imported("Other Plan"), model.shown())
    }

    @Test
    fun corner_a_file_that_arrives_while_the_plan_is_being_written_keeps_the_screen_and_the_write_finishes() {
        val store = store()
        val model = model(store)
        model.import(source(other))
        pump()
        model.confirm()
        assertEquals(ImportUiState.Saving, model.shown())

        model.import(source(third))
        pump()

        assertEquals("the write that had started finished", "other-plan", store.read().plan.id)
        assertEquals(
            "the newer file keeps the screen",
            ImportUiState.Confirm("Third Plan", 5, SAMPLE_ITEMS),
            model.shown(),
        )
    }

    @Test
    fun corner_a_refusal_that_replaces_a_confirmation_drops_the_first_file() {
        val store = store()
        val model = model(store)
        model.import(source(other))
        pump()

        model.import(source("not json".encodeToByteArray()))
        pump()
        model.confirm()
        pump()

        assertTrue(model.shown() is ImportUiState.Refused)
        assertFalse(store.activeFile.exists())
    }

    @Test
    fun corner_restoring_the_sample_while_a_file_is_read_drops_the_file() {
        val store = store()
        store.replace(candidateOf(other))
        val model = model(store)
        model.import(source(third))

        model.askRestore()
        model.restoreSample()
        pump()

        assertEquals(ImportUiState.Restored, model.shown())
        assertTrue(store.read().isSample)
    }

    @Test
    fun raging_an_endless_source_is_refused_by_size_without_filling_memory() {
        val model = model()

        model.import({ EndlessSpaces() })
        pump()

        val refused = model.shown() as ImportUiState.Refused
        assertEquals(PlanRule.V08, refused.first.known)
    }

    @Test
    fun raging_a_hostile_plan_shows_a_bounded_first_error_whatever_the_file_says() {
        val name = "k".repeat(HOSTILE_NAME)
        val model = model()

        model.import(source("{\"$name\":1,\"$name\":2}".encodeToByteArray()))
        pump()

        val refused = model.shown() as ImportUiState.Refused
        assertEquals(PlanRule.DUPLICATE_KEY, refused.first.known)
        assertTrue(displayPath(refused.first.path).length <= MAX_SHOWN_PATH + "...".length)
    }

    @Test
    fun corner_a_message_shown_after_a_newer_question_arrived_leaves_the_question_open() {
        val model = model()
        model.import(source(other))
        pump()
        model.confirm()
        pump()
        val message = model.shown()
        assertEquals(ImportUiState.Imported("Other Plan"), message)

        model.import(source(third))
        pump()
        model.messageShown(message)

        assertEquals(ImportUiState.Confirm("Third Plan", trainingDays = 5, items = SAMPLE_ITEMS), model.shown())
    }

    @Test
    fun corner_an_older_message_of_the_same_name_does_not_clear_a_newer_one() {
        val model = model()
        model.import(source(other))
        pump()
        model.confirm()
        pump()
        val older = model.shown()
        model.import(source(other))
        pump()
        model.confirm()
        pump()
        val newer = model.shown()
        assertEquals(older, newer)

        model.messageShown(older)
        assertTrue("the newer message is still current", model.shown() === newer)
        model.messageShown(newer)
        assertEquals(ImportUiState.Idle, model.shown())
    }

    @Test
    fun happy_the_confirmation_knows_whether_the_file_came_through_a_share() {
        val model = model()

        model.import(source(other), fromShare = true)
        pump()
        assertEquals(ImportUiState.Confirm("Other Plan", 5, SAMPLE_ITEMS, fromShare = true), model.shown())

        model.import(source(other))
        pump()
        assertEquals(ImportUiState.Confirm("Other Plan", 5, SAMPLE_ITEMS, fromShare = false), model.shown())
    }

    @Test
    fun raging_a_source_that_never_answers_is_ended_by_closing_its_stream_at_the_deadline() {
        val reader = ReadThread()
        val flow = reader.flow(store())
        val never = NeverAnswers()

        flow.import({ never })
        assertTrue("the read started", never.reading.await(WAIT_SECONDS, TimeUnit.SECONDS))
        assertEquals(ImportUiState.Reading, flow.shown())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ImportFlow.READ_TIMEOUT_MS))
        reader.finishWhatIsQueued()

        assertTrue("the stream was closed", never.closed.await(WAIT_SECONDS, TimeUnit.SECONDS))
        assertEquals(ImportUiState.Unreadable(UnreadableReason.READ_FAILED), flow.shown())
        reader.stop()
    }

    @Test
    fun raging_a_source_whose_open_never_returns_is_given_up_on_after_the_deadline_and_the_grace() {
        val reader = ReadThread()
        val flow = reader.flow(store())
        val opening = CountDownLatch(1)
        val release = CountDownLatch(1)

        flow.import({
            opening.countDown()
            release.await(WAIT_SECONDS, TimeUnit.SECONDS)
            null
        })
        assertTrue("the open started", opening.await(WAIT_SECONDS, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ImportFlow.READ_TIMEOUT_MS))
        assertEquals("not yet: the grace is running", ImportUiState.Reading, flow.shown())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ImportFlow.CLOSE_GRACE_MS))

        assertEquals(ImportUiState.Unreadable(UnreadableReason.READ_FAILED), flow.shown())
        release.countDown()
        reader.stop()
    }

    @Test
    fun raging_a_newer_share_closes_the_stream_of_a_read_that_never_answers() {
        val reader = ReadThread()
        val flow = reader.flow(store())
        val never = NeverAnswers()
        flow.import({ never })
        assertTrue("the read started", never.reading.await(WAIT_SECONDS, TimeUnit.SECONDS))

        flow.import(source(other))
        reader.finishWhatIsQueued()
        // The confirmation also asks the store for the active plan's name, on the io dispatcher.
        pump()

        assertTrue("the first stream was closed", never.closed.await(WAIT_SECONDS, TimeUnit.SECONDS))
        assertEquals(ImportUiState.Confirm("Other Plan", trainingDays = 5, items = SAMPLE_ITEMS), flow.shown())
        reader.stop()
    }

    @Test
    fun raging_cancelling_a_read_that_never_answers_closes_its_stream() {
        val reader = ReadThread()
        val flow = reader.flow(store())
        val never = NeverAnswers()
        flow.import({ never })
        assertTrue("the read started", never.reading.await(WAIT_SECONDS, TimeUnit.SECONDS))

        flow.cancel()
        reader.finishWhatIsQueued()

        assertTrue("the stream was closed", never.closed.await(WAIT_SECONDS, TimeUnit.SECONDS))
        assertEquals(ImportUiState.Idle, flow.shown())
        reader.stop()
    }

    /** A stream whose read blocks until it is closed, as a pipe nobody writes does on Android. */
    private class NeverAnswers : InputStream() {
        val reading = CountDownLatch(1)
        val closed = CountDownLatch(1)

        override fun read(): Int {
            reading.countDown()
            closed.await(WAIT_SECONDS, TimeUnit.SECONDS)
            throw IOException("closed while reading")
        }

        override fun close() = closed.countDown()
    }

    /** The one real thread a read runs on in the tests that block it, in place of the app's small view. */
    private inner class ReadThread {
        private val executor = Executors.newSingleThreadExecutor()

        fun flow(store: PlanStore) =
            ImportFlow(
                store,
                io,
                CoroutineScope(Dispatchers.Main.immediate),
                executor.asCoroutineDispatcher(),
            )

        /** Returns when the thread has run everything queued before this call, then runs what that woke on main. */
        fun finishWhatIsQueued() {
            executor.submit {}.get(WAIT_SECONDS, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }

        /**
         * Lets the thread finish what it runs and waits for it. Never an interrupt: a read that is
         * interrupted fails with an exception the importer does not expect (no app thread is ever
         * interrupted), which would surface as an uncaught exception in a later test.
         */
        fun stop() {
            executor.shutdown()
            assertTrue("the read thread finished", executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS))
        }
    }

    /** Takes every task and runs it only when the test says so. */
    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()

        val pending: Int get() = queue.size

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            queue.addLast(block)
        }

        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    /** Spaces without end. */
    private class EndlessSpaces : InputStream() {
        override fun read(): Int = ' '.code

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            buffer.fill(' '.code.toByte(), offset, offset + length)
            return length
        }
    }

    private companion object {
        // The plans here are the sample with another id and name, so they have its items.
        val SAMPLE_ITEMS = PlanFixtures.samplePlan.itemCount
        const val HOSTILE_NAME = 100_000

        // A bound on waiting for a thread, not a pause: every wait here ends the moment its latch does.
        const val WAIT_SECONDS = 20L
    }
}
