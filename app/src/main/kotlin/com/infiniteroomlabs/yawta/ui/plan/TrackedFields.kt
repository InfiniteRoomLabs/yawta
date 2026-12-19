package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.progress.TrackedState
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.progress.TypedValue
import com.infiniteroomlabs.yawta.ui.decimalSeparator
import com.infiniteroomlabs.yawta.ui.groupingSeparator
import com.infiniteroomlabs.yawta.ui.numberText
import com.infiniteroomlabs.yawta.ui.shortDateText
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.MIN_TARGET
import java.time.LocalDate
import java.util.Locale

/** Test tag of the number input of a tracked field, `tracked-input/<item id>/<field key>`. */
fun trackedInputTag(
    itemId: String,
    key: String,
): String = "tracked-input/$itemId/$key"

/**
 * The tracked fields of [item] on [date] (spec F-20), each a labelled number input with its unit
 * and, when the field has a `step`, minus and plus buttons; under them, the "Last time" line of the
 * first field. [onSet] gets the number an input holds, or null when it was cleared; a text that
 * is not a number the store keeps is never sent as one: the input says so, and the value stored
 * before the edit began is sent back (see [InputText]). An input whose field's key is in
 * [unsaved] says that its value could not be saved.
 */
@Composable
internal fun TrackedFields(
    item: Item,
    states: List<TrackedState>,
    date: LocalDate,
    unsaved: Set<String>,
    onSet: (TrackField, Double?) -> Unit,
) {
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        states.forEach { state ->
            // The saved text of an input is scoped by this key: a day, an item, and a field each have their own.
            key(date, item.id, state.field.key) {
                TrackedInput(
                    item,
                    state,
                    focusKeyOf(date, item.id, state.field.key),
                    state.field.key in unsaved,
                ) { value -> onSet(state.field, value) }
            }
        }
        states.firstOrNull()?.let { LastTime(it, locale) }
    }
}

/** "Last time: <value> <unit> on <date>." for [state]'s field, or that no earlier session is logged. */
@Composable
private fun LastTime(
    state: TrackedState,
    locale: Locale,
) {
    val last = state.last
    val unit = state.field.unit
    val text =
        when {
            last == null -> {
                stringResource(R.string.track_no_earlier)
            }

            unit == null -> {
                stringResource(
                    R.string.track_last_time_no_unit,
                    numberText(last.value, locale),
                    shortDateText(last.date, locale),
                )
            }

            else -> {
                stringResource(
                    R.string.track_last_time,
                    numberText(last.value, locale),
                    isolate(unit),
                    shortDateText(last.date, locale),
                )
            }
        }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalYawtaColors.current.muted)
}

/**
 * The text of one input. It lives with the screen, not with the store: what is typed survives a
 * scroll (the list saves it with its item), a rotation, and every store emission, and the store's
 * value replaces it only when the input does not have the focus.
 *
 * What is stored follows the text (spec F-20): a number is written on every change, so a killed
 * process loses at most the last edit, and an empty text removes the value. A refused text must
 * leave the stored value as it was before the edit began, but a keyboard sends a text one key at a
 * time, and "1e9" is "1", which is written, before it is refused. So the input remembers what was
 * stored for its field and date when it gained the focus, and writes that back (or removes the
 * value, when there was none) when its text turns refused, and again when it loses the focus or
 * the screen stops while the text is refused.
 *
 * @property text what the input holds.
 * @property lastShown the value the store last showed for the field, as text.
 */
