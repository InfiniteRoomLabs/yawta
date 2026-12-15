package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** The settings store (spec section 6, F-11) against real DataStore files in a temporary directory. */
@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    private val file: File get() = File(folder.root, "datastore/settings.json")

    private val resets = StoreResets()

    private fun store(): DataStoreSettingsStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DataStoreSettingsStore.create(file, scope, resets)
    }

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
        scopes.first().launch { store.settings.collect { seen += it } }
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
