package com.infiniteroomlabs.yawta.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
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
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.settings.ImportUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The share sheet and the document picker end to end on Robolectric (spec F-14): the activity, its
 * view models, and the real plan store over a real content stream. Plans here are the synthetic
 * sample with another id and name.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityShareTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun close() {
        scenario?.close()
    }

    private val shared = Uri.parse("content://com.example.files/doc/1")

    private fun planBytes(name: String): ByteArray = PlanFixtures.bytesOf(PlanFixtures.renamed("shared-plan", name))

    private fun serve(
        uri: Uri,
        bytes: ByteArray,
    ) {
        // The app asks the package manager who serves the authority before it reads a share.
        val provider =
            ProviderInfo().apply {
                authority = uri.authority
                name = "com.example.FilesProvider"
                packageName = "com.example"
                applicationInfo = ApplicationInfo().apply { packageName = "com.example" }
            }
        shadowOf(context.packageManager).addOrUpdateProvider(provider)
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
    }

    private fun shareIntent(
        uri: Uri?,
        type: String = "application/json",
    ): Intent =
        Intent(Intent.ACTION_SEND, null, context, MainActivity::class.java).apply {
            this.type = type
            if (uri != null) putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun launch(intent: Intent? = null): ActivityScenario<MainActivity> {
        val launched =
            if (intent == null) ActivityScenario.launch(MainActivity::class.java) else ActivityScenario.launch(intent)
        scenario = launched
        return launched
    }

    private fun waitFor(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun activeFile(): File = File(context.filesDir, "plan/active.json")

    private fun nav(label: String) = compose.onNode(hasText(label) and hasClickAction())

    @Test
    fun happy_a_plan_shared_to_the_app_is_confirmed_and_becomes_the_active_plan() {
        serve(shared, planBytes("Shared Plan"))
        launch(shareIntent(shared))

        waitFor("Import this plan?")
        compose.onNodeWithText("Shared Plan").assertIsDisplayed()
        compose.onNodeWithText("5 training days").assertIsDisplayed()
        compose.onNodeWithText("This file was shared to this app by another app.").assertIsDisplayed()
        assertFalse("nothing is written before the user confirms", activeFile().exists())
        compose.confirmImport()

        waitFor("Imported ${iso("Shared Plan")}")
        waitFor("Shared Plan")
        assertTrue(activeFile().isFile)
        nav("Settings").performClick()
        waitFor("Imported plan")
        // The snackbar of the import sits over the lower part of the screen until it times out.
        waitGone("Imported ${iso("Shared Plan")}")
        compose.onNodeWithText("shared-plan").assertIsDisplayed()
    }

    @Test
    fun happy_the_declared_type_of_the_share_does_not_matter() {
        for (type in listOf("text/plain", "application/octet-stream", "text/json")) {
            val uri = Uri.parse("content://com.example.files/doc/$type")
            serve(uri, planBytes("Typed $type"))
            val one = ActivityScenario.launch<MainActivity>(shareIntent(uri, type))

            waitFor("Import this plan?")
            compose.onNodeWithText("Typed $type").assertIsDisplayed()
            one.close()
        }
    }

    @Test
    fun sad_an_invalid_plan_shows_the_first_error_and_leaves_the_active_plan_alone() {
        serve(shared, "{\"schemaVersion\": 2}".encodeToByteArray())
        launch(shareIntent(shared))

        waitFor("This file was not imported")
        compose.onNodeWithText("First problem: This app reads one plan file version only: 1.").assertIsDisplayed()
        compose.onNodeWithText("1 problem found.").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()

        waitFor("Sample Week")
        assertFalse(activeFile().exists())
    }

    @Test
    fun sad_a_share_the_app_cannot_read_says_so() {
        // Nothing is registered for this URI: opening it fails, as a revoked grant does.
        launch(shareIntent(Uri.parse("content://com.example.files/gone")))

        waitFor("The file could not be read")
        assertFalse(activeFile().exists())
    }

    @Test
    fun raging_a_share_with_a_file_uri_or_no_file_is_never_opened() {
        for (hostile in listOf(Uri.parse("file:///sdcard/plan.json"), null)) {
            val one = ActivityScenario.launch<MainActivity>(shareIntent(hostile))

            waitFor("The file could not be read")
            assertFalse(activeFile().exists())
            one.close()
        }
    }

    @Test
    fun corner_a_configuration_change_does_not_import_again_and_keeps_the_question_open() {
        serve(shared, planBytes("Shared Plan"))
        val launched = launch(shareIntent(shared))
        waitFor("Import this plan?")

        launched.recreate()

        // The stream was read once; a second read would have found it drained and refused it.
        waitFor("Import this plan?")
        compose.onNodeWithText("Shared Plan").assertIsDisplayed()
        assertFalse(activeFile().exists())
    }

    @Test
    fun corner_after_the_import_a_recreation_does_not_ask_again() {
        serve(shared, planBytes("Shared Plan"))
        val launched = launch(shareIntent(shared))
        waitFor("Import this plan?")
        compose.confirmImport()
        waitFor("Imported ${iso("Shared Plan")}")

        launched.recreate()

        waitFor("Shared Plan")
        assertEquals(0, compose.onAllNodesWithText("Import this plan?").fetchSemanticsNodes().size)
        assertTrue(activeFile().isFile)
    }

    @Test
    fun corner_a_second_share_while_the_first_is_open_replaces_the_question() {
        val second = Uri.parse("content://com.example.files/doc/2")
        serve(shared, planBytes("First Plan"))
        serve(second, planBytes("Second Plan"))
        val launched = launch(shareIntent(shared))
        waitFor("First Plan")

        launched.onActivity { activity -> deliver(activity, shareIntent(second)) }

        waitFor("Second Plan")
        assertEquals(0, compose.onAllNodesWithText("First Plan").fetchSemanticsNodes().size)
        // The replacing question does not answer a tap meant for the one before.
        compose.onNode(hasText("Import") and hasClickAction()).assertIsNotEnabled()
        compose.confirmImport()
        waitFor("Imported ${iso("Second Plan")}")
        assertTrue(activeFile().readText().contains("Second Plan"))
    }

    @Test
    fun corner_a_message_that_ends_in_a_task_in_the_background_leaves_a_newer_question_open() {
        // The Files app starts a new task for every share, so two activities show the one flow.
        val second = Uri.parse("content://com.example.files/doc/2")
        serve(shared, planBytes("First Plan"))
        serve(second, planBytes("Second Plan"))
        val first = launch(shareIntent(shared))
        waitFor("Import this plan?")
        compose.confirmImport()
        waitFor("Imported ${iso("First Plan")}")
        first.moveToState(Lifecycle.State.CREATED)
        val flow = (context as YawtaApplication).container.importFlow

        val other = ActivityScenario.launch<MainActivity>(shareIntent(second))
        compose.waitUntil(TIMEOUT_MS) { flow.state.value is ImportUiState.Confirm }
        // Far longer than the first activity's snackbar shows its message.
        compose.mainClock.advanceTimeBy(SNACKBAR_WAIT_MS)
        compose.waitForIdle()
        val after = flow.state.value
        other.close()

        // Both files have the id of the plan the first one made active (planBytes), so the question says so.
        assertEquals(
            ImportUiState.Confirm(
                "Second Plan",
                trainingDays = 5,
                items = 9,
                fromShare = true,
                sameIdAs = "First Plan",
            ),
            after,
        )
    }

    @Test
    fun corner_after_process_death_the_share_that_started_the_activity_is_not_read_again() {
        // A new process: a fresh application and flow, and the activity recreated from its saved
        // state with the intent that was already handled before the process died.
        var reads = 0
        val counted =
            object : ByteArrayInputStream(planBytes("Shared Plan")) {
                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    reads++
                    return super.read(buffer, offset, length)
                }
            }
        serve(shared, ByteArray(0))
        shadowOf(context.contentResolver).registerInputStream(shared, counted)
        val flow = (context as YawtaApplication).container.importFlow

        val controller = Robolectric.buildActivity(MainActivity::class.java, shareIntent(shared)).setup(Bundle())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(ImportUiState.Idle, flow.state.value)
        assertEquals(0, reads)
        controller.pause().stop().destroy()
    }

    @Test
    fun corner_an_intent_the_system_delivers_again_from_the_recents_list_imports_nothing() {
        val launched = launch()
        waitFor("Sample Week")
        val again = shareIntent(shared).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        launched.onActivity { activity -> deliver(activity, again) }
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("Import this plan?").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("The file could not be read").fetchSemanticsNodes().size)
    }

    @Test
    fun happy_the_picker_is_asked_for_any_file_and_its_result_starts_the_same_flow() {
        serve(shared, planBytes("Picked Plan"))
        val launched = launch()
        waitFor("Sample Week")
        nav("Settings").performClick()
        compose.onNodeWithText("Import plan").performScrollTo().performClick()

        launched.onActivity { activity ->
            val started = shadowOf(activity).nextStartedActivityForResult
            assertNotNull("the picker was started", started)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
            assertEquals("*/*", started.intent.type)
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(shared))
        }

        waitFor("Import this plan?")
        compose.onNodeWithText("Picked Plan").assertIsDisplayed()
    }

    @Test
    fun raging_a_picker_result_that_names_the_apps_own_storage_is_refused_like_a_share() {
        val own = File(context.filesDir, "private.json").apply { writeBytes(planBytes("Private Plan")) }
        val launched = launch()
        waitFor("Sample Week")
        nav("Settings").performClick()
        compose.onNodeWithText("Import plan").performScrollTo().performClick()

        launched.onActivity { activity ->
            val started = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(own)))
        }

        waitFor("The file could not be read")
        assertEquals(0, compose.onAllNodesWithText("Import this plan?").fetchSemanticsNodes().size)
        assertFalse(activeFile().exists())
    }

    @Test
    fun sad_a_cancelled_pick_imports_and_shows_nothing() {
        val launched = launch()
        waitFor("Sample Week")
        nav("Settings").performClick()
        compose.onNodeWithText("Import plan").performScrollTo().performClick()

        launched.onActivity { activity ->
            val started = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_CANCELED, null)
        }
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("Import this plan?").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("The file could not be read").fetchSemanticsNodes().size)
        assertFalse(activeFile().exists())
    }

    @Test
    fun happy_restoring_the_sample_from_settings_asks_first_and_removes_the_imported_plan() {
        serve(shared, planBytes("Shared Plan"))
        launch(shareIntent(shared))
        waitFor("Import this plan?")
        compose.confirmImport()
        waitFor("Imported ${iso("Shared Plan")}")
        nav("Settings").performClick()
        // The plan is read again off the main thread; restoring is offered once it shows.
        waitFor("Imported plan")
        // The snackbar of the import sits over the lower part of the screen until it times out.
        waitGone("Imported ${iso("Shared Plan")}")
        compose
            .onNodeWithText("Restore sample plan")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        waitFor("Restore the sample plan?")
        assertTrue(activeFile().isFile)

        // Restore answers once the question has been on screen for a moment, like Import.
        val restore = hasText("Restore") and hasClickAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(restore and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(restore).performClick()

        waitFor("The sample plan is active again")
        waitFor("Bundled sample plan")
        assertFalse(activeFile().exists())
    }

    /** What the system does when a share arrives at the running, singleTop activity. */
    private fun deliver(
        activity: MainActivity,
        intent: Intent,
    ) {
        val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.callActivityOnNewIntent(activity, intent)
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val SNACKBAR_WAIT_MS = 40_000L
    }
}
