package com.infiniteroomlabs.yawta.alerts

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Whether the app is in the foreground (spec section 7): at least one activity started. */
@RunWith(AndroidJUnit4::class)
class AppForegroundTest {
    private val foreground = AppForeground()

    private class Screen(
        private val rotating: Boolean = false,
    ) : Activity() {
        override fun isChangingConfigurations(): Boolean = rotating
    }

    @Test
    fun happy_the_app_is_in_the_foreground_while_an_activity_is_started() {
        val screen = Screen()
        assertFalse(foreground.isForeground.value)

        foreground.onActivityStarted(screen)
        assertTrue(foreground.isForeground.value)
        foreground.onActivityStopped(screen)

        assertFalse(foreground.isForeground.value)
    }

    @Test
    fun edge_a_rotation_does_not_leave_the_foreground() {
        val old = Screen(rotating = true)
        val new = Screen()
        foreground.onActivityStarted(old)

        foreground.onActivityStopped(old)
        assertTrue("stopped for a configuration change", foreground.isForeground.value)
        foreground.onActivityDestroyed(old)
        assertTrue(foreground.isForeground.value)
        foreground.onActivityStarted(new)

        assertTrue(foreground.isForeground.value)
    }

    @Test
    fun corner_two_activities_of_two_shares_keep_the_foreground_until_both_stop() {
        val first = Screen()
        val second = Screen()
        foreground.onActivityStarted(first)
        foreground.onActivityStarted(second)

        foreground.onActivityStopped(first)
        assertTrue(foreground.isForeground.value)
        foreground.onActivityStopped(second)

        assertFalse(foreground.isForeground.value)
    }

    @Test
    fun raging_more_stops_than_starts_never_count_below_none() {
        val screen = Screen()
        foreground.onActivityStopped(screen)
        foreground.onActivityStopped(screen)

        foreground.onActivityStarted(screen)
        assertTrue(foreground.isForeground.value)
        foreground.onActivityStopped(screen)

        assertFalse(foreground.isForeground.value)
    }
}
