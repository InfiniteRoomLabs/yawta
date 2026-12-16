package com.infiniteroomlabs.yawta.domain.timer

/**
 * The monotonic time since the device booted, in milliseconds (spec K-05, section 7): it never
 * jumps when the clock or the time zone is set, and it starts again from zero after a reboot. A
 * timer's end is a point on this time, so a clock change during a timer does not move it.
 */
fun interface ElapsedTime {
    /** The milliseconds since boot. */
    fun nowMs(): Long
}

/**
 * How many times the device has booted (spec section 6, 7), or null when it cannot be read. A timer
 * keeps the count it started under, so a timer from an earlier boot is recognized and discarded.
 */
fun interface BootCount {
    /** The current boot count, or null. */
    fun current(): Int?
}

/**
 * The one active timer of the app (spec F-10, section 6): a countdown with a label and a duration,
 * whose end is a point on [ElapsedTime].
 *
 * @property label what the timer is for: an item timer's label, or the rest timer's own word.
 * @property seconds the duration, [MIN_SECONDS] to [MAX_SECONDS] (the plan format's limits).
 * @property endsAtMs the elapsed time at which it ends.
 * @property bootCount the boot count when it started, or null when that could not be read.
 */
data class Timer(
    val label: String,
    val seconds: Int,
    val endsAtMs: Long,
    val bootCount: Int?,
) {
    init {
        require(label.isNotEmpty()) { "a timer has a label" }
        require(seconds in MIN_SECONDS..MAX_SECONDS) { "a timer lasts 1 to 3600 seconds, not $seconds" }
        require(endsAtMs >= seconds * MS_PER_SECOND) { "a timer cannot start before boot" }
    }

    /** The duration in milliseconds. */
    val durationMs: Long get() = seconds * MS_PER_SECOND

    /** The elapsed time at which it started. */
    val startedAtMs: Long get() = endsAtMs - durationMs

    /** The milliseconds left at [nowMs], from the whole duration down to 0 at the end and after it. */
    fun remainingMs(nowMs: Long): Long = (endsAtMs - nowMs).coerceIn(0L, durationMs)

    /** Whether it has ended at [nowMs]. */
    fun isFinished(nowMs: Long): Boolean = nowMs >= endsAtMs

    /** The part of the duration that has passed at [nowMs], 0 at the start to 1 at the end (F-10's progress). */
    fun elapsedFraction(nowMs: Long): Float = 1f - remainingMs(nowMs).toFloat() / durationMs

    /** The limits and how a timer starts. */
    companion object {
        /** The shortest timer, one second (the plan format's minimum). */
        const val MIN_SECONDS = 1

        /** The longest timer, one hour (the plan format's maximum for an item timer; a rest is at most 600). */
        const val MAX_SECONDS = 3600

        /** Milliseconds in a second. */
        const val MS_PER_SECOND = 1000L

        /** A timer of [seconds] with [label] that starts at [nowMs], under [bootCount]. */
        fun start(
            label: String,
            seconds: Int,
            nowMs: Long,
            bootCount: Int?,
        ): Timer = Timer(label, seconds, nowMs + seconds * MS_PER_SECOND, bootCount)
    }
}

/** What the app shows of its one timer (spec F-10). */
sealed interface TimerStatus {
    /** No timer: the bar is hidden. */
    data object Idle : TimerStatus

    /**
     * A timer counts down.
     *
     * @property timer the timer.
     */
    data class Running(
        val timer: Timer,
    ) : TimerStatus

    /**
     * A timer ended a moment ago: the bar reads "<label> finished" until it hides
     * ([TimerDisplay.HIDE_AFTER_MS]) or a new timer starts.
     *
     * @property timer the timer that ended.
     */
    data class Finished(
        val timer: Timer,
    ) : TimerStatus
}

/** What becomes of the stored timer when the app starts (spec section 7, lifecycle rules). */
sealed interface StoredTimerFate {
    /** Nothing is stored. */
    data object None : StoredTimerFate

    /**
     * It is from an earlier boot (or could only be, as a stored end that puts its start after now):
     * it is discarded, since a timer does not survive a reboot (spec F-10).
     */
    data object EarlierBoot : StoredTimerFate

    /** Its end has passed: it is cleared. */
    data object Ended : StoredTimerFate

    /**
     * It still runs: its countdown resumes.
     *
     * @property timer the stored timer.
     */
    data class Resume(
        val timer: Timer,
    ) : StoredTimerFate
}

/** The rules of the one timer that do not depend on the screen (spec F-10, section 7). */
object TimerRules {
    /**
     * What becomes of [stored] when the app starts at [nowMs] under [bootCount] (spec section 7): a
     * timer from an earlier boot is discarded, one whose end has passed is cleared, a running one
     * resumes. A timer whose start lies after now is from an earlier boot (the elapsed time starts
     * again at boot) or was never started by this app, so it is discarded too: this is what keeps
     * a stored end far in the future from showing a timer nobody started. When the boot count
     * cannot be read, it is the only check against an earlier boot, and it finds only a timer that
     * started later in its boot than now is in this one; an earlier one resumes.
     */
    fun onStart(
        stored: Timer?,
        nowMs: Long,
        bootCount: Int?,
    ): StoredTimerFate =
        when {
            stored == null -> StoredTimerFate.None
            stored.bootCount != bootCount || stored.startedAtMs > nowMs -> StoredTimerFate.EarlierBoot
            stored.isFinished(nowMs) -> StoredTimerFate.Ended
            else -> StoredTimerFate.Resume(stored)
        }
}
