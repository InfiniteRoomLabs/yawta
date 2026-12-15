package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.ItemTimer
import com.infiniteroomlabs.yawta.domain.plan.SetsOption
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.timer.durationText

/**
 * The plan's sets option (spec F-11): its label, then one button for each choice with the plan's
 * label, the chosen one inverted. The choice is the plan's, so it changes every block that shows it.
 * Each button is a radio button of one group, so its selection is announced, not only drawn.
 */
@Composable
internal fun SetsOptionControl(
    option: SetsOption,
    chosen: Int,
    onChoose: (Int) -> Unit,
) {
    val colors = LocalYawtaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        Text(
            option.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = colors.ink,
        )
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            option.choices.forEach { choice ->
                val selected = choice.value == chosen
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = MIN_TARGET, minHeight = MIN_TARGET)
                            .background(if (selected) colors.ink else Color.Transparent, PillShape)
                            .border(2.dp, if (selected) colors.ink else colors.line, PillShape)
                            .selectable(selected = selected, role = Role.RadioButton) { onChoose(choice.value) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        choice.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) colors.bg else colors.ink,
                    )
                }
            }
        }
    }
}

/**
 * One item (spec F-06) on the day [state] selects: number, name and dose on one wrapping row, cue,
 * the Start buttons of its timers (F-09), then what it asks for: the set circles of a sets item
 * (F-07) or the done toggle of a check item (F-08), then its tracked fields (F-20). A done item's
 * name is struck through and announced as done.
 */
@Composable
internal fun ItemRow(
    number: Int,
    item: Item,
    state: PlanUiState.Ready,
    actions: PlanActions,
) {
    val colors = LocalYawtaColors.current
    val progress = state.selectedProgress
    val done = progress.isDone(item)
    val doneState = stringResource(R.string.item_done_state)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Text(
            number.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = colors.muted,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    modifier = Modifier.semantics { if (done) stateDescription = doneState },
                )
                item.dose?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent,
                    )
                }
            }
            item.cue?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.muted) }
            TimerStarts(item, actions.onStartTimer)
            when (item.kind) {
                ItemKind.SETS -> {
                    progress.sets?.let { sets ->
                        SetCircles(progress.countOf(item), sets) { circle -> actions.onTapSet(item, circle) }
                    }
                }

                ItemKind.CHECK -> {
                    CheckToggle(done) { actions.onToggleCheck(item) }
                }
            }
            val tracked = progress.trackedOf(item)
            if (tracked.isNotEmpty()) {
                TrackedFields(item, tracked, state.selected, state.unsavedOf(item)) { field, value ->
                    actions.onSetValue(item, field, value)
                }
            }
        }
    }
}

/**
 * "Sets done" and circles 1..[sets], circle i filled when i <= [count] (spec F-07, F-18). A filled
 * circle differs from an empty one in shape, not only in color, and each announces "Set i of n,
 * done" or "Set i of n, not done".
 */
@Composable
private fun SetCircles(
    count: Int,
    sets: Int,
    onTap: (Int) -> Unit,
) {
    val colors = LocalYawtaColors.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.sets_done), style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        for (circle in 1..sets) {
            val filled = circle <= count
            val description =
                stringResource(if (filled) R.string.set_circle_done else R.string.set_circle_not_done, circle, sets)
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = MIN_TARGET, minHeight = MIN_TARGET)
                        .background(if (filled) colors.done else Color.Transparent, CircleShape)
                        .border(2.dp, if (filled) colors.done else colors.line, CircleShape)
                        .clickable(role = Role.Button) { onTap(circle) }
                        .clearAndSetSemantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    circle.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (filled) colors.surface else colors.ink,
                )
            }
        }
    }
}

/** The Start buttons of [item]'s timers (spec F-09), in the plan's order; nothing for an item without any. */
@Composable
private fun TimerStarts(
    item: Item,
    onStart: (Item, ItemTimer) -> Unit,
) {
    if (item.timers.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item.timers.forEach { timer -> TimerStart(timer) { onStart(item, timer) } }
    }
}

/**
 * A Start button of an item timer (spec F-09): "Start <duration>", for example "Start 20 seconds"
 * or "Start 1 minute 30 seconds", on the accent's soft color; it starts the timer with its label.
 */
@Composable
private fun TimerStart(
    timer: ItemTimer,
    onStart: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    Button(
        onClick = onStart,
        modifier = Modifier.heightIn(min = MIN_TARGET),
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(containerColor = colors.accentSoft, contentColor = colors.accent),
    ) {
        Text(stringResource(R.string.timer_start, durationText(timer.seconds)), fontWeight = FontWeight.Bold)
    }
}

/** The done toggle of a check item (spec F-08): "Mark done" when not done, "Done" with a check when done. */
@Composable
private fun CheckToggle(
    done: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalYawtaColors.current
    if (done) {
        Button(
            onClick = onToggle,
            modifier = Modifier.heightIn(min = MIN_TARGET),
            colors = ButtonDefaults.buttonColors(containerColor = colors.done, contentColor = colors.surface),
        ) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.check_done), fontWeight = FontWeight.Bold)
        }
    } else {
        OutlinedButton(
            onClick = onToggle,
            modifier = Modifier.heightIn(min = MIN_TARGET),
            border = BorderStroke(2.dp, colors.line),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
        ) {
            Text(stringResource(R.string.check_mark_done), fontWeight = FontWeight.Bold)
        }
    }
}

/** The smallest touch target (spec F-18). */
internal val MIN_TARGET = 48.dp

/** The pill shape of the sets option buttons and of the step buttons of a tracked field. */
internal val PillShape = RoundedCornerShape(percent = 50)
