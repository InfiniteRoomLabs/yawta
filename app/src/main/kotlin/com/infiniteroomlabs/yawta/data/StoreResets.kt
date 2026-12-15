package com.infiniteroomlabs.yawta.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether a store had to be reset because its file could not be read (spec section 6), so the user
 * is told once: "Saved data was unreadable and has been reset". One for the process, shared by the
 * progress store and the settings store; two resets at the same start show one message.
 */
class StoreResets {
    private val raised = MutableStateFlow(false)

    /** Whether a reset happened that the user has not been told about. */
    val pending: StateFlow<Boolean> = raised.asStateFlow()

    /** A store was reset to its defaults. */
    fun raise() {
        raised.value = true
    }

    /** The user was told. */
    fun shown() {
        raised.value = false
    }
}
