package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.timer.StoredTimerFate
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** The timer store (spec section 6) against real DataStore files in a temporary directory. */
@RunWith(AndroidJUnit4::class)
class TimerStoreTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val file: File get() = File(folder.root, "datastore/timer.json")

    private val resets = StoreResets()

    private val rest = Timer("Rest", seconds = 60, endsAtMs = 4_567_890L, bootCount = 12)
    private val hold = Timer("Plank hold", seconds = 20, endsAtMs = 4_600_000L, bootCount = 12)

    private fun store(): DataStoreTimerStore = DataStoreTimerStore.create(file, scopes.newScope(), resets)

    private fun plant(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun <T> blocking(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T =
        runBlocking { withTimeout(TIMEOUT_MS, block) }

    private fun TimerStore.read(): Timer? = blocking { timer.first() }

    /** A timer file with [members] inside its `timer` object. */
    private fun timerFile(members: String): String = """{"version":1,"timer":{$members}}"""

    private fun valid(
        label: String = "\"Rest\"",
        seconds: String = "60",
        endsAt: String = "4567890",
        bootCount: String? = "12",
    ): String {
        val count = bootCount?.let { ""","bootCount":$it""" } ?: ""
        return timerFile(""""label":$label,"seconds":$seconds,"endsAtElapsedMs":$endsAt$count""")
    }

    @Test
    fun happy_a_saved_timer_is_read_back_by_a_second_store_as_the_process_dies() {
        val first = store()
        blocking { first.save(rest) }
        scopes.end()

        assertEquals(
            """{"version":1,"timer":{"label":"Rest","seconds":60,"endsAtElapsedMs":4567890,"bootCount":12}}""",
            file.readText(),
        )
        assertEquals(rest, store().read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_no_file_is_no_timer() {
        assertNull(store().read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_a_new_timer_replaces_the_stored_one_and_clear_removes_it() {
        val store = store()

        blocking { store.save(rest) }
        blocking { store.save(hold) }
        assertEquals(hold, store.read())
        blocking { store.clear() }

        assertNull(store.read())
        scopes.end()
        assertEquals("""{"version":1}""", file.readText())
    }

    @Test
    fun corner_clearing_one_timer_leaves_a_timer_that_replaced_it() {
        val store = store()
        blocking { store.save(rest) }
        blocking { store.save(hold) }

        // The end alarm of the first timer arrives after the second started.
        blocking { store.clear(only = rest) }

        assertEquals(hold, store.read())
        blocking { store.clear(only = hold) }
        assertNull(store.read())
    }

    @Test
    fun edge_a_timer_without_a_boot_count_has_none_in_the_file() {
        val store = store()
        val unknown = rest.copy(bootCount = null)

        blocking { store.save(unknown) }
        scopes.end()

        assertEquals(
            """{"version":1,"timer":{"label":"Rest","seconds":60,"endsAtElapsedMs":4567890}}""",
            file.readText(),
        )
        assertEquals(unknown, store().read())
    }

    @Test
    fun edge_the_longest_label_a_plan_may_hold_and_its_direction_controls_are_read_as_written() {
        // 80 code points, two of them outside the basic plane (two chars each), and a right-to-left
        // override, which a plan may hold: every place that shows a label isolates it.
        val label = "${Char(RIGHT_TO_LEFT_OVERRIDE)}" + "a".repeat(77) + String(Character.toChars(EMOJI)).repeat(2)
        val store = store()

        blocking { store.save(rest.copy(label = label)) }
        scopes.end()

        assertEquals(80, label.codePointCount(0, label.length))
        assertEquals(label, store().read()?.label)
    }

    @Test
    fun raging_a_timer_the_app_could_not_have_started_is_dropped_without_a_reset() {
        val hostile =
            listOf(
                valid(label = "\"\""),
                valid(label = "\"${"a".repeat(81)}\""),
                valid(label = "\"${"a".repeat(LONG_LABEL)}\""),
                valid(label = "\"Rest\\u0007\""),
                valid(label = "\"Rest\\u000aSecond line\""),
                valid(label = "\"Rest\\u2028\""),
                valid(label = "\"\\ud800\""),
                valid(label = "60"),
                valid(label = "null"),
                timerFile(""""seconds":60,"endsAtElapsedMs":4567890,"bootCount":12"""),
                valid(seconds = "0"),
                valid(seconds = "-5"),
                valid(seconds = "3601"),
                valid(seconds = "2147483647"),
                valid(seconds = HUGE),
                valid(seconds = "-$HUGE"),
                valid(seconds = "2.5"),
                valid(seconds = "\"60\""),
                valid(seconds = "1000e-2147483647"),
                valid(seconds = "6e1"),
                valid(seconds = "60.0"),
                valid(seconds = "060"),
                valid(endsAt = "-1"),
                valid(endsAt = "59999"),
                valid(endsAt = "-$HUGE"),
                valid(endsAt = "4567890.5"),
                valid(endsAt = HUGE),
                valid(endsAt = "1e7"),
                valid(endsAt = "9223372036854775808"),
                valid(endsAt = "\"4567890\""),
                valid(endsAt = "true"),
                valid(bootCount = "-1"),
                valid(bootCount = "2147483648"),
                valid(bootCount = "\"12\""),
                valid(bootCount = "1.5"),
                valid(bootCount = HUGE),
            )
        for (text in hostile) {
            plant(text)

            assertNull(text.take(PREVIEW), store().read())
            assertFalse(text.take(PREVIEW), resets.pending.value)
            scopes.end()
        }
    }

    @Test
    fun raging_an_end_far_in_the_future_is_read_and_the_start_rules_discard_it() {
        plant(valid(endsAt = Long.MAX_VALUE.toString()))

        val stored = store().read()

        assertEquals(Long.MAX_VALUE, stored?.endsAtMs)
        assertEquals(StoredTimerFate.EarlierBoot, TimerRules.onStart(stored, nowMs = 5_000_000L, bootCount = 12))
    }

    @Test
    fun edge_a_null_timer_or_a_null_boot_count_is_none() {
        plant("""{"version":1,"timer":null}""")
        assertNull(store().read())
        scopes.end()

        plant(valid(bootCount = "null"))
        assertEquals(rest.copy(bootCount = null), store().read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun sad_a_timer_member_of_another_kind_another_version_or_shape_resets_with_the_message() {
        val corrupt =
            listOf(
                """{"version":1,"timer":[]}""",
                """{"version":1,"timer":"Rest"}""",
                """{"version":1,"timer":60}""",
                """{"version":2,"timer":null}""",
                """{"version":$HUGE}""",
                "[]",
                "",
            )
        for (text in corrupt) {
            plant(text)
            resets.shown()

            assertNull(text, store().read())
            assertTrue(text, resets.pending.value)
            scopes.end()
        }
    }

    @Test
    fun raging_a_timer_file_replaced_with_random_bytes_resets_and_a_new_timer_is_kept() {
        file.parentFile?.mkdirs()
        file.writeBytes(Random(SEED).nextBytes(RANDOM_BYTES))
        val store = store()

        assertNull(store.read())
        assertTrue(resets.pending.value)
        blocking { store.save(rest) }
        assertEquals(rest, store.read())
    }

    @Test
    fun sad_after_a_read_error_that_goes_away_a_collector_follows_the_timer_again() {
        // A directory where the file belongs: the read and the write are I/O errors, not corruption.
        file.mkdirs()
        val store = store()
        val seen = CopyOnWriteArrayList<Timer?>()
        scopes.all.first().launch { store.timer.collect { seen += it } }
        blocking { while (seen.isEmpty()) delay(POLL_MS) }
        assertNull(seen.first())
        val failure = runCatching { blocking { store.save(rest) } }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
        assertFalse(resets.pending.value)
        assertTrue(file.delete())

        blocking { store.save(rest) }

        blocking { while (seen.last() == null) delay(POLL_MS) }
        assertEquals(rest, seen.last())
    }

    @Test
    fun corner_a_save_and_a_clear_asked_for_one_after_the_other_are_stored_in_that_order() {
        val reordering = Reordering()
        val store = DataStoreTimerStore.create(file, scopes.newScope(reordering), resets)
        store.read()

        reordering.holdNext()
        // Unconfined: each call runs until it suspends, as a tap's start and stop on the main thread do.
        blocking {
            listOf(
                launch(Dispatchers.Unconfined) { store.save(rest) },
                launch(Dispatchers.Unconfined) { store.clear() },
            ).also { reordering.release() }
                .joinAll()
        }

        assertNull("the stop asked for last wins", store.read())
    }

    @Test
    fun raging_a_timer_file_larger_than_the_app_could_have_written_resets_and_is_not_parsed() {
        // A valid timer beside a member this version does not know, 5000 bytes in all.
        val start = valid().dropLast(1) + ""","x":""""
        val text = start + "a".repeat(LARGE_FILE - start.length - 2) + "\"}"
        assertEquals(LARGE_FILE, text.length)
        plant(text)

        assertNull(store().read())
        assertTrue(resets.pending.value)
    }

    @Test
    fun edge_the_longest_label_with_every_character_escaped_is_read() {
        val escaped = "\\ud83d\\ude00".repeat(80)
        plant(valid(label = "\"$escaped\"", endsAt = Long.MAX_VALUE.toString(), bootCount = Int.MAX_VALUE.toString()))

        assertEquals(String(Character.toChars(EMOJI)).repeat(80), store().read()?.label)
        assertFalse(resets.pending.value)
    }

    private companion object {
        const val LARGE_FILE = 5_000
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
        const val SEED = 20261215
        const val RANDOM_BYTES = 4096
        const val PREVIEW = 80
        const val LONG_LABEL = 1_000
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
        const val EMOJI = 0x1F600

        // A number with a ten-digit exponent, 15 characters, well under the number length limit.
        const val HUGE = "1000e2147483647"
    }
}
