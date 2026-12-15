package com.infiniteroomlabs.yawta.ui.log

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.progress.ActivityLog
import com.infiniteroomlabs.yawta.domain.progress.DayRecord
import com.infiniteroomlabs.yawta.domain.progress.LogDay
import com.infiniteroomlabs.yawta.domain.progress.LogEntry
import java.time.LocalDate
import java.util.Arrays

/** What the Log screen shows (spec F-21). */
sealed interface LogUiState {
    /** The plan or the progress is being read. */
    data object Loading : LogUiState

    /**
     * The log of the active plan, as one list of rows: for each date, a row with the date and then a
     * row for each of its entries, newest date first. The list is not made as a whole. A day may
     * hold a line for each of the 200 items a plan may have, so the screen composes a row at a
     * time, and a row is made when the list asks for it.
     *
     * @property plan the active plan, which names its items and fields.
     * @property sets the number of set circles the plan shows now; null for a plan without a sets choice.
     * @property records the stored record of every date of the plan.
     */
    data class Ready(
        val plan: Plan,
        val sets: Int?,
        val records: Map<LocalDate, DayRecord>,
    ) : LogUiState {
        private val log = ActivityLog(plan)

        /** The dates the log lists, newest first; found when the screen first asks, not before. */
        val dates: List<LocalDate> by lazy { log.dates(records) }

        // The index of the first row of each date, and the number of rows at the end.
        private val starts: IntArray by lazy {
            var at = 0
            IntArray(dates.size + 1) { index ->
                at.also { if (index < dates.size) at += 1 + log.entryCount(records.getValue(dates[index])) }
            }
        }

        /** The number of rows: a date row and an entry row for each entry, for every date. */
        val rowCount: Int get() = starts.last()

        // The day the last row was made from: the rows of one day are asked for one after the other.
        private var made: LogDay? = null

        /** The row at [index], 0 until [rowCount]. */
        fun rowAt(index: Int): LogRow {
            val found = Arrays.binarySearch(starts, 0, dates.size, index)
            val at = if (found >= 0) found else -found - 2
            val offset = index - starts[at]
            if (offset == 0) return LogRow.Date(dates[at])
            return LogRow.Entry(dayOf(dates[at]).entries[offset - 1])
        }

        private fun dayOf(date: LocalDate): LogDay =
            made?.takeIf { it.date == date } ?: log.day(date, records.getValue(date), sets).also { made = it }
    }
}

/** One row of the log. */
sealed interface LogRow {
    /**
     * The heading of a date.
     *
     * @property date the date.
     */
    data class Date(
        val date: LocalDate,
    ) : LogRow

    /**
     * One item's line of the date above it.
     *
     * @property entry the item's line.
     */
    data class Entry(
        val entry: LogEntry,
    ) : LogRow
}
