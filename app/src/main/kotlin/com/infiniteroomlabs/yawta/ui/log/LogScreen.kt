package com.infiniteroomlabs.yawta.ui.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.progress.LogEntry
import com.infiniteroomlabs.yawta.domain.progress.LoggedProgress
import com.infiniteroomlabs.yawta.domain.progress.LoggedValue
import com.infiniteroomlabs.yawta.ui.dateText
import com.infiniteroomlabs.yawta.ui.numberText
import com.infiniteroomlabs.yawta.ui.plan.currentLocale
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import java.util.Locale

/** Test tag of the Log screen's scrolling list. */
const val LOG_LIST_TAG = "log-list"

/**
 * The Log screen (spec F-21): every date of the active plan that has progress or tracked values,
 * newest first, each with one line per item. The list is lazy: a date's lines are made when it
 * comes near the screen, and nothing on it can be changed.
 */
@Composable
fun LogScreen(
    state: LogUiState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYawtaColors.current
    when (state) {
        LogUiState.Loading -> {
            val description = stringResource(R.string.loading_plan)
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.semantics { contentDescription = description })
            }
        }

        is LogUiState.Ready -> {
            LazyColumn(
                modifier = modifier.fillMaxSize().testTag(LOG_LIST_TAG),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "title") {
                    Text(
                        stringResource(R.string.log_title),
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                if (state.dates.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.log_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.muted,
                        )
                    }
                } else {
                    // A row at a time: a date may hold a line for each of the 200 items of a plan, and
                    // composing them as one item took seconds on the managed device.
                    items(state.rowCount) { index -> LogRowView(state.rowAt(index)) }
                }
            }
        }
    }
}

@Composable
private fun LogRowView(row: LogRow) {
    val colors = LocalYawtaColors.current
    val locale = currentLocale()
    when (row) {
        is LogRow.Date -> {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                HorizontalDivider(color = colors.line)
                Text(
                    dateText(row.date, locale),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                )
            }
        }

        is LogRow.Entry -> {
            Text(lineOf(row.entry, locale), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
        }
    }
}

/**
 * One line of a date: the item's name, then its tracked values with their units, then what its
 * count says. An item the plan no longer has is named by its stored id and says so, and a value
 * the plan no longer has a field for is named by its stored key without a unit: the line says
 * only what is stored. Plan text is isolated, since it stands beside the app's own words.
 */
@Composable
private fun lineOf(
    entry: LogEntry,
    locale: Locale,
): String {
    val name =
        entry.name?.let { isolate(it) }
            ?: stringResource(R.string.log_item_gone, isolate(entry.itemId))
    val values = entry.values.map { valueText(it, locale) }.joinToString(stringResource(R.string.log_value_separator))
    val progress =
        when (val progress = entry.progress) {
            LoggedProgress.NotMarkedDone -> {
                stringResource(R.string.log_not_marked_done)
            }

            LoggedProgress.Done -> {
                stringResource(R.string.log_done)
            }

            is LoggedProgress.SetsDone -> {
                pluralStringResource(
                    R.plurals.log_sets_done,
                    progress.of,
                    progress.done,
                    progress.of,
                )
            }

            is LoggedProgress.Recorded -> {
                stringResource(R.string.log_recorded, progress.count)
            }
        }
    val detail =
        listOf(values, progress)
            .filter {
                it.isNotEmpty()
            }.joinToString(stringResource(R.string.log_part_separator))
    return stringResource(R.string.log_line, name, detail)
}

@Composable
private fun valueText(
    value: LoggedValue,
    locale: Locale,
): String {
    val number = numberText(value.value, locale)
    val label = isolate(value.label ?: value.key)
    return value.unit?.let { stringResource(R.string.log_value, label, number, isolate(it)) }
        ?: stringResource(R.string.log_value_no_unit, label, number)
}
