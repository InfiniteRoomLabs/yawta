package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.data.withReminders
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
import com.infiniteroomlabs.yawta.domain.timer.Timer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.IOException

/** A timer store in memory; [failing] makes every write fail as a full disk would. */
class FakeTimerStore(
    initial: Timer? = null,
) : TimerStore {
    /** What is stored. */
    val stored = MutableStateFlow(initial)

    /** Whether writes fail with [IOException]. */
    var failing = false

    /** When set, a read waits until it completes, as the first read of a process waits for the disk. */
    var gate: CompletableDeferred<Unit>? = null

    override val timer =
        flow {
            gate?.await()
            emitAll(stored)
        }

    override suspend fun save(timer: Timer) {
        if (failing) throw IOException("disk full")
        stored.value = timer
    }

    override suspend fun clear(only: Timer?) {
        if (failing) throw IOException("disk full")
        if (only == null || stored.value == only) stored.value = null
    }
}

/** A settings store in memory; [unreadable] makes [current] fail as an I/O error would. */
class FakeSettingsStore(
    initial: Settings = Settings(),
) : SettingsStore {
    /** What is stored. */
    val stored = MutableStateFlow(initial)

    /** When set, a read waits until it completes, as the first read of a process waits for the disk. */
    var gate: CompletableDeferred<Unit>? = null

    /** Whether [setLastReminder] fails with [IOException]. */
    var failing = false

    /** Whether [current] fails with [IOException]. */
    var unreadable = false

    override val settings =
        flow {
            gate?.await()
            emitAll(stored)
        }

    override suspend fun setSetsChoice(
        planId: String,
        value: Int,
    ) {
        stored.value = stored.value.copy(setsChoice = stored.value.setsChoice + (planId to value))
    }

    override suspend fun setTimerSound(enabled: Boolean) {
        stored.value = stored.value.copy(timerSound = enabled)
    }

    override suspend fun current(): Settings {
        gate?.await()
        if (unreadable) throw IOException("unreadable")
        return stored.value
    }

    override suspend fun setReminders(enabled: Boolean) {
        stored.value = stored.value.withReminders(enabled)
    }

    override suspend fun setLastReminder(id: ReminderId) {
        if (failing) throw IOException("disk full")
        stored.value = stored.value.copy(lastReminder = id)
    }

    override suspend fun setReminderLead(minutes: Int) {
        stored.value = stored.value.copy(reminders = stored.value.reminders.copy(leadMinutes = minutes))
    }

    override suspend fun setReminderPromptShown() {
        stored.value = stored.value.copy(reminders = stored.value.reminders.copy(promptShown = true))
    }
}

/** An end alarm that remembers the one alarm it would have set, as the alarm manager replaces it. */
class FakeEndAlarm : EndAlarm {
    /** The end of the alarm that is set, or null. */
    var at: Long? = null

    /** Called when the alarm is removed. */
    var onCancel: () -> Unit = {}

    override fun schedule(endsAtElapsedMs: Long) {
        at = endsAtElapsedMs
    }

    override fun cancel() {
        at = null
        onCancel()
    }
}

/** A notification the timer showed. */
sealed interface Shown {
    /** The countdown of [timer]. */
    data class Running(
        val timer: Timer,
    ) : Shown

    /** The finished alert of [timer]. */
    data class Finished(
        val timer: Timer,
        val sound: Boolean,
    ) : Shown
}

/** Notifications that remember the one that shows, as one notification id does. */
class FakeNotices : TimerNotices {
    /** What shows, or null. */
    var shown: Shown? = null

    /** Every notification posted, in order. */
    val posted = mutableListOf<Shown>()

    override fun showRunning(timer: Timer) {
        shown = Shown.Running(timer).also { posted += it }
    }

    override fun showFinished(
        timer: Timer,
        sound: Boolean,
    ) {
        shown = Shown.Finished(timer, sound).also { posted += it }
    }

    override fun cancel() {
        shown = null
    }
}
