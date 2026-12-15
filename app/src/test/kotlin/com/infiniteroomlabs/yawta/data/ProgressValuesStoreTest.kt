package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * The tracked values of the progress store (spec section 6, F-20) against real DataStore files:
 * what it writes, what it reads back, what it drops one entry at a time from a file an attacker
 * or a bug could leave, and what it refuses to write.
 */
@RunWith(AndroidJUnit4::class)
class ProgressValuesStoreTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val file: File get() = File(folder.root, "datastore/progress.json")

    private val resets = StoreResets()

    private val plan = PlanFixtures.samplePlan
    private val squat = plan.item("goblet-squat")
    private val walk = plan.item("walk-10")

    private fun store(): DataStoreProgressStore = DataStoreProgressStore.create(file, scopes.newScope(), resets)

    private fun plant(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun <T> blocking(block: suspend CoroutineScope.() -> T): T =
        runBlocking { withTimeout(TIMEOUT_MS) { block() } }

    private fun ProgressStore.read(): StoredProgress = blocking { progress.first() }

    private fun ProgressStore.value(
        date: LocalDate,
        itemId: String,
        key: String,
        value: Double?,
    ) = blocking { setValue(PLAN, date, itemId, key, value) }

    private fun ProgressStore.count(
        date: LocalDate,
        item: Item,
        count: Int,
    ): Int = blocking { updateItem(PLAN, date, item) { count } }

    private fun StoredProgress.valuesOn(date: LocalDate) = history(PLAN).storedOn(date)

    /** A day's record as a progress file holds it, with [values] as written text. */
    private fun fileWith(
        values: String,
        items: String = """{"goblet-squat":1}""",
    ) = """{"version":1,"plans":{"$PLAN":{"2026-12-16":{"items":$items,"values":$values}}}}"""

    @Test
    fun happy_a_value_is_written_in_the_shape_of_the_spec_and_read_back_by_a_second_store() {
        val first = store()
        first.value(WEDNESDAY, "goblet-squat", "weight", 22.5)
        first.value(WEDNESDAY, "walk-10", "speed", 3.0)
        scopes.end()

        val expected =
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{},""" +
                """"values":{"goblet-squat":{"weight":22.5},"walk-10":{"speed":3.0}}}}}}"""
        assertEquals(expected, file.readText())
        val second = store().read()
        assertEquals(
            mapOf("goblet-squat" to mapOf("weight" to 22.5), "walk-10" to mapOf("speed" to 3.0)),
            second.valuesOn(WEDNESDAY),
        )
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_clearing_a_value_removes_it_and_a_day_left_with_nothing_goes_with_it() {
        val store = store()
        store.value(WEDNESDAY, "goblet-squat", "weight", 25.0)
        store.value(WEDNESDAY, "goblet-squat", "weight", null)

        assertEquals(StoredProgress(), store.read())
        assertEquals("""{"version":1,"plans":{}}""", file.readText())
    }

    @Test
    fun edge_a_zero_is_a_value_and_clearing_a_value_that_is_not_there_changes_nothing() {
        val store = store()
        store.value(WEDNESDAY, "goblet-squat", "weight", 0.0)
        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 0.0)), store.read().valuesOn(WEDNESDAY))

        store.value(WEDNESDAY, "walk-10", "speed", null)

        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 0.0)), store.read().valuesOn(WEDNESDAY))
    }

    @Test
    fun sad_a_value_that_is_not_a_number_from_zero_to_the_limit_is_refused_and_the_stored_value_stays() {
        val store = store()
        store.value(WEDNESDAY, "goblet-squat", "weight", 25.0)
        val refused = listOf(-1.0, -0.01, 100000.01, 1e9, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE)

        for (value in refused) store.value(WEDNESDAY, "goblet-squat", "weight", value)

        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 25.0)), store.read().valuesOn(WEDNESDAY))
    }

    @Test
    fun edge_a_value_is_kept_with_two_decimals_and_the_limit_itself_is_kept() {
        val store = store()
        store.value(WEDNESDAY, "goblet-squat", "weight", 22.456)
        store.value(WEDNESDAY, "walk-10", "speed", 100000.0)

        assertEquals(
            mapOf("goblet-squat" to mapOf("weight" to 22.46), "walk-10" to mapOf("speed" to 100000.0)),
            store.read().valuesOn(WEDNESDAY),
        )
    }

    @Test
    fun happy_gaining_a_set_writes_the_shown_value_into_the_day() {
        val store = store()
        // Nothing stored: the plan's start of 20 shows, and a set writes it.
        assertEquals(1, store.count(WEDNESDAY, squat, 1))
        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 20.0)), store.read().valuesOn(WEDNESDAY))

        // A later day shows the last earlier value, 25, and a set there writes that.
        store.value(WEDNESDAY, "goblet-squat", "weight", 25.0)
        assertEquals(1, store.count(THURSDAY, squat, 1))
        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 25.0)), store.read().valuesOn(THURSDAY))
    }

    @Test
    fun happy_marking_a_check_done_writes_its_shown_values_and_carry_false_fields_are_not_written() {
        val store = store()
        store.value(WEDNESDAY, "walk-10", "speed", 3.5)
        store.value(WEDNESDAY, "walk-10", "heart-rate", 120.0)

        assertEquals(1, store.count(THURSDAY, walk, 1))

        // Speed carries from yesterday, incline falls back to its start; heart rate never carries.
        assertEquals(
            mapOf("walk-10" to mapOf("speed" to 3.5, "incline" to 0.0)),
            store.read().valuesOn(THURSDAY),
        )
    }

    @Test
    fun edge_a_set_that_is_taken_back_or_a_day_that_has_the_value_writes_nothing_more() {
        val store = store()
        store.count(WEDNESDAY, squat, 2)
        store.value(WEDNESDAY, "goblet-squat", "weight", 30.0)

        // Going down never writes, and going up keeps the value the day has.
        store.count(WEDNESDAY, squat, 1)
        store.count(WEDNESDAY, squat, 3)

        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 30.0)), store.read().valuesOn(WEDNESDAY))
    }

    @Test
    fun edge_a_field_with_no_start_and_no_history_writes_nothing_and_the_count_still_changes() {
        val store = store()

        assertEquals(1, store.count(WEDNESDAY, walk, 1))

        val stored = store.read()
        assertNull("heart rate has no start", stored.valuesOn(WEDNESDAY)["walk-10"]?.get("heart-rate"))
        assertEquals(mapOf("walk-10" to 1), stored.counts(PLAN, WEDNESDAY))
    }

    @Test
    fun happy_the_last_earlier_value_is_the_most_recent_date_before_not_the_latest_stored() {
        val store = store()
        store.value(WEDNESDAY.minusDays(5), "goblet-squat", "weight", 10.0)
        store.value(WEDNESDAY.minusDays(2), "goblet-squat", "weight", 15.0)
        store.value(WEDNESDAY, "goblet-squat", "weight", 20.0)
        store.value(WEDNESDAY.plusDays(3), "goblet-squat", "weight", 99.0)

        val history = store.read().history(PLAN)

        assertEquals(DatedValue(WEDNESDAY.minusDays(2), 15.0), history.lastBefore(WEDNESDAY, "goblet-squat", "weight"))
        assertEquals(
            DatedValue(WEDNESDAY.minusDays(5), 10.0),
            history.lastBefore(WEDNESDAY.minusDays(2), "goblet-squat", "weight"),
        )
        assertNull(history.lastBefore(WEDNESDAY.minusDays(5), "goblet-squat", "weight"))
        assertNull("another field", history.lastBefore(WEDNESDAY, "goblet-squat", "reps"))
        assertNull("another item", history.lastBefore(WEDNESDAY, "walk-10", "weight"))
    }

    @Test
    fun happy_values_of_another_plan_are_never_the_history_of_this_one() {
        val store = store()
        blocking { store.setValue("other-plan", WEDNESDAY, "goblet-squat", "weight", 99.0) }
        store.value(WEDNESDAY.minusDays(1), "goblet-squat", "weight", 10.0)

        val stored = store.read()

        assertEquals(
            DatedValue(WEDNESDAY.minusDays(1), 10.0),
            stored.history(PLAN).lastBefore(WEDNESDAY, "goblet-squat", "weight"),
        )
        assertNull(stored.history("other-plan").lastBefore(WEDNESDAY, "goblet-squat", "weight"))
        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 99.0)), stored.history("other-plan").storedOn(WEDNESDAY))
        assertNull(stored.history("unknown-plan").lastBefore(WEDNESDAY, "goblet-squat", "weight"))
    }

    @Test
    fun edge_a_file_written_by_the_last_release_reads_as_it_is_and_its_counts_are_untouched() {
        // Version 0.4.0 carried a day's values through as read; a count-only file has none.
        val text = """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{"goblet-squat":2,"walk-10":1}}}}}"""
        plant(text)
        val store = store()

        val stored = store.read()

        assertEquals(mapOf("goblet-squat" to 2, "walk-10" to 1), stored.counts(PLAN, WEDNESDAY))
        assertEquals(emptyMap<String, Map<String, Double>>(), stored.valuesOn(WEDNESDAY))
        assertFalse(resets.pending.value)
        // A write of a count by this version leaves the shape the same.
        store.count(WEDNESDAY, plan.item("plank"), 1)
        val day = """{"items":{"goblet-squat":2,"walk-10":1,"plank":1}}"""
        assertEquals("""{"version":1,"plans":{"sample-week":{"2026-12-16":$day}}}""", file.readText())
    }

    @Test
    fun edge_values_the_last_release_carried_through_are_read_in_the_spec_shape() {
        plant(fileWith("""{"goblet-squat":{"weight":22.5,"reps":8}}"""))

        val stored = store().read()

        assertEquals(mapOf("goblet-squat" to mapOf("weight" to 22.5, "reps" to 8.0)), stored.valuesOn(WEDNESDAY))
        assertEquals(mapOf("goblet-squat" to 1), stored.counts(PLAN, WEDNESDAY))
    }

    @Test
    fun raging_values_of_the_wrong_shape_are_dropped_one_entry_at_a_time_and_nothing_is_reset() {
        val values =
            """{"goblet-squat":{"weight":22.5,"bad":"7","neg":-1,"big":100001,"flag":true,"nothing":null,""" +
                """"obj":{"x":1},"arr":[2],"Bad Key":3,"":4},""" +
                """"walk-10":"text","one-arm-row":[1,2],"glute-bridge":5,"plank":null,"Not An Id":{"weight":1},""" +
                """"cat-cow":{},"hip-flexor-stretch":{"speed":3}}"""
        plant(fileWith(values))

        val stored = store().read()

        assertEquals(
            mapOf(
                "goblet-squat" to mapOf("weight" to 22.5),
                "hip-flexor-stretch" to mapOf("speed" to 3.0),
            ),
            stored.valuesOn(WEDNESDAY),
        )
        assertEquals("the counts are untouched", mapOf("goblet-squat" to 1), stored.counts(PLAN, WEDNESDAY))
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_values_that_is_not_an_object_is_dropped_and_the_day_keeps_its_counts() {
        for (values in listOf("[]", "5", "\"x\"", "null", "true", "[{\"goblet-squat\":{\"weight\":1}}]")) {
            plant(fileWith(values))
            val stored = store().read()
            scopes.end()

            assertEquals(values, emptyMap<String, Map<String, Double>>(), stored.valuesOn(WEDNESDAY))
            assertEquals(values, mapOf("goblet-squat" to 1), stored.counts(PLAN, WEDNESDAY))
            assertFalse(values, resets.pending.value)
        }
    }

    @Test
    fun raging_numbers_that_are_not_finite_or_not_numbers_are_dropped_and_the_others_are_kept() {
        val numbers =
            listOf(
                "NaN" to null,
                "Infinity" to null,
                "-Infinity" to null,
                "+5" to null,
                "01" to null,
                ".5" to null,
                "0x10" to null,
                "1e400" to null,
                "-0.001" to null,
                "100000.01" to null,
                "100000.004" to null,
                "1" + "0".repeat(StoreFiles.MAX_NUMBER_CHARS) to null,
                "100000" to 100000.0,
                "99999.999" to 100000.0,
                "0" to 0.0,
                "-0" to 0.0,
                "1e2" to 100.0,
                "2.5E1" to 25.0,
                "0.004" to 0.0,
                "1e-400" to 0.0,
            )
        // One item for each number: an item keeps at most four fields.
        val members = numbers.mapIndexed { index, (text, _) -> "\"k$index\":{\"v\":$text}" }.joinToString(",")
        plant(fileWith("{$members}"))

        val kept = store().read().valuesOn(WEDNESDAY).mapValues { it.value.getValue("v") }

        val expected = numbers.mapIndexedNotNull { index, (_, value) -> value?.let { "k$index" to it } }.toMap()
        assertEquals(expected, kept)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_number_with_a_huge_exponent_is_dropped_or_read_as_zero_without_a_reset() {
        // 1000e2147483647 overflowed BigDecimal in Phase 6 and ended every start; a value must not.
        plant(
            fileWith(
                """{"goblet-squat":{"a":$HUGE,"b":-$HUGE,"c":1000e-2147483647,"d":-1000e-2147483647,""" +
                    """"e":0e2147483647},"walk-10":{"f":5,"g":1e999999,"h":1e-999999,"i":1e9999999,""" +
                    """"j":0.0000e-9999999}}""",
            ),
        )

        val kept = store().read().valuesOn(WEDNESDAY)

        val expected =
            mapOf(
                "goblet-squat" to mapOf("c" to 0.0, "e" to 0.0),
                "walk-10" to mapOf("f" to 5.0, "h" to 0.0, "j" to 0.0),
            )
        assertEquals(expected, kept)
        assertFalse("nothing is reset", resets.pending.value)
    }

    @Test
    fun raging_a_hostile_values_object_neither_holds_the_start_nor_reaches_the_screen_as_text() {
        // Fifty characters of text where every number belongs, in a large object.
        val hostile = (0 until 5_000).joinToString(",") { "\"item-$it\":{\"w\":\"${"x".repeat(50)}\"}" }
        plant(fileWith("{$hostile}"))

        val started = System.nanoTime()
        val stored = store().read()
        val millis = (System.nanoTime() - started) / NANOS_PER_MILLI

        assertEquals(emptyMap<String, Map<String, Double>>(), stored.valuesOn(WEDNESDAY))
        assertTrue("read in $millis ms", millis < TIMEOUT_MS)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_day_with_far_more_items_than_a_plan_can_have_is_read_up_to_the_limit_and_the_rest_dropped() {
        // 80000 items with one field each: two values for each, inside the value bound. Without the
        // limit of 200 items a day, the start waited on all of them (about a minute on the emulator).
        val items = (0 until HOSTILE_ITEMS).joinToString(",") { "\"${idOf(it)}\":{\"w\":1}" }
        plant(fileWith("{$items}", items = "{}"))
        assertTrue(file.length() < StoreFiles.MAX_BYTES)

        val stored = store().read()

        val kept = stored.valuesOn(WEDNESDAY)
        assertEquals(TrackedValues.MAX_ITEMS_PER_DAY, kept.size)
        assertEquals("the first ones, in file order", (0 until kept.size).map(::idOf), kept.keys.toList())
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_an_item_with_more_fields_than_a_plan_allows_keeps_the_first_ones() {
        val fields = (0 until 20).joinToString(",") { "\"f$it\":$it" }
        plant(fileWith("""{"goblet-squat":{$fields}}"""))

        val kept = store().read().valuesOn(WEDNESDAY).getValue("goblet-squat")

        assertEquals(mapOf("f0" to 0.0, "f1" to 1.0, "f2" to 2.0, "f3" to 3.0), kept)
    }

    @Test
    fun sad_a_day_that_is_full_takes_no_value_of_another_item_and_still_takes_one_of_its_items() {
        val items = (0 until TrackedValues.MAX_ITEMS_PER_DAY).joinToString(",") { "\"${idOf(it)}\":{\"w\":1}" }
        plant(fileWith("{$items}"))
        val store = store()

        // The store says which write it kept, so the screen can say that a value was not saved.
        assertFalse("a 201st item's value is not kept", store.value(WEDNESDAY, "goblet-squat", "weight", 25.0))
        assertTrue(store.value(WEDNESDAY, idOf(0), "w", 2.0))

        val kept = store.read().valuesOn(WEDNESDAY)
        assertEquals(TrackedValues.MAX_ITEMS_PER_DAY, kept.size)
        assertNull(kept["goblet-squat"])
        assertEquals(2.0, kept.getValue(idOf(0)).getValue("w"), 0.0)
    }

    @Test
    fun sad_an_item_that_is_full_takes_no_fifth_field_and_says_so_and_still_takes_one_of_its_fields() {
        plant(fileWith("""{"goblet-squat":{"a":1,"b":2,"c":3,"d":4}}"""))
        val store = store()

        assertFalse("a fifth field is not kept", store.value(WEDNESDAY, "goblet-squat", "weight", 25.0))
        assertTrue(store.value(WEDNESDAY, "goblet-squat", "a", 7.5))
        assertTrue("a removal is kept", store.value(WEDNESDAY, "goblet-squat", "b", null))
        assertFalse("a refused value is not kept", store.value(WEDNESDAY, "goblet-squat", "c", -1.0))

        assertEquals(
            mapOf("a" to 7.5, "c" to 3.0, "d" to 4.0),
            store.read().valuesOn(WEDNESDAY).getValue("goblet-squat"),
        )
    }

    @Test
    fun edge_the_densest_values_file_at_the_value_bound_is_read() {
        // 620 days of the most items a day keeps, each with a field, and filler counts that make
        // the file hold exactly the most values.
        plant(ValuesFiles.atTheValueBound())
        assertTrue(file.length() < StoreFiles.MAX_BYTES)

        val stored = store().read()

        assertEquals(ValuesFiles.DAYS_AT_THE_VALUE_BOUND, stored.records(PLAN).size)
        assertEquals(TrackedValues.MAX_ITEMS_PER_DAY, stored.valuesOn(ValuesFiles.dateOf(0)).size)
        assertEquals(ValuesFiles.FILLERS_AT_THE_VALUE_BOUND, stored.counts(PLAN, ValuesFiles.dateOf(0)).size)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_values_file_past_the_value_bound_is_reset_without_being_built() {
        plant(ValuesFiles.text(days = ValuesFiles.DAYS_AT_THE_VALUE_BOUND + 1))
        assertTrue(file.length() < StoreFiles.MAX_BYTES)

        val store = store()

        assertEquals(StoredProgress(), store.read())
        assertTrue("the user is told", resets.pending.value)
        store.value(WEDNESDAY, "goblet-squat", "weight", 1.0)
    }

    @Test
    fun sad_a_value_write_that_would_take_the_file_past_the_value_bound_fails_and_keeps_the_stored_state() {
        plant(ValuesFiles.atTheValueBound())
        val store = store()
        val before = store.read()

        val failure = runCatching { store.value(WEDNESDAY, "walk-10", "speed", 3.0) }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(before, store.read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun sad_a_value_write_that_would_take_the_file_past_the_size_limit_fails_and_keeps_the_stored_state() {
        // A valid file of 204 days of the most items, with forty-character ids, and filler counts
        // that leave under 25 bytes to the limit; far fewer values than the bound, so only the size is in question.
        val base = ValuesFiles.text(SIZE_TEST_DAYS, idChars = MAX_ID).length
        val fillers = mutableListOf<String>()
        var length = base
        while (length + FILLER_BYTES <= StoreFiles.MAX_BYTES - 3) {
            fillers += ValuesFiles.idOf(fillers.size, MAX_ID)
            length += FILLER_BYTES
        }
        // A comma, two quotes, and ":1" are five bytes besides the id.
        val last = StoreFiles.MAX_BYTES - 3 - length - 5
        if (last >= 1) fillers += "b".repeat(last)
        val text = ValuesFiles.text(SIZE_TEST_DAYS, idChars = MAX_ID, fillers = fillers)
        assertTrue("${text.length}", text.length in StoreFiles.MAX_BYTES - FILLER_BYTES..StoreFiles.MAX_BYTES)
        plant(text)
        val store = store()
        val before = store.read()

        val failure = runCatching { store.value(WEDNESDAY, "walk-10", "speed", 3.5) }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(before, store.read())
        assertEquals(text, file.readText())
        assertFalse(resets.pending.value)
    }

    @Test
    fun corner_a_set_and_the_value_it_writes_are_one_transaction_and_a_failed_write_changes_neither() {
        // The file holds exactly the most values: the set and the value it writes do not fit.
        plant(ValuesFiles.atTheValueBound())
        val store = store()
        val before = store.read()

        val failure = runCatching { store.count(WEDNESDAY, squat, 1) }.exceptionOrNull()

        val stored = store.read()
        assertTrue("$failure", failure is IOException)
        assertEquals(emptyMap<String, Int>(), stored.counts(PLAN, WEDNESDAY))
        assertNull(stored.valuesOn(WEDNESDAY)["goblet-squat"])
        assertEquals(before, stored)
    }

    /**
     * A dispatcher over [Dispatchers.IO] that, once [holdNext] is called, keeps the next task
     * dispatched from that thread and runs it after the one that follows it, or when [release] is
     * called: what a busy pool may do to two writes asked for one after the other.
     */
    private class Reordering : CoroutineDispatcher() {
        private var holdOn: Thread? = null
        private var held: Runnable? = null

        @Synchronized
        fun holdNext() {
            holdOn = Thread.currentThread()
        }

        @Synchronized
        fun release() {
            holdOn = null
            held?.let { Dispatchers.IO.dispatch(EmptyCoroutineContext, it) }
            held = null
        }

        @Synchronized
        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            val first = held
            when {
                first != null -> {
                    held = null
                    holdOn = null
                    Dispatchers.IO.dispatch(context) {
                        block.run()
                        first.run()
                    }
                }

                holdOn === Thread.currentThread() -> {
                    held = block
                }

                else -> {
                    Dispatchers.IO.dispatch(context, block)
                }
            }
        }
    }

    @Test
    fun corner_two_writes_asked_for_one_after_the_other_are_stored_in_that_order_whatever_the_pool_runs_first() {
        val reordering = Reordering()
        val store = DataStoreProgressStore.create(file, scopes.newScope(reordering), resets)
        store.read()

        for ((first, second) in listOf(null to 42.5, 30.0 to 32.5)) {
            reordering.holdNext()
            // Unconfined: each call runs until it suspends, as a keystroke's write on the main thread does.
            blocking {
                listOf(first, second)
                    .map { value ->
                        launch(
                            Dispatchers.Unconfined,
                        ) { store.setValue(PLAN, WEDNESDAY, "goblet-squat", "weight", value) }
                    }.also { reordering.release() }
                    .joinAll()
            }

            assertEquals(mapOf("weight" to second), store.read().valuesOn(WEDNESDAY)["goblet-squat"])
        }
    }

    /** A four-character id for [index], distinct for each index below 36 to the fourth. */
    private fun idOf(index: Int): String = ValuesFiles.idOf(index)

    private companion object {
        const val PLAN = "sample-week"
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        val THURSDAY: LocalDate = WEDNESDAY.plusDays(1)
        const val TIMEOUT_MS = 10_000L
        const val NANOS_PER_MILLI = 1_000_000L
        const val MAX_ID = 40
        const val HOSTILE_ITEMS = 80_000

        // 204 days of 200 items with forty-character ids come to about 2 MiB; one filler count is 45 bytes.
        const val SIZE_TEST_DAYS = 204
        const val FILLER_BYTES = MAX_ID + 5

        // A number with a ten-digit exponent, 15 characters, well under the number length limit.
        const val HUGE = "1000e2147483647"
    }
}
