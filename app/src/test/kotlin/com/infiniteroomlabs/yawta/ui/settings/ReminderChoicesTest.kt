package com.infiniteroomlabs.yawta.ui.settings

import com.infiniteroomlabs.yawta.alerts.FakeSettingsStore
import com.infiniteroomlabs.yawta.data.ReminderSettings
import com.infiniteroomlabs.yawta.data.Settings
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

/** The reminder choices (spec F-13, section 7, K-22): the one-time question and the Settings switch and lead. */
class ReminderChoicesTest {
    private val settings = FakeSettingsStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var permissionAsks = 0
    private val choices = ReminderChoices(settings, scope) { permissionAsks++ }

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
    fun happy_turn_on_turns_reminders_on_and_asks_for_the_permission_not_now_changes_nothing() {
        choices.imported(PlanFixtures.samplePlan)
        choices.answer(turnOn = true)

        assertFalse(choices.asking.value)
        assertTrue(stored.enabled)
        assertEquals(1, permissionAsks)

        // A second answer, with no question on screen, does nothing.
        settings.stored.value = Settings(reminders = ReminderSettings(promptShown = true))
        choices.answer(turnOn = true)
        assertFalse(stored.enabled)
        assertEquals(1, permissionAsks)
    }

    @Test
    fun happy_the_switch_turns_reminders_on_or_off_and_only_on_asks_for_the_permission() {
        choices.setEnabled(true)
        assertTrue(stored.enabled)
        assertEquals(1, permissionAsks)

        choices.setEnabled(false)
        assertFalse(stored.enabled)
        assertEquals(1, permissionAsks)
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
