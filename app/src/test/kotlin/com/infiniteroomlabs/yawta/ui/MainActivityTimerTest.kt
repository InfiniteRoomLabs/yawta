package com.infiniteroomlabs.yawta.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.alerts.SystemTimerNotices
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.timer.TIMER_BAR_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.TimeZone

/**
 * The timers in the running app on Robolectric, with the app's own container: the Start buttons,
 * the rest after a set, the bar, the notification permission asked in context (spec section 7),
 * and the countdown notification while the activity is stopped.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTimerTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val container get() = (compose.activity.application as YawtaApplication).container

    private val notifications get() = shadowOf(compose.activity.getSystemService(NotificationManager::class.java))

    private val zone: TimeZone = TimeZone.getDefault()

    @After
    fun restoreTheZone() = TimeZone.setDefault(zone)

    private fun waitFor(
        what: String,
        condition: () -> Boolean,
    ) = compose.waitUntil(what, TIMEOUT_MS) { condition() }

    /**
     * Shows Monday, a training day with the mobility block and its timers, whatever today is. The week
     * strip scrolls sideways on this screen and brings the selected day into view, so on a Sunday
     * Monday starts outside it, where a click reaches nothing: it is scrolled to first.
     */
    private fun showMonday() {
        waitFor("the plan") { compose.onAllNodesWithText("Sample Week").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasContentDescription("Monday", substring = true)).performScrollTo().performClick()
    }

    private fun startThePlank() {
        showMonday()
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText("Start 20 seconds"))
        compose.onNode(hasText("Start 20 seconds")).performClick()
        waitFor("the bar") { container.timers.status.value is TimerStatus.Running }
    }

    private fun denyNotifications() =
        shadowOf(compose.activity.application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun asked() = shadowOf(compose.activity).lastRequestedPermission

    private fun todayText(): String? =
        compose
            .onNodeWithTag(PLAN_LIST_TAG)
            .performScrollToNode(hasText("Today is ", substring = true))
            .let { compose.onAllNodesWithText("Today is ", substring = true) }
            .fetchSemanticsNodes()
            .single()
            .config
            .getOrNull(SemanticsProperties.Text)
            ?.joinToString()

    @Test
    fun happy_a_start_button_starts_its_timer_in_the_bar_and_stop_stops_it() {
        startThePlank()

        compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
        compose.onNode(hasText("Stop") and hasClickAction()).performClick()

        waitFor("the stop") { container.timers.status.value == TimerStatus.Idle }
        compose.onNodeWithTag(TIMER_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun happy_the_first_timer_asks_for_notifications_in_context_and_never_twice_in_one_session() {
        denyNotifications()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        startThePlank()
        compose.waitForIdle()
        val first = asked()
        assertTrue(first.requestedPermissions.contentEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS)))
        compose.onNode(hasText("Start 20 seconds")).performClick()
        compose.waitForIdle()

        assertSame("no second question in the session", first, asked())
    }

    @Test
    fun sad_a_denial_the_system_reports_is_respected_and_no_timer_asks() {
        denyNotifications()
        shadowOf(
            compose.activity.packageManager,
        ).setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, true)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        startThePlank()
        compose.waitForIdle()

        assertNull(asked())
    }

    @Test
    fun happy_a_granted_permission_asks_nothing() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        startThePlank()
        compose.waitForIdle()

        assertNull(asked())
    }

    @Test
    fun happy_a_set_tap_starts_the_rest_once_it_is_stored() {
        showMonday()
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasContentDescription("Set 1 of 3, not done"))
        compose.onNode(hasContentDescription("Set 1 of 3, not done")).performClick()

        waitFor("the rest") { (container.timers.status.value as? TimerStatus.Running)?.timer?.label == "Rest" }
        assertEquals(60, (container.timers.status.value as TimerStatus.Running).timer.seconds)
    }

    @Test
    fun happy_away_from_the_app_the_countdown_shows_and_back_in_the_app_it_goes() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        startThePlank()
        assertEquals(0, notifications.size())

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SystemTimerNotices.CHANNEL_RUNNING, notifications.allNotifications.single().channelId)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, notifications.size())
    }

    @Test
    fun edge_a_rotation_keeps_the_timer_and_shows_no_countdown_notification() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        startThePlank()
        val running = container.timers.status.value

        compose.activityRule.scenario.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()

        assertEquals(running, container.timers.status.value)
        compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
        assertEquals("a rotation is not leaving the app", 0, notifications.size())
    }

    @Test
    fun corner_a_plan_import_while_a_timer_runs_leaves_the_timer_running() {
        startThePlank()
        val running = container.timers.status.value

        container.planStore.replace(
            candidateOf(PlanFixtures.bytesOf(PlanFixtures.renamed("imported-plan", "Imported Plan"))),
        )
        // The list shows the plank, far below the header: scroll to the header inside the wait.
        waitFor("the imported plan") {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText("Imported Plan")) }.isSuccess
        }

        assertEquals(running, container.timers.status.value)
        compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
    }

    @Test
    fun corner_a_date_rollover_with_a_timer_active_moves_the_day_and_not_the_timer() {
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Pago_Pago"))
        compose.activity.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        startThePlank()
        val running = container.timers.status.value
        val before = todayText()

        // Twenty-five hours ahead: always another local date.
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
        compose.activity.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()

        assertTrue("the day moved from $before", todayText() != before)
        assertEquals(running, container.timers.status.value)
        compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
