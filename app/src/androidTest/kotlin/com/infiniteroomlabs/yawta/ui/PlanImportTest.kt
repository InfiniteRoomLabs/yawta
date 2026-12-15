package com.infiniteroomlabs.yawta.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.e2e.TestPlanFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File

/**
 * E2E-08 and E2E-09 (spec section 11), on a device or an emulator, never on Robolectric: a plan
 * file shared to the installed app is checked, confirmed, and becomes the active plan, or is
 * refused and leaves the active plan exactly as it was. The files are the synthetic plans in the
 * test APK, served by its own provider; nothing of them ships in the app. The share names the
 * provider's URI with no grant, so it is not what a file manager sends (the grant path is checked
 * by hand). The intent starts the app in a fresh task, like [ColdStartTest]'s launcher intent.
 */
@RunWith(AndroidJUnit4::class)
class PlanImportTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val activeFile: File get() = File(context.filesDir, "plan/active.json")

    // The instrumentation runs in the app's process, so a plan an earlier test imported is a file
    // this test can remove; each test starts on the bundled sample and leaves it active.
    @Before
    fun startOnTheSample() {
        activeFile.delete()
    }

    @After
    fun leaveTheSample() {
        activeFile.delete()
    }

    private fun share(file: String) {
        val intent =
            Intent(Intent.ACTION_SEND)
                .setClassName(context.packageName, MAIN_ACTIVITY)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, TestPlanFiles.uriOf(file))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
    }

    private fun waitForText(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntilGone(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun navigation(label: String) = compose.onNode(hasText(label) and hasClickAction())

    @Test
    fun happy_the_sample_plan_file_shared_to_the_app_is_confirmed_and_becomes_the_active_plan() {
        share(TestPlanFiles.SAMPLE)

        waitForText("Import this plan?")
        compose.onNodeWithText("5 training days").assertIsDisplayed()
        assertFalse("nothing is stored before the user confirms", activeFile.exists())
        confirmImport()

        waitUntilGone("Import this plan?")
        compose.waitUntil(TIMEOUT_MS) { activeFile.isFile }
        assertTrue("the plan file is stored as it was validated", activeFile.isFile)
        assertEquals(sampleBytes().toList(), activeFile.readBytes().toList())
        // The bundled sample is no longer the active plan; Settings says so once it is read again.
        navigation("Settings").performClick()
        waitForText("Imported plan")
        compose.onNodeWithText("sample-week").assertIsDisplayed()
    }

    @Test
    fun happy_another_plan_shared_to_the_app_replaces_the_sample_on_every_screen() {
        share(TestPlanFiles.SMALL)

        waitForText("Import this plan?")
        compose.onNodeWithText("E2E Small Plan").assertIsDisplayed()
        compose.onNodeWithText("2 items").assertIsDisplayed()
        confirmImport()

        waitForText("E2E Small Plan")
        waitUntilGone("Import this plan?")
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText("Main block"))
        compose.onNodeWithText("First thing").assertIsDisplayed()
        navigation("Settings").performClick()
        waitForText("e2e-small")
        compose.onNodeWithText("Restore sample plan").performScrollTo().performClick()
        waitForText("Restore the sample plan?")
        // Restore answers once the question has been on screen for a moment, like Import.
        val restore = hasText("Restore") and hasClickAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(restore and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(restore).performClick()
        waitForText("The sample plan is active again")
        assertFalse(activeFile.exists())
    }

    @Test
    fun sad_a_plan_the_app_does_not_read_shows_the_first_error_and_leaves_an_imported_plan_exactly_as_it_was() {
        // Start from an imported plan, not the sample: a refusal that removed the active plan
        // would otherwise leave the app on the sample and look the same.
        val imported = testApkBytes("e2e/small.plan.json")
        activeFile.parentFile?.mkdirs()
        activeFile.writeBytes(imported)
        share(TestPlanFiles.INVALID)

        waitForText("This file was not imported")
        compose.onNodeWithText("1 problem found.").assertIsDisplayed()
        compose.onNodeWithText("First problem: This app reads one plan file version only: 1.").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()

        waitForText("E2E Small Plan")
        waitUntilGone("This file was not imported")
        assertEquals("the imported plan is stored as it was", imported.toList(), activeFile.readBytes().toList())
        assertEquals(0, compose.onAllNodesWithText(BANNER).fetchSemanticsNodes().size)
    }

    /** Presses Import once it answers: the button is disabled for a moment after a question appears. */
    private fun confirmImport() {
        val import = hasText("Import") and hasClickAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(import and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Import").performClick()
    }

    private fun testApkBytes(path: String): ByteArray =
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open(path)
            .use { it.readBytes() }

    private fun sampleBytes(): ByteArray =
        InstrumentationRegistry
            .getInstrumentation()
            .targetContext.assets
            .open("sample.plan.json")
            .use { it.readBytes() }

    private companion object {
        const val MAIN_ACTIVITY = "com.infiniteroomlabs.yawta.ui.MainActivity"
        const val BANNER = "Sample plan. Import your own in Settings."

        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