internal class InputText(
    text: String,
    var lastShown: String,
) {
    var text: String by mutableStateOf(text)

    /** The key the screen's [FocusMemory] knows the input by; set by the screen at each composition. */
    var focusKey: String = ""

    /**
     * Whether the input has the focus. Losing it is not a signal to change the text: on a rotation
     * Compose clears the focus while the window still has it, and then saves the state a second
     * time (observed on the managed device, API 37), so a text reset on losing the focus is saved
     * in place of what was typed.
     */
    var focused = false
        private set

    /** What is stored for the field on the input's date, as the screen shows it now. */
    var stored: Double? = null

    // What was stored when the input gained the focus, and whether it is known: what a refused
    // text writes back.
    private var before: Double? = null
    private var remembered = false

    /** The store shows [shown] now: a new value replaces the text unless the input is being edited. */
    fun follow(shown: String) {
        if (shown != lastShown) {
            lastShown = shown
            if (!focused) text = shown
        }
    }

    /**
     * The input gained the focus ([isFocused]) or lost it. Gaining it remembers what is stored;
     * losing it while the text is [refused] writes that back through [onSet].
     */
    fun focusChanged(
        isFocused: Boolean,
        refused: Boolean,
        onSet: (Double?) -> Unit,
    ) {
        if (isFocused && !focused) keepStored()
        if (!isFocused && focused && refused) onSet(before)
        if (!isFocused) remembered = false
        focused = isFocused
    }

    /**
     * The user changed the text to [new], which reads as [value]; [wasRefused] says whether the
     * text before it was refused. A number is written, an empty text removes the value, and a text
     * that turns refused writes back what was stored when the edit began.
     */
    fun edit(
        new: String,
        value: TypedValue,
        wasRefused: Boolean,
        onSet: (Double?) -> Unit,
    ) {
        if (!remembered) keepStored()
        text = new
        when (value) {
            TypedValue.Cleared -> onSet(null)
            is TypedValue.Valid -> onSet(value.value)
            TypedValue.Refused -> if (!wasRefused) onSet(before)
        }
    }

    /** The screen stops while the input has the focus and a [refused] text: what was stored is written back. */
    fun stopped(
        refused: Boolean,
        onSet: (Double?) -> Unit,
    ) {
        if (focused && refused) onSet(before)
    }

    /**
     * The user is done with the input (the keyboard's Done): it shows what is stored again,
     * [shown], the earlier value after a clear and the stored value after a refused text.
     */
    fun settle(shown: String) {
        text = shown
    }

    private fun keepStored() {
        before = stored
        remembered = true
    }

    /** How the text is kept across a rotation and a scroll. */
    companion object {
        /** Saves the text and the last shown value; the focus is not kept. */
        val Saver =
            listSaver<InputText, String>(
                save = { listOf(it.text, it.lastShown) },
                restore = { InputText(it[0], it[1]) },
            )
    }
}

@Composable
private fun TrackedInput(
    item: Item,
    state: TrackedState,
    focusKey: String,
    unsaved: Boolean,
    onSet: (Double?) -> Unit,
) {
    val locale = currentLocale()
    val colors = LocalYawtaColors.current
    val field = state.field
    val shown = state.shown?.let { numberText(it, locale) }.orEmpty()
    val input = rememberSaveable(saver = InputText.Saver) { InputText(shown, shown) }
    input.focusKey = focusKey
    LaunchedEffect(shown) { input.follow(shown) }
    SideEffect { input.stored = state.stored }
    val separator = decimalSeparator(locale)
    val typed = TrackedValues.parse(input.text, separator, groupingSeparator(locale))
    val described = fieldDescription(field)
    // A press steps from the number the input holds, or from what is shown when it holds none.
    val step = { direction: Int ->
        val next = TrackedValues.stepped((typed as? TypedValue.Valid)?.value ?: state.shown, field, direction)
        input.text = numberText(next, locale)
        onSet(next)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            fieldLabel(field),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = colors.ink,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (field.step != null) {
                StepButton(stringResource(R.string.track_minus), stringResource(R.string.track_decrease, described)) {
                    step(-1)
                }
            }
            NumberInput(
                input = input,
                shown = shown,
                unsaved = unsaved,
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = MIN_FIELD_WIDTH)
                        .testTag(trackedInputTag(item.id, field.key))
                        .semantics { hintText = described },
                onSet = onSet,
            )
            if (field.step != null) {
                StepButton(stringResource(R.string.track_plus), stringResource(R.string.track_increase, described)) {
                    step(1)
                }
            }
        }
        if (typed == TypedValue.Refused) ErrorLine(stringResource(R.string.track_refused), input.focused)
        if (unsaved) ErrorLine(stringResource(R.string.track_not_saved), input.focused)
    }
}

