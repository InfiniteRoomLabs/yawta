package com.infiniteroomlabs.yawta.e2e

import android.net.Uri

/** The content URIs of the synthetic plan files [TestPlanProvider] serves from the test APK. */
object TestPlanFiles {
    /** The authority of the provider (`androidTest/AndroidManifest.xml`); it does not begin with the app's package. */
    const val AUTHORITY = "e2e.yawta.testplans"

    /** The bundled sample plan file, byte for byte (a unit test keeps it so). */
    const val SAMPLE = "sample.plan.json"

    /** A small valid plan with another name than the sample. */
    const val SMALL = "small.plan.json"

    /** A file that is not a plan this app reads (schemaVersion 2). */
    const val INVALID = "invalid.plan.json"

    /** A plan with an item of two short timers (5 and 8 seconds), the same every day. */
    const val TIMERS = "timers.plan.json"

    /** The content URI of [file], one of the constants above. */
    fun uriOf(file: String): Uri = Uri.parse("content://$AUTHORITY/$file")
}
