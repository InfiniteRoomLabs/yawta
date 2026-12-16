package com.infiniteroomlabs.yawta.ui

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.infiniteroomlabs.yawta.e2e.TimerSetup
import com.infiniteroomlabs.yawta.e2e.TimerSetup.importTheSharedPlan
import com.infiniteroomlabs.yawta.e2e.TimerSetup.startTimer
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.timer.TIMER_BAR_TAG
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * E2E-04 (spec section 11) on the managed device, with the synthetic timer plan shared to the app: a
 * short timer counts down in the bar, shows the finished state, and hides. It also records spec
 * section 17, X-4: an app that holds only `USE_EXACT_ALARM` may set exact alarms. Nothing here
 * grants the notification permission; only [NotificationPermissionTest] may.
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

    @Test
    fun happy_a_short_timer_counts_down_in_the_bar_shows_the_finished_state_and_hides() {
        // No system question over the bar: denied for good, which asks nothing and grants nothing.
        TimerSetup.fixNotificationsDenied()
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        compose.startTimer("Start 5 seconds")

        waitFor("the bar") { compose.onAllNodesWithTag(TIMER_BAR_TAG).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the label", shows("E2E hold"))
        waitFor("a second gone") { shows("0:04") || shows("0:03") }
        waitFor("the finished state") { shows("finished") && shows("0:00") }
        waitFor("the bar hides") { compose.onAllNodesWithTag(TIMER_BAR_TAG).fetchSemanticsNodes().isEmpty() }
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