/**
 * One line under an input that says what is wrong with it. It is brought into view when it appears
 * under the input being edited ([bring]: it can sit below the fold of the list, or behind the
 * keyboard); a line that is composed again when its row scrolls back into the list moves nothing.
 * It is a live region, so a screen reader says it as it appears, not only when the user reaches it.
 */
@Composable
private fun ErrorLine(
    text: String,
    bring: Boolean,
) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { if (bring) requester.bringIntoView() }
    Text(
        text,
        modifier = Modifier.bringIntoViewRequester(requester).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

/**
 * The text field of one input: a number keyboard, and only what [TrackedValues.parse] accepts is
 * sent to [onSet] as a number (see [InputText] for what a refused text sends). The field is marked
 * when its text is refused or its [unsaved] value was not saved, and a screen reader says what is
 * wrong with it together with the field.
 * The input the user was editing before a rotation gets the focus back ([FocusMemory]).
 */
@Composable
private fun NumberInput(
    input: InputText,
    shown: String,
    unsaved: Boolean,
    modifier: Modifier,
    onSet: (Double?) -> Unit,
) {
    val locale = currentLocale()
    val separator = decimalSeparator(locale)
    val grouping = groupingSeparator(locale)
    val focusManager = LocalFocusManager.current
    val memory = LocalFocusMemory.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (memory?.takeRestore(input.focusKey) == true) requester.requestFocus() }
    val refused = { text: String -> TrackedValues.parse(text, separator, grouping) == TypedValue.Refused }
    val problem =
        when {
            refused(input.text) -> stringResource(R.string.track_refused)
            unsaved -> stringResource(R.string.track_not_saved)
            else -> null
        }
    // Leaving the app while a refused text is being typed puts back what was stored.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { input.stopped(refused(input.text), onSet) }
    OutlinedTextField(
        value = input.text,
        onValueChange = { new ->
            // A text longer than any number is refused whole, a paste included.
            if (new.length <= TrackedValues.MAX_TYPED_CHARS) {
                input.edit(new, TrackedValues.parse(new, separator, grouping), refused(input.text), onSet)
            }
        },
        modifier =
            modifier
                .focusRequester(requester)
                .semantics { problem?.let { error(it) } }
                .onFocusChanged {
                    if (it.isFocused) memory?.gained(input.focusKey)
                    input.focusChanged(it.isFocused, refused(input.text), onSet)
                },
        singleLine = true,
        isError = problem != null,
        placeholder = { if (shown.isNotEmpty()) Text(shown) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions =
            KeyboardActions(
                onDone = {
                    memory?.released()
                    focusManager.clearFocus()
                    input.settle(shown)
                },
            ),
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}

/** A minus or plus button of [symbol], announced as [description], at least 48 dp by 48 dp. */
@Composable
private fun StepButton(
    symbol: String,
    description: String,
    onClick: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = MIN_TARGET, minHeight = MIN_TARGET)
                .border(2.dp, colors.muted, PillShape)
                .clickable(role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { contentDescription = description }
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium, color = colors.ink)
    }
}

/** The field's label above its input: the label, then the unit in brackets. */
@Composable
private fun fieldLabel(field: TrackField): String =
    field.unit?.let { stringResource(R.string.track_label_unit, isolate(field.label), isolate(it)) }
        ?: isolate(field.label)

/** What a screen reader says for the field: the label, then the unit. */
@Composable
private fun fieldDescription(field: TrackField): String =
    field.unit?.let { stringResource(R.string.track_description_unit, isolate(field.label), isolate(it)) }
        ?: isolate(field.label)

private val MIN_FIELD_WIDTH = 96.dp
