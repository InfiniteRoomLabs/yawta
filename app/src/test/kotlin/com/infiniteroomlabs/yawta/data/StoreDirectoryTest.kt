package com.infiniteroomlabs.yawta.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.domain.timer.Timer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * A directory where a state store's file belongs (Phase 10 QA-4, security 3), in the app's own
 * container: the store resets with the one-time message, as for any file it cannot read, and then
 * works. Before, every read and write failed with an I/O error for ever, with no message. The plan
 * store already sets a directory at `active.json` aside (`PlanStoreTest`, "a directory in place of
 * the active file"). The stores made by hand over a directory (the read-retry tests) are not the
 * container's, which is where the directory is cleared.
 */
@RunWith(AndroidJUnit4::class)
class StoreDirectoryTest {
    private val app = ApplicationProvider.getApplicationContext<YawtaApplication>()
    private val container: AppContainer = app.container

    /** Plants a directory with a file in it where [path] belongs. */
    private fun plant(path: String): File {
        val directory = File(app.filesDir, path)
        File(directory, "inside.txt").also { it.parentFile?.mkdirs() }.writeText("not a store")
        return directory
    }

    private fun told(): Boolean = container.storeResets.pending.value

    private fun <T> read(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT_MS) { block() } }

    @Test
    fun sad_a_directory_at_the_progress_file_is_reset_with_the_message_and_the_store_then_works() {
        val directory = plant("datastore/progress.json")

        val first = read { container.progressStore.progress.first() }

        assertEquals(StoredProgress(), first)
        assertTrue("the user is told", told())
        val count = read { container.progressStore.updateCount("sample-week", DAY, "goblet-squat") { 2 } }
        assertEquals(2, count)
        assertTrue("a file now", directory.isFile)
    }

    @Test
    fun sad_a_directory_at_the_settings_file_is_reset_with_the_message_and_the_store_then_works() {
        val directory = plant("datastore/settings.json")

        val first = read { container.settingsStore.settings.first() }

        assertEquals(Settings(), first)
        assertTrue("the user is told", told())
        read { container.settingsStore.setTimerSound(true) }
        assertTrue(read { container.settingsStore.current() }.timerSound)
        assertTrue("a file now", directory.isFile)
    }

    @Test
    fun sad_a_directory_at_the_timer_file_is_reset_with_the_message_and_the_store_then_works() {
        val directory = plant("datastore/timer.json")
        val timer = Timer("Rest", seconds = 60, endsAtMs = 4_567_890L, bootCount = 12)

        val first = read { container.timerStore.timer.first() }

        assertNull(first)
        assertTrue("the user is told", told())
        read { container.timerStore.save(timer) }
        assertEquals(timer, read { container.timerStore.timer.first() })
        assertTrue("a file now", directory.isFile)
    }

    @Test
    fun edge_no_directory_means_no_message() {
        read { container.progressStore.progress.first() }

        assertFalse(told())
    }

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 12, 16)
        const val TIMEOUT_MS = 20_000L
    }
}
