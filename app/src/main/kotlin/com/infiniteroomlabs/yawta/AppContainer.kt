package com.infiniteroomlabs.yawta

import android.content.Context
import com.infiniteroomlabs.yawta.data.PlanStore
import java.time.Clock

/**
 * The app's dependency container (spec K-07): every long-lived object is built
 * here, once per process, and handed to its users through their constructors.
 *
 * @param context the application context.
 */
class AppContainer(
    context: Context,
) {
    /** The active plan, read from the app's private files, or the bundled sample. */
    val planStore: PlanStore =
        PlanStore(context.filesDir) { context.assets.open(SAMPLE_PLAN_ASSET).use { it.readBytes() } }

    /**
     * The current time (spec K-05). A new system clock on each call, so it carries the device's
     * time zone of that moment and a zone change is seen on the next read.
     */
    val clock: () -> Clock = { Clock.systemDefaultZone() }

    private companion object {
        /** The bundled sample plan, byte for byte `docs/reference/sample.plan.json`. */
        const val SAMPLE_PLAN_ASSET = "sample.plan.json"
    }
}
