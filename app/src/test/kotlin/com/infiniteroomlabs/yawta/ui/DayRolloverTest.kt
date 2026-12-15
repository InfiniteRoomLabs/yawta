package com.infiniteroomlabs.yawta.ui

import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import java.util.TimeZone

/**
 * Day rollover (spec F-16) through the real activity, its container, and its clock: the device's
 * time zone moves from Pago Pago (UTC-11) to Kiritimati (UTC+14), 25 hours apart, so the local
 * date is always another one, and the system's broadcast reaches the screen while it is visible,
 * or the screen catches up when it is visible again.
 *
 * This is the one place in the unit tests that reads the real clock: `todayIn` asks the system for
 * the current date in a zone, since the activity's container makes its own system clock, and the
 * zones are 25 hours apart so that date is never the same in both whenever the test runs.
 */
@RunWith(AndroidJUnit4::class)
class DayRolloverTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DefaultZone(WEST)).around(compose)

    /** The device's time zone is [zone] while a test runs, and the one before it afterwards. */
    private class DefaultZone(
        private val zone: String,
    ) : ExternalResource() {
        private var before: TimeZone? = null

        override fun before() {
            before = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
        }

        override fun after() {
            TimeZone.setDefault(before)
        }
    }

    /** "Today is <weekday>" as the card says it in [zone] now. */
    private fun todayIn(zone: String): String =
        "Today is " + LocalDate.now(ZoneId.of(zone)).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun moveTo(zone: String) = TimeZone.setDefault(TimeZone.getTimeZone(zone))

    @Test
    fun edge_a_time_zone_change_moves_today_on_the_visible_screen_at_once() {
        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(WEST)) }

        moveTo(EAST)
        compose.activity.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))

        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(EAST)) }
        assertEquals(Lifecycle.State.RESUMED, compose.activity.lifecycle.currentState)
    }

    @Test
    fun edge_a_clock_or_zone_change_while_the_screen_is_away_shows_when_it_is_visible_again() {
        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(WEST)) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        moveTo(EAST)
        // Not registered while stopped: this one reaches nothing.
        compose.activity.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(EAST)) }
    }

    @Test
    fun corner_without_a_broadcast_a_visible_screen_keeps_the_day_it_shows() {
        // The screen reads the clock when the system says the date may have changed, and not
        // otherwise; a zone change without its broadcast is only seen at the next tick.
        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(WEST)) }
        val shown = todayIn(WEST)

        moveTo(EAST)
        compose.waitForIdle()

        assertEquals(true, shows(shown))
        compose.activity.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        compose.waitUntil(TIMEOUT_MS) { shows(todayIn(EAST)) }
    }

    private companion object {
        const val WEST = "Pacific/Pago_Pago"
        const val EAST = "Pacific/Kiritimati"
        const val TIMEOUT_MS = 10_000L
    }
}
