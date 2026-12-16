package com.infiniteroomlabs.yawta.ui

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
import com.infiniteroomlabs.yawta.e2e.TimerSetup.startTimer
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.settings.SETTINGS_LIST_TAG
import com.infiniteroomlabs.yawta.ui.timer.TIMER_BAR_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * E2E-07 and E2E-05 (spec section 11), in that order: first with the notification permission denied,
 * on the system's own question, then with it granted. Taking the permission back kills the app's
 * process and the test with it (`TimerSetup`), so the denied case must come first; the method order
 * is fixed here, and no other class may grant the permission. The denied case fails with that
 * reason when it finds it granted.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NotificationPermissionTest {
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    // The system's own button, found by its resource id, never by its text.
    private val denyButton = By.res(PERMISSION_CONTROLLER, "permission_deny_button")

    @Before
    fun startOnTheTimerPlan() {
        TrackingFiles.clear()
        TimerSetup.clearNotificationFlags()
    }

    @After
    fun leaveNothing() {
        // The shade may be open: close it before the next test looks at the screen.
        device.pressHome()
        TimerSetup.stopTimersAndNotifications()
        TrackingFiles.clear()
        // The permission was never granted, so clearing the answer's flags takes nothing back.
        TimerSetup.clearNotificationFlags()
    }

    private fun waitForText(
        text: String,
        substring: Boolean = false,
    ) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun edge_a_with_notifications_denied_a_timer_still_runs_in_the_app_settings_says_so_and_nothing_is_posted() {
        assertFalse(
            "E2E-07 runs before any test grants the notification permission: taking it back kills the app",
            TimerSetup.notificationsGranted(),
        )
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        // The first timer of the session asks; the user says no (the system's own button, by its id).
        compose.startTimer("Start 5 seconds")
        // Waited for through the rule: the app asks from its composition, which runs while the rule waits.
        val asks = runCatching { compose.waitUntil(TIMEOUT_MS) { device.hasObject(denyButton) } }.isSuccess
        assertTrue("the app asks in context when the first timer starts", asks)
        device.findObject(denyButton).click()
        assertFalse(TimerSetup.notificationsGranted())

        // The timer runs and ends in the app.
        waitForText("E2E hold", substring = true)
        waitForText("finished", substring = true)
        // Settings shows the state.
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Not allowed"))
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Allow notifications"))

        // A second timer asks nothing, and away from the app nothing is posted while it runs or ends.
        compose.onNode(hasText("Plan") and hasClickAction()).performClick()
        // Once the first bar is gone: with it, the scroll left the Start button under the import
        // message, which took the tap, and the second timer never started.
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithTag(TIMER_BAR_TAG).fetchSemanticsNodes().isEmpty() }
        compose.startTimer("Start 8 seconds")
        val asksAgain = runCatching { compose.waitUntil(QUESTION_WAIT_MS) { device.hasObject(denyButton) } }.isSuccess
        assertFalse("never twice in one session", asksAgain)
        // The second timer runs, so "nothing is posted" below is about a timer that ended away from the app.
        waitForText("E2E away", substring = true)
        TimerSetup.awaitStoredTimer("the timer stored") { it.contains("E2E away") }
        device.pressHome()
        // The end clears the stored timer after it would have posted the alert.
        TimerSetup.awaitStoredTimer("the end, away from the app") { !it.contains("E2E away") }

        assertEquals("nothing is posted", 0, TimerSetup.activeNotifications())
    }

    @Test
    fun edge_b_with_notifications_allowed_the_countdown_and_then_the_finished_alert_appear_in_the_shade() {
        TimerSetup.grantNotifications()
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        compose.startTimer("Start 8 seconds")
        device.pressHome()
        device.openNotification()

        // The silent countdown first (an ongoing notification, no foreground service), then the alert,
        // whose title holds the label too: the first title seen must be the countdown's.
        val first = device.wait(Until.findObject(By.textContains("E2E away")), TIMEOUT_MS)?.text
        assertNotNull("the countdown", first)
        assertFalse("the countdown comes before the alert, not: $first", first!!.contains("finished"))
        assertNotNull("the alert", device.wait(Until.findObject(By.textContains("finished")), TIMEOUT_MS))
        assertTrue(device.findObject(By.textContains("finished")).text.contains("E2E away"))
    }

    private companion object {
        const val PERMISSION_CONTROLLER = "com.android.permissioncontroller"
        const val TIMEOUT_MS = 30_000L
        const val QUESTION_WAIT_MS = 3_000L
    }
}
