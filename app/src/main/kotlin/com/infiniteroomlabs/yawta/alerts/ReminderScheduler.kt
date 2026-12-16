package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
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
 *   summary, which started less than 15 minutes ago. Every path that forgets a reminder (turned off,
 *   a plan replaced, the permission gone, nothing next) therefore removes what a process, maybe one
 *   that died since, posted and scheduled.
 * - The reminder of now is the latest one due at or before now under the current plan and settings.
 *   Every step, not only the alarm's, shows it while it is timely (until 15 minutes after its session
 *   started, `Reminders.isTimely`) and was not handled before: the last one handled is stored by its
 *   session ([ReminderId]). So none is lost to a trigger that comes between its time and its alarm, or
 *   to a phone that was off, and an alarm that comes late, twice, or for a plan that changed meanwhile
 *   shows nothing false and no duplicate. The next alarm is always set strictly after now.
 * - A settings file that cannot be read (an I/O error) changes nothing: it is not taken for "off".
 *   A platform manager that refuses (a `SecurityException`) leaves the alarm as it was; the next
 *   trigger tries again. A corrupt or very large plan or settings file is the stores' to handle: the
 *   plan store gives no plan and leaves the file for the screen (then no alarm is set and nothing
 *   shows until the screen has set it aside), the settings store resets it.
 *
 * @param plan the current plan, or null when the stored one is unreadable; called off the main
 *   thread, it never sets a file aside.
 * @param settings the settings store.
 * @param alarm the reminder alarm.
 * @param notices the reminder notification.
 * @param clock the current time and zone; a new value on each call (spec K-05).
 * @param scope where the work runs, off the main thread, for as long as the process lives.
 */
class ReminderScheduler(
    private val plan: () -> Plan?,
    private val settings: SettingsStore,
    private val alarm: ReminderAlarm,
    private val notices: ReminderNotices,
    private val clock: () -> Clock,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    // The last reminder this process posted; read and written inside the mutex.
    private var posted: ReminderId? = null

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
        val stored = settings.current()
        if (!stored.reminders.enabled) {
            // The plan is not read: its parse holds the lock that the screen's own read waits for.
            alarm.cancel()
            notices.cancel()
            return
        }
        val plan = plan()
        if (plan == null) {
            // The stored plan is unreadable and the user has not been told: nothing true to remind of.
            alarm.cancel()
            notices.cancel()
            return
        }
        // One moment for the whole step, so no reminder falls between two reads of the clock.
        val now = clock().let { Clock.fixed(it.instant(), it.zone) }
        val lead = stored.reminders.leadMinutes
        val permitted = notices.permitted()
        // The next alarm first: a post that fails must not end the chain of alarms.
        val next = if (permitted) Reminders.next(plan, lead, now) else null
        if (next == null) alarm.cancel() else alarm.schedule(next.at.toEpochMilli())
        // What is no longer true goes before the post. Read after it, the system may still report the
        // reminder before, and removing that one takes the new one with it: they share one id.
        notices.shownDate()?.let { date ->
            val truth = Reminders.on(plan, lead, date, now.zone)?.takeUnless { Reminders.isAhead(it.id, now) }
            val stays = permitted && truth != null && Reminders.isTimely(truth, now.instant()) && notices.shows(truth)
            if (!stays) notices.cancel()
        }
        Reminders.latest(plan, lead, now)?.let { latest ->
            // Reminders were just turned on: the one whose time has passed counts as handled, unless
            // its alarm is what runs this step.
            val turnedOn = stored.lastReminder == null && !alarmWentOff
            post(latest, stored.lastReminder, permitted && !turnedOn, now)
        }
    }

    /**
     * Shows [latest] when that is [allowed], it is timely, and it was not handled before: it is not
     * the session [last] stored, not the one this process posted (a store that cannot be written must
     * not bring it back at every start), and it does not show. Then stores it as the last one handled.
     * A session that is still ahead of now was handled on another clock or in another zone, and counts
     * for nothing.
     */
    private suspend fun post(
        latest: Reminder,
        last: ReminderId?,
        allowed: Boolean,
        now: Clock,
    ) {
        posted = posted?.takeUnless { Reminders.isAhead(it, now) }
        val handled = last == latest.id || posted == latest.id || notices.shows(latest)
        val show = allowed && !handled && Reminders.isTimely(latest, now.instant())
        if (show) {
            notices.show(latest)
            posted = latest.id
        }
        val stale = last == null || Reminders.isAhead(last, now)
        if (last != latest.id && (show || stale)) settings.setLastReminder(latest.id)
    }
}
