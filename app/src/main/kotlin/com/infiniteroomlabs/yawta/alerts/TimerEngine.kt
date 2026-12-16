package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.domain.timer.StoredTimerFate
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay
import com.infiniteroomlabs.yawta.domain.timer.TimerRules
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * The state and the steps of [TimerController]; every step runs under [serially], one at a time,
 * on the main thread.
 *
 * @param store the timer store.
 * @param settings the settings store (the alert sound).
 * @param device what the timer schedules, posts, and reads.
 * @param foreground whether the app is in the foreground.
 * @param scope the main thread, for the waits and the writes.
 */
internal class TimerEngine(
    private val store: TimerStore,
    private val settings: SettingsStore,
    private val device: TimerDevice,
    private val foreground: StateFlow<Boolean>,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private var loaded = false
    private var countdown: Job? = null
    private var hiding: Job? = null

    /** What the app shows. */
    val state = MutableStateFlow<TimerStatus>(TimerStatus.Idle)

    /** The timers the user starts. */
    val starts = MutableSharedFlow<Timer>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The last store write queued. */
    var lastWrite: Deferred<Unit>? = null
        private set

    /** Runs [block] after the steps asked for before it, never two at a time. */
    suspend fun serially(block: suspend () -> Unit) = mutex.withLock { block() }

    /** Reads the stored timer the first time and applies the start rules (spec section 7). */
    suspend fun load(forEndAlarm: Boolean) {
        if (loaded) return
        loaded = true
        val stored =
            try {
                store.timer.first()
            } catch (ignored: IOException) {
                null
            }
        when (val fate = TimerRules.onStart(stored, device.elapsed.nowMs(), device.bootCount.current())) {
            // A countdown may still show: its timer's write failed and its process was killed.
            StoredTimerFate.None -> {
                device.notices.cancel()
            }

            StoredTimerFate.EarlierBoot -> {
                forget(stored)
            }

            StoredTimerFate.Ended -> {
                // Only the end alarm, which is what started this process, announces a late end.
                if (forEndAlarm && stored != null) finish(stored) else forget(stored)
            }

            is StoredTimerFate.Resume -> {
                state.value = TimerStatus.Running(fate.timer)
                device.alarm.schedule(fate.timer.endsAtMs)
                if (!foreground.value) device.notices.showRunning(fate.timer)
                countDown(fate.timer)
            }
        }
    }

    /** Starts [timer], replacing whatever the app showed. */
    fun begin(timer: Timer) {
        hiding?.cancel()
        countdown?.cancel()
        state.value = TimerStatus.Running(timer)
        starts.tryEmit(timer)
        device.alarm.schedule(timer.endsAtMs)
        // The countdown shows only while the app is away; a finished alert of an earlier timer goes.
        if (foreground.value) device.notices.cancel() else device.notices.showRunning(timer)
        countDown(timer)
        written { store.save(timer) }
    }

    /** Stops the timer, or hides a finished one: nothing stays stored, scheduled, or shown. */
    fun end() {
        hiding?.cancel()
        countdown?.cancel()
        state.value = TimerStatus.Idle
        device.alarm.cancel()
        device.notices.cancel()
        written { store.clear() }
    }

    /** The end alarm went off: ends the running timer, or sets its alarm again if it came early. */
    suspend fun endAlarm() {
        val running = (state.value as? TimerStatus.Running)?.timer
        when {
            running == null -> Unit
            running.isFinished(device.elapsed.nowMs()) -> finish(running)
            else -> device.alarm.schedule(running.endsAtMs)
        }
    }

    /** Shows the countdown notification while the app is away and removes it when the app comes back. */
    fun foregroundChanged(inForeground: Boolean) {
        val current = state.value
        // The wait of the hide stands still while the device sleeps or the process is frozen.
        if (inForeground && current is TimerStatus.Finished) {
            val hideAt = current.timer.endsAtMs + TimerDisplay.HIDE_AFTER_MS
            if (device.elapsed.nowMs() >= hideAt) state.value = TimerStatus.Idle
        }
        // Also a finished alert, whatever the state: the app itself is on the screen now.
        if (inForeground) device.notices.cancel()
        if (!inForeground && current is TimerStatus.Running) device.notices.showRunning(current.timer)
    }

    /** Ends [timer], once: the finished state in the app, or the finished alert while the app is away. */
    private suspend fun finish(timer: Timer) {
        countdown?.cancel()
        // Read first: it may wait for the disk, and the app may come to the foreground meanwhile.
        // From here to the alert nothing waits, so the two cannot disagree.
        val sound =
            try {
                settings.settings.first().timerSound
            } catch (ignored: IOException) {
                false
            }
        state.value = TimerStatus.Finished(timer)
        if (foreground.value) {
            device.notices.cancel()
            device.vibrate()
        } else {
            device.notices.showFinished(timer, sound)
        }
        // After the alert: a process that dies before this still has its alarm.
        device.alarm.cancel()
        written { store.clear(only = timer) }
        hiding =
            scope.launch {
                delay(TimerDisplay.HIDE_AFTER_MS)
                serially { if (state.value == TimerStatus.Finished(timer)) state.value = TimerStatus.Idle }
            }
    }

    /**
     * Clears a stored timer that will not run, with the countdown a killed process left in the shade;
     * one that replaced it in the meantime stays.
     */
    private fun forget(stored: Timer?) {
        if (stored != null) {
            device.alarm.cancel()
            device.notices.cancel()
            written { store.clear(only = stored) }
        }
    }

    /** Waits on the elapsed time until [timer] ends, then ends it, unless something replaced it. */
    private fun countDown(timer: Timer) {
        countdown =
            scope.launch {
                var left = timer.endsAtMs - device.elapsed.nowMs()
                while (left > 0) {
                    delay(left)
                    left = timer.endsAtMs - device.elapsed.nowMs()
                }
                serially {
                    // Still the current wait (a new timer cancels this one): finish must not cancel
                    // the job it runs in, or the rest of the end would be cut short.
                    countdown = null
                    if (state.value == TimerStatus.Running(timer)) finish(timer)
                }
            }
    }

    /**
     * Queues a store write and returns at once: undispatched, the write reaches the store's queue
     * before the first suspension, so writes keep the order of the steps. One that fails leaves the
     * timer running in the app; it is only not kept for a restart.
     */
    private fun written(write: suspend () -> Unit) {
        lastWrite =
            scope.async(start = CoroutineStart.UNDISPATCHED) {
                try {
                    write()
                } catch (ignored: IOException) {
                    // The timer still runs in this process; after process death it is gone.
                }
            }
    }
}
