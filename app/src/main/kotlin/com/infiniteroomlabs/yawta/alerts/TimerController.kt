package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.TimerStore
import com.infiniteroomlabs.yawta.domain.timer.BootCount
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay
import com.infiniteroomlabs.yawta.domain.timer.TimerRules
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The device side of the timer: what the controller schedules, posts, and reads.
 *
 * @property alarm the end alarm.
 * @property notices the notifications.
 * @property vibrate vibrates once for [TimerDisplay.VIBRATION_MS] (spec F-10).
 * @property elapsed the elapsed time since boot.
 * @property bootCount the boot count.
 */
class TimerDevice(
    val alarm: EndAlarm,
    val notices: TimerNotices,
    val vibrate: () -> Unit,
    val elapsed: ElapsedTime,
    val bootCount: BootCount,
)

/**
 * The one timer of the app, for the whole process (spec F-10, section 7). It keeps what the screens
 * show ([status]), the timer store, the end alarm, and the notifications in step:
 *
 * - Starting a timer replaces any other: one stored timer, one end alarm (a fixed request code),
 *   one notification (a fixed id).
 * - The timer ends either in the process (a wait on the elapsed time) or by its end alarm (when the
 *   process was killed, or the device slept); both end it the same way, once. In the foreground the
 *   bar reads "<label> finished" and the device vibrates once; otherwise the finished notification
 *   replaces the countdown, with a sound only when Settings says so. The bar hides
 *   [TimerDisplay.HIDE_AFTER_MS] later unless a new timer started.
 * - While the app is not in the foreground a running timer shows the silent countdown notification;
 *   when the app comes back to the foreground it goes.
 * - When the process starts, the stored timer is read with the start rules ([TimerRules.onStart]): one
 *   from an earlier boot is discarded, one whose end has passed is cleared without a word (unless
 *   the process started for its end alarm, which then posts the finished alert), and a running one
 *   resumes, with its end alarm set again (a force stop removed it).
 * - A set tap's rest starts once the tap's write is stored, later than the tap (spec F-07); a timer
 *   the user started after that tap is not replaced by it ([restAfterTap]).
 *
 * Every operation runs on [scope] (the main thread), one at a time in the order they were asked for,
 * and starts at once on the caller's thread: a tap shows its timer before the call returns. Store
 * writes are queued with the store while the operation runs (they start undispatched), so they
 * reach the file in the same order, and an operation does not wait for its write before the next
 * one runs; an operation of the receiver reports that it is done only once its write is.
 *
 * @param store the timer store.
 * @param settings the settings store (the alert sound).
 * @param device what the controller schedules, posts, and reads.
 * @param foreground whether the app is in the foreground.
 * @param scope where the operations run: the main thread, for as long as the process lives.
 * @param restLabel the rest timer's label, in the user's language.
 */
class TimerController(
    store: TimerStore,
    settings: SettingsStore,
    private val device: TimerDevice,
    private val foreground: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val restLabel: () -> String,
) {
    private val engine = TimerEngine(store, settings, device, foreground, scope)

    // The user's starts and set taps are numbered in the order they were made (on the main thread);
    // the timer started last has the number of the start or the tap it came from.
    private var taps = 0L
    private var startedTap = 0L

    /** The timer the app shows. */
    val status: StateFlow<TimerStatus> = engine.state.asStateFlow()

    /** Each timer the user starts, as it starts (the notification permission is asked for then). */
    val started: SharedFlow<Timer> = engine.starts.asSharedFlow()

    init {
        scope.launch {
            foreground.collect { inForeground -> engine.serially { engine.foregroundChanged(inForeground) } }
        }
    }

    /** Reads the stored timer once for this process and resumes it; the activity calls this when it starts. */
    fun resume() {
        operation { engine.load(forEndAlarm = false) }
    }

    /** Starts a timer of [seconds] with [label], replacing any other (spec F-09, F-10). */
    fun start(
        label: String,
        seconds: Int,
    ) {
        startedTap = ++taps
        begin(label, seconds)
    }

    /**
     * Numbers a set tap made now and returns what starts its rest: the rest timer of the seconds
     * given, with the label "Rest" (spec F-07). It is called once the tap's write is stored, which
     * may be after the user started another timer; then it starts nothing, so a rest never replaces
     * a timer started after its tap. A rest of a later tap still replaces one of an earlier tap.
     */
    fun restAfterTap(): (seconds: Int) -> Unit {
        val tap = ++taps
        return { seconds ->
            if (tap > startedTap) {
                startedTap = tap
                begin(restLabel(), seconds)
            }
        }
    }

    /** Stops the timer, or hides a finished one. */
    fun stop() {
        operation {
            engine.load(forEndAlarm = false)
            engine.end()
        }
    }

    /**
     * The end alarm went off ([TimerReceiver]); [done] is called once it is handled. When the
     * process started for this alarm, the stored timer is read now, and one that ended posts the
     * finished alert. An alarm that arrives before the end (it never should) is set again.
     */
    fun onEndAlarm(done: () -> Unit) {
        operation(done) {
            engine.load(forEndAlarm = true)
            engine.endAlarm()
        }
    }

    /**
     * The clock was set ([ClockSetReceiver]): while the app is away, the countdown notification is
     * posted again, so the end the system draws it from follows the new clock.
     */
    fun onClockSet() {
        operation { engine.foregroundChanged(foreground.value) }
    }

    /** The Stop action of the countdown notification ([TimerReceiver]); [done] is called once it is handled. */
    fun onStopAction(done: () -> Unit) {
        operation(done) {
            engine.load(forEndAlarm = false)
            engine.end()
        }
    }

    /** Starts a timer of [seconds] with [label], replacing any other. */
    private fun begin(
        label: String,
        seconds: Int,
    ) {
        operation {
            engine.load(forEndAlarm = false)
            engine.begin(Timer.start(label, seconds, device.elapsed.nowMs(), device.bootCount.current()))
        }
    }

    /**
     * Runs [block] on [scope], after the operations asked for before it, starting on the caller's
     * thread; [done] runs once the block and the store write it queued are done, in any case.
     */
    private fun operation(
        done: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // The writes are queued in order; the last one done means every one before it is.
                engine.serially(block)
                engine.lastWrite?.await()
            } finally {
                done()
            }
        }
    }
}
