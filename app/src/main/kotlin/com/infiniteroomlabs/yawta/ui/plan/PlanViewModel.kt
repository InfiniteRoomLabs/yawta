package com.infiniteroomlabs.yawta.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.data.ActivePlan
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.data.SettingsStore
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.StoredProgress
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.progress.DayProgress
import com.infiniteroomlabs.yawta.domain.progress.RestRequest
import com.infiniteroomlabs.yawta.domain.progress.TrackedHistory
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.progress.Tracking
import com.infiniteroomlabs.yawta.domain.schedule.PlanDay
import com.infiniteroomlabs.yawta.domain.schedule.Schedule
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Clock
import java.time.LocalDate

/**
 * What the state stores hold for the plan being shown.
 *
 * @property counts the stored count of each item by item id, for a date.
 * @property sets the sets choice stored for the plan, or null when there is none.
 * @property history the stored tracked values (spec F-20).
 */
class StoredPlan(
    val counts: (LocalDate) -> Map<String, Int> = { emptyMap() },
    val sets: Int? = null,
    val history: TrackedHistory = TrackedHistory.NONE,
)

/**
 * A tracked value whose last write the store did not keep (spec F-20).
 *
 * @property planId the plan's id.
 * @property date the date the value was for.
 * @property itemId the item's id.
 * @property key the field's key.
 */
data class UnsavedValue(
    val planId: String,
    val date: LocalDate,
    val itemId: String,
    val key: String,
)

/** What the Plan and Notes screens show. */
sealed interface PlanUiState {
    /** The plan store or one of the state stores is being read. */
    data object Loading : PlanUiState

    /**
     * The active plan on the current week, with the progress of each of its days.
     *
     * @property plan the active plan.
     * @property isSample whether it is the bundled sample.
     * @property today today's local date.
     * @property week the plan's seven days of today's week, Monday first.
     * @property selected the date the day plan shows (spec F-02); not persisted.
     * @property sets the number of set circles (spec F-11): the stored choice for this plan when the
     *   plan offers it, else its default; null for a plan without a sets choice.
     * @property progress the progress of each day of [week], in the same order.
     * @property todayLine the today card's third line.
     * @property showRecoveredMessage whether to tell the user, once, that saved data could not be
     *   read and was set aside or reset (spec section 6).
     * @property unsaved the tracked values whose last write the store did not keep (spec F-20).
     */
    data class Ready(
        val plan: Plan,
        val isSample: Boolean,
        val today: LocalDate,
        val week: List<PlanDay>,
        val selected: LocalDate,
        val sets: Int?,
        val progress: List<DayProgress>,
        val todayLine: TodayLine,
        val showRecoveredMessage: Boolean,
        val unsaved: Set<UnsavedValue> = emptySet(),
    ) : PlanUiState {
        /** Today's day of the plan. */
        val todayDay: PlanDay get() = week.first { it.date == today }

        /** The selected day of the plan. */
        val selectedDay: PlanDay get() = week.first { it.date == selected }

        /** The progress of [date], a day of [week]. */
        fun progressOf(date: LocalDate): DayProgress = progress[week.indexOfFirst { it.date == date }]

        /** The progress of the selected day. */
        val selectedProgress: DayProgress get() = progressOf(selected)

        /** The keys of [item]'s fields whose last value on the selected day the store did not keep. */
        fun unsavedOf(item: Item): Set<String> =
            unsaved
                .filter { it.planId == plan.id && it.date == selected && it.itemId == item.id }
                .mapTo(HashSet()) { it.key }

        /** How a state is built. */
        companion object {
            /**
             * The state of [plan] on the week of [today], with what the stores hold for it
             * ([stored]). It shows today and no message; `copy` selects another day of the week or
             * sets the message.
             */
            fun of(
                plan: Plan,
                isSample: Boolean,
                today: LocalDate,
                stored: StoredPlan = StoredPlan(),
            ): Ready {
                val week = Schedule.week(plan, today)
                val sets = plan.setsOption?.let { Tracking.chosenSets(it, stored.sets) }
                val progress =
                    week.map { DayProgress.of(it.items, it.date, stored.counts(it.date), sets, stored.history) }
                val todayProgress = progress[week.indexOfFirst { it.date == today }]
                return Ready(
                    plan = plan,
                    isSample = isSample,
                    today = today,
                    week = week,
                    selected = today,
                    sets = sets,
                    progress = progress,
                    todayLine = Schedule.todayLine(plan, today, todayProgress::isDone),
                    showRecoveredMessage = false,
                )
            }
        }
    }
}

