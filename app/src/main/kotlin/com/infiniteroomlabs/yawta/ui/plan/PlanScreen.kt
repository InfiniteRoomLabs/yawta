package com.infiniteroomlabs.yawta.ui.plan

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.progress.DayProgress
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.isolate
import com.infiniteroomlabs.yawta.ui.theme.CardShape
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.cardFrame
import java.time.LocalDate
import java.util.Locale

/** Test tag of the Plan screen's scrolling list. */
const val PLAN_LIST_TAG = "plan-list"

/**
 * What the Plan screen can ask for. The defaults do nothing, so a test names only what it uses.
 *
 * @property onSelectDay select a day of the week (spec F-02, F-04).
 * @property onTapSet tap a circle, numbered from 1, of a sets item (spec F-07).
 * @property onToggleCheck toggle a check item (spec F-08).
 * @property onChooseSets choose a sets value of the plan's sets option (spec F-11).
 * @property onSetValue set the value of a tracked field of an item, or remove it when null (spec F-20).
 * @property onRecoveredMessageShown the one-shot message about unreadable saved data was shown
 *   (spec section 6).
 */
data class PlanActions(
    val onSelectDay: (LocalDate) -> Unit = {},
    val onTapSet: (Item, Int) -> Unit = { _, _ -> },
    val onToggleCheck: (Item) -> Unit = {},
    val onChooseSets: (Int) -> Unit = {},
    val onSetValue: (Item, TrackField, Double?) -> Unit = { _, _, _ -> },
    val onRecoveredMessageShown: () -> Unit = {},
)

/**
 * The Plan screen (spec section 8): header, today card, week strip, the selected day's title and
 * progress, and its blocks, whose items record sets and checks on the selected day.
 */
@Composable
fun PlanScreen(
    state: PlanUiState.Ready,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val day = state.selectedDay
    val progress = state.selectedProgress
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(PLAN_LIST_TAG),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") { PlanHeader(state.plan) }
        item(key = "today") { TodayCard(state) }
        item(key = "week") { WeekStrip(state, actions.onSelectDay) }
        if (state.isSample) item(key = "sample-banner") { SampleBanner() }
        item(key = "title") { DayTitle(state, progress) }
        if (day.blocks.isEmpty()) {
            item(key = "no-blocks") { DayTypeCard(day.dayType) }
        } else {
            items(day.blocks, key = { "block-${it.id}" }) { block -> BlockCard(state, block, actions) }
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

            TodayLine.AllDone -> {
                stringResource(R.string.all_done_today)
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

/** The selected day's title, and its progress text and bar when it has items (spec F-05). */
@Composable
private fun DayTitle(
    state: PlanUiState.Ready,
    progress: DayProgress,
) {
    val colors = LocalYawtaColors.current
    val day = state.selectedDay
    val title =
        if (day.date == state.today) {
            stringResource(R.string.todays_plan)
        } else {
            stringResource(R.string.days_plan, weekdayName(day.date.dayOfWeek, currentLocale()))
        }
    val total = progress.total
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
                    pluralStringResource(R.plurals.day_progress, total, progress.done, total),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.done,
                )
            }
        }
        if (total > 0) {
            LinearProgressIndicator(
                progress = { progress.done.toFloat() / total },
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
    state: PlanUiState.Ready,
    block: Block,
    actions: PlanActions,
) {
    val colors = LocalYawtaColors.current
    val option = state.plan.setsOption
    val progress = state.selectedProgress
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
            if (block.showSetsOption && option != null && state.sets != null) {
                SetsOptionControl(option, state.sets, actions.onChooseSets)
            }
        }
        block.items.forEachIndexed { index, item ->
            HorizontalDivider(color = colors.line)
            ItemRow(number = index + 1, item = item, date = state.selected, progress = progress, actions = actions)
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
