package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** The settings store (spec section 6, F-11) against real DataStore files in a temporary directory. */
@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val file: File get() = File(folder.root, "datastore/settings.json")

    private val resets = StoreResets()

    private fun store(): DataStoreSettingsStore = DataStoreSettingsStore.create(file, scopes.newScope(), resets)

    private fun endScopes() = scopes.end()

    private fun plant(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun SettingsStore.read(): Settings = runBlocking { withTimeout(TIMEOUT_MS) { settings.first() } }

    private fun SettingsStore.choose(
        planId: String,
        value: Int,
    ) = runBlocking { withTimeout(TIMEOUT_MS) { setSetsChoice(planId, value) } }

    @Test
    fun happy_the_sets_choice_is_stored_per_plan_id_and_read_back_by_a_second_store() {
        val first = store()
        first.choose("sample-week", 2)
        first.choose("other-plan", 5)
        endScopes()

        assertEquals("""{"version":1,"setsChoice":{"sample-week":2,"other-plan":5}}""", file.readText())
        assertEquals(mapOf("sample-week" to 2, "other-plan" to 5), store().read().setsChoice)
    }

    @Test
    fun happy_the_timer_sound_is_off_by_default_and_stored_inside_the_same_file_when_turned_on() {
        val first = store()
        assertFalse(first.read().timerSound)
        first.choose("sample-week", 2)
        runBlocking { withTimeout(TIMEOUT_MS) { first.setTimerSound(true) } }
        endScopes()

        assertEquals("""{"version":1,"setsChoice":{"sample-week":2},"timerSound":true}""", file.readText())
        val second = store()
        assertEquals(Settings(mapOf("sample-week" to 2), timerSound = true), second.read())
        runBlocking { withTimeout(TIMEOUT_MS) { second.setTimerSound(false) } }
        endScopes()
        assertEquals("""{"version":1,"setsChoice":{"sample-week":2}}""", file.readText())
    }

    @Test
    fun edge_a_file_of_the_last_release_reads_as_it_is_and_a_write_keeps_its_shape() {
        // What v0.5.0 writes: no timer sound member.
        plant("""{"version":1,"setsChoice":{"sample-week":2}}""")
        val store = store()

        assertEquals(Settings(mapOf("sample-week" to 2)), store.read())
        store.choose("other-plan", 3)
        endScopes()

        assertFalse(resets.pending.value)
        assertEquals("""{"version":1,"setsChoice":{"sample-week":2,"other-plan":3}}""", file.readText())
    }

    @Test
    fun raging_a_timer_sound_that_is_not_the_literal_true_is_off_and_nothing_is_reset() {
        for (value in listOf("\"true\"", "1", "null", "{}", "[true]", "false", "True")) {
            plant("""{"version":1,"timerSound":$value}""")

            assertFalse(value, store().read().timerSound)
            assertFalse(value, resets.pending.value)
            endScopes()
        }
        plant("""{"version":1,"timerSound":true}""")
        assertTrue(store().read().timerSound)
    }

    @Test
    fun corner_two_sound_switches_flipped_one_after_the_other_are_stored_in_that_order() {
        val reordering = Reordering()
        val store = DataStoreSettingsStore.create(file, scopes.newScope(reordering), resets)
        store.read()

        reordering.holdNext()
        runBlocking {
            withTimeout(TIMEOUT_MS) {
                listOf(true, false)
                    .map { on -> launch(Dispatchers.Unconfined) { store.setTimerSound(on) } }
                    .also { reordering.release() }
                    .joinAll()
            }
        }

        assertFalse("the switch flipped last wins", store.read().timerSound)
    }

    @Test
    fun corner_two_sets_choices_made_one_after_the_other_are_stored_in_that_order() {
        val reordering = Reordering()
        val store = DataStoreSettingsStore.create(file, scopes.newScope(reordering), resets)
        store.read()

        reordering.holdNext()
        runBlocking {
            withTimeout(TIMEOUT_MS) {
                listOf(2, 3)
                    .map { sets -> launch(Dispatchers.Unconfined) { store.setSetsChoice("sample-week", sets) } }
                    .also { reordering.release() }
                    .joinAll()
            }
        }

        assertEquals("the choice made last wins", mapOf("sample-week" to 3), store.read().setsChoice)
    }

    @Test
    fun happy_no_file_is_the_defaults() {
        assertEquals(Settings(), store().read())
        assertFalse(resets.pending.value)
    }

    @Test
    fun sad_a_choice_no_plan_offers_is_not_stored() {
        val store = store()

        store.choose("sample-week", 0)
        store.choose("sample-week", 11)

        assertEquals(Settings(), store.read())
    }

    @Test
    fun raging_stored_choices_outside_one_to_ten_or_not_whole_numbers_are_dropped() {
        plant(
            """{"version":1,"setsChoice":{"a":-5,"b":2147483647,"c":"3","d":2.5,"e":3,"f":1e1,"Bad Id":2},""" +
                """"remindersEnabled":true,"leadMinutes":15}""",
        )

        assertEquals(mapOf("e" to 3, "f" to 10), store().read().setsChoice)
        assertFalse("members of later versions are read past", resets.pending.value)
    }

    @Test
    fun raging_a_version_with_a_huge_exponent_resets_the_settings_with_the_message() {
        // 27 bytes that crashed every start: BigDecimal overflowed stripping the zeros of the version.
        plant("""{"version":$HUGE}""")
        assertEquals(27, file.length())

        val store = store()

        assertEquals(Settings(), store.read())
        assertTrue("the user is told", resets.pending.value)
        store.choose("sample-week", 2)
        assertEquals(mapOf("sample-week" to 2), store.read().setsChoice)
    }

    @Test
    fun raging_a_sets_choice_with_a_huge_exponent_is_dropped_alone_and_nothing_is_reset() {
        plant("""{"version":1,"setsChoice":{"a":$HUGE,"b":3,"c":-$HUGE,"d":1000e-2147483647}}""")

        assertEquals(mapOf("b" to 3), store().read().setsChoice)
        assertFalse("nothing is reset", resets.pending.value)
    }

    @Test
    fun sad_after_a_read_error_that_goes_away_a_collector_follows_the_settings_again() {
        // A directory where the file belongs: the read and the write are I/O errors, not corruption.
        file.mkdirs()
        val store = store()
        val seen = CopyOnWriteArrayList<Settings>()
        scopes.all.first().launch { store.settings.collect { seen += it } }
        runBlocking { withTimeout(TIMEOUT_MS) { while (seen.isEmpty()) delay(POLL_MS) } }
        assertEquals(Settings(), seen.first())
        val failure = runCatching { store.choose("sample-week", 2) }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
        assertFalse(resets.pending.value)
        assertTrue(file.delete())

        store.choose("sample-week", 2)

        runBlocking { withTimeout(TIMEOUT_MS) { while (seen.last().setsChoice.isEmpty()) delay(POLL_MS) } }
        assertEquals(mapOf("sample-week" to 2), seen.last().setsChoice)
    }

    @Test
    fun raging_a_settings_file_replaced_with_random_bytes_resets_to_the_defaults() {
        file.parentFile?.mkdirs()
        file.writeBytes(Random(SEED).nextBytes(RANDOM_BYTES))

        val store = store()

        assertEquals(Settings(), store.read())
        assertTrue(resets.pending.value)
        store.choose("sample-week", 2)
        assertEquals(mapOf("sample-week" to 2), store.read().setsChoice)
    }

    @Test
    fun sad_another_version_or_shape_resets_to_the_defaults() {
        for (text in listOf("""{"version":2,"setsChoice":{}}""", """{"version":1,"setsChoice":[]}""", "[]")) {
            plant(text)
            resets.shown()

            assertEquals(text, Settings(), store().read())
            assertTrue(text, resets.pending.value)
            endScopes()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
        const val SEED = 20261216
        const val RANDOM_BYTES = 4096

        // A number with a ten-digit exponent, 15 characters, well under the number length limit.
        const val HUGE = "1000e2147483647"
    }
}
