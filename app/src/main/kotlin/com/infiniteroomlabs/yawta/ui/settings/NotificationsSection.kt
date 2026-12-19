package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.MIN_TARGET
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings

/**
 * The one place Settings says whether the app's notifications can be shown (spec F-13, F-10, F-15).
 * Timer alerts and session reminders post through the same permission, so the state is told once
 * and not in each group, with what it means and the button that asks for it or opens the system
 * settings. The app's own permission comes first ([timers]). When it is allowed but the reminders'
 * channel is switched off in the system settings ([reminders]), that is what is said, with the
 * reminders' own button; the timer's alerts are not affected by it.
 */
@Composable
internal fun NotificationsSection(
    timers: TimerSettings,
    reminders: ReminderSettingsUi,
) {
    val colors = LocalYawtaColors.current
    val appAllowed = timers.permission == NotificationPermission.ALLOWED
    val channelOff = appAllowed && reminders.permission != NotificationPermission.ALLOWED
    val permission = if (appAllowed) reminders.permission else timers.permission
    val allowed = permission == NotificationPermission.ALLOWED
    // With only the reminders' channel off, timer alerts still show: the value says so, not "Not allowed".
    val value =
        when {
            allowed -> R.string.settings_notifications_allowed
            channelOff -> R.string.settings_notifications_timers_only
            else -> R.string.settings_notifications_denied
        }
    SettingsSection(R.string.settings_notifications_heading) {
        LabelledValue(R.string.settings_notifications, stringResource(value))
        if (!allowed) {
            Text(
                stringResource(
                    if (channelOff) {
                        R.string.settings_notifications_reminders_off
                    } else {
                        R.string.settings_notifications_without
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
            PermissionButton(permission, if (channelOff) reminders.onPermission else timers.onPermission)
        }
    }
}

/** "Allow notifications" while the system can still ask, else "Open notification settings". */
@Composable
private fun PermissionButton(
    permission: NotificationPermission,
    onPermission: () -> Unit,
) {
    val label =
        if (permission == NotificationPermission.ASK) {
            R.string.settings_notifications_ask
        } else {
            R.string.settings_notifications_open
        }
    OutlinedButton(onClick = onPermission, modifier = Modifier.heightIn(min = MIN_TARGET)) {
        Text(stringResource(label))
    }
}
