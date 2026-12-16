package com.infiniteroomlabs.yawta.domain.timer

/**
 * A duration in whole minutes and the seconds left over, for the wording of a Start button (spec
 * F-09): 90 seconds are 1 minute and 30 seconds, read "Start 1 minute 30 seconds"; the screen
 * words each part in the user's language and leaves out a part that is 0.
 *
 * @property minutes whole minutes, 0 or more.
 * @property seconds the seconds left over, 0 to 59.
 */
data class DurationParts(
    val minutes: Int,
    val seconds: Int,
)

/** How the timer is shown (spec F-09, F-10). */
object TimerDisplay {
    /** How long the bar keeps "<label> finished" before it hides, unless a new timer started (spec F-10). */
    const val HIDE_AFTER_MS = 4_000L

    /** How long the device vibrates once when a timer ends while the app is in the foreground (spec F-10). */
    const val VIBRATION_MS = 200L

    private const val SECONDS_PER_MINUTE = 60

    /**
     * The remaining time as `m:ss` (spec F-10): the ceiling of the remaining seconds, so a timer of
     * 60 seconds reads 1:00 at its start and 0:01 in its last second, and 0:00 at the end. Minutes
     * are not capped at 59: an hour reads 60:00. Digits are ASCII, as the reference page shows them.
     */
    fun clock(remainingMs: Long): String {
        val ms = remainingMs.coerceAtLeast(0L)
        // The ceiling, without adding to a value that may be as large as a Long holds.
        val seconds = ms / Timer.MS_PER_SECOND + if (ms % Timer.MS_PER_SECOND == 0L) 0 else 1
        val minutes = seconds / SECONDS_PER_MINUTE
        val rest = seconds % SECONDS_PER_MINUTE
        return "$minutes:${rest.toString().padStart(2, '0')}"
    }

    /** [seconds] split into whole minutes and the seconds left over (spec F-09). */
    fun parts(seconds: Int): DurationParts {
        require(seconds >= 0) { "a duration is not negative: $seconds" }
        return DurationParts(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
    }
}
