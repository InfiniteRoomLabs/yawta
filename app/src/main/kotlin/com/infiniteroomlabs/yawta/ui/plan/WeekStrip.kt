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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.schedule.PlanDay
import com.infiniteroomlabs.yawta.ui.isolate
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import java.time.LocalDate

/**
 * Seven day buttons, Monday to Sunday (spec F-04): the short weekday name and the day type's
 * label; today has an accent outline and the selected day inverted colors. They share the width
 * equally; when larger text needs more room the row scrolls sideways instead of clipping. Each
 * button announces itself as "<weekday>, <label>" and ", today" for today (spec F-18); the
 * complete state arrives with tracking (Phase 6).
 */
@Composable
internal fun WeekStrip(
    state: PlanUiState.Ready,
    onSelectDay: (LocalDate) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 4.dp
        val cell = (maxWidth - gap * (state.week.size - 1)) / state.week.size
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            state.week.forEach { day ->
                DayButton(
                    day = day,
                    isToday = day.date == state.today,
                    isSelected = day.date == state.selected,
                    onClick = { onSelectDay(day.date) },
                    modifier = Modifier.widthIn(min = cell),
                )
            }
        }
    }
}

@Composable
private fun DayButton(
    day: PlanDay,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYawtaColors.current
    val locale = currentLocale()
    val name = weekdayName(day.date.dayOfWeek, locale)
    val description =
        stringResource(if (isToday) R.string.week_day_today else R.string.week_day, name, isolate(day.dayType.label))
    val border =
        when {
            isSelected -> colors.ink
            isToday -> colors.accent
            else -> colors.line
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
        Text(
            weekdayShortName(day.date.dayOfWeek, locale),
            style = MaterialTheme.typography.labelMedium,
            color = if (isSelected) colors.bg else colors.ink,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            day.dayType.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) colors.bg else colors.muted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The day buttons' shape. */
private val DayShape = RoundedCornerShape(size = 10.dp)
