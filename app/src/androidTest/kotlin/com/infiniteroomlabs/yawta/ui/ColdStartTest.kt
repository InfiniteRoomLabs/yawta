package com.infiniteroomlabs.yawta.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * E2E-01 (spec section 11), on a device or an emulator, never on Robolectric: a cold start of the
 * installed app, through its launcher entry, shows the bundled sample plan and today. `am
 * instrument` starts the app in a fresh process with no imported plan, so this is the first
 * activity of that process: the coldest start an instrumented test can make. UiAutomator reads
 * the screen as the system shows it; the Compose rule reads the app's own node tree. Animations
 * are off (`testOptions.animationsDisabled`) and nothing retries. The sample plan banner (spec
 * F-14) is part of the case since Phase 5.
 */
@RunWith(AndroidJUnit4::class)
class ColdStartTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule(LABEL)).around(compose)

    // The orchestrator keeps the app's data between tests: start with no imported plan and no
    // stored progress, whatever a test before this one left.
    @Before
    fun startOnTheSample() = TrackingFiles.clear()

    @Test
    fun happy_a_cold_start_shows_the_sample_plan_and_today() =
        uiAutomator {
            val context = instrumentation.targetContext
            val packages = context.packageManager
            val launch = checkNotNull(packages.getLaunchIntentForPackage(context.packageName)) { "no launcher entry" }
            val entry = checkNotNull(packages.resolveActivity(launch, 0)) { "the launcher entry resolves to nothing" }
            // Spec K-14: the launcher shows exactly this label.
            assertEquals(LABEL, entry.loadLabel(packages).toString())

            // The weekday around the start, in case the test runs across midnight.
            val before = weekday()
            // What a launcher does. Not UiAutomator's startApp: it starts activities through a
            // local shell-server socket, and the app's process, which this instrumentation runs
            // in, has no INTERNET permission (spec C-2), so opening that socket fails.
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))

            assertTrue("the app did not come to the foreground", waitForAppToBeVisible(context.packageName, TIMEOUT_MS))
            // The plan store is read on a background thread (about five seconds on the managed
            // device). The Compose rule drives recomposition only while the test waits through
            // it; UiAutomator's own waits would leave the screen at "Loading the plan" for good.
            compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(SAMPLE_PLAN).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            // What the system shows, read as the system reads it.
            onElement(TIMEOUT_MS) { textAsString() == SAMPLE_PLAN }
            onElement(TIMEOUT_MS) { textAsString()?.startsWith("Today is ") == true }
            val today =
                setOf(before, weekday()).single {
                    compose.onAllNodesWithText("Today is $it").fetchSemanticsNodes().isNotEmpty()
                }
            compose.onNodeWithText(SAMPLE_PLAN).assertIsDisplayed()
            compose.onNodeWithText("Today is $today").assertIsDisplayed()
            compose.onNodeWithContentDescription(", today", substring = true).assertIsSelected()
            // The bundled sample is active, and the screen says where to import a plan (spec F-14).
            compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(BANNER))
            compose.onNodeWithText(BANNER).assertIsDisplayed()
        }

    /** Today's weekday as the app names it. */
    private fun weekday(): String = LocalDate.now().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

    private companion object {
        const val LABEL = "yawta"

        // The name of the bundled sample plan (docs/reference/sample.plan.json).
        const val SAMPLE_PLAN = "Sample Week"
        const val BANNER = "Sample plan. Import your own in Settings."

        // A wait returns as soon as its condition holds; this only bounds a slow emulator
        // (software rendering on a CI runner).
        const val TIMEOUT_MS = 30_000L
    }
}
