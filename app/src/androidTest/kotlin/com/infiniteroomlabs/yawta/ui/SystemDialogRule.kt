package com.infiniteroomlabs.yawta.ui

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.Until
import androidx.test.uiautomator.uiAutomator
import org.junit.rules.ExternalResource

/**
 * A precondition about the device, not about the app, shared by every end-to-end test. A slow
 * first boot can leave an "isn't responding" dialog for another process (System UI) in front, and
 * the Gradle managed device keeps it in the snapshot it boots from (spec section 10). The dialog
 * covers every window, so the app would never show.
 *
 * Before each test this presses Wait on such a dialog, which closes it and lets that process go
 * on. It finds the dialog and its button only by the system's own resource names, never by text,
 * and it never presses the destructive choice ("Close app"). A dialog about this app, or one
 * whose title cannot be read, fails the test instead (TESTING.md, device preconditions).
 *
 * @param appLabel the app's launcher label, which a dialog about the app itself names.
 */
class SystemDialogRule(
    private val appLabel: String,
) : ExternalResource() {
    override fun before() = uiAutomator { letTheSystemGoOn() }

    private fun UiAutomatorTestScope.letTheSystemGoOn() {
        val wait = device.findObject(By.res(SYSTEM, "aerr_wait")) ?: return
        val title = device.findObject(By.res(SYSTEM, "alertTitle"))?.text.orEmpty()
        check(title.isNotEmpty() && appLabel !in title) { "not a dialog to press Wait on: '$title'" }
        wait.click()
        check(device.wait(Until.gone(By.res(SYSTEM, "aerr_wait")), TIMEOUT_MS)) { "the dialog '$title' stayed open" }
    }

    private companion object {
        // The package of the system's own dialogs.
        const val SYSTEM = "android"

        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 30_000L
    }
}
