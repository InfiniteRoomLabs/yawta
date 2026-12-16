package com.infiniteroomlabs.yawta.ui.plan

import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.schedule.clockText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.util.Locale

/** The Plan screen's text helpers (spec section 5: times in the device's format; section 8). */
class PlanTextTest {
    private val evening = LocalTime.of(18, 0)

    @Test
    fun happy_a_session_time_is_shown_in_the_device_s_12_or_24_hour_pattern() {
        assertEquals("6:00 PM", clockText(evening, "h:mm a", Locale.US))
        assertEquals("18:00", clockText(evening, "HH:mm", Locale.US))
    }

    @Test
    fun corner_a_pattern_java_time_refuses_falls_back_to_the_plain_12_or_24_hour_form() {
        // Locale tok's ICU patterns for the skeletons "Hm" and "hm" (Phase 4 review gate).
        assertEquals("18:00", clockText(evening, "#HH:mm", Locale.US))
        assertEquals("6:00 PM", clockText(evening, "#h:mm B", Locale.US))
        assertEquals("6:00 PM", clockText(evening, "{K:mm a}", Locale.US))
    }

    @Test
    fun corner_a_pattern_that_asks_a_time_for_a_date_falls_back_as_well() {
        // java.time reads the pattern, and then a time has no year to give it.
        assertEquals("18:00", clockText(evening, "yyyy HH:mm", Locale.US))
    }

    @Test
    fun raging_plan_text_is_isolated_with_a_first_strong_isolate() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE)

        assertEquals(listOf(0x2068, 0x202E, 'y'.code, 0x2069), isolate("${override}y").map { it.code })
        assertEquals(listOf(0x2068, 0x2069), isolate("").map { it.code })
    }

    @Test
    fun raging_plan_text_cannot_close_or_leave_open_the_isolate_around_it() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE)
        val pop = Char(0x2069)
        val ltr = Char(0x2066)

        // A stray pop directional isolate is dropped, so the override stays inside the isolate.
        assertEquals(listOf(0x2068, 'A'.code, 0x202E, 'B'.code, 0x2069), isolate("A$pop${override}B").map { it.code })
        // An isolate the text opens is closed before the app's own words.
        assertEquals(listOf(0x2068, 'x'.code, 0x2066, 0x2069, 0x2069), isolate("x$ltr").map { it.code })
        // A balanced pair is kept as written.
        assertEquals(listOf(0x2068, 0x2066, 'x'.code, 0x2069, 0x2069), isolate("${ltr}x$pop").map { it.code })
    }

    private companion object {
        // A code point, so no direction control is written into this source, raw or escaped.
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
    }
}
