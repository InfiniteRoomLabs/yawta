package com.infiniteroomlabs.yawta.ui.plan

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.Block
import com.infiniteroomlabs.yawta.domain.plan.DayType
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import java.time.LocalDate
import java.util.Locale

/** Test tag of the Plan screen's scrolling list. */
const val PLAN_LIST_TAG = "plan-list"

/**
 * The Plan screen (spec section 8): header, today card, week strip, the selected day's title and
 * progress, and its blocks. Read-only: nothing on it records progress yet.
 */
@Composable
fun PlanScreen(
    state: PlanUiState.Ready,
    onSelectDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val day = state.selectedDay
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(PLAN_LIST_TAG),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") { PlanHeader(state.plan) }
        item(key = "today") { TodayCard(state) }
        item(key = "week") { WeekStrip(state, onSelectDay) }
        if (state.isSample) item(key = "sample-banner") { SampleBanner() }
        item(key = "title") { DayTitle(state) }
        if (day.blocks.isEmpty()) {
            item(key = "no-blocks") { DayTypeCard(day.dayType) }
        } else {
            items(day.blocks, key = { "block-${it.id}" }) { block -> BlockCard(state.plan, block) }
        }
    }
}

@Composable
private fun PlanHeader(plan: Plan) {
    val colors = LocalYawtaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        plan.tagline?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = colors.accent) }
        Text(
            plan.name,
            style = MaterialTheme.typography.displaySmall,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        plan.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.muted) }
    }
}

@Composable
private fun TodayCard(state: PlanUiState.Ready) {
    val colors = LocalYawtaColors.current
    val locale = currentLocale()
    val line =
        when (val todayLine = state.todayLine) {
            is TodayLine.NextUp -> {
                stringResource(R.string.next_up, isolate(todayLine.item.name))
            }

            is TodayLine.Upcoming -> {
                val session = todayLine.session
                stringResource(
                    R.string.next_session,
                    weekdayName(session.date.dayOfWeek, locale),
                    clockText(session.start, timePattern(locale), locale),
                    isolate(session.dayType.label),
                )
            }

            TodayLine.Nothing -> {
                null
            }
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.accent, CardShape)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(R.string.today_is, weekdayName(state.today.dayOfWeek, locale)),
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onAccent,
            modifier = Modifier.semantics { heading() },
        )
        Text(state.todayDay.dayType.summary, style = MaterialTheme.typography.bodyLarge, color = colors.onAccent)
        line?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = colors.onAccent)
        }
    }
}

@Composable
private fun DayTitle(state: PlanUiState.Ready) {
    val colors = LocalYawtaColors.current
    val day = state.selectedDay
    val title =
        if (day.date == state.today) {
            stringResource(R.string.todays_plan)
        } else {
            stringResource(R.string.days_plan, weekdayName(day.date.dayOfWeek, currentLocale()))
        }
    val total = day.items.size
    // Nothing can be marked done before tracking arrives (Phase 6).
    val done = 0
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            if (total > 0) {
                Text(
                    pluralStringResource(R.plurals.day_progress, total, done, total),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.done,
                )
            }
        }
        if (total > 0) {
            LinearProgressIndicator(
                progress = { done.toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
                color = colors.done,
                trackColor = colors.line,
                drawStopIndicator = {},
            )
        }
    }
}

/** A day type without blocks: one card with "<label> day" and the summary (spec F-05). */
@Composable
private fun DayTypeCard(dayType: DayType) {
    val colors = LocalYawtaColors.current
    Column(
        modifier = Modifier.cardFrame(colors.surface, colors.line).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(R.string.day_type_day, isolate(dayType.label)),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(dayType.summary, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
    }
}

@Composable
private fun BlockCard(
    plan: Plan,
    block: Block,
) {
    val colors = LocalYawtaColors.current
    val sets = plan.setsOption
    Column(
        modifier = Modifier.cardFrame(colors.surface, colors.line).padding(start = 16.dp, end = 16.dp, top = 16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            Text(
                block.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            block.meta?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.muted) }
            if (block.showSetsOption && sets != null) {
                // The plan's default choice; choosing another arrives with tracking (Phase 6).
                val chosen = sets.choices.first { it.value == sets.default }
                Text(
                    stringResource(R.string.sets_option, isolate(sets.label), isolate(chosen.label)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.ink,
                )
            }
        }
        block.items.forEachIndexed { index, item ->
            HorizontalDivider(color = colors.line)
            ItemRow(number = index + 1, item = item, sets = sets?.default)
        }
    }
}

/** One item (spec F-06): number, name and dose on one wrapping row, cue, then what it asks for. */
@Composable
private fun ItemRow(
    number: Int,
    item: Item,
    sets: Int?,
) {
    val colors = LocalYawtaColors.current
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
                Text(item.name, style = MaterialTheme.typography.titleSmall, color = colors.ink)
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
            if (item.kind == ItemKind.SETS && sets != null) {
                Text(
                    pluralStringResource(R.plurals.sets_count, sets, sets),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }
        }
    }
}

/** The locale the screen is shown in. */
@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** The device's 12 or 24 hour time pattern for [locale]. */
@Composable
private fun timePattern(locale: Locale): String {
    val skeleton = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm"
    return DateFormat.getBestDateTimePattern(locale, skeleton)
}

/** The frame of a card: full width, [background], and a thin [outline] (spec section 8: surface and line). */
internal fun Modifier.cardFrame(
    background: Color,
    outline: Color,
): Modifier = fillMaxWidth().background(background, CardShape).border(1.dp, outline, CardShape)

/** Cards and the today card. */
internal val CardShape = RoundedCornerShape(size = 14.dp)
