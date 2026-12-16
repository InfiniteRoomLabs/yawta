package com.infiniteroomlabs.yawta.e2e

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.e2e.TestPlanFiles.confirmImport
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG

/**
 * What the timer end-to-end tests (E2E-04, E2E-05, E2E-07) set up and remove. The orchestrator runs
 * each test in a new process of the app and keeps the app's data, so each test brings its own plan
 * (shared to the app, as a user would), and leaves no timer, alarm, notification, or permission
 * flag behind.
 *
 * Revoking the notification permission kills the app's process, and so the instrumentation in it
 * (observed on the managed device; spec section 7): no test can take the permission back once one
 * granted it. `NotificationPermissionTest` therefore runs the denied case (E2E-07) before the
 * granted one (E2E-05), in a fixed order, and only that class grants the permission. Flags do not
 * kill: a test that wants no system question sets `user-fixed` and clears it again.
 */
object TimerSetup {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private val app: Context get() = instrumentation.targetContext

    private const val NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS
    private const val IMPORT_TIMEOUT_MS = 60_000L
    private const val STORED_TIMER_TIMEOUT_NS = 30_000_000_000L
    private const val POLL_MS = 50L

    /** The timer plan's name, as the header and the confirmation show it. */
    const val PLAN_NAME = "E2E Timer Plan"

    /** Starts the app with the timer plan shared to it, in a fresh task, as a file manager's share does. */
    fun shareTimerPlan() = TestPlanFiles.share(TestPlanFiles.TIMERS)

    /** Confirms the shared plan once the question answers, and waits until the plan is shown. */
    fun ComposeTestRule.importTheSharedPlan() {
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText("Import this plan?").fetchSemanticsNodes().isNotEmpty() }
        confirmImport()
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText("Import this plan?").fetchSemanticsNodes().isEmpty() }
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText(PLAN_NAME).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Scrolls to the Start button [text] on the Plan screen and presses it. */
    fun ComposeTestRule.startTimer(text: String) {
        onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(text))
        onNode(hasText(text) and hasClickAction()).performClick()
    }

    /** Stops the app's timer (its alarm, its stored timer) and removes every notification of the app. */
    fun stopTimersAndNotifications() {
        instrumentation.runOnMainSync { (app.applicationContext as YawtaApplication).container.timers.stop() }
        NotificationManagerCompat.from(app).cancelAll()
    }

    /** Whether the app holds the notification permission. */
    fun notificationsGranted(): Boolean =
        ContextCompat.checkSelfPermission(app, NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Grants the notification permission; granting does not kill the app. */
    fun grantNotifications() = instrumentation.uiAutomation.grantRuntimePermission(app.packageName, NOTIFICATIONS)

    /** Marks the permission denied for good, so the system shows no question; it grants and revokes nothing. */
    fun fixNotificationsDenied() = shell("pm set-permission-flags ${app.packageName} $NOTIFICATIONS user-fixed")

    /** Clears what a question's answer or [fixNotificationsDenied] set; it grants and revokes nothing. */
    fun clearNotificationFlags() =
        shell("pm clear-permission-flags ${app.packageName} $NOTIFICATIONS user-set user-fixed")

    /** The notifications the app shows now. */
    fun activeNotifications(): Int = NotificationManagerCompat.from(app).activeNotifications.size

    /**
     * Waits until the timer store's file holds text for which [condition] holds, polling: the file
     * is the app's own, and the instrumentation runs in the app's process.
     */
    fun awaitStoredTimer(
        what: String,
        condition: (String) -> Boolean,
    ) {
        val deadline = System.nanoTime() + STORED_TIMER_TIMEOUT_NS
        while (!condition(TrackingFiles.timerText().orEmpty())) {
            check(System.nanoTime() < deadline) { "timed out waiting for $what: ${TrackingFiles.timerText()}" }
            Thread.sleep(POLL_MS)
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            it.readBytes().decodeToString()
        }
}
