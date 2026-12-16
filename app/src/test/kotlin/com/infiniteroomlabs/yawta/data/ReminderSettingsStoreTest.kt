package com.infiniteroomlabs.yawta.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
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
import java.time.LocalTime

/**
 * The reminder settings in the settings store (spec section 6, F-13, K-22): members of the existing
 * file, against real DataStore files in a temporary directory.
 */
@RunWith(AndroidJUnit4::class)
class ReminderSettingsStoreTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val file: File get() = File(folder.root, "datastore/settings.json")

    private val resets = StoreResets()

    private fun store(): DataStoreSettingsStore = DataStoreSettingsStore.create(file, scopes.newScope(), resets)

    private fun plant(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun <T> await(block: suspend CoroutineScope.() -> T): T = runBlocking { withTimeout(TIMEOUT_MS, block) }

    private fun SettingsStore.read(): Settings = await { settings.first() }

    @Test
    fun happy_reminders_are_off_with_no_lead_chosen_and_no_question_shown_by_default() {
        val store = store()

        assertEquals(ReminderSettings(enabled = false, leadMinutes = null, promptShown = false), store.read().reminders)
        assertEquals(Settings(), await { store.current() })
        assertFalse(resets.pending.value)
    }

    @Test
    fun happy_the_reminder_settings_are_members_of_the_same_file_and_read_back_by_a_second_store() {
        val first = store()
        await { first.setSetsChoice("sample-week", 2) }
        await { first.setReminders(true) }
        await { first.setReminderLead(15) }
        await { first.setReminderPromptShown() }
        scopes.end()

        assertEquals(
            """{"version":1,"setsChoice":{"sample-week":2},"remindersEnabled":true,""" +
                """"reminderLeadMinutes":15,"reminderPromptShown":true}""",
            file.readText(),
        )
        val second = store()
        assertEquals(ReminderSettings(enabled = true, leadMinutes = 15, promptShown = true), second.read().reminders)
        await { second.setReminders(false) }
        scopes.end()
        assertEquals(
            "off is not written; the lead and the question stay",
            """{"version":1,"setsChoice":{"sample-week":2},"reminderLeadMinutes":15,"reminderPromptShown":true}""",
            file.readText(),
        )
    }

    @Test
    fun edge_a_file_of_v0_6_0_reads_as_it_is_and_is_written_back_the_same() {
        // What v0.6.0 writes, the timer sound on.
        val v060 = """{"version":1,"setsChoice":{"sample-week":2},"timerSound":true}"""
        plant(v060)
        val store = store()

        assertEquals(Settings(mapOf("sample-week" to 2), timerSound = true), store.read())
        await { store.setSetsChoice("sample-week", 2) }
        scopes.end()

        assertFalse(resets.pending.value)
        assertEquals(v060, file.readText())
    }

    @Test
    fun edge_every_lead_of_the_list_is_kept_zero_included() {
        val store = store()
        for (lead in listOf(0, 15, 30, 45, 60)) {
            await { store.setReminderLead(lead) }
            assertEquals(lead, store.read().reminders.leadMinutes)
        }
    }

    @Test
    fun sad_a_lead_outside_the_list_is_not_stored() {
        val store = store()
        await { store.setReminderLead(30) }

        for (lead in listOf(-15, 1, 14, 20, 61, 90, Int.MAX_VALUE, Int.MIN_VALUE)) await { store.setReminderLead(lead) }

        assertEquals(30, store.read().reminders.leadMinutes)
    }

    @Test
    fun raging_hostile_reminder_members_are_dropped_one_by_one_and_nothing_else_is_touched() {
        val leads =
            listOf(
                "\"15\"",
                "15.5",
                "20",
                "-15",
                "61",
                "1e300",
                "1000e2147483647",
                "-1000e2147483647",
                "1000e-2147483647",
                "true",
                "null",
                "{}",
                "[15]",
                "0x0f",
                "+15",
                "015",
            )
        for (lead in leads) {
            plant("""{"version":1,"setsChoice":{"a":3},"timerSound":true,"reminderLeadMinutes":$lead}""")

            val read = store().read()

            assertNull(lead, read.reminders.leadMinutes)
            assertEquals(lead, mapOf("a" to 3), read.setsChoice)
            assertTrue(lead, read.timerSound)
            assertFalse(lead, resets.pending.value)
            scopes.end()
        }
        // A whole number written as a decimal is the same number, as for a sets choice.
        plant("""{"version":1,"reminderLeadMinutes":15.0}""")
        assertEquals(15, store().read().reminders.leadMinutes)
    }

    @Test
    fun raging_a_settings_file_over_64_kib_is_reset_and_one_at_the_limit_is_read() {
        val head = """{"version":1,"remindersEnabled":true,"x":""""
        val limit = 64 * 1024
        plant(head + "a".repeat(limit - head.length - 2) + "\"}")
        assertEquals(limit.toLong(), file.length())
        assertTrue(store().read().reminders.enabled)
        assertFalse(resets.pending.value)
        scopes.end()

        plant(head + "a".repeat(limit + 1 - head.length - 2) + "\"}")
        assertEquals(limit + 1L, file.length())
        assertFalse(store().read().reminders.enabled)
        assertTrue(resets.pending.value)
    }

    @Test
    fun raging_a_thousand_choices_with_the_longest_ids_are_kept_and_a_write_past_the_limit_changes_nothing() {
        fun id(n: Int) = "p" + "$n".padStart(39, '0')
        val choices = (1..1000).joinToString(",") { """"${id(it)}":10""" }
        plant("""{"version":1,"setsChoice":{$choices}}""")
        val store = store()
        assertEquals(1000, store.read().setsChoice.size)

        var stored = 1000
        val failure =
            runCatching {
                while (stored < 3000) {
                    await { store.setSetsChoice(id(stored + 1), 10) }
                    stored++
                }
            }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals("the settings are as they were", stored, store.read().setsChoice.size)
        assertTrue("$stored", stored > 1300)
        scopes.end()
        assertEquals("the next start reads the file", stored, store().read().setsChoice.size)
        assertFalse(resets.pending.value)
    }

    @Test
    fun raging_a_switch_that_is_not_the_literal_true_is_off_and_nothing_is_reset() {
        for (value in listOf("\"true\"", "1", "null", "{}", "[true]", "false", "True")) {
            plant("""{"version":1,"remindersEnabled":$value,"reminderPromptShown":$value,"reminderLeadMinutes":45}""")

            val reminders = store().read().reminders

            assertFalse(value, reminders.enabled)
            assertFalse(value, reminders.promptShown)
            assertEquals(value, 45, reminders.leadMinutes)
            assertFalse(value, resets.pending.value)
            scopes.end()
        }
        plant("""{"version":1,"remindersEnabled":true,"reminderPromptShown":true}""")
        assertEquals(ReminderSettings(enabled = true, promptShown = true), store().read().reminders)
    }

    @Test
    fun happy_the_last_reminder_is_kept_in_the_same_file_and_turning_reminders_on_forgets_it() {
        val first = store()
        val last = ReminderId(LocalDate.of(2026, 12, 16), LocalTime.of(18, 0), "Lift \"A\"")
        await { first.setReminders(true) }
        await { first.setLastReminder(last) }
        await { first.setReminders(true) }
        scopes.end()

        assertEquals(
            """{"version":1,"setsChoice":{},"remindersEnabled":true,""" +
                """"lastReminder":{"date":"2026-12-16","start":"18:00","label":"Lift \"A\""}}""",
            file.readText(),
        )
        val second = store()
        assertEquals("on already: nothing changed", last, second.read().lastReminder)
        await { second.setReminders(false) }
        assertNull(second.read().lastReminder)
    }

    @Test
    fun raging_a_hostile_last_reminder_is_dropped_alone_and_nothing_is_reset() {
        val hostile =
            listOf(
                "null",
                "true",
                "[]",
                "{}",
                """{"date":"2026-12-16","start":"18:00"}""",
                """{"date":"2026-02-30","start":"18:00","label":"Lift"}""",
                """{"date":"2026-12-16","start":"25:00","label":"Lift"}""",
                """{"date":20261216,"start":"18:00","label":"Lift"}""",
                """{"date":"2026-12-16","start":"18:00","label":{"a":1}}""",
            )
        for (value in hostile) {
            plant("""{"version":1,"remindersEnabled":true,"lastReminder":$value}""")
            val read = store().read()

            assertNull(value, read.lastReminder)
            assertTrue(value, read.reminders.enabled)
            assertFalse(value, resets.pending.value)
            scopes.end()
        }
    }

    @Test
    fun corner_a_reset_in_a_process_nobody_saw_is_told_by_the_next_one_and_only_once() {
        val marker = File(folder.root, "datastore/reset")
        plant("{")
        val background = StoreResets(marker)
        await { DataStoreSettingsStore.create(file, scopes.newScope(), background).current() }
        assertTrue(background.pending.value)

        val next = StoreResets(marker)
        assertTrue("the process that did the reset is gone", next.pending.value)
        next.shown()

        assertFalse(StoreResets(marker).pending.value)
    }

    @Test
    fun corner_two_reminder_switches_flipped_one_after_the_other_are_stored_in_that_order() {
        val reordering = Reordering()
        val store = DataStoreSettingsStore.create(file, scopes.newScope(reordering), resets)
        store.read()

        reordering.holdNext()
        await {
            listOf(true, false)
                .map { on -> launch(Dispatchers.Unconfined) { store.setReminders(on) } }
                .also { reordering.release() }
                .joinAll()
        }

        assertFalse("the switch flipped last wins", store.read().reminders.enabled)
    }

    @Test
    fun sad_current_fails_on_a_read_error_where_the_flow_shows_the_defaults() {
        // A directory where the file belongs: an I/O error, not corruption.
        file.mkdirs()
        val store = store()

        val failure = runCatching { await { store.current() } }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(Settings(), store.read())
        assertFalse(resets.pending.value)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
