package com.infiniteroomlabs.yawta.e2e

import android.content.Context
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException

/**
 * The app's files the tracking end-to-end tests (E2E-02, E2E-03) set up and remove. The
 * instrumentation runs in the app's process, so these are the app's own private files: the active
 * plan and the two state stores. Each test sets them up before the app reads them, which with the
 * orchestrator (one process per test) is before the activity starts.
 */
object TrackingFiles {
    /** The plan the tests import: one day type on all seven days with a sets item and a check item. */
    const val PLAN = "e2e/tracking.plan.json"

    /** Its name, as the header shows it. */
    const val PLAN_NAME = "E2E Tracking Plan"

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** `files/plan/active.json`. */
    val activePlan: File get() = File(app.filesDir, "plan/active.json")

    /** The progress store's file (`AppContainer`). */
    val progress: File get() = File(app.filesDir, "datastore/progress.json")

    /** The settings store's file (`AppContainer`). */
    val settings: File get() = File(app.filesDir, "datastore/settings.json")

    /** The timer store's file (`AppContainer`). */
    val timer: File get() = File(app.filesDir, "datastore/timer.json")

    /** Removes the active plan and the three state stores, so the app starts on the sample with nothing stored. */
    fun clear() {
        listOf(activePlan, progress, settings, timer).forEach { it.delete() }
    }

    /**
     * Clears everything, then makes the test APK's plan [asset] (the tracking plan unless another
     * is named) the active plan, as an import would have.
     */
    fun installPlan(asset: String = PLAN) {
        clear()
        val bytes =
            InstrumentationRegistry
                .getInstrumentation()
                .context.assets
                .open(asset)
                .use { it.readBytes() }
        activePlan.parentFile?.mkdirs()
        activePlan.writeBytes(bytes)
    }

    /**
     * Starts the app the way a launcher does, in a fresh task. Not UiAutomator's `startApp`: it
     * needs a local socket, and the app's process has no `INTERNET` permission (spec C-2).
     */
    fun launch() {
        val launch = checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)) { "no launcher entry" }
        app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    /**
     * The progress file's text, or null while it does not exist or cannot be read: DataStore shows
     * a new value before it renames the written file into place, so a test that needs the value
     * on disk waits for the file, not for the screen.
     */
    fun progressText(): String? =
        try {
            progress.readText()
        } catch (ignored: IOException) {
            null
        }

    /** The timer file's text, or null while it does not exist or cannot be read (see [progressText]). */
    fun timerText(): String? =
        try {
            timer.readText()
        } catch (ignored: IOException) {
            null
        }

    /** [text] in a first-strong isolate, as the app writes plan text into its own sentences. */
    fun iso(text: String): String = "${Char(FIRST_STRONG_ISOLATE)}$text${Char(POP_DIRECTIONAL_ISOLATE)}"

    private const val FIRST_STRONG_ISOLATE = 0x2068
    private const val POP_DIRECTIONAL_ISOLATE = 0x2069
}
