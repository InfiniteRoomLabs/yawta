package com.infiniteroomlabs.yawta.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.infiniteroomlabs.yawta.e2e.TimerSetup
import com.infiniteroomlabs.yawta.e2e.TimerSetup.importTheSharedPlan
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.settings.SETTINGS_LIST_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * E2E-07 (spec section 11): with the notification permission denied, timers still work in the app,
 * Settings shows the state, and nothing is posted, also with the app in the background. The denial
 * is the user's answer to the app's own question, which the first timer asks in context (spec
 * section 7), on the managed device's real permission screen.
 *
 * It must run while the permission was never granted in this run: taking it back kills the app's
 * process and the test with it (`TimerSetup`). The device tests run by class name, and the one that
 * grants it (`TimerTest`) sorts after this one; the test fails with that reason if the order changes.
 */
@RunWith(AndroidJUnit4::class)
class NotificationsDeniedTest {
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

    private fun start(button: String) {
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(button))
        compose.onNode(hasText(button) and hasClickAction()).performClick()
    }

    @Test
    fun sad_with_notifications_denied_a_timer_still_runs_in_the_app_settings_says_so_and_nothing_is_posted() {
        assertFalse(
            "E2E-07 runs before any test grants the notification permission: taking it back kills the app",
            TimerSetup.notificationsGranted(),
        )
        TimerSetup.shareTimerPlan()
        compose.importTheSharedPlan()

        // The first timer of the session asks; the user says no (the system's own button, by its id).
        start("Start 5 seconds")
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
        start("Start 8 seconds")
        val asksAgain = runCatching { compose.waitUntil(QUESTION_WAIT_MS) { device.hasObject(denyButton) } }.isSuccess
        assertFalse("never twice in one session", asksAgain)
        device.pressHome()
        device.waitForIdle()
        Thread.sleep(AWAY_MS)

        assertEquals("nothing is posted", 0, TimerSetup.activeNotifications())
    }

    private companion object {
        const val PERMISSION_CONTROLLER = "com.android.permissioncontroller"
        const val TIMEOUT_MS = 30_000L
        const val QUESTION_WAIT_MS = 3_000L

        // Longer than the 8 seconds of the timer, so it ended while the app was away.
        const val AWAY_MS = 12_000L
    }
}
