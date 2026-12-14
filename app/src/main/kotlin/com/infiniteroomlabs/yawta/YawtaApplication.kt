package com.infiniteroomlabs.yawta

import android.app.Application

/** The process-wide entry point; it owns the [AppContainer] (spec K-07). */
class YawtaApplication : Application() {
    /** The single dependency container of this process, created in [onCreate]. */
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
