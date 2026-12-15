package com.infiniteroomlabs.yawta.ui

import android.app.Activity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.e2e.TrackingFiles.iso
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * E2E-02 (spec section 11), on a device or an emulator, never on Robolectric: tapping set circles
 * and a check toggle on the installed app updates the day's progress, next up, and the week strip,
 * and all of it is still there after the activity is recreated. The plan is the test APK's
 * synthetic tracking plan (the same day every day, so today always has items), written as the
 * active plan before the app starts; the test removes it and the stores afterwards.
 */
@RunWith(AndroidJUnit4::class)
class TrackingTest {
    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    @Before
    fun startOnTheTrackingPlan() = TrackingFiles.installPlan()

    @After
    fun leaveNothing() = TrackingFiles.clear()

    /**
     * Waits until the Plan screen's list can scroll to a node [matcher] matches: the list composes
     * only what is near the screen, so a node that is not near it is not there to be found.
     */
    private fun see(matcher: SemanticsMatcher) =
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(matcher) }.isSuccess
        }

    private fun see(text: String) = see(hasText(text))

    private fun tap(matcher: SemanticsMatcher) {
        see(matcher)
        compose.onNode(matcher).performClick()
    }

    /** Today's button in the week strip announces [description] exactly. */
    private fun todayAnnounces(description: String) =
        see(
            SemanticsMatcher("announces '$description'") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull() == description
            },
        )

    @Test
    fun happy_tapping_sets_and_checks_updates_progress_next_up_and_the_week_strip_and_survives_recreation() {
        TrackingFiles.launch()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(TrackingFiles.PLAN_NAME).fetchSemanticsNodes().isNotEmpty()
        }
        val today = todayName()
        see("Next up: ${iso("Squat")}.")
        todayAnnounces("$today, ${iso("Day")}, today")
        see("0 of 2 done")

        // The sets item shows two circles (the plan's default choice); both make it done.
        tap(hasContentDescription("Set 1 of 2, not done"))
        see(hasContentDescription("Set 1 of 2, done"))
        tap(hasContentDescription("Set 2 of 2, not done"))
        see(hasContentDescription("Set 2 of 2, done"))
        see("1 of 2 done")
        see("Next up: ${iso("Stretch")}.")

        // The check item.
        tap(hasText("Mark done"))
        see(hasText("Done"))
        see("2 of 2 done")
        see("Everything is done for today.")
        todayAnnounces("$today, ${iso("Day")}, today, complete")

        // A recreation (as on rotation) builds the screen again, from the stores.
        val before = resumedActivity()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { before.recreate() }
        compose.waitUntil(TIMEOUT_MS) { resumedActivityOrNull()?.let { it !== before } == true }
        see("Everything is done for today.")
        todayAnnounces("$today, ${iso("Day")}, today, complete")
        see("2 of 2 done")
        compose.onNodeWithText("2 of 2 done").assertIsDisplayed()
        see(hasContentDescription("Set 2 of 2, done"))
        see(hasText("Done"))
        compose.waitUntil(TIMEOUT_MS) {
            TrackingFiles.progressText()?.let { "\"squat\":2" in it && "\"stretch\":1" in it } == true
        }
    }

    /** The weekday the app shows as today: the one whose button announces ", today". */
    private fun todayName(): String {
        see(hasContentDescription(", today", substring = true))
        return compose
            .onNode(hasContentDescription(", today", substring = true))
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .single()
            .substringBefore(", ")
    }

    private fun resumedActivityOrNull(): Activity? {
        var found: Activity? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).singleOrNull()
        }
        return found
    }

    private fun resumedActivity(): Activity = checkNotNull(resumedActivityOrNull()) { "no resumed activity" }

    private companion object {
        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
    }
}
