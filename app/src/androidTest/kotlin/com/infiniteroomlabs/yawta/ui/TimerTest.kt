package com.infiniteroomlabs.yawta.ui

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.infiniteroomlabs.yawta.e2e.TimerSetup
import com.infiniteroomlabs.yawta.e2e.TimerSetup.importTheSharedPlan
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.timer.TIMER_BAR_TAG
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * E2E-04 and E2E-05 (spec section 11) on the managed device, with the synthetic timer plan shared to
 * the app: a short timer counts down in the bar, shows the finished state, and hides; and with the
 * app in the background, the countdown and then the finished notification appear in the shade. It
 * also records spec section 17, X-4: an app that holds only `USE_EXACT_ALARM` may set exact alarms.
 */
@RunWith(AndroidJUnit4::class)
class TimerTest {
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun startOnTheTimerPlan() = TrackingFiles.clear()

    @After
    fun leaveNothing() {
        // The shade may be open: close it before the next test looks at the screen.
        device.pressHome()
        TimerSetup.stopTimersAndNotifications()
        TrackingFiles.clear()
        // A granted permission cannot be taken back without killing the app; flags can be cleared.
        TimerSetup.clearNotificationFlags()
    }

    private fun waitFor(
        what: String,
        condition: () -> Boolean,
    ) = compose.waitUntil(what, TIMEOUT_MS) { condition() }

    private fun shows(text: String) =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun start(button: String) {
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(button))
        compose.onNode(hasText(button) and hasClickAction()).performClick()
    }

    @Test
    fun happy_a_short_timer_counts_down_in_the_bar_shows_the_finished_state_and_hides() {
        // No system question over the bar: denied for good, which asks nothing and grants nothing.
        TimerSetup.fixNotificationsDenied()
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        start("Start 5 seconds")

        waitFor("the bar") { compose.onAllNodesWithTag(TIMER_BAR_TAG).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the label", shows("E2E hold"))
        waitFor("a second gone") { shows("0:04") || shows("0:03") }
        waitFor("the finished state") { shows("finished") && shows("0:00") }
        waitFor("the bar hides") { compose.onAllNodesWithTag(TIMER_BAR_TAG).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun happy_with_the_app_in_the_background_the_finished_notification_appears_in_the_shade() {
        TimerSetup.grantNotifications()
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        start("Start 8 seconds")
        device.pressHome()
        device.openNotification()

        // The silent countdown first (an ongoing notification, no foreground service), then the alert.
        assertNotNull("the countdown", device.wait(Until.findObject(By.textContains("E2E away")), TIMEOUT_MS))
        assertNotNull("the alert", device.wait(Until.findObject(By.textContains("finished")), TIMEOUT_MS))
        assertTrue(device.findObject(By.textContains("finished")).text.contains("E2E away"))
    }

    @Test
    fun edge_an_app_that_holds_use_exact_alarm_alone_may_set_exact_alarms() {
        val alarms = app.getSystemService(AlarmManager::class.java)

        // Spec section 17, X-4: observed here, where SCHEDULE_EXACT_ALARM is not requested (it stops at API 32).
        assertTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms())
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
