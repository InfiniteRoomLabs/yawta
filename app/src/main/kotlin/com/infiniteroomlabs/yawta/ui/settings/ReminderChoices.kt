package com.infiniteroomlabs.yawta.ui.settings

import com.infiniteroomlabs.yawta.data.ReminderSettings
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * The user's reminder choices (spec F-13, section 7, K-22), for the whole process like the import
 * flow: the Settings switch and lead, and the one-time question.
 *
 * The question: after the first successful import of a plan with at least one session the app asks
 * once, ever, whether to turn reminders on. It is marked as asked in the settings store before it
 * shows, so a process that dies with the question open does not ask again; a write that fails asks
 * nothing, for the same reason. Saying no changes nothing, and Settings still has the switch.
 *
 * Turning reminders on, here or with the switch, asks for the notification permission under its
 * own rules ([onTurnedOn]: never twice in one session, a denial respected). The reminder itself is
 * brought in step by the scheduler, which follows the settings store.
 *
 * @param settings the settings store.
 * @param scope the main-thread scope the work runs in, for the life of the process.
 * @param onTurnedOn called once the user turned reminders on, with whether that was on the one-time
 *   question: the notification permission's in-context question (spec section 7), and on the
 *   question a word when reminders cannot show.
 */
class ReminderChoices(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val onTurnedOn: (onQuestion: Boolean) -> Unit = {},
) {
    private val mutex = Mutex()
    private val shown = MutableStateFlow(false)

    /** Whether the one-time question is on screen. */
    val asking: StateFlow<Boolean> = shown.asStateFlow()

    /** The stored reminder settings, for the Settings screen. */
    val stored: StateFlow<ReminderSettings> =
        settings.settings.map { it.reminders }.stateIn(scope, SharingStarted.Eagerly, ReminderSettings())

    /**
     * [plan] was imported: asks, unless the plan has no session (a question still open about the plan
     * before it then goes), reminders are on already, or the question was asked before. The first
     * import of a plan with a session uses the question up, also when reminders are on.
     */
    fun imported(plan: Plan) {
        scope.launch {
            mutex.withLock {
                if (Reminders.hasSession(plan)) ask() else shown.value = false
            }
        }
    }

    private suspend fun ask() {
        try {
            val reminders = settings.current().reminders
            if (!reminders.promptShown) {
                settings.setReminderPromptShown()
                shown.value = !reminders.enabled
            }
        } catch (ignored: IOException) {
            // Not known or not stored: it asks nothing.
        }
    }

    /** The user answered the question: [turnOn] turns reminders on; either way it is gone. */
    fun answer(turnOn: Boolean) {
        if (!shown.value) return
        shown.value = false
        if (turnOn) enable(true, onQuestion = true)
    }

    /**
     * The Settings switch: turns reminders on or off. Turning them on asks for the permission at
     * once, on the caller's thread, as the user's tap does, not after the write.
     */
    fun setEnabled(on: Boolean) {
        enable(on, onQuestion = false)
    }

    private fun enable(
        on: Boolean,
        onQuestion: Boolean,
    ) {
        if (on) onTurnedOn(onQuestion)
        store { settings.setReminders(on) }
    }

    /** The Settings choice of the time before the session; a lead not in `Reminders.LEADS` is not stored. */
    fun setLead(minutes: Int) {
        if (minutes in Reminders.LEADS) store { settings.setReminderLead(minutes) }
    }

    /** Runs [write]; one that fails stores nothing, and Settings still shows what is stored. */
    private fun store(write: suspend () -> Unit) {
        scope.launch {
            try {
                write()
            } catch (ignored: IOException) {
                // Nothing changed.
            }
        }
    }
}
