package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.schedule.PlanDay
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.MIN_TARGET
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Seven day buttons, Monday to Sunday (spec F-04): the short weekday name and the day type's
 * label; today has an accent outline, the selected day inverted colors, and a complete day (at
 * least one item, every one done) a check before its name. They share the width equally; when
 * larger text needs more room, or the screen is too narrow for 48 dp each, the row scrolls sideways
 * instead of clipping. Each button announces
 * itself as "<weekday>, <label>", with ", today" and ", complete" when they apply (spec F-18), so
 * neither state is carried by color alone.
 */
@Composable
internal fun WeekStrip(
    state: PlanUiState.Ready,
    onSelectDay: (LocalDate) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 4.dp
        val cell = (maxWidth - gap * (state.week.size - 1)) / state.week.size
        val scroll = rememberScrollState()
        // Where each button starts and ends in the row, so a selected day off the strip is scrolled into it
        // (the row is wider than the screen below about 392 dp, or with large text).
        val starts = remember(state.week.size) { IntArray(state.week.size) }
        val ends = remember(state.week.size) { IntArray(state.week.size) }
        val selected = state.week.indexOfFirst { it.date == state.selected }
        LaunchedEffect(state.selected) {
            withFrameNanos {}
            if (selected >= 0) {
                val visible = scroll.value..(scroll.value + scroll.viewportSize)
                when {
                    starts[selected] < visible.first -> scroll.animateScrollTo(starts[selected])
                    ends[selected] > visible.last -> scroll.animateScrollTo(ends[selected] - scroll.viewportSize)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            state.week.forEachIndexed { index, day ->
                DayButton(
                    state = state,
                    day = day,
                    onClick = { onSelectDay(day.date) },
                    modifier =
                        Modifier.widthIn(min = maxOf(cell, MIN_TARGET)).onPlaced {
                            starts[index] = it.positionInParent().x.roundToInt()
                            ends[index] = starts[index] + it.size.width
                        },
                )
            }
        }
    }
}

/** The button of [day], one of the days of [state]'s week. */
@Composable
private fun DayButton(
    state: PlanUiState.Ready,
    day: PlanDay,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isToday = day.date == state.today
    val isSelected = day.date == state.selected
    val isComplete = state.progressOf(day.date).isComplete
    val colors = LocalYawtaColors.current
    val locale = currentLocale()
    val description = dayDescription(day, isToday, isComplete)
    val border =
        when {
            isSelected -> colors.ink
            isToday -> colors.accent
            else -> colors.muted
        }
    Column(
        modifier =
            modifier
                .heightIn(min = 54.dp)
                .background(if (isSelected) colors.ink else colors.surface, DayShape)
                .border(2.dp, border, DayShape)
                .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
                .clearAndSetSemantics { contentDescription = description }
                .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isComplete) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = if (isSelected) colors.bg else colors.done,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                weekdayShortName(day.date.dayOfWeek, locale),
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) colors.bg else colors.ink,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            day.dayType.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) colors.bg else colors.muted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** What a day button announces: "<weekday>, <label>", then ", today" and ", complete" when they apply. */
@Composable
private fun dayDescription(
    day: PlanDay,
    isToday: Boolean,
    isComplete: Boolean,
): String =
    stringResource(
        when {
            isToday && isComplete -> R.string.week_day_today_complete
            isToday -> R.string.week_day_today
            isComplete -> R.string.week_day_complete
            else -> R.string.week_day
        },
        weekdayName(day.date.dayOfWeek, currentLocale()),
        isolate(day.dayType.label),
    )

/** The day buttons' shape. */
private val DayShape = RoundedCornerShape(size = 10.dp)
