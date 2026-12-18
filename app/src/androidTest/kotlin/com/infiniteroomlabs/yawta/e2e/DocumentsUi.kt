package com.infiniteroomlabs.yawta.e2e

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/**
 * The system's own file screens, driven the way the device tests may drive a system screen
 * (TESTING.md): by a resource name, or by the name of a file the test created itself, never by a
 * guessed text, and never a destructive choice (the Files app's toolbar also holds "Delete
 * forever": nothing here finds, let alone presses, it). The resource names are those of the
 * Documents UI of the managed device's system image, `com.android.documentsui`; a device whose
 * image has another one fails with a message that names the package, not with a click.
 *
 * A tap on a screen that is still sliding in is dropped, so each press waits for what it must
 * change and presses again (`NotificationPermissionTest` has the same rule for the permission
 * question).
 */
object DocumentsUi {
    /** The package of the system's file screens: the document picker and the Files app. */
    const val PACKAGE = "com.android.documentsui"

    private const val TIMEOUT_MS = 30_000L
    private const val TAPS = 5
    private const val TAP_WAIT_MS = 3_000L

    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    // A file's name in a listing: the picker and the Files app both use the framework's title id.
    private fun title(name: String) = By.res("android", "title").text(name)

    /** Whether a screen of the Documents UI is in front. */
    fun isShowing(): Boolean = device.hasObject(By.pkg(PACKAGE))

    /** Waits for the picker (or the Files app) to come to the front; fails with the package it waited for. */
    fun awaitShowing() =
        check(device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)) {
            "no screen of $PACKAGE came to the front: this image's picker has another package"
        }

    /** Leaves the picker with the Back gesture, which cancels the pick, and waits until it is gone. */
    fun cancelPick() {
        device.pressBack()
        check(device.wait(Until.gone(By.pkg(PACKAGE)), TIMEOUT_MS)) { "the picker stayed open after Back" }
    }

    /** Taps the file [name] in the picker's listing (Recent shows what the test just created). */
    fun pick(name: String) {
        check(device.wait(Until.hasObject(title(name)), TIMEOUT_MS)) { "the picker does not list $name" }
        val closed =
            (1..TAPS).any {
                device.findObject(title(name))?.click()
                device.wait(Until.gone(By.pkg(PACKAGE)), TAP_WAIT_MS)
            }
        check(closed) { "the picker stayed open after $TAPS taps on $name" }
    }

    /**
     * Shares the file [name] from the Files app, as a person does: Downloads, a long press on the
     * file, the toolbar's Share. Where the app is the only target, the system hands the share to it
     * at once (observed on the managed device, with the grant the Files app sets on the URI).
     */
    fun shareFromFiles(name: String) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        app.startActivity(Intent("android.intent.action.VIEW_DOWNLOADS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        check(
            device.wait(Until.hasObject(title(name)), TIMEOUT_MS),
        ) { "the Files app does not list $name in Downloads" }
        val share = By.res(PACKAGE, "action_menu_share")
        val selected =
            (1..TAPS).any {
                device.findObject(title(name))?.longClick()
                device.wait(Until.hasObject(share), TAP_WAIT_MS)
            }
        check(selected) { "a long press on $name did not select it in the Files app" }
        val shared =
            (1..TAPS).any {
                device.findObject(share)?.click()
                device.wait(Until.gone(share), TAP_WAIT_MS)
            }
        check(shared) { "the Files app still shows Share after $TAPS taps" }
    }
}
