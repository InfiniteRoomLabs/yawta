package com.infiniteroomlabs.yawta.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.e2e.TrackingFiles.iso
import com.infiniteroomlabs.yawta.ui.log.LOG_LIST_TAG
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.plan.trackedInputTag
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * The acceptance of Phase 7 on a device or an emulator (spec F-20, F-21), never on Robolectric: a
 * weight typed on one day of the week shows as "Last time" on a later day and in the Log. The plan
 * is the test APK's synthetic values plan (the same day every day, so every day of the week has the
 * squat and its weight field), written as the active plan before the app starts; the test removes
 * it and the stores afterwards. No case of spec section 11 names this phase, so this is the one
 * device test that is not a numbered case: the lower layers carry the rest.
 */
@RunWith(AndroidJUnit4::class)
class TrackedValuesLogTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    @Before
    fun startOnTheValuesPlan() = TrackingFiles.installPlan(VALUES_PLAN)

    @After
    fun leaveNothing() = TrackingFiles.clear()

    /** Waits until the Plan screen's list can scroll to a node [matcher] matches, as `TrackingTest` does. */
    private fun see(matcher: SemanticsMatcher) =
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(matcher) }.isSuccess
        }

    private fun seeInLog(matcher: SemanticsMatcher) =
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(LOG_LIST_TAG).performScrollToNode(matcher) }.isSuccess
        }

    /** Selects the day of the week whose button announces a description that starts with [weekday]. */
    private fun select(weekday: String) {
        val button = hasContentDescription("$weekday, ", substring = true)
        see(button)
        compose.onNode(button).performClick()
        // The day plan's title changes with the selection; for today it reads "Today's plan".
        see(hasText("$weekday's plan") or hasText("Today's plan"))
    }

    @Test
    fun happy_a_weight_typed_on_one_day_shows_as_last_time_on_a_later_day_and_in_the_log() {
        TrackingFiles.launch()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(VALUES_PLAN_NAME).fetchSemanticsNodes().isNotEmpty()
        }

        // Monday: the plan's start shows; type a weight over it.
        select("Monday")
        val input = trackedInputTag("squat", "weight")
        see(hasText("No earlier session is logged."))
        compose.onNodeWithTag(input).assertTextEquals("20")
        compose.onNodeWithTag(input).performTextClearance()
        compose.onNodeWithTag(input).performTextInput("42.5")
        // DataStore shows a value before it renames the file into place: wait for the file.
        compose.waitUntil(TIMEOUT_MS) { TrackingFiles.progressText()?.contains("\"weight\":42.5") == true }

        // Tuesday, a later day of the same week: the input carries the weight, and the line says when.
        select("Tuesday")
        see(hasText("Last time: 42.5 ${iso("lbs")} on ", substring = true))
        compose.onNodeWithTag(input).assertTextEquals("42.5")

        // The Log lists the Monday, with the value and that the squat was not marked done.
        compose.onNode(hasText("Log") and hasClickAction()).performClick()
        seeInLog(hasText("${iso("Squat")}: ${iso("Weight")} 42.5 ${iso("lbs")}; not marked done"))
    }

    private companion object {
        const val VALUES_PLAN = "e2e/values.plan.json"
        const val VALUES_PLAN_NAME = "E2E Values Plan"

        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
