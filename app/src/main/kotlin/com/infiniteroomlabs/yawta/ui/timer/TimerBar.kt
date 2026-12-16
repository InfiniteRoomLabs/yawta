package com.infiniteroomlabs.yawta.ui.timer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.MIN_TARGET
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Test tag of the timer bar. */
const val TIMER_BAR_TAG = "timer-bar"

/**
 * What Settings shows and does for the timers (spec F-13). The defaults do nothing.
 *
 * @property sound whether the finished alert makes a sound.
 * @property onSound turns the alert sound on or off.
 * @property permission the notification permission's state.
 * @property onPermission asks for the permission, or opens the system settings, as [permission] says.
 */
data class TimerSettings(
    val sound: Boolean = false,
    val onSound: (Boolean) -> Unit = {},
    val permission: NotificationPermission = NotificationPermission.ALLOWED,
    val onPermission: () -> Unit = {},
)

/**
 * What the shell shows of the one timer and what it can do with it (spec F-01, F-10, F-13). The
 * timer's state is a flow that only the bar reads, so a timer that starts, ends, or ticks changes
 * the bar and nothing else on the screen.
 *
 * @property status the timer the app shows.
 * @property now the elapsed time since boot, which the bar counts down on.
 * @property onStop stops the timer, or hides a finished one.
 * @property settings the Settings screen's timer group.
 */
class TimersUi(
    val status: StateFlow<TimerStatus> = MutableStateFlow(TimerStatus.Idle),
    val now: ElapsedTime = ElapsedTime { 0L },
    val onStop: () -> Unit = {},
    val settings: TimerSettings = TimerSettings(),
)

/**
 * The timer bar (spec F-01, F-10), above the navigation bar on every destination while a timer is
 * active: the remaining time as `m:ss`, the label, a Stop button, and linear progress. At the end
 * it reads "<label> finished" and 0:00 until the timer hides it. It reads the time itself, every
 * [TICK_MS], so a tick recomposes the bar and nothing around it. The label is plan content and is
 * isolated, alone and inside "<label> finished", as in the notifications.
 */
@Composable
fun TimerBar(
    status: TimerStatus,
    now: ElapsedTime,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val timer =
        when (status) {
            TimerStatus.Idle -> return
            is TimerStatus.Running -> status.timer
            is TimerStatus.Finished -> status.timer
        }
    val ended = status is TimerStatus.Finished
    val lifecycle = LocalLifecycleOwner.current
    val nowMs by produceState(now.nowMs(), status, lifecycle) {
        // Only while the bar can be seen: an effect alone would go on ticking in the background.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = now.nowMs()
            while (!ended && !timer.isFinished(value)) {
                delay(TICK_MS)
                value = now.nowMs()
            }
        }
    }
    val remaining = if (ended) 0L else timer.remainingMs(nowMs)
    val label =
        if (ended || remaining == 0L) {
            stringResource(R.string.timer_finished, isolate(timer.label))
        } else {
            isolate(timer.label)
        }
    val colors = LocalYawtaColors.current
    Column(
        modifier =
            modifier
                .testTag(TIMER_BAR_TAG)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .background(colors.ink, BarShape),
    ) {
        BarContent(TimerDisplay.clock(remaining), label, onStop)
        LinearProgressIndicator(
            progress = { if (ended) 1f else timer.elapsedFraction(nowMs) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 6.dp),
            color = colors.bg,
            trackColor = colors.muted,
            drawStopIndicator = {},
        )
    }
}

/**
 * What the bar shows: the remaining [time] beside the Stop button, and the [label] under them. The
 * label takes at most [LABEL_LINES] lines and ends in an ellipsis beyond them, so that at font
 * scale 2.0 an 80-character label cannot cover the screen the bar sits on; a screen reader still
 * reads all of it, and the notifications show it whole.
 */
@Composable
private fun BarContent(
    time: String,
    label: String,
    onStop: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    Column(
        modifier = Modifier.padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                time,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = colors.bg,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onStop,
                modifier = Modifier.heightIn(min = MIN_TARGET).widthIn(min = MIN_TARGET),
                border = BorderStroke(2.dp, colors.bg),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.bg),
            ) {
                Text(stringResource(R.string.timer_stop), fontWeight = FontWeight.Bold)
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.bg,
            maxLines = LABEL_LINES,
            overflow = TextOverflow.Ellipsis,
            // "Rest finished" is announced when the label changes to it.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * The duration of a Start button (spec F-09): "20 seconds", "1 minute", "1 minute 30 seconds",
 * in the user's language.
 */
@Composable
fun durationText(seconds: Int): String {
    val parts = TimerDisplay.parts(seconds)
    val minutes = pluralStringResource(R.plurals.duration_minutes, parts.minutes, parts.minutes)
    val rest = pluralStringResource(R.plurals.duration_seconds, parts.seconds, parts.seconds)
    return when {
        parts.minutes == 0 -> rest
        parts.seconds == 0 -> minutes
        else -> stringResource(R.string.duration_minutes_seconds, minutes, rest)
    }
}

/** How often the bar reads the time: the progress moves smoothly and a second is never missed. */
const val TICK_MS = 200L

/** The most lines the bar gives a label. */
const val LABEL_LINES = 2

private val BarShape = RoundedCornerShape(14.dp)
