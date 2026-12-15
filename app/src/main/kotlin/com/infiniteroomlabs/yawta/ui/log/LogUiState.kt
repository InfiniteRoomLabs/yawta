package com.infiniteroomlabs.yawta.ui.log

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.progress.ActivityLog
import com.infiniteroomlabs.yawta.domain.progress.DayRecord
import com.infiniteroomlabs.yawta.domain.progress.LogDay
import java.time.LocalDate

/** What the Log screen shows (spec F-21). */
sealed interface LogUiState {
    /** The plan or the progress is being read. */
    data object Loading : LogUiState

    /**
     * The log of the active plan.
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

        /** What [date] says; made when its entry is composed, not for the whole log at once. */
        fun day(date: LocalDate): LogDay = log.day(date, records.getValue(date), sets)
    }
}
