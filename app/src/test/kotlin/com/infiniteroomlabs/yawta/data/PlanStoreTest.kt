package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The plan store's read path (spec section 6) over real files in a temporary directory. */
class PlanStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val imported =
        PlanFixtures
            .sample()
            .edit("/id", str("imported-plan"))
            .edit("/name", str("Imported Plan"))
            .toString()
            .encodeToByteArray()

    private fun store(): PlanStore = PlanStore(folder.root, fixedClock) { PlanFixtures.sampleBytes }

    /** A store whose active file is parsed by [parse]; the sample is parsed as always. */
    private fun storeParsing(parse: (ByteArray) -> PlanParseResult): PlanStore =
        PlanStore(folder.root, fixedClock, parse) { PlanFixtures.sampleBytes }

    private fun PlanStore.writeActive(bytes: ByteArray) {
        activeFile.parentFile?.mkdirs()
        activeFile.writeBytes(bytes)
    }

    @Test
    fun happy_without_an_active_file_the_sample_is_active() {
        val active = store().read()

        assertEquals("sample-week", active.plan.id)
        assertTrue(active.isSample)
        assertFalse(active.recovered)
    }

    @Test
    fun happy_a_valid_active_file_is_the_active_plan() {
        val store = store()
        store.writeActive(imported)

        val active = store.read()

        assertEquals("imported-plan", active.plan.id)
        assertFalse(active.isSample)
        assertFalse(active.recovered)
        assertArrayEquals(imported, store.activeFile.readBytes())
    }

    @Test
    fun sad_an_invalid_active_file_falls_back_once_and_is_kept_as_bad() {
        val store = store()
        val broken = "{\"schemaVersion\": 2}".encodeToByteArray()
        store.writeActive(broken)

        val first = store.read()
        val second = store.read()

        assertEquals("sample-week", first.plan.id)
        assertTrue(first.isSample)
        assertTrue(first.recovered)
        assertFalse(store.activeFile.exists())
        assertArrayEquals(broken, store.badFile.readBytes())
        assertTrue(second.isSample)
        assertFalse("the message shows once", second.recovered)
    }

    @Test
    fun sad_text_that_is_not_json_falls_back_to_the_sample() {
        val store = store()
        store.writeActive("not json at all".encodeToByteArray())

        assertTrue(store.read().recovered)
        assertEquals("not json at all", store.badFile.readText())
    }

    @Test
    fun edge_a_later_bad_file_replaces_the_earlier_one() {
        val store = store()
        store.writeActive("first".encodeToByteArray())
        store.read()
        store.writeActive("second".encodeToByteArray())

        assertTrue(store.read().recovered)
        assertEquals("second", store.badFile.readText())
    }

    @Test
    fun edge_a_byte_order_mark_before_a_valid_plan_is_accepted() {
        val store = store()
        store.writeActive(PlanFixtures.BOM + imported)

        assertEquals("imported-plan", store.read().plan.id)
    }

    @Test
    fun raging_random_bytes_in_the_active_file_fall_back_to_the_sample() {
        val store = store()
        val random = ByteArray(4096) { (it * 31 + 7).toByte() }
        store.writeActive(random)

        val active = store.read()

        assertTrue(active.isSample && active.recovered)
        assertArrayEquals(random, store.badFile.readBytes())
    }

    @Test
    fun raging_a_file_far_over_the_size_limit_is_refused_without_reading_it_whole() {
        val store = store()
        store.writeActive(ByteArray(PlanRules.MAX_BYTES * 8) { ' '.code.toByte() })

        val active = store.read()

        assertTrue(active.isSample && active.recovered)
        assertEquals(PlanRules.MAX_BYTES * 8L, store.badFile.length())
    }

    @Test
    fun raging_a_directory_in_place_of_the_active_file_does_not_crash() {
        val store = store()
        File(store.activeFile, "inside").mkdirs()

        val first = store.read()

        assertTrue(first.isSample && first.recovered)
        assertTrue("moved aside", store.badFile.isDirectory)
        assertFalse(store.read().recovered)
    }

    @Test
    fun corner_a_directory_that_cannot_replace_an_earlier_bad_directory_still_shows_the_sample() {
        val store = store()
        File(store.badFile, "kept").mkdirs()
        File(store.activeFile, "inside").mkdirs()

        val first = store.read()
        val second = store.read()

        // The move fails, so the active "file" is still there: the sample shows and so does the
        // message, each time, instead of the app failing.
        assertTrue(first.isSample && first.recovered)
        assertTrue(second.isSample && second.recovered)
    }

    @Test
    fun raging_a_parser_that_throws_on_the_stored_file_falls_back_and_sets_the_file_aside() {
        val store = storeParsing { throw IllegalStateException("planted") }
        store.writeActive(imported)

        val first = store.read()

        assertEquals("sample-week", first.plan.id)
        assertTrue(first.isSample && first.recovered)
        assertFalse(store.activeFile.exists())
        assertArrayEquals(imported, store.badFile.readBytes())
        assertFalse("the message shows once", store.read().recovered)
    }

    @Test
    fun raging_a_stack_overflow_while_parsing_the_stored_file_falls_back_to_the_sample() {
        val store = storeParsing { throw StackOverflowError("planted") }
        store.writeActive(imported)

        val active = store.read()

        assertTrue(active.isSample && active.recovered)
        assertArrayEquals(imported, store.badFile.readBytes())
    }

    @Test
    fun corner_an_error_the_process_cannot_recover_from_is_not_swallowed() {
        val store = storeParsing { throw OutOfMemoryError("planted") }
        store.writeActive(imported)

        val error = runCatching { store.read() }.exceptionOrNull()

        assertTrue("got $error", error is OutOfMemoryError)
        assertArrayEquals("nothing is set aside", imported, store.activeFile.readBytes())
    }

    @Test
    fun sad_an_invalid_bundled_sample_is_a_programming_error() {
        val store = PlanStore(folder.root, fixedClock) { "{}".encodeToByteArray() }

        val error = runCatching { store.read() }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
    }
}
