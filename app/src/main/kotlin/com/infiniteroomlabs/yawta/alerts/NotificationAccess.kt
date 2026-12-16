package com.infiniteroomlabs.yawta.alerts

import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What Settings says about the notification permission, and what its button does (spec F-13). */
enum class NotificationPermission {
    /** The app may post notifications. */
    ALLOWED,

    /** It may not, and asking can still show the system's question. */
    ASK,

    /** It may not, and only the system settings can change that. */
    SETTINGS,
}

/**
 * What the app knows about its notification permission (spec section 7), for the whole process:
 * the state Settings shows, and whether to ask in context because a timer was started or reminders
 * were turned on.
 *
 * The rules: the app asks in context the first time a timer is started or reminders are turned on
 * (whichever comes first), on API 33 and later, when the permission is not held; never twice in
 * one session (this object lives as long as the process); and not after the user denied it, which
 * the system reports as "show a rationale" (`shouldShowRequestPermissionRationale`): a denial is
 * respected, and Settings is where the user changes it. After a second denial the system shows no
 * question any more and reports no rationale either; asking then answers "denied" at once, without
 * a question, so it is harmless.
 *
 * The activity reports what the system says with [update] whenever it starts and after an answer,
 * since only an activity can read the rationale.
 *
 * Reminders turned on on the one-time question that cannot show (no question left to ask, or the
 * question denied) are told once, with [remindersNotAllowed]: the user said yes and would otherwise
 * see nothing further, since only Settings says so.
 *
 * @param sdk the platform's API level; a parameter so a test can run the rules for an older one.
 */
class NotificationAccess(
    private val sdk: Int = Build.VERSION.SDK_INT,
) {
    private var asked = false
    private var known = Known()
    private val shown = MutableStateFlow(NotificationPermission.ALLOWED)
    private val shownForReminders = MutableStateFlow(NotificationPermission.ALLOWED)
    private val askNow = MutableStateFlow(false)
    private val notAllowed = MutableStateFlow(false)

    // Reminders were turned on on the one-time question and the system's question was still to come.
    private var tellAfterAnswer = false

    /** What Settings shows for the timers. */
    val permission: StateFlow<NotificationPermission> = shown.asStateFlow()

    /**
     * What Settings shows for the reminders: [permission], except that a reminders' channel the user
     * switched off in the system settings is not allowed either, and only the system settings change it.
     */
    val reminderPermission: StateFlow<NotificationPermission> = shownForReminders.asStateFlow()

    /** Whether the activity should show the system's question now; it calls [asking] when it does. */
    val pendingQuestion: StateFlow<Boolean> = askNow.asStateFlow()

    /**
     * Whether to tell the user that the reminders just turned on on the one-time question will not
     * show, because notifications are not allowed; [notAllowedTold] ends it.
     */
    val remindersNotAllowed: StateFlow<Boolean> = notAllowed.asStateFlow()

    /** What the system says, as of the activity's last look. */
    private data class Known(
        val enabled: Boolean = true,
        val granted: Boolean = true,
        val rationale: Boolean = false,
        val reminderChannel: Boolean = true,
    )

    /**
     * What the system says: whether the app's notifications are [enabled] at all, whether the
     * runtime permission is [granted] (always on API 32 and below), whether the system would show a
     * [rationale], which it does after a denial, and whether the reminders' channel is on
     * ([reminderChannel]).
     */
    fun update(
        enabled: Boolean,
        granted: Boolean,
        rationale: Boolean,
        reminderChannel: Boolean = true,
    ) {
        known = Known(enabled, granted, rationale, reminderChannel)
        publish()
    }

    /** A timer was started by the user: ask now if the rules say so. */
    fun timerStarted() {
        if (shouldAskInContext(known)) askNow.value = true
    }

    /**
     * The user turned reminders on (in Settings, or [onQuestion], the one-time question): ask now if
     * the rules say so, the same rules as for the first timer (spec section 7), so the question is
     * never asked twice in one session whichever came first. On the question, when reminders cannot
     * show, the user is told: now when there is no question to ask, else after its answer ([answered]).
     */
    fun remindersTurnedOn(onQuestion: Boolean = false) {
        if (shouldAskInContext(known)) {
            askNow.value = true
            tellAfterAnswer = onQuestion
        } else if (onQuestion) {
            notAllowed.value = shownForReminders.value != NotificationPermission.ALLOWED
        }
    }

    /** The system's question was answered; the activity has reported the new state with [update]. */
    fun answered() {
        if (!tellAfterAnswer) return
        tellAfterAnswer = false
        notAllowed.value = shownForReminders.value != NotificationPermission.ALLOWED
    }

    /** The user was told that the reminders will not show. */
    fun notAllowedTold() {
        notAllowed.value = false
    }

    /**
     * An activity is about to show the question it saw pending; it is not asked for again this
     * session. Returns whether this caller is the first: two activities on the screen both see it.
     */
    fun claimQuestion(): Boolean = askNow.value.also { if (it) asking() }

    /** The activity shows the system's question now; it is not asked for again this session. */
    fun asking() {
        asked = true
        askNow.value = false
        publish()
    }

    private fun publish() {
        val state = stateOf(known)
        shown.value = state
        val channelOff = state == NotificationPermission.ALLOWED && !known.reminderChannel
        shownForReminders.value = if (channelOff) NotificationPermission.SETTINGS else state
    }

    private fun shouldAskInContext(known: Known): Boolean =
        sdk >= Build.VERSION_CODES.TIRAMISU && !known.granted && !known.rationale && !asked

    private fun stateOf(known: Known): NotificationPermission =
        when {
            known.enabled && known.granted -> NotificationPermission.ALLOWED

            // Below API 33 there is no question to show: notifications were turned off in settings.
            sdk < Build.VERSION_CODES.TIRAMISU -> NotificationPermission.SETTINGS

            // The permission is held, and notifications were turned off in settings.
            known.granted -> NotificationPermission.SETTINGS

            !asked || known.rationale -> NotificationPermission.ASK

            else -> NotificationPermission.SETTINGS
        }
}