/**
 * The state of the Plan and Notes screens (spec F-02 to F-08, F-11, F-12, F-16): the active plan
 * from the plan store, its progress from the progress store, the sets choice from the settings
 * store, and the week around today by the injected clock. Taps change the stored progress; the
 * screen follows the stores.
 *
 * @param store the plan store, read at start and again whenever its revision changes.
 * @param progress the progress store.
 * @param settings the settings store.
 * @param resets the stores' resets, which the user is told about once.
 * @param clock the current time; a new value on each call (spec K-05).
 * @param io where the plan store is read.
 */
class PlanViewModel(
    private val store: PlanStore,
    private val progress: ProgressStore,
    private val settings: SettingsStore,
    private val resets: StoreResets,
    private val clock: () -> Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val active = MutableStateFlow<ActivePlan?>(null)
    private val planRecovered = MutableStateFlow(false)
    private val today = MutableStateFlow(Schedule.today(clock()))

    // The date the user selected; null shows today.
    private val selection = MutableStateFlow<LocalDate?>(null)

    // The tracked values the store did not keep, and the number of the latest write of each field
    // that has not answered yet (read and written on the main thread only).
    private val unsaved = MutableStateFlow<Set<UnsavedValue>>(emptySet())
    private val writes = HashMap<UnsavedValue, Int>()

    /** The screens' state. */
    val state: StateFlow<PlanUiState> =
        combine(
            combine(active, today, selection, ::Shown),
            progress.progress,
            settings.settings,
            combine(planRecovered, resets.pending) { plan, stores -> plan || stores },
            unsaved,
        ) { shown, stored, settings, recovered, unsaved -> stateOf(shown, stored, settings, recovered, unsaved) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, PlanUiState.Loading)

    /**
     * The Log screen's state (spec F-21): the active plan's stored records, which the screen reads
     * lazily. It is built from the same stores as [state], so the log follows every change.
     */
    val log: StateFlow<LogUiState> =
        combine(state, progress.progress) { shown, stored ->
            when (shown) {
                is PlanUiState.Ready -> LogUiState.Ready(shown.plan, shown.sets, stored.records(shown.plan.id))
                PlanUiState.Loading -> LogUiState.Loading
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, LogUiState.Loading)

    init {
        // The first value reads the plan at start; each later one is a change of the active plan
        // (an import, restoring the sample), which replaces what is shown.
        viewModelScope.launch { store.revision.collect { load() } }
    }

    /** What the store and the user chose to look at. */
    private data class Shown(
        val active: ActivePlan?,
        val today: LocalDate,
        val selection: LocalDate?,
    )

    /** Reads the active plan off the main thread and shows it on today's week. */
    private suspend fun load() {
        val read = withContext(io) { store.read() }
        if (read.recovered) planRecovered.value = true
        // A new plan does not change which day is looked at; a new date does (spec F-02).
        refreshToday()
        active.value = read
    }

    /** Selects [date] when it falls in the shown week (spec F-02, F-04). */
    fun selectDay(date: LocalDate) {
        val ready = state.value as? PlanUiState.Ready ?: return
        if (ready.week.any { it.date == date }) selection.value = date
    }

    /**
     * Reads the clock again. When the local date has changed, the week moves to the new date's
     * week and the selection resets to today (spec F-02, F-16). The activity's `DateChangeObserver`
     * calls this when the activity becomes visible (start) and, while it is visible, whenever the
     * system reports a change of the date, the time, or the time zone.
     */
    fun refreshToday() {
        val now = Schedule.today(clock())
        if (now != today.value) {
            today.value = now
            selection.value = null
        }
    }

    /**
     * Taps circle [circle] of the sets item [item] on the selected day (spec F-07). The count
     * changes in one transaction of the progress store. When the tap raises the stored count, the
     * rest it asks for ([Tracking.tapSet]: the item's rest, else the plan's, else 60 seconds; none
     * for 0) is handed to [onRest] once the write is stored, so a rest starts after its tap's write
     * and never for a tap that was not stored. The rule runs on the stored count, so two quick taps
     * ask for a rest only when each one raises the count it finds.
     */
    fun tapSet(
        item: Item,
        circle: Int,
        onRest: (seconds: Int) -> Unit = {},
    ) {
        val ready = state.value as? PlanUiState.Ready
        val sets = ready?.sets
        // Only a sets item the selected day shows, on the selected date.
        val shown = ready != null && item.kind == ItemKind.SETS && item in ready.selectedDay.items
        if (ready != null && sets != null && shown) {
            val date = ready.selected
            viewModelScope.launch {
                var rest: RestRequest? = null
                val stored =
                    try {
                        progress.updateItem(ready.plan.id, date, item) { count ->
                            Tracking.tapSet(ready.plan, item, count, circle, sets).also { rest = it.rest }.count
                        }
                        true
                    } catch (ignored: IOException) {
                        false
                    }
                rest?.takeIf { stored }?.let { onRest(it.seconds) }
            }
        }
    }

    /** Toggles the check item [item] on the selected day (spec F-08): only an item that day shows. */
    fun toggleCheck(item: Item) {
        val ready = state.value as? PlanUiState.Ready ?: return
        if (item.kind == ItemKind.CHECK && item in ready.selectedDay.items) {
            val date = ready.selected
            viewModelScope.launch { written { progress.updateItem(ready.plan.id, date, item, Tracking::toggleCheck) } }
        }
    }

    /**
     * Sets the tracked value of [field] of [item] on the selected day to [value], or removes it
     * when [value] is null (spec F-20). Only a field the item has, on an item the selected day
     * shows, and only a number from 0 to 100000 (kept with two decimals): anything else changes
     * nothing, whatever the screen sends. When the store does not keep the value (the day or the
     * item is full, or the file would pass its limits), the state says so ([PlanUiState.Ready.unsaved])
     * until a later write of the same field is kept.
     */
    fun setValue(
        item: Item,
        field: TrackField,
        value: Double?,
    ) {
        val ready = state.value as? PlanUiState.Ready ?: return
        // A value the store would not keep stops here: sent as null, it would erase the stored value.
        val kept = value?.let { TrackedValues.normalized(it) ?: return }
        if (item in ready.selectedDay.items && field in item.track) {
            val target = UnsavedValue(ready.plan.id, ready.selected, item.id, field.key)
            // Writes finish in any order; only the answer to the latest write of a field counts.
            val write = (writes[target] ?: 0) + 1
            writes[target] = write
            viewModelScope.launch {
                val saved =
                    try {
                        progress.setValue(target.planId, target.date, target.itemId, target.key, kept)
                    } catch (ignored: IOException) {
                        false
                    }
                if (writes[target] == write) {
                    writes -= target
                    unsaved.update { if (saved) it - target else it + target }
                }
            }
        }
    }

    /** Whether the timer finished alert makes a sound (spec F-13), as the settings store holds it. */
    val timerSound: StateFlow<Boolean> =
        settings.settings
            .map { it.timerSound }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Turns the timer finished alert's sound on or off (spec F-13). */
    fun setTimerSound(enabled: Boolean) {
        viewModelScope.launch { written { settings.setTimerSound(enabled) } }
    }

    /** Chooses [value] sets for the active plan (spec F-11) when the plan offers that choice. */
    fun chooseSets(value: Int) {
        val ready = state.value as? PlanUiState.Ready
        val offered =
            ready
                ?.plan
                ?.setsOption
                ?.choices
                .orEmpty()
                .any { it.value == value }
        if (ready != null && offered) {
            viewModelScope.launch { written { settings.setSetsChoice(ready.plan.id, value) } }
        }
    }

    /** Runs a store write; one that fails leaves the stored state, and so the screen, as it was. */
    private suspend fun written(write: suspend () -> Unit) {
        try {
            write()
        } catch (ignored: IOException) {
            // Nothing changed; the screen still shows what is stored.
        }
    }

    /** The saved-data message was shown; it does not show again. */
    fun recoveredMessageShown() {
        planRecovered.value = false
        resets.shown()
    }

    /** How the activity makes one. */
    companion object {
        private fun stateOf(
            shown: Shown,
            stored: StoredProgress,
            settings: Settings,
            recovered: Boolean,
            unsaved: Set<UnsavedValue>,
        ): PlanUiState {
            val read = shown.active ?: return PlanUiState.Loading
            val plan = read.plan
            val ready =
                PlanUiState.Ready.of(
                    plan = plan,
                    isSample = read.isSample,
                    today = shown.today,
                    stored =
                        StoredPlan(
                            counts = { date -> stored.counts(plan.id, date) },
                            sets = settings.setsChoice[plan.id],
                            history = stored.history(plan.id),
                        ),
                )
            // The selection must be a day of the week that is shown.
            val selected = shown.selection?.takeIf { date -> ready.week.any { it.date == date } } ?: shown.today
            return ready.copy(selected = selected, showRecoveredMessage = recovered, unsaved = unsaved)
        }

        /** A factory that takes the stores and the clock from [container] and reads the plan on [io]. */
        fun factory(
            container: AppContainer,
            io: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    PlanViewModel(
                        container.planStore,
                        container.progressStore,
                        container.settingsStore,
                        container.storeResets,
                        container.clock,
                        io,
                    )
                }
            }
    }
}
