package com.infiniteroomlabs.yawta.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The launcher activity on Robolectric, with the app's own container, store, and clock. */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun happy_launching_the_app_shows_the_bundled_sample_plan_and_today() {
        val activity = compose.activity

        // Spec K-14 locks the launcher label to this literal.
        assertEquals("yawta", activity.applicationInfo.loadLabel(activity.packageManager).toString())
        assertNotNull((activity.application as YawtaApplication).container)
        waitForThePlan()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        compose.onNodeWithText("Today is ", substring = true).assertIsDisplayed()
    }

    @Test
    fun happy_resuming_the_activity_keeps_the_plan_on_screen() {
        waitForThePlan()

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.onNodeWithText("Sample Week").assertIsDisplayed()
    }

    /** The plan store is read on a background thread; wait until its result is on screen. */
    private fun waitForThePlan() =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText("Sample Week").fetchSemanticsNodes().isNotEmpty() }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
