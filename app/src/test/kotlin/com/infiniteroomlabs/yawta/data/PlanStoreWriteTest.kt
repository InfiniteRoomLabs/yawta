package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The plan store's write path (spec section 6, F-14): replace and restore, over real files. */
class PlanStoreWriteTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val first = planBytes("first-plan", "First Plan")
    private val second = planBytes("second-plan", "Second Plan")

    private fun planBytes(
        id: String,
        name: String,
    ): ByteArray =
        PlanFixtures
            .sample()
            .edit("/id", str(id))
            .edit("/name", str(name))
            .toString()
            .encodeToByteArray()

    private fun candidate(bytes: ByteArray): PlanCandidate =
        (PlanImporter.check { ByteArrayInputStream(bytes) } as ImportCheck.Accepted).candidate

    private fun store(commit: (File, File) -> Unit = ::move): PlanStore =
        PlanStore(folder.root, commit = commit) { PlanFixtures.sampleBytes }

    private fun move(
        from: File,
        to: File,
    ) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    private fun PlanStore.directoryFiles(): List<String> =
        activeFile.parentFile
            ?.list()
            .orEmpty()
            .sorted()

    @Test
    fun happy_replace_makes_the_candidate_the_active_plan_byte_for_byte() {
        val store = store()

        store.replace(candidate(first))

        assertArrayEquals(first, store.activeFile.readBytes())
        val active = store.read()
        assertEquals("first-plan", active.plan.id)
        assertFalse(active.isSample)
        assertFalse(active.recovered)
        assertEquals("only active.json is left", listOf("active.json"), store.directoryFiles())
    }

    @Test
    fun happy_a_second_replace_wins_and_leaves_no_temporary_file() {
        val store = store()

        store.replace(candidate(first))
        store.replace(candidate(second))

        assertArrayEquals(second, store.activeFile.readBytes())
        assertEquals(listOf("active.json"), store.directoryFiles())
    }

    @Test
    fun happy_each_change_of_the_plan_raises_the_revision() {
        val store = store()
        val start = store.revision.value

        store.replace(candidate(first))
        val afterReplace = store.revision.value
        store.restoreSample()

        assertEquals(start + 1, afterReplace)
        assertEquals(afterReplace + 1, store.revision.value)
    }

    @Test
    fun happy_restore_sample_removes_only_the_active_file() {
        val store = store()
        store.replace(candidate(first))
        store.badFile.writeText("kept for inspection")

        store.restoreSample()

        assertFalse(store.activeFile.exists())
        assertEquals("kept for inspection", store.badFile.readText())
        assertTrue(store.read().isSample)
        assertFalse(store.read().recovered)
    }

    @Test
    fun happy_replace_keeps_a_byte_order_mark_as_validated() {
        val store = store()
        val bytes = PlanFixtures.BOM + first

        store.replace(candidate(bytes))

        assertArrayEquals(bytes, store.activeFile.readBytes())
        assertEquals("first-plan", store.read().plan.id)
    }

    @Test
    fun edge_replace_creates_the_plan_directory() {
        val store = store()
        assertFalse(store.activeFile.parentFile!!.exists())

        store.replace(candidate(first))

        assertTrue(store.activeFile.isFile)
    }

    @Test
    fun edge_restore_with_nothing_imported_is_fine_and_still_raises_the_revision() {
        val store = store()
        val start = store.revision.value

        store.restoreSample()

        assertTrue(store.read().isSample)
        assertEquals(start + 1, store.revision.value)
    }

    @Test
    fun edge_a_plan_of_exactly_the_size_limit_is_stored() {
        val padded = first + ByteArray(PlanRules.MAX_BYTES - first.size) { ' '.code.toByte() }
        val store = store()

        store.replace(candidate(padded))

        assertEquals(PlanRules.MAX_BYTES.toLong(), store.activeFile.length())
        assertEquals("first-plan", store.read().plan.id)
    }

    @Test
    fun sad_a_failed_move_leaves_the_old_plan_intact_and_no_temporary_file() {
        val healthy = store()
        healthy.replace(candidate(first))
        val revision = healthy.revision.value
        val failing = store { _, _ -> throw IOException("planted") }

        val error = runCatching { failing.replace(candidate(second)) }.exceptionOrNull()

        assertTrue("got $error", error is IOException)
        assertArrayEquals("the old plan is untouched", first, failing.activeFile.readBytes())
        assertEquals(listOf("active.json"), failing.directoryFiles())
        assertEquals("nothing changed, so nothing to show again", revision, healthy.revision.value)
        assertEquals(0, failing.revision.value)
    }

    @Test
    fun sad_a_failed_move_without_an_old_plan_leaves_the_sample_active() {
        val failing = store { _, _ -> throw IOException("planted") }

        assertThrows(IOException::class.java) { failing.replace(candidate(first)) }

        assertFalse(failing.activeFile.exists())
        assertEquals(emptyList<String>(), failing.directoryFiles())
        assertTrue(failing.read().isSample)
    }

    @Test
    fun sad_an_unchecked_failure_while_moving_is_cleaned_up_and_rethrown() {
        val failing = store { _, _ -> throw IllegalStateException("planted") }

        assertThrows(IllegalStateException::class.java) { failing.replace(candidate(first)) }

        assertEquals(emptyList<String>(), failing.directoryFiles())
    }

    @Test
    fun sad_a_directory_in_place_of_the_active_file_fails_the_replace_and_stays() {
        val store = store()
        File(store.activeFile, "inside").mkdirs()

        assertThrows(IOException::class.java) { store.replace(candidate(first)) }

        assertTrue(store.activeFile.isDirectory)
        assertEquals(listOf("active.json"), store.directoryFiles())
    }

    @Test
    fun sad_restoring_when_the_active_file_is_a_directory_with_content_fails_and_changes_nothing() {
        val store = store()
        File(store.activeFile, "inside").mkdirs()
        val revision = store.revision.value

        assertThrows(IOException::class.java) { store.restoreSample() }

        assertTrue(File(store.activeFile, "inside").isDirectory)
        assertEquals(revision, store.revision.value)
    }

    @Test
    fun raging_a_candidate_larger_than_a_plan_may_be_is_refused_at_construction() {
        val tooLarge = ByteArray(PlanRules.MAX_BYTES + 1)

        assertThrows(IllegalArgumentException::class.java) { PlanCandidate(PlanFixtures.samplePlan, tooLarge) }
    }

    @Test
    fun raging_changing_the_bytes_after_validation_does_not_change_what_is_stored() {
        val bytes = first.copyOf()
        val candidate = candidate(bytes)
        bytes.fill('x'.code.toByte())
        val store = store()

        store.replace(candidate)

        assertArrayEquals(first, store.activeFile.readBytes())
    }

    @Test
    fun corner_two_stores_over_one_directory_see_each_other_s_plans() {
        val one = store()
        val two = store()

        one.replace(candidate(first))
        assertEquals("first-plan", two.read().plan.id)
        two.replace(candidate(second))
        assertEquals("second-plan", one.read().plan.id)
        one.restoreSample()
        assertTrue(two.read().isSample)
    }

    @Test
    fun raging_two_stores_writing_at_once_always_leave_one_whole_plan() {
        val one = store()
        val two = store()
        val pool = Executors.newFixedThreadPool(THREADS)
        val start = CountDownLatch(1)
        val writes =
            listOf(one to first, two to second).map { (store, bytes) ->
                pool.submit {
                    start.await()
                    repeat(WRITES) {
                        try {
                            store.replace(candidate(bytes))
                        } catch (ignored: IOException) {
                            // Some file systems refuse a rename that overlaps another one; the
                            // plan on disk must still be one whole file, which is checked below.
                        }
                    }
                }
            }
        start.countDown()
        writes.forEach { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        pool.shutdown()

        val stored = one.activeFile.readBytes()
        assertTrue("one whole plan", stored.contentEquals(first) || stored.contentEquals(second))
        assertNotNull(one.read().plan)
        assertEquals(listOf("active.json"), one.directoryFiles())
    }

    @Test
    fun corner_an_old_temporary_file_is_swept_and_a_young_one_is_not() {
        val store = store()
        store.replace(candidate(first))
        val directory = store.activeFile.parentFile!!
        val old = File(directory, "active-old.json.tmp").apply { writeText("x") }
        val young = File(directory, "active-young.json.tmp").apply { writeText("x") }
        val stale = System.currentTimeMillis() - 60 * 60 * 1000L
        assertTrue(old.setLastModified(stale))

        store.replace(candidate(second))

        assertFalse(old.exists())
        assertTrue(young.exists())
        assertArrayEquals(second, store.activeFile.readBytes())
    }

    private companion object {
        const val THREADS = 2
        const val WRITES = 40
        const val TIMEOUT_SECONDS = 60L
    }
}
