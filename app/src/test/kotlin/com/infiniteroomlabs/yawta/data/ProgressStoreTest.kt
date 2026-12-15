package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

/**
 * The progress store (spec section 6, F-17) against real DataStore files in a temporary directory:
 * what it writes, what it reads back in a second instance (the stand-in for process death), and
 * what it does with a file an attacker or a bug could leave: counts far outside the range, random
 * bytes, deep nesting, another version.
 */
@RunWith(AndroidJUnit4::class)
class ProgressStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    private val file: File get() = File(folder.root, "datastore/progress.json")

    private val resets = StoreResets()

    /** A store over [file] in a scope of its own, as the app container makes one. */
    private fun store(): DataStoreProgressStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DataStoreProgressStore.create(file, scope, resets)
    }

    /** Ends the scope of every store made so far, as process death ends them, and waits until it is done. */
    private fun endScopes() =
        runBlocking {
            scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
            scopes.clear()
        }

    @After
    fun tearDown() = endScopes()

    private fun plant(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun <T> blocking(block: suspend CoroutineScope.() -> T): T =
        runBlocking { withTimeout(TIMEOUT_MS) { block() } }

    private fun ProgressStore.read(): StoredProgress = blocking { progress.first() }

    private fun ProgressStore.set(
        planId: String,
        date: LocalDate,
        itemId: String,
        count: Int,
    ): Int = blocking { updateCount(planId, date, itemId) { count } }

    private fun fileJson(): JsonObject = Json.parseToJsonElement(file.readText()).jsonObject

    @Test
    fun happy_no_file_is_no_progress_and_nothing_is_reset() {
        val stored = store().read()

        assertEquals(StoredProgress(), stored)
        assertFalse(file.exists())
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_a_count_is_written_in_the_shape_of_the_spec_and_read_back_by_a_second_store() {
        val first = store()
        assertEquals(2, first.set("sample-week", WEDNESDAY, "goblet-squat", 2))
        assertEquals(1, first.set("sample-week", WEDNESDAY, "walk-10", 1))
        endScopes()

        // The shape of spec section 6: version, then plan id, ISO date, items, item id, count.
        val expected =
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":2,"walk-10":1}}}}}"""
        assertEquals(expected, file.readText())
        val second = store().read()
        assertEquals(mapOf("goblet-squat" to 2, "walk-10" to 1), second.counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_progress_of_other_plans_items_and_dates_is_kept() {
        val store = store()
        store.set("sample-week", WEDNESDAY, "goblet-squat", 3)
        store.set("other-plan", WEDNESDAY, "goblet-squat", 1)
        store.set("sample-week", WEDNESDAY.minusYears(1), "goblet-squat", 2)

        store.set("sample-week", WEDNESDAY, "walk-10", 1)

        val stored = store.read()
        assertEquals(mapOf("goblet-squat" to 3, "walk-10" to 1), stored.counts("sample-week", WEDNESDAY))
        assertEquals(mapOf("goblet-squat" to 1), stored.counts("other-plan", WEDNESDAY))
        assertEquals(mapOf("goblet-squat" to 2), stored.counts("sample-week", WEDNESDAY.minusYears(1)))
    }

    @Test
    fun edge_a_count_of_zero_removes_the_entry_and_an_empty_day_and_plan() {
        val store = store()
        store.set("sample-week", WEDNESDAY, "goblet-squat", 1)

        assertEquals(0, store.set("sample-week", WEDNESDAY, "goblet-squat", 0))

        assertEquals(StoredProgress(), store.read())
        assertEquals("""{"version":1,"plans":{}}""", file.readText())
    }

    @Test
    fun raging_counts_of_minus_five_and_int_max_are_clamped_when_read_and_nothing_is_reset() {
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":""" +
                """{"goblet-squat":-5,"walk-10":2147483647}}}}}""",
        )

        val counts = store().read().counts("sample-week", WEDNESDAY)

        assertEquals(mapOf("walk-10" to 10), counts)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_numbers_the_store_never_writes_are_clamped_or_dropped_one_by_one() {
        val long = "1" + "0".repeat(StoreFiles.MAX_NUMBER_CHARS)
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{""" +
                """"a":1e300,"b":-1e300,"c":"3","d":2.5,"e":true,"f":null,"g":$long,"h":3.0,"i":{"x":1},"j":[2]}}}}}""",
        )

        val counts = store().read().counts("sample-week", WEDNESDAY)

        assertEquals(mapOf("a" to 10, "h" to 3), counts)
        assertFalse(resets.pending.value)
    }

    @Test
    fun edge_keys_that_are_not_ids_or_dates_are_dropped_without_a_reset() {
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"ok":1,"Not An Id":2,"":3}},""" +
                """"2026-02-30":{"items":{"ok":1}},"yesterday":{"items":{"ok":1}}},""" +
                """"../escape":{"2026-12-16":{"items":{"ok":1}}}}}""",
        )

        val stored = store().read()

        assertEquals(setOf("sample-week"), stored.plans.keys)
        assertEquals(setOf(WEDNESDAY), stored.plans.getValue("sample-week").keys)
        assertEquals(mapOf("ok" to 1), stored.counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_store_file_replaced_with_random_bytes_resets_to_no_progress_once() {
        file.parentFile?.mkdirs()
        file.writeBytes(Random(SEED).nextBytes(RANDOM_BYTES))

        val store = store()
        val stored = store.read()

        assertEquals(StoredProgress(), stored)
        assertTrue("the user is told", resets.pending.value)
        // The file was replaced with a readable one: a second store reads it without a reset.
        endScopes()
        resets.shown()
        assertEquals(1, fileJson()["version"].toString().toInt())
        assertEquals(StoredProgress(), store().read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_file_the_store_cannot_read_resets_it_and_the_store_still_works() {
        val unreadable =
            listOf(
                "",
                "{",
                "[]",
                "null",
                """{"plans":{}}""",
                """{"version":2,"plans":{}}""",
                """{"version":"1","plans":{}}""",
                """{"version":1,"plans":[]}""",
                """{"version":1,"version":1,"plans":{}}""",
                """{"version":1,"x":""" + "[".repeat(DEEP) + "]".repeat(DEEP) + "}",
            )
        for (text in unreadable) {
            plant(text)
            resets.shown()

            val store = store()

            assertEquals(text.take(40), StoredProgress(), store.read())
            assertTrue(text.take(40), resets.pending.value)
            assertEquals(text.take(40), 1, store.set("sample-week", WEDNESDAY, "goblet-squat", 1))
            endScopes()
        }
    }

    @Test
    fun raging_a_file_larger_than_the_limit_is_reset_without_being_parsed() {
        file.parentFile?.mkdirs()
        val padding = " ".repeat(StoreFiles.MAX_BYTES)
        file.writeText("""{"version":1,"plans":{}}$padding""")

        assertEquals(StoredProgress(), store().read())
        assertTrue(resets.pending.value)
    }

    @Test
    fun edge_a_file_at_the_limit_is_read() {
        val head = """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":2}}}}}"""
        plant(head + " ".repeat(StoreFiles.MAX_BYTES - head.length))

        assertEquals(mapOf("goblet-squat" to 2), store().read().counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun edge_the_values_of_a_day_are_carried_through_a_write_unchanged() {
        val values = """{"goblet-squat":{"weight":22.5}}"""
        plant("""{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":1},"values":$values}}}}""")

        store().set("sample-week", WEDNESDAY, "goblet-squat", 0)

        val day = fileJson()["plans"]!!.jsonObject["sample-week"]!!.jsonObject["2026-12-16"]!!.jsonObject
        assertEquals(Json.parseToJsonElement(values), day["values"])
        assertEquals(JsonObject(emptyMap()), day["items"])
    }

    @Test
    fun corner_a_write_finishes_even_when_its_caller_is_cancelled() {
        val store = store()
        runBlocking {
            // Undispatched: the write is requested before the caller is cancelled, every time.
            val caller = CoroutineScope(Dispatchers.Default)
            caller.launch(start = CoroutineStart.UNDISPATCHED) {
                store.updateCount("sample-week", WEDNESDAY, "goblet-squat") { 2 }
            }
            caller.coroutineContext.job.cancelAndJoin()
        }

        val stored = blocking { store.progress.first { it.counts("sample-week", WEDNESDAY).isNotEmpty() } }

        assertEquals(mapOf("goblet-squat" to 2), stored.counts("sample-week", WEDNESDAY))
    }

    @Test
    fun corner_two_active_stores_over_one_file_are_refused_by_datastore() {
        store().read()

        val failure = runCatching { store().read() }.exceptionOrNull()

        assertTrue("$failure", failure is IllegalStateException)
    }

    @Test
    fun happy_the_stored_count_change_is_one_transaction() {
        val store = store()

        val counts =
            blocking {
                List(
                    PARALLEL_WRITES,
                ) { launch { store.updateCount("sample-week", WEDNESDAY, "goblet-squat") { it + 1 } } }
                    .forEach { it.join() }
                store.read().counts("sample-week", WEDNESDAY)
            }

        // Ten increments from 0, none lost, clamped at 10.
        assertEquals(mapOf("goblet-squat" to 10), counts)
    }

    private companion object {
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        const val TIMEOUT_MS = 10_000L
        const val SEED = 20261215
        const val RANDOM_BYTES = 4096
        const val DEEP = 100_000
        const val PARALLEL_WRITES = 10
    }
}
