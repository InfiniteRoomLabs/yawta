package com.infiniteroomlabs.yawta.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

/**
 * Whether a store had to be reset because its file could not be read (spec section 6), so the user
 * is told once: "Saved data was unreadable and has been reset". One for the process, shared by the
 * progress store and the settings store; two resets at the same start show one message. A receiver's
 * process (a boot, the reminder alarm) may do the reset and end before the user sees the app, so the
 * notice is also kept as the empty file [marker] until the user was told.
 *
 * @param marker where the notice is kept; null keeps it for this process only.
 */
class StoreResets(
    private val marker: File? = null,
) {
    private val raised = MutableStateFlow(marker?.exists() == true)

    /** Whether a reset happened that the user has not been told about. */
    val pending: StateFlow<Boolean> = raised.asStateFlow()

    /** A store was reset to its defaults. */
    fun raise() {
        raised.value = true
        try {
            marker?.parentFile?.mkdirs()
            marker?.createNewFile()
        } catch (ignored: IOException) {
            // Not kept: this process still tells.
        }
    }

    /** The user was told. */
    fun shown() {
        raised.value = false
        marker?.delete()
    }
}
