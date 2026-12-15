package com.infiniteroomlabs.yawta.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.schedule.PlanDay
import com.infiniteroomlabs.yawta.domain.schedule.Schedule
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate

/** What the Plan and Notes screens show. */
sealed interface PlanUiState {
    /** The plan store is being read. */
    data object Loading : PlanUiState

    /**
     * The active plan on the current week.
     *
     * @property plan the active plan.
     * @property isSample whether it is the bundled sample.
     * @property today today's local date.
     * @property week the plan's seven days of today's week, Monday first.
     * @property selected the date the day plan shows (spec F-02); not persisted.
     * @property todayLine the today card's third line.
     * @property showRecoveredMessage whether to tell the user, once, that an unreadable plan was
     *   set aside (spec section 6).
     */
    data class Ready(
        val plan: Plan,
        val isSample: Boolean,
        val today: LocalDate,
        val week: List<PlanDay>,
        val selected: LocalDate,
        val todayLine: TodayLine,
        val showRecoveredMessage: Boolean,
    ) : PlanUiState {
        /** Today's day of the plan. */
        val todayDay: PlanDay get() = week.first { it.date == today }

        /** The selected day of the plan. */
        val selectedDay: PlanDay get() = week.first { it.date == selected }

        /** How a state is built. */
        companion object {
            /** The state of [plan] on the week of [today], showing [selected]. */
            fun of(
                plan: Plan,
                isSample: Boolean,
                today: LocalDate,
                selected: LocalDate = today,
                showRecoveredMessage: Boolean = false,
            ): Ready =
                Ready(
                    plan = plan,
                    isSample = isSample,
                    today = today,
                    week = Schedule.week(plan, today),
                    selected = selected,
                    todayLine = Schedule.todayLine(plan, today),
                    showRecoveredMessage = showRecoveredMessage,
                )
        }
    }
}

/**
 * The state of the Plan and Notes screens (spec F-02 to F-06, F-12): the active plan from the
 * plan store and the week around today by the injected clock. Read-only in this version.
 *
 * @param store the plan store, read at start and again whenever its revision changes.
 * @param clock the current time; a new value on each call (spec K-05).
 * @param io where the plan store is read.
 */
class PlanViewModel(
    private val store: PlanStore,
    private val clock: () -> Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow<PlanUiState>(PlanUiState.Loading)

    /** The screens' state. */
    val state: StateFlow<PlanUiState> = mutableState.asStateFlow()

    init {
        // The first value reads the plan at start; each later one is a change of the active plan
        // (an import, restoring the sample), which replaces what is shown.
        viewModelScope.launch { store.revision.collect { load() } }
    }

    /** Reads the active plan off the main thread and shows it on today's week. */
    private suspend fun load() {
        val active = withContext(io) { store.read() }
        val today = Schedule.today(clock())
        mutableState.update { previous ->
            val shown = previous as? PlanUiState.Ready
            // The same week keeps the selected day; a new plan does not change which day is looked at.
            val selected = shown?.selected?.takeIf { shown.today == today } ?: today
            PlanUiState.Ready.of(
                active.plan,
                active.isSample,
                today,
                selected = selected,
                showRecoveredMessage = active.recovered || shown?.showRecoveredMessage == true,
            )
        }
    }

    /** Selects [date] when it falls in the shown week (spec F-02, F-04). */
    fun selectDay(date: LocalDate) {
        mutableState.update { state ->
            if (state is PlanUiState.Ready && state.week.any { it.date == date }) state.copy(selected = date) else state
        }
    }

    /**
     * Reads the clock again. When the local date has changed, the week moves to the new date's
     * week and the selection resets to today (spec F-02); the activity calls this on resume.
     */
    fun refreshToday() {
        val today = Schedule.today(clock())
        mutableState.update { state ->
            if (state is PlanUiState.Ready && state.today != today) {
                PlanUiState.Ready.of(
                    state.plan,
                    state.isSample,
                    today,
                    showRecoveredMessage = state.showRecoveredMessage,
                )
            } else {
                state
            }
        }
    }

    /** The recovered-plan message was shown; it does not show again. */
    fun recoveredMessageShown() {
        mutableState.update { state ->
            if (state is PlanUiState.Ready) state.copy(showRecoveredMessage = false) else state
        }
    }

    /** How the activity makes one. */
    companion object {
        /** A factory that takes the plan store and the clock from [container] and reads on [io]. */
        fun factory(
            container: AppContainer,
            io: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { PlanViewModel(container.planStore, container.clock, io) }
            }
    }
}
