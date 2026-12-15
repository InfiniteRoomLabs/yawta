package com.infiniteroomlabs.yawta.alerts

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app is in the foreground (spec section 7): while at least one of its activities is
 * started (visible). That is the rule `ProcessLifecycleOwner` follows; this counter is the app's
 * own, so the timer needs no library beyond those the app already depends on. An activity stopped
 * for a configuration change (a rotation) does not count as leaving: the new instance starts at
 * once, and a countdown notification must not flash up and away in between.
 *
 * Registered with the application before any activity starts; every callback runs on the main thread.
 */
class AppForeground : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val foreground = MutableStateFlow(false)

    /** Whether at least one activity is started. */
    val isForeground: StateFlow<Boolean> = foreground.asStateFlow()

    override fun onActivityStarted(activity: Activity) {
        started += 1
        foreground.value = true
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0 && !activity.isChangingConfigurations) foreground.value = false
    }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    // On a rotation the old activity is destroyed after it stopped and before the new one starts,
    // so nothing is decided here.
    override fun onActivityDestroyed(activity: Activity) = Unit
}
