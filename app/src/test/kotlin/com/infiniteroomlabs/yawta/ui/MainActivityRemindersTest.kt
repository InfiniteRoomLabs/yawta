package com.infiniteroomlabs.yawta.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ProviderInfo
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.alerts.ReminderIntents
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.plan.PlanViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.io.ByteArrayInputStream

/**
 * The reminders in the running app on Robolectric, with the app's own container: a tap on a
 * reminder brings the Plan screen back on today (spec F-15), and the one-time question after an
 * import of a plan with a session (spec section 7, K-22).
 */
@RunWith(AndroidJUnit4::class)
class MainActivityRemindersTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container get() = (context as YawtaApplication).container
    private var controller: ActivityController<MainActivity>? = null

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun waitFor(text: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun nav(label: String) = compose.onNode(hasText(label) and hasClickAction())

    /** The activity's own view model's state: the provider returns the instance the activity holds. */
    private fun ready(activity: MainActivity): PlanUiState.Ready =
        ViewModelProvider(activity, PlanViewModel.factory(container))[PlanViewModel::class.java].state.value
            as PlanUiState.Ready

    @Test
    fun happy_a_tap_on_a_reminder_brings_back_the_plan_screen_on_today() {
        val started = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = started
        waitFor("Sample Week")
        val today = ready(started.get()).today
        // Another day of the week, then another screen.
        val other = if (today.dayOfWeek.value == 1) "Tuesday" else "Monday"
        compose.onNode(hasContentDescription(other, substring = true)).performClick()
        compose.waitUntil(TIMEOUT_MS) { ready(started.get()).selected != today }
        nav("Settings").performClick()
        waitFor("Import plan")

        started.newIntent(Intent(ReminderIntents.ACTION_SHOW_TODAY).setClass(context, MainActivity::class.java))

        compose.waitUntil("the Plan screen on today", TIMEOUT_MS) {
            ready(started.get()).selected == today &&
                compose.onAllNodesWithText("Import plan").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag(PLAN_LIST_TAG).assertExists()
    }

    @Test
    fun corner_an_import_of_a_plan_with_a_session_asks_once_and_turn_on_asks_for_the_permission() {
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val shared = Uri.parse("content://com.example.files/doc/1")
        val provider =
            ProviderInfo().apply {
                authority = shared.authority
                name = "com.example.FilesProvider"
                packageName = "com.example"
                applicationInfo = ApplicationInfo().apply { packageName = "com.example" }
            }
        shadowOf(context.packageManager).addOrUpdateProvider(provider)
        val bytes = PlanFixtures.bytesOf(PlanFixtures.renamed("shared-plan", "Shared Plan"))
        shadowOf(context.contentResolver).registerInputStream(shared, ByteArrayInputStream(bytes))
        val share =
            Intent(Intent.ACTION_SEND, null, context, MainActivity::class.java).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, shared)
            }
        val started = Robolectric.buildActivity(MainActivity::class.java, share).setup()
        controller = started

        waitFor("Import this plan?")
        compose.confirmImport()
        waitFor("Turn on session reminders?")
        val turnOn = hasText("Turn on") and hasClickAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(turnOn and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This plan has session times.", substring = true).assertIsDisplayed()
        compose.onNode(turnOn).performClick()

        compose.waitUntil(TIMEOUT_MS) { shadowOf(started.get()).lastRequestedPermission != null }
        compose.waitUntil(TIMEOUT_MS) {
            runBlocking { withTimeout(TIMEOUT_MS) { container.settingsStore.current() } }.reminders.enabled
        }
        val settings = runBlocking { withTimeout(TIMEOUT_MS) { container.settingsStore.current() } }
        assertTrue("asked once, ever", settings.reminders.promptShown)
        assertEquals(
            listOf(Manifest.permission.POST_NOTIFICATIONS),
            shadowOf(started.get()).lastRequestedPermission.requestedPermissions.toList(),
        )
        assertNotEquals(0, compose.onAllNodesWithText("Shared Plan").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Turn on session reminders?").fetchSemanticsNodes().size)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
