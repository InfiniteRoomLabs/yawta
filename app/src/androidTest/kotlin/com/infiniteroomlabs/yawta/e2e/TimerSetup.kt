package com.infiniteroomlabs.yawta.e2e

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.YawtaApplication

/**
 * What the timer end-to-end tests (E2E-04, E2E-05, E2E-07) set up and remove. The orchestrator runs
 * each test in a new process of the app and keeps the app's data, so each test brings its own plan
 * (shared to the app, as a user would), and leaves no timer, alarm, notification, or permission
 * flag behind.
 *
 * Revoking the notification permission kills the app's process, and so the instrumentation in it
 * (observed on the managed device; spec section 17, X-8 row): no test can take the permission back
 * once one granted it. The denied case (E2E-07, `NotificationsDeniedTest`) therefore runs while the
 * permission was never granted in the run, which the class order gives (classes run by name), and it
 * fails with that reason when it finds the permission granted. Flags do not kill: a test that
 * wants no system question sets `user-fixed` and clears it again.
 */
object TimerSetup {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private val app: Context get() = instrumentation.targetContext

    private const val MAIN_ACTIVITY = "com.infiniteroomlabs.yawta.ui.MainActivity"
    private const val NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS
    private const val IMPORT_TIMEOUT_MS = 60_000L

    /** The timer plan's name, as the header and the confirmation show it. */
    const val PLAN_NAME = "E2E Timer Plan"

    /** Starts the app with the timer plan shared to it, in a fresh task, as a file manager's share does. */
    fun shareTimerPlan() {
        val intent =
            Intent(Intent.ACTION_SEND)
                .setClassName(app.packageName, MAIN_ACTIVITY)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, TestPlanFiles.uriOf(TestPlanFiles.TIMERS))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(intent)
    }

    /** Confirms the shared plan once the question answers, and waits until the plan is shown. */
    fun ComposeTestRule.importTheSharedPlan() {
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText("Import this plan?").fetchSemanticsNodes().isNotEmpty() }
        val import = hasText("Import") and hasClickAction()
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodes(import and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Import").performClick()
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText("Import this plan?").fetchSemanticsNodes().isEmpty() }
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodesWithText(PLAN_NAME).fetchSemanticsNodes().isNotEmpty() }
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

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            it.readBytes().decodeToString()
        }
}
