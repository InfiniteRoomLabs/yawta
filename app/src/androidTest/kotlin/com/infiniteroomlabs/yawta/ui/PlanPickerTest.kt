package com.infiniteroomlabs.yawta.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.e2e.DocumentsUi
import com.infiniteroomlabs.yawta.e2e.DownloadFiles
import com.infiniteroomlabs.yawta.e2e.TestPlanFiles.confirmImport
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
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
 * E2E-11 and E2E-12 (spec section 11; MT-005 on the managed device): a plan file chosen in the
 * system document picker, which the app opens from Settings, is confirmed and becomes the active
 * plan, a cancelled pick and a declined import change nothing, and a file the app does not read
 * shows the first error and leaves the plan as it was. The files are put in Downloads by the test
 * (MediaStore, so the picker lists them under Recent) and removed by it; the picker is driven by
 * the name of the file the test made and the Back gesture, nothing else (`DocumentsUi`). What a
 * person still looks at on a phone is how another device's picker looks (MT-005).
 */
@RunWith(AndroidJUnit4::class)
class PlanPickerTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private val activeFile: File get() = File(context.filesDir, "plan/active.json")

    // The settings remember whether the one-time reminder question was asked (Phase 9).
    private val settingsFile: File get() = File(context.filesDir, "datastore/settings.json")

    private val created = mutableListOf<DownloadFiles.Created>()

    // The instrumentation runs in the app's process, so a plan an earlier test imported is a file
    // this test can remove; each test starts on the bundled sample with no settings and leaves it so.
    @Before
    fun startOnTheSample() {
        activeFile.delete()
        settingsFile.delete()
    }

    @After
    fun leaveTheSample() {
        // A picker left open by a failure must not cover the next test.
        if (DocumentsUi.isShowing()) device.pressBack()
        device.pressHome()
        created.forEach(DownloadFiles::remove)
        activeFile.delete()
        settingsFile.delete()
    }

    private fun download(
        label: String,
        bytes: ByteArray,
    ) = DownloadFiles.create(label, bytes).also { created += it }

    // A screen of another app in front leaves the app with no node tree for a moment: that is "not yet".
    private fun shown(text: String) =
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private fun waitForText(text: String) =
        compose.waitUntilNamed("the text \"$text\" to show", TIMEOUT_MS) { shown(text) }

    private fun waitUntilGone(text: String) =
        compose.waitUntilNamed("the text \"$text\" to go", TIMEOUT_MS) { !shown(text) }

    // Starts the app as a launcher does (CLAUDE.md, Gotchas: not UiAutomator's startApp) and waits for [plan].
    private fun startApp(plan: String) {
        TrackingFiles.launch()
        waitForText(plan)
    }

    private fun navigation(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun openPicker() {
        navigation("Settings").performClick()
        waitForText("Import plan")
        compose.onNode(hasText("Import plan") and hasClickAction()).performClick()
        DocumentsUi.awaitShowing()
    }

    // The restore question answers once it has been on screen for a moment, like Import.
    private fun restoreSample() {
        compose.onNodeWithText("Restore sample plan").performScrollTo().performClick()
        waitForText("Restore the sample plan?")
        val restore = hasText("Restore") and hasClickAction()
        compose.waitUntilNamed("the Restore button to be enabled", TIMEOUT_MS) {
            compose.onAllNodes(restore and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(restore).performClick()
        waitForText("The sample plan is active again")
    }

    @Test
    fun happy_a_plan_chosen_in_the_picker_replaces_the_sample_and_a_cancelled_or_declined_import_changes_nothing() {
        // The bundled sample under another name, so an import that read the bundled asset instead
        // of the file the picker gave would show and store the sample's name, not this one.
        val picked = String(DownloadFiles.appAsset("sample.plan.json"), Charsets.UTF_8)
        check(picked.split("\"Sample Week\"").size == 2) { "the sample plan names Sample Week once" }
        val pickedBytes = picked.replace("\"Sample Week\"", "\"$PICKED\"").toByteArray(Charsets.UTF_8)
        val sample = download("sample", pickedBytes)
        startApp("Sample Week")

        // A cancelled pick: the picker opened, Back closed it, and the app shows nothing new.
        openPicker()
        DocumentsUi.cancelPick()
        waitForText("Bundled sample plan")
        compose.waitForIdle()
        for (title in listOf("Import this plan?", "This file was not imported", "The file could not be read")) {
            assertEquals(
                "a cancelled pick shows no \"$title\"",
                0,
                compose.onAllNodesWithText(title).fetchSemanticsNodes().size,
            )
        }
        assertFalse("a cancelled pick stores nothing", activeFile.exists())

        // The same file chosen: the question names the plan, and a declined import changes nothing.
        openPicker()
        DocumentsUi.pick(sample.name)
        waitForText("Import this plan?")
        compose.onNodeWithText(PICKED).assertIsDisplayed()
        compose.onNodeWithText("5 training days").assertIsDisplayed()
        compose.onNodeWithText("9 items").assertIsDisplayed()
        compose.onNodeWithText("It replaces the current plan.").assertIsDisplayed()
        assertFalse("nothing is stored before the user confirms", activeFile.exists())
        compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
        waitUntilGone("Import this plan?")
        compose.onNodeWithText("Bundled sample plan").assertIsDisplayed()
        compose.onNodeWithText("Restore sample plan").assertIsNotEnabled()
        assertFalse("a declined import stores nothing", activeFile.exists())

        // Chosen once more and confirmed: stored as it was validated, and the sample is no longer the plan.
        openPicker()
        DocumentsUi.pick(sample.name)
        waitForText("Import this plan?")
        // The question is about the test's own file before anything is confirmed.
        compose.onNodeWithText(PICKED).assertIsDisplayed()
        compose.confirmImport()
        waitForText("Imported ${isolate(PICKED)}")
        // The sample has sessions, so the first import asks once about reminders (K-22); not now.
        waitForText("Turn on session reminders?")
        compose.onNodeWithText("Not now").performClick()
        waitUntilGone("Turn on session reminders?")
        compose.waitUntilNamed("the imported plan to be stored", TIMEOUT_MS) { activeFile.isFile }
        assertEquals("the picked file is stored as it was", pickedBytes.toList(), activeFile.readBytes().toList())
        waitForText("Imported plan")
        compose.onNodeWithText("Restore sample plan").assertIsEnabled()

        // The Plan screen shows the picked plan and no longer says it is the sample; restoring brings the banner back.
        navigation("Plan").performClick()
        waitForText("Today's plan")
        waitForText(PICKED)
        assertEquals(0, compose.onAllNodesWithText(BANNER).fetchSemanticsNodes().size)
        navigation("Settings").performClick()
        restoreSample()
        assertFalse(activeFile.exists())
        navigation("Plan").performClick()
        waitForText(BANNER)
    }

    @Test
    fun sad_a_file_chosen_in_the_picker_that_the_app_does_not_read_shows_the_first_error_and_changes_nothing() {
        // Start from an imported plan, not the sample: a refusal that removed the active plan
        // would otherwise leave the app on the sample and look the same.
        val imported = DownloadFiles.testApkAsset("e2e/small.plan.json")
        activeFile.parentFile?.mkdirs()
        activeFile.writeBytes(imported)
        val invalid = download("invalid", DownloadFiles.testApkAsset("e2e/invalid.plan.json"))
        startApp("E2E Small Plan")

        openPicker()
        DocumentsUi.pick(invalid.name)
        waitForText("This file was not imported")
        compose.onNodeWithText("1 problem found.").assertIsDisplayed()
        compose.onNodeWithText("First problem: This app reads one plan file version only: 1.").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
        // The refusal says where it found the problem, with the app's own words.
        compose.onNodeWithText("Where:", substring = true).assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()

        waitUntilGone("This file was not imported")
        waitForText("E2E Small Plan")
        assertEquals("the imported plan is stored as it was", imported.toList(), activeFile.readBytes().toList())
        // Settings, where the picker returned, still says the plan is an imported one.
        compose.onNodeWithText("Imported plan").assertIsDisplayed()
    }

    private companion object {
        const val BANNER = "Sample plan. Import your own in Settings."

        // The name the picked copy of the sample carries (E2E-11).
        const val PICKED = "Picked Week"

        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
