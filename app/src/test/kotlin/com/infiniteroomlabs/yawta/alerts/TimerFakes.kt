package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.domain.timer.Timer
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

/** A timer store in memory; [failing] makes every write fail as a full disk would. */
class FakeTimerStore(
    initial: Timer? = null,
) : TimerStore {
    /** What is stored. */
    val stored = MutableStateFlow(initial)

    /** Whether writes fail with [IOException]. */
    var failing = false

    override val timer = stored

    override suspend fun save(timer: Timer) {
        if (failing) throw IOException("disk full")
        stored.value = timer
    }

    override suspend fun clear(only: Timer?) {
        if (failing) throw IOException("disk full")
        if (only == null || stored.value == only) stored.value = null
    }
}

/** A settings store in memory. */
class FakeSettingsStore(
    initial: Settings = Settings(),
) : SettingsStore {
    /** What is stored. */
    val stored = MutableStateFlow(initial)

    override val settings = stored

    override suspend fun setSetsChoice(
        planId: String,
        value: Int,
    ) {
        stored.value = stored.value.copy(setsChoice = stored.value.setsChoice + (planId to value))
    }

    override suspend fun setTimerSound(enabled: Boolean) {
        stored.value = stored.value.copy(timerSound = enabled)
    }
}

/** An end alarm that remembers the one alarm it would have set, as the alarm manager replaces it. */
class FakeEndAlarm : EndAlarm {
    /** The end of the alarm that is set, or null. */
    var at: Long? = null

    /** How often an alarm was set. */
    var schedules = 0

    override fun schedule(endsAtElapsedMs: Long) {
        schedules++
        at = endsAtElapsedMs
    }

    override fun cancel() {
        at = null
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
