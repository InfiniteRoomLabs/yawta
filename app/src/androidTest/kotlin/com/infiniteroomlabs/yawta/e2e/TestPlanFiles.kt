package com.infiniteroomlabs.yawta.e2e

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry

/** The content URIs of the synthetic plan files [TestPlanProvider] serves from the test APK. */
object TestPlanFiles {
    /** The authority of the provider (`androidTest/AndroidManifest.xml`); it does not begin with the app's package. */
    const val AUTHORITY = "e2e.yawta.testplans"

    /** The bundled sample plan file, byte for byte (a unit test keeps it so). */
    const val SAMPLE = "sample.plan.json"

    /** A small valid plan with another name than the sample. */
    const val SMALL = "small.plan.json"

    /** A file that is not a plan this app reads (schemaVersion 2). */
    const val INVALID = "invalid.plan.json"

    /** A plan with an item of two short timers (5 and 8 seconds), the same every day. */
    const val TIMERS = "timers.plan.json"

    /** The content URI of [file], one of the constants above. */
    fun uriOf(file: String): Uri = Uri.parse("content://$AUTHORITY/$file")

    /** Starts the app with [file] shared to it, in a fresh task, as a file manager's share does. */
    fun share(file: String) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        app.startActivity(
            Intent(Intent.ACTION_SEND)
                .setClassName(app.packageName, MAIN_ACTIVITY)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, uriOf(file))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    /** Presses Import once it answers: the button is disabled for a moment after a question appears. */
    fun ComposeTestRule.confirmImport() {
        val import = hasText("Import") and hasClickAction()
        waitUntil(IMPORT_TIMEOUT_MS) { onAllNodes(import and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Import").performClick()
    }

    private const val MAIN_ACTIVITY = "com.infiniteroomlabs.yawta.ui.MainActivity"
    private const val IMPORT_TIMEOUT_MS = 60_000L
}
