package com.infiniteroomlabs.yawta.ui

import android.os.Process
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * E2E-03 (spec section 11): state written by one instrumentation run is present in a second run
 * after the app's process was killed. The Android Test Orchestrator (`app/build.gradle.kts`) starts
 * each test with an `am instrument` of its own, which kills the app's process before it starts the
 * next one, and keeps the app's data; the tests run in name order, so the first half always runs
 * just before the second. The first half marks a set on the synthetic tracking plan, waits until
 * the progress file holds it, and leaves its process id behind; the second checks that it runs in
 * another process and that the set is still marked, then removes everything. The `e2e` gate step
 * fails unless both halves ran and passed (`scripts/check.sh`).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ProcessDeathTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    /** Where the first half leaves the process id it ran in. */
    private val marker: File
        get() = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "e2e-03.pid")

    private fun see(matcher: SemanticsMatcher) =
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(matcher) }.isSuccess
        }

    private fun startTheApp() {
        TrackingFiles.launch()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(TrackingFiles.PLAN_NAME).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun edge_a_first_run_marks_a_set_and_its_process_ends() {
        marker.delete()
        TrackingFiles.installPlan()
        startTheApp()

        see(hasContentDescription("Set 1 of 2, not done"))
        compose.onNode(hasContentDescription("Set 1 of 2, not done")).performClick()
        see(hasContentDescription("Set 1 of 2, done"))
        // The screen shows a new count before DataStore renames the written file into place.
        compose.waitUntil(TIMEOUT_MS) { TrackingFiles.progressText()?.contains("\"squat\":1") == true }

        marker.writeText(Process.myPid().toString())
    }

    @Test
    fun edge_b_a_second_run_after_the_process_was_killed_shows_the_set() {
        try {
            assertTrue("the first half of E2E-03 did not run before this one", marker.isFile)
            val first = marker.readText().trim().toInt()
            assertNotEquals("the first half ran in this same process", first, Process.myPid())

            startTheApp()

            see(hasContentDescription("Set 1 of 2, done"))
            see(hasContentDescription("Set 2 of 2, not done"))
            see(hasText("0 of 2 done"))
        } finally {
            marker.delete()
            TrackingFiles.clear()
        }
    }

    private companion object {
        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
