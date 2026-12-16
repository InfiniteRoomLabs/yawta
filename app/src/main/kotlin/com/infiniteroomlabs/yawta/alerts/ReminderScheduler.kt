package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Clock

/**
 * Keeps the one reminder alarm and the reminder notification in step with the plan, the settings,
 * the notification permission, and the clock (spec F-15, section 7). There is one place that does
 * it, [inStep], and every trigger calls it: the app's start, the reminder alarm, a change of the
 * settings or of the active plan (an import, a restore of the sample), boot completed, time set, a
 * time zone change, and package replaced. It is idempotent and runs one at a time, each reading the
 * stores afresh, so triggers that arrive together or twice end with one alarm for the current state.
 *
 * What it reads is always the current plan and settings, never what an intent carries. In step means:
 *
 * - While reminders are on and the app may post, the one alarm is set for the next reminder strictly
 *   after now; otherwise, or when no day of the week has a session, no alarm is set.
 * - A reminder notification that shows stays only while it is still true: reminders on, the app may
 *   post, and the current plan has that same session on that date with the same label, start, and
 *   summary. Every path that forgets a reminder (turned off, a plan replaced, the permission gone,
 *   nothing next) therefore removes what a process, maybe one that died since, posted and scheduled.
 * - When the alarm goes off, the reminder it is for is the latest one due at or before now under the
 *   current plan and settings. It is shown only while timely (until 15 minutes after its session
 *   started, `Reminders.isTimely`) and when the same reminder does not show already: an alarm that
 *   comes late, twice, or for a plan that changed meanwhile shows nothing false and no duplicate.
 *   Then the next alarm is set strictly after now, so a reminder never sets itself again.
 * - A settings file that cannot be read (an I/O error) changes nothing: it is not taken for "off".
 *   A platform manager that refuses (a `SecurityException`) leaves the alarm as it was; the next
 *   trigger tries again. A corrupt or very large plan or settings file is the stores' to handle: the
 *   plan store gives the sample without setting the file aside, the settings store resets it.
 *
 * @param plan the current plan; called off the main thread, it never sets a file aside.
 * @param settings the settings store.
 * @param alarm the reminder alarm.
 * @param notices the reminder notification.
 * @param clock the current time and zone; a new value on each call (spec K-05).
 * @param scope where the work runs, off the main thread, for as long as the process lives.
 */
class ReminderScheduler(
    private val plan: () -> Plan,
    private val settings: SettingsStore,
    private val alarm: ReminderAlarm,
    private val notices: ReminderNotices,
    private val clock: () -> Clock,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    /** Brings the alarm and the notification in step; [done] runs once that is done, in any case. */
    fun sync(done: () -> Unit = {}) {
        start(done) { inStep(alarmWentOff = false) }
    }

    /**
     * The reminder alarm went off ([ReminderReceiver]): shows the reminder it is for when that is
     * timely and not shown already, then brings everything in step; [done] runs once that is done.
     */
    fun onAlarm(done: () -> Unit = {}) {
        start(done) { inStep(alarmWentOff = true) }
    }

    /** Brings the alarm and the notification in step and returns once that is done. */
    suspend fun syncNow() {
        mutex.withLock { guarded { inStep(alarmWentOff = false) } }
    }

    private fun start(
        done: () -> Unit,
        work: suspend () -> Unit,
    ) {
        scope.launch {
            try {
                mutex.withLock { guarded(work) }
            } finally {
                done()
            }
        }
    }

    /** Runs [work]; a failure it expects leaves things as they were and does not end the process. */
    private suspend fun guarded(work: suspend () -> Unit) {
        try {
            work()
        } catch (ignored: IOException) {
            // The settings could not be read: an I/O error changes nothing.
        } catch (ignored: SecurityException) {
            // The alarm or the notification manager refused: the next trigger tries again.
        } catch (ignored: IllegalArgumentException) {
            // The same, for a platform that refuses a notification it cannot draw.
        }
    }

    private suspend fun inStep(alarmWentOff: Boolean) {
        val reminders = settings.current().reminders
        val plan = plan()
        val now = clock()
        val on = reminders.enabled && notices.permitted()
        if (alarmWentOff && on) {
            Reminders
                .latest(plan, reminders.leadMinutes, now)
                ?.takeIf { Reminders.isTimely(it, now.instant()) && !notices.shows(it) }
                ?.let(notices::show)
        }
        val next = if (on) Reminders.next(plan, reminders.leadMinutes, now) else null
        if (next == null) alarm.cancel() else alarm.schedule(next.at.toEpochMilli())
        notices.shownDate()?.let { date ->
            val truth = if (on) Reminders.on(plan, reminders.leadMinutes, date, now.zone) else null
            if (truth == null || !notices.shows(truth)) notices.cancel()
        }
    }
}
