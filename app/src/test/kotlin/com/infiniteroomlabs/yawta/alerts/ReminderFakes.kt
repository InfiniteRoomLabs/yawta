package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import java.time.LocalDate

/** A reminder alarm that remembers the one alarm it would have set, as the alarm manager replaces it. */
class FakeReminderAlarm : ReminderAlarm {
    /** The wall-clock instant of the alarm that is set, in epoch milliseconds, or null. */
    var at: Long? = null

    /** How many times an alarm was set. */
    var scheduled = 0

    override fun schedule(atEpochMs: Long) {
        at = atEpochMs
        scheduled++
    }

    override fun cancel() {
        at = null
    }

    /** The alarm goes off: the alarm manager forgets it before the app hears of it, as it does. */
    fun goOff() {
        at = null
    }
}

/**
 * The reminder notification in memory, as one notification id keeps it: what shows, and every post.
 * What a reminder "says" is its date, its day type's label and summary, and its start.
 */
class FakeReminderNotices : ReminderNotices {
    /** Whether the app may post. */
    var permittedNow = true

    /** The reminder that shows, or null. */
    var shown: Reminder? = null

    /** Every reminder posted, in order. */
    val posted = mutableListOf<Reminder>()

    override fun permitted(): Boolean = permittedNow

    override fun show(reminder: Reminder) {
        if (!permittedNow) return
        shown = reminder
        posted += reminder
    }

    override fun shownDate(): LocalDate? = shown?.date

    override fun shows(reminder: Reminder): Boolean = shown?.let { sameText(it, reminder) } == true

    override fun cancel() {
        shown = null
    }

    private fun sameText(
        one: Reminder,
        other: Reminder,
    ): Boolean =
        one.date == other.date &&
            one.start == other.start &&
            one.dayType.label == other.dayType.label &&
            one.dayType.summary == other.dayType.summary
}
