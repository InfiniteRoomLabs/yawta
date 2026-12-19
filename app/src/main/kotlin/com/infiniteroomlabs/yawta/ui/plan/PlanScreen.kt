package com.infiniteroomlabs.yawta.ui.plan

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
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
import com.infiniteroomlabs.yawta.domain.plan.ItemTimer
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.progress.DayProgress
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.domain.schedule.clockText
import com.infiniteroomlabs.yawta.ui.theme.CardSegment
import com.infiniteroomlabs.yawta.ui.theme.CardShape
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.cardFrame
import com.infiniteroomlabs.yawta.ui.theme.cardSegment
import java.time.LocalDate
import java.util.Locale

/** Test tag of the Plan screen's scrolling list. */
const val PLAN_LIST_TAG = "plan-list"

/**
 * What the Plan screen can ask for. The defaults do nothing, so a test names only what it uses.
 *
 * @property onSelectDay select a day of the week (spec F-02, F-04).
 * @property onTapSet tap a circle, numbered from 1, of a sets item (spec F-07); a tap that raises the
 *   count starts the rest timer once it is stored.
 * @property onToggleCheck toggle a check item (spec F-08).
 * @property onChooseSets choose a sets value of the plan's sets option (spec F-11).
 * @property onSetValue set the value of a tracked field of an item, or remove it when null (spec F-20).
 * @property onStartTimer start a timer of an item (spec F-09).
 * @property onRecoveredMessageShown the one-shot message about unreadable saved data was shown
 *   (spec section 6).
 */
data class PlanActions(
    val onSelectDay: (LocalDate) -> Unit = {},
    val onTapSet: (Item, Int) -> Unit = { _, _ -> },
    val onToggleCheck: (Item) -> Unit = {},
    val onChooseSets: (Int) -> Unit = {},
    val onSetValue: (Item, TrackField, Double?) -> Unit = { _, _, _ -> },
    val onStartTimer: (ItemTimer) -> Unit = {},
    val onRecoveredMessageShown: () -> Unit = {},
)

/**
 * The Plan screen (spec section 8): header, today card, week strip, the selected day's title and
 * progress, and its blocks, whose items record sets and checks on the selected day.
 *
 * Each item of a block is a row of the list of its own, under a row with the block's head, and the
 * block's card is drawn in segments across those rows: a block of 50 items with four tracked fields
 * each, which a plan may have, composed as one row held the first frame for over seven seconds on
 * the managed device and ended in "not responding" (spec F-20, Phase 7 review gate). The rows are
 * keyed by block and item id, so a store emission or a new day keeps the list where it is.
 */
@Composable
fun PlanScreen(
    state: PlanUiState.Ready,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    // The number input being edited, kept across a rotation (FocusMemory).
    val focusMemory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory() }
    // A restored memory hands the focus over only to an input composed in the first frames; one that
    // comes later (another day, a row scrolled away) would open the keyboard long after the rotation.
    LaunchedEffect(focusMemory) {
        withFrameNanos {}
        withFrameNanos {}
        focusMemory.dropRestore()
    }
    // Showing another day ends the edit of an input of the day shown before.
    LaunchedEffect(state.selected) {
        if (focusMemory.wanted?.startsWith("${state.selected}/") == false) focusMemory.released()
    }
    TrackKeyboard(focusMemory)
    CompositionLocalProvider(LocalFocusMemory provides focusMemory) {
        val day = state.selectedDay
        LazyColumn(
            modifier = modifier.fillMaxSize().testTag(PLAN_LIST_TAG),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        ) {
            item(key = "header") { PlanHeader(state.plan) }
            section("today") { TodayCard(state) }
            section("week") { WeekStrip(state, actions.onSelectDay) }
            if (state.isSample) section("sample-banner") { SampleBanner() }
            section("title") { DayTitle(state, state.selectedProgress) }
            if (day.blocks.isEmpty()) {
                section("no-blocks") { DayTypeCard(day.dayType) }
            } else {
                day.blocks.forEach { block -> blockRows(state, block, actions) }
            }
        }
    }
}

/** A row of the list that starts a new part of the screen, [SECTION_GAP] below the one before it. */
private fun LazyListScope.section(
    key: String,
    content: @Composable () -> Unit,
) {
    item(key = key) { Box(Modifier.padding(top = SECTION_GAP)) { content() } }
}

/**
 * The rows of [block] (spec F-05): its head (title, meta, and the sets option), then one row for
 * each item, numbered from 1, each composed only when the list shows it. Together they draw one
 * card: the head its top, each item its sides, and the last item its bottom.
 */
private fun LazyListScope.blockRows(
    state: PlanUiState.Ready,
    block: Block,
    actions: PlanActions,
) {
    val last = block.items.lastIndex
    item(key = "block-${block.id}", contentType = BLOCK_HEAD) {
        BlockHead(state, block, actions, if (last < 0) CardSegment.WHOLE else CardSegment.TOP)
    }
    block.items.forEachIndexed { index, item ->
        item(key = "item-${item.id}", contentType = BLOCK_ITEM) {
            val colors = LocalYawtaColors.current
            val segment = if (index == last) CardSegment.BOTTOM else CardSegment.MIDDLE
            Column(Modifier.cardSegment(segment, colors.surface, colors.line).padding(horizontal = CARD_PADDING)) {
                HorizontalDivider(color = colors.line)
                ItemRow(number = index + 1, item = item, state = state, actions = actions)
            }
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

/** The head of a block's card, the [segment] of the card it draws: title, meta, and the sets option. */
@Composable
private fun BlockHead(
    state: PlanUiState.Ready,
    block: Block,
    actions: PlanActions,
    segment: CardSegment,
) {
    val colors = LocalYawtaColors.current
    val option = state.plan.setsOption
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier =
            Modifier
                .padding(top = SECTION_GAP)
                .cardSegment(segment, colors.surface, colors.line)
                .padding(start = CARD_PADDING, end = CARD_PADDING, top = CARD_PADDING, bottom = 10.dp),
    ) {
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
}

/** The space between two parts of the screen, and above a block's card. */
private val SECTION_GAP = 20.dp

/** The space inside a card between its frame and what it holds. */
private val CARD_PADDING = 16.dp

// The kinds of rows a block makes, so the list can reuse one row's nodes for another of its kind.
private const val BLOCK_HEAD = "block-head"
private const val BLOCK_ITEM = "block-item"

/** The locale the screen is shown in. */
@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** The device's 12 or 24 hour time pattern for [locale]. */
@Composable
private fun timePattern(locale: Locale): String {
    val skeleton = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm"
    return DateFormat.getBestDateTimePattern(locale, skeleton)
}
