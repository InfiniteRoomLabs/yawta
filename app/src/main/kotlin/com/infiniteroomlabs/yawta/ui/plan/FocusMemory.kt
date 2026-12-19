package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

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
 * The keyboard hidden with Back leaves the focus in the input, so a rotation must not bring the
 * keyboard back: the screen tells the memory when the keyboard goes ([keyboard]), and a memory saved
 * after that has nothing to give back.
 *
 * @property wanted the focus key ([focusKeyOf]) of the input that gained the focus last, or null.
 */
internal class FocusMemory(
    var wanted: String? = null,
    private var restore: String? = null,
) {
    private var keyboardUp = true
    private var keyboardSeen = false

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

    /** The first frames after a restore are over: an input that was not on the screen then never takes the focus. */
    fun dropRestore() {
        restore = null
    }

    /**
     * The keyboard showed or went ([visible]). A keyboard that went while the screen was in use
     * ([resumed]) after it had shown was put away by the user (Back); one that went with the screen
     * paused or torn down was not, and the memory still wants the input back.
     */
    fun keyboard(
        visible: Boolean,
        resumed: Boolean,
    ) {
        if (visible) {
            keyboardSeen = true
            keyboardUp = true
        } else if (keyboardSeen && resumed) {
            keyboardSeen = false
            keyboardUp = false
        }
    }

    /** How the memory is kept across a rotation: the wanted key is saved and is what a restore waits for. */
    companion object {
        /** Saves [wanted] unless the keyboard was put away; a restored memory waits to give it back to its input. */
        val Saver: Saver<FocusMemory, String> =
            Saver(
                save = { memory -> memory.wanted.takeIf { memory.keyboardUp } },
                restore = { FocusMemory(wanted = it, restore = it) },
            )
    }
}

/** The memory of the screen the inputs are on; null where an input is shown alone (a test): it restores nothing. */
internal val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

/** Tells [memory] when the keyboard shows and when it goes (Back hides it and leaves the focus where it was). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackKeyboard(memory: FocusMemory) {
    val visible = WindowInsets.isImeVisible
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(visible) { memory.keyboard(visible, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
}

/** The key of an input: its day, its item, and its field, as the saved text of the input is scoped. */
internal fun focusKeyOf(
    date: java.time.LocalDate,
    itemId: String,
    fieldKey: String,
): String = "$date/$itemId/$fieldKey"
