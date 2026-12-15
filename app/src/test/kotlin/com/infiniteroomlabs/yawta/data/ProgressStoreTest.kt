package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/**
 * The progress store (spec section 6, F-17) against real DataStore files in a temporary directory:
 * what it writes, what it reads back in a second instance (the stand-in for process death), and
 * what it does with a file an attacker or a bug could leave: counts far outside the range, random
 * bytes, deep nesting, another version.
 */
@RunWith(AndroidJUnit4::class)
class ProgressStoreTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val file: File get() = File(folder.root, "datastore/progress.json")

    private val resets = StoreResets()

    /** A store over [file] in a scope of its own, as the app container makes one. */
    private fun store(): DataStoreProgressStore = DataStoreProgressStore.create(file, scopes.newScope(), resets)

    /** Ends the scope of every store made so far, as process death ends them, and waits until it is done. */
    private fun endScopes() = scopes.end()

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
    fun raging_a_version_with_a_huge_exponent_resets_the_store_with_the_message() {
        // 27 bytes that crashed every start: BigDecimal overflowed stripping the zeros of the version.
        plant("""{"version":$HUGE}""")
        assertEquals(27, file.length())

        val store = store()

        assertEquals(StoredProgress(), store.read())
        assertTrue("the user is told", resets.pending.value)
        assertEquals(1, store.set("sample-week", WEDNESDAY, "goblet-squat", 1))
    }

    @Test
    fun raging_a_count_with_a_huge_exponent_is_clamped_or_dropped_alone_and_nothing_is_reset() {
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":""" +
                """{"goblet-squat":$HUGE,"walk-10":1,"plank":-$HUGE,"cat-cow":1000e-2147483647}}}}}""",
        )

        val counts = store().read().counts("sample-week", WEDNESDAY)

        // Far above the range is 10; far below is 0, which is no entry; next to zero is no whole number.
        assertEquals(mapOf("goblet-squat" to 10, "walk-10" to 1), counts)
        assertFalse("nothing is reset", resets.pending.value)
    }

    @Test
    fun raging_a_file_one_byte_larger_than_the_limit_is_reset_without_being_parsed() {
        // The limit as the spec states it (section 6, callout of 2026-12-15), not as the code does.
        val head = """{"version":1,"plans":{}}"""
        plant(head + " ".repeat(TWO_MIB + 1 - head.length))
        assertEquals(TWO_MIB + 1L, file.length())

        assertEquals(StoredProgress(), store().read())
        assertTrue(resets.pending.value)
    }

    @Test
    fun edge_a_file_at_the_limit_is_read() {
        val head = """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":2}}}}}"""
        plant(head + " ".repeat(TWO_MIB - head.length))

        assertEquals(mapOf("goblet-squat" to 2), store().read().counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    /**
     * A progress file with one count and an unknown member `x` that holds an array of zeros, sized
     * so the file holds [values] values in all (seven besides the zeros).
     */
    private fun plantValues(values: Int) =
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":2}}}},"x":[""" +
                List(values - 7) { "0" }.joinToString(",") + "]}",
        )

    @Test
    fun edge_the_densest_file_of_valid_entries_at_the_limit_is_read() {
        // One day of four-character item ids, each done once: 233010 entries in 2 MiB (Phase 6 QA's
        // densest valid file, cut to the limit; on the emulator it read with the heap at 69 MB).
        val head = """{"version":1,"plans":{"p":{"2026-12-16":{"items":{"""
        val tail = "}}}}}"
        val entries = (TWO_MIB - head.length - tail.length + 1) / ENTRY_BYTES
        val text = head + (0 until entries).joinToString(",") { "\"${idOf(it)}\":1" } + tail
        plant(text + " ".repeat(TWO_MIB - text.length))
        assertEquals(233_010, entries)

        val counts = store().read().counts("p", WEDNESDAY)

        assertEquals(entries, counts.size)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_dense_array_at_the_limit_is_reset_without_being_parsed() {
        // About a million values in 2 MiB: as a tree it filled the emulator's heap at 8 MiB.
        val head = """{"version":1,"x":["""
        val text = head + List((TWO_MIB - head.length - 1) / 2) { "0" }.joinToString(",") + "]}"
        plant(text + " ".repeat(TWO_MIB - text.length))

        val store = store()

        assertEquals(StoredProgress(), store.read())
        assertTrue("the user is told", resets.pending.value)
        assertEquals(1, store.set("sample-week", WEDNESDAY, "goblet-squat", 1))
    }

    /** A four-character id for [index], distinct for each index below 36 to the fourth. */
    private fun idOf(index: Int): String {
        var rest = index
        return buildString {
            repeat(ID_CHARS) {
                append(ID_ALPHABET[rest % ID_ALPHABET.length])
                rest /= ID_ALPHABET.length
            }
        }
    }

    @Test
    fun edge_a_file_of_exactly_the_most_values_is_read() {
        plantValues(StoreFiles.MAX_VALUES)

        assertEquals(mapOf("goblet-squat" to 2), store().read().counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_file_of_one_value_more_than_the_bound_is_reset_without_being_parsed() {
        // A dense array of a few bytes per value fills the heap as a tree long before the size limit.
        plantValues(StoreFiles.MAX_VALUES + 1)

        val store = store()

        assertEquals(StoredProgress(), store.read())
        assertTrue("the user is told", resets.pending.value)
        assertEquals(1, store.set("sample-week", WEDNESDAY, "goblet-squat", 1))
    }

    @Test
    fun sad_a_write_that_would_take_the_file_past_the_size_limit_fails_and_keeps_the_stored_state() {
        // A valid file five bytes under the limit (counts of forty-character ids, and a last id that
        // fills all but five bytes); the store writes it back byte for byte.
        val head = """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":1"""
        val tail = """}}}}}"""
        val limit = StoreFiles.MAX_BYTES - 5
        val filled = StringBuilder(head)
        var index = 0
        while (filled.length + tail.length + FILLER_BYTES <= limit) {
            filled.append(",\"${"a".repeat(FILLER_ID_CHARS - ID_CHARS)}${idOf(index++)}\":1")
        }
        // A comma, two quotes, and ":1" are five bytes besides the id.
        val last = limit - filled.length - tail.length - 5
        if (last >= 1) filled.append(",\"${"b".repeat(last)}\":1")
        val text = filled.append(tail).toString()
        assertTrue("${text.length}", text.length in limit - FILLER_BYTES..limit)
        plant(text)
        val store = store()
        val before = store.read().counts("sample-week", WEDNESDAY)
        assertEquals(1, before["goblet-squat"])

        // A new entry adds twelve bytes.
        val failure = runCatching { store.set("sample-week", WEDNESDAY, "walk-10", 1) }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(before, store.read().counts("sample-week", WEDNESDAY))
        assertEquals(text, file.readText())
        assertFalse(resets.pending.value)
        // A change that keeps the file under the limit is still written.
        assertEquals(2, store.set("sample-week", WEDNESDAY, "goblet-squat", 2))
        endScopes()
        assertEquals(2, store().read().counts("sample-week", WEDNESDAY)["goblet-squat"])
    }

    @Test
    fun sad_a_write_that_would_take_the_file_past_the_value_bound_fails_and_keeps_the_stored_state() {
        // Exactly the most values: two counts, and 124996 items of tracked values with one field each
        // (eight values besides those, and two for each item).
        val values = (0 until (StoreFiles.MAX_VALUES - 8) / 2).joinToString(",") { "\"${idOf(it)}\":{\"w\":1}" }
        plant(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":1,"plank":1},""" +
                """"values":{$values}}}}}""",
        )
        val store = store()
        assertEquals(mapOf("goblet-squat" to 1, "plank" to 1), store.read().counts("sample-week", WEDNESDAY))

        val failure = runCatching { store.set("sample-week", WEDNESDAY, "walk-10", 1) }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(mapOf("goblet-squat" to 1, "plank" to 1), store.read().counts("sample-week", WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun sad_a_directory_at_the_file_reads_as_no_progress_and_a_write_fails() {
        // Every read and write is an I/O error, not corruption: no reset, no message.
        file.mkdirs()
        val store = store()

        assertEquals(StoredProgress(), store.read())
        val failure = runCatching { store.set("sample-week", WEDNESDAY, "goblet-squat", 1) }.exceptionOrNull()

        assertFalse(resets.pending.value)
        assertTrue("$failure", failure is IOException)
        assertTrue("still a directory", file.isDirectory)
    }

    @Test
    fun sad_after_a_read_error_that_goes_away_a_collector_follows_the_store_again() {
        file.mkdirs()
        val store = store()
        val seen = CopyOnWriteArrayList<StoredProgress>()
        val collector = scopes.all.first().launch { store.progress.collect { seen += it } }
        blocking { while (seen.isEmpty()) delay(POLL_MS) }
        assertTrue(file.delete())

        assertEquals(1, store.set("sample-week", WEDNESDAY, "goblet-squat", 1))

        // The store reads again after READ_RETRY_MS and the collector sees the write.
        blocking { while (seen.last().counts("sample-week", WEDNESDAY).isEmpty()) delay(POLL_MS) }
        assertTrue("still collecting", collector.isActive)
        assertEquals(mapOf("goblet-squat" to 1), seen.last().counts("sample-week", WEDNESDAY))
    }

    @Test
    fun edge_ids_of_forty_characters_and_ids_that_start_with_a_digit_are_kept() {
        // The keys are read by the plan's own slug pattern, so every id a plan may have is kept.
        val long = "a" + "-".repeat(38) + "z"
        val first = store()
        first.set("0-plan", WEDNESDAY, long, 1)
        first.set(long, WEDNESDAY, "9-item", 2)
        endScopes()

        val stored = store().read()

        assertEquals(mapOf(long to 1), stored.counts("0-plan", WEDNESDAY))
        assertEquals(mapOf("9-item" to 2), stored.counts(long, WEDNESDAY))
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
        const val POLL_MS = 10L
        const val TWO_MIB = 2 * 1024 * 1024
        const val ENTRY_BYTES = 9
        const val ID_CHARS = 4
        const val FILLER_ID_CHARS = 40

        // A comma, two quotes, forty characters, and ":1".
        const val FILLER_BYTES = FILLER_ID_CHARS + 5
        const val ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

        // A number with a ten-digit exponent, 15 characters, well under the number length limit.
        const val HUGE = "1000e2147483647"
    }
}
