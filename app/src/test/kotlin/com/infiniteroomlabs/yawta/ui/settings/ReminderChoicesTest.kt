package com.infiniteroomlabs.yawta.ui.settings

import com.infiniteroomlabs.yawta.alerts.FakeSettingsStore
import com.infiniteroomlabs.yawta.data.ReminderSettings
import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The reminder choices (spec F-13, section 7, K-22): the one-time question and the Settings switch and lead. */
class ReminderChoicesTest {
    private val settings = FakeSettingsStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    // Each turn on, with whether it was on the one-time question.
    private val turnedOn = mutableListOf<Boolean>()
    private val choices = ReminderChoices(settings, scope) { onQuestion -> turnedOn += onQuestion }

    // A plan whose week has no session: the minimal plan has none.
    private val noSession: Plan = PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.minimal()))

    @After
    fun stop() = scope.cancel()

    private val stored: ReminderSettings get() = settings.stored.value.reminders

    @Test
    fun happy_the_first_import_of_a_plan_with_a_session_asks_once_and_marks_it_asked_first() {
        choices.imported(PlanFixtures.samplePlan)

        assertTrue(choices.asking.value)
        assertTrue("marked before it shows", stored.promptShown)
        assertFalse("nothing is turned on by asking", stored.enabled)

        choices.answer(turnOn = false)
        choices.imported(PlanFixtures.samplePlan)
        assertFalse("never again", choices.asking.value)
    }

    @Test
    fun sad_a_plan_without_a_session_asks_nothing_and_a_later_one_with_a_session_still_asks() {
        choices.imported(noSession)
        assertFalse(choices.asking.value)
        assertFalse(stored.promptShown)

        choices.imported(PlanFixtures.samplePlan)
        assertTrue(choices.asking.value)
    }

    @Test
    fun corner_reminders_turned_on_before_the_first_import_leave_nothing_to_ask_then_or_later() {
        choices.setEnabled(true)

        choices.imported(PlanFixtures.samplePlan)
        assertFalse(choices.asking.value)
        assertTrue("the first import used the question up", stored.promptShown)

        choices.setEnabled(false)
        choices.imported(PlanFixtures.samplePlan)
        assertFalse("the user turned them off; that is an answer", choices.asking.value)
    }

    @Test
    fun corner_a_plan_without_a_session_imported_while_the_question_is_open_takes_it_back() {
        choices.imported(PlanFixtures.samplePlan)
        assertTrue(choices.asking.value)

        choices.imported(noSession)

        assertFalse("it would say that this plan has session times", choices.asking.value)
    }

    @Test
    fun sad_a_question_asked_before_or_an_unreadable_store_asks_nothing() {
        settings.stored.value = Settings(reminders = ReminderSettings(promptShown = true))
        choices.imported(PlanFixtures.samplePlan)
        assertFalse(choices.asking.value)

        settings.stored.value = Settings()
        settings.unreadable = true
        choices.imported(PlanFixtures.samplePlan)
        assertFalse("not knowing, it does not ask", choices.asking.value)
        assertFalse(stored.promptShown)
    }

    @Test
    fun sad_a_question_that_cannot_be_marked_as_asked_is_not_asked() {
        var tries = 0
        val full =
            object : SettingsStore by settings {
                override suspend fun setReminderPromptShown() {
                    tries++
                    throw IOException("disk full")
                }
            }
        val unmarked = ReminderChoices(full, scope)

        unmarked.imported(PlanFixtures.samplePlan)

        assertEquals("the mark comes first", 1, tries)
        assertFalse("else it would come back at every import", unmarked.asking.value)
    }

    @Test
    fun happy_turn_on_turns_reminders_on_and_asks_for_the_permission_not_now_changes_nothing() {
        choices.imported(PlanFixtures.samplePlan)
        choices.answer(turnOn = true)

        assertFalse(choices.asking.value)
        assertTrue(stored.enabled)
        assertEquals("asked for, as turned on on the question", listOf(true), turnedOn)

        // A second answer, with no question on screen, does nothing.
        settings.stored.value = Settings(reminders = ReminderSettings(promptShown = true))
        choices.answer(turnOn = true)
        assertFalse(stored.enabled)
        assertEquals(listOf(true), turnedOn)
    }

    @Test
    fun happy_the_switch_turns_reminders_on_or_off_and_only_on_asks_for_the_permission() {
        choices.setEnabled(true)
        assertTrue(stored.enabled)
        assertEquals("asked for, as turned on in Settings", listOf(false), turnedOn)

        choices.setEnabled(false)
        assertFalse(stored.enabled)
        assertEquals(listOf(false), turnedOn)
    }

    @Test
    fun raging_a_lead_outside_the_list_is_not_stored_and_one_inside_it_is() {
        for (lead in listOf(-15, 1, 20, 61, Int.MAX_VALUE)) choices.setLead(lead)
        assertNull(stored.leadMinutes)

        choices.setLead(45)
        assertEquals(45, stored.leadMinutes)
        choices.setLead(0)
        assertEquals(0, stored.leadMinutes)
    }
}
