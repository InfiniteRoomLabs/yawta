package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Whether the app holds the notification permission: always below API 33, which has none. */
internal fun notificationsGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

/** Whether the app may post: the permission, and its notifications not turned off in the system settings. */
internal fun mayPost(context: Context): Boolean =
    notificationsGranted(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()

/** Posts [notification] as [id] when the app may, after [createChannels]; else nothing. */
internal fun postWhenPermitted(
    context: Context,
    id: Int,
    notification: Notification,
    createChannels: () -> Unit,
) {
    val manager = NotificationManagerCompat.from(context)
    // The check of [notificationsGranted] written out: Lint wants it in the function that posts.
    val granted =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    if (granted && manager.areNotificationsEnabled()) {
        createChannels()
        manager.notify(id, notification)
    }
}

/**
 * What every notification that shows plan content starts from (spec section 7): a lock screen that
 * hides content hides it, [tap] opens the app, and the system must not turn a link or a number in
 * the plan's text into a button.
 */
internal fun planNotice(
    context: Context,
    channel: String,
    @DrawableRes icon: Int,
    tap: PendingIntent?,
): NotificationCompat.Builder =
    NotificationCompat
        .Builder(context, channel)
        .setSmallIcon(icon)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentIntent(tap)
        .setAllowSystemGeneratedContextualActions(false)
