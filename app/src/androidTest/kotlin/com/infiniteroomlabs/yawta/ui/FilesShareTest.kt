package com.infiniteroomlabs.yawta.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.infiniteroomlabs.yawta.e2e.DocumentsUi
import com.infiniteroomlabs.yawta.e2e.DownloadFiles
import com.infiniteroomlabs.yawta.e2e.TestPlanFiles.confirmImport
import com.infiniteroomlabs.yawta.e2e.waitUntilNamed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File

/**
 * E2E-13 (spec section 11; the carried half of E2E-08), on a device or an emulator, never on
 * Robolectric: a plan file shared to the app from the system's own Files app, so the grant a file
 * manager sets on the URI it sends (`FLAG_GRANT_READ_URI_PERMISSION` on a Downloads document of the
 * system's providers) is what lets the app read it, not the test APK's provider that E2E-08 and
 * E2E-09 share from. The test puts a plan file in Downloads, selects it in the Files app by its
 * name, and presses the toolbar's Share by its resource name; nothing else is pressed, and never
 * the toolbar's delete choice (`DocumentsUi`). Then the app asks, and the import is confirmed.
 */
@RunWith(AndroidJUnit4::class)
class FilesShareTest {
    /** Reads the node tree of the activity the Files app's share starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private val activeFile: File get() = File(context.filesDir, "plan/active.json")

    // The settings remember whether the one-time reminder question was asked (Phase 9).
    private val settingsFile: File get() = File(context.filesDir, "datastore/settings.json")

    private var created: DownloadFiles.Created? = null

    @Before
    fun startOnTheSample() {
        activeFile.delete()
        settingsFile.delete()
    }

    @After
    fun leaveTheSample() {
        device.pressHome()
        created?.let(DownloadFiles::remove)
        activeFile.delete()
        settingsFile.delete()
    }

    // The Files app in front leaves the app with no node tree for a moment: that is "not yet".
    private fun shown(text: String) =
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private fun waitForText(text: String) =
        compose.waitUntilNamed("the text \"$text\" to show", TIMEOUT_MS) { shown(text) }

    private fun waitUntilGone(text: String) =
        compose.waitUntilNamed("the text \"$text\" to go", TIMEOUT_MS) { !shown(text) }

    @Test
    fun happy_a_plan_file_shared_from_the_files_app_is_confirmed_and_becomes_the_active_plan() {
        val plan = DownloadFiles.testApkAsset("e2e/small.plan.json")
        val file = DownloadFiles.create("share", plan).also { created = it }

        DocumentsUi.shareFromFiles(file.name)

        // The share reaches the app, which reads the file through the Files app's grant and asks.
        waitForText("Import this plan?")
        compose.onNodeWithText("E2E Small Plan").assertIsDisplayed()
        compose.onNodeWithText("2 items").assertIsDisplayed()
        compose.onNodeWithText("This file was shared to this app by another app.").assertIsDisplayed()
        assertFalse("nothing is stored before the user confirms", activeFile.exists())
        compose.confirmImport()

        waitUntilGone("Import this plan?")
        compose.waitUntilNamed("the shared plan to be stored", TIMEOUT_MS) { activeFile.isFile }
        assertEquals("the plan file is stored as it was validated", plan.toList(), activeFile.readBytes().toList())
        // The small plan has no session, so no reminder question follows: the plan is simply active.
        waitForText("E2E Small Plan")
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitForText("Imported plan")
    }

    private companion object {
        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
