package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.progress.TrackedState
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.progress.TypedValue
import com.infiniteroomlabs.yawta.ui.decimalSeparator
import com.infiniteroomlabs.yawta.ui.isolate
import com.infiniteroomlabs.yawta.ui.numberText
import com.infiniteroomlabs.yawta.ui.shortDateText
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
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
 * is not a number the store keeps is never sent (the input says so and the stored value stays).
 */
@Composable
internal fun TrackedFields(
    item: Item,
    states: List<TrackedState>,
    date: LocalDate,
    onSet: (TrackField, Double?) -> Unit,
) {
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        states.forEach { state ->
            // The saved text of an input is scoped by this key: a day, an item, and a field each have their own.
            key(date, item.id, state.field.key) {
                TrackedInput(item, state, locale) { value -> onSet(state.field, value) }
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
 * @property text what the input holds.
 * @property lastShown the value the store last showed for the field, as text.
 */
internal class InputText(
    text: String,
    var lastShown: String,
) {
    var text: String by mutableStateOf(text)

    /**
     * Whether the input has the focus. Losing it is not a signal to change the text: on a rotation
     * Compose clears the focus while the window still has it, and then saves the state a second
     * time (observed on the managed device, API 37), so a text reset on losing the focus is saved
     * in place of what was typed.
     */
    var focused = false

    /** The store shows [shown] now: a new value replaces the text unless the input is being edited. */
    fun follow(shown: String) {
        if (shown != lastShown) {
            lastShown = shown
            if (!focused) text = shown
        }
    }

    /**
     * The user is done with the input (the keyboard's Done): it shows what is stored again,
     * [shown], the earlier value after a clear and the stored value after a refused text.
     */
    fun settle(shown: String) {
        text = shown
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
    locale: Locale,
    onSet: (Double?) -> Unit,
) {
    val colors = LocalYawtaColors.current
    val field = state.field
    val shown = state.shown?.let { numberText(it, locale) }.orEmpty()
    val input = rememberSaveable(saver = InputText.Saver) { InputText(shown, shown) }
    LaunchedEffect(shown) { input.follow(shown) }
    val separator = decimalSeparator(locale)
    val typed = TrackedValues.parse(input.text, separator)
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
            if (field.step != null) StepButton("-", stringResource(R.string.track_decrease, described)) { step(-1) }
            NumberInput(
                input = input,
                shown = shown,
                refused = typed == TypedValue.Refused,
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = MIN_FIELD_WIDTH)
                        .testTag(trackedInputTag(item.id, field.key))
                        .semantics { contentDescription = described },
                onSet = onSet,
            )
            if (field.step != null) StepButton("+", stringResource(R.string.track_increase, described)) { step(1) }
        }
        if (typed == TypedValue.Refused) {
            Text(
                stringResource(R.string.track_refused),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** The text field of one input: a number keyboard, and only what [TrackedValues.parse] accepts is sent to [onSet]. */
@Composable
private fun NumberInput(
    input: InputText,
    shown: String,
    refused: Boolean,
    modifier: Modifier,
    onSet: (Double?) -> Unit,
) {
    val separator = decimalSeparator(currentLocale())
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = input.text,
        onValueChange = { new ->
            // A text longer than any number is refused whole, a paste included.
            if (new.length <= TrackedValues.MAX_TYPED_CHARS) {
                input.text = new
                when (val value = TrackedValues.parse(new, separator)) {
                    TypedValue.Cleared -> onSet(null)
                    is TypedValue.Valid -> onSet(value.value)
                    TypedValue.Refused -> Unit
                }
            }
        },
        modifier = modifier.onFocusChanged { input.focused = it.isFocused },
        singleLine = true,
        isError = refused,
        placeholder = { if (shown.isNotEmpty()) Text(shown) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions =
            KeyboardActions(
                onDone = {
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
                .border(2.dp, colors.line, PillShape)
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
