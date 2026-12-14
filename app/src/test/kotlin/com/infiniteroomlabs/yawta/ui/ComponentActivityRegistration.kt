package com.infiniteroomlabs.yawta.ui

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

/**
 * Registers [ComponentActivity] with Robolectric's package manager, so `createComposeRule` can
 * start it. The library that declares it for tests (`ui-test-manifest`) would add an exported
 * activity to the debug APK, which the manifest check (spec section 7) refuses. Put it outside
 * the compose rule with a `RuleChain`.
 */
class ComponentActivityRegistration : ExternalResource() {
    override fun before() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
    }
}
