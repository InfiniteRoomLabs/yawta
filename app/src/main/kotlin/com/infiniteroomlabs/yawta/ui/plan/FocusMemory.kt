package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.saveable.Saver

/**
 * Which number input of the Plan screen the user was editing, so a rotation (or the system
 * recreating the activity) gives the focus back to it.
 *
 * Compose clears the focus while the activity is torn down and does not bring it back, and an
 * input cannot tell that clearing from the user moving on (observed on the managed device: the
 * window still has the focus, and the state is saved a second time after it). So the screen keeps
 * the input that gained the focus last, [wanted], until another one gains it or the keyboard's Done
 * ends the edit, and saves it with the screen. A memory that was restored from saved state hands
 * its input over once ([takeRestore]); a live one never does, so scrolling an input away and back,
 * or showing another day and returning, never takes the focus back.
 *
 * @property wanted the focus key ([focusKeyOf]) of the input that gained the focus last, or null.
 */
internal class FocusMemory(
    var wanted: String? = null,
    private var restore: String? = null,
) {
    /** The input of [key] gained the focus: it is the one to restore, and no other restore waits. */
    fun gained(key: String) {
        wanted = key
        restore = null
    }

    /** The user finished the edit with the keyboard's Done: nothing is to be restored. */
    fun released() {
        wanted = null
        restore = null
    }

    /** Whether the input of [key] is the one a restore waits for; true once, then the restore is done. */
    fun takeRestore(key: String): Boolean {
        val mine = restore == key
        if (mine) restore = null
        return mine
    }

    /** How the memory is kept across a rotation: the wanted key is saved and is what a restore waits for. */
    companion object {
        /** Saves [wanted]; a restored memory waits to give it back to its input. */
        val Saver: Saver<FocusMemory, String> =
            Saver(
                save = { it.wanted },
                restore = { FocusMemory(wanted = it, restore = it) },
            )
    }
}

/** The memory of the screen the inputs are on; one made on the spot where a test shows an input alone. */
internal val LocalFocusMemory = compositionLocalOf { FocusMemory() }

/** The key of an input: its day, its item, and its field, as the saved text of the input is scoped. */
internal fun focusKeyOf(
    date: java.time.LocalDate,
    itemId: String,
    fieldKey: String,
): String = "$date/$itemId/$fieldKey"
