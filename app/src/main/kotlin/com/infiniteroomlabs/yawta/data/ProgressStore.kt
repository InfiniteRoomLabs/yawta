package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.JsonValues
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.DayRecord
import com.infiniteroomlabs.yawta.domain.progress.TrackedHistory
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.progress.Tracking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Everything the progress store holds (spec section 6, F-17): for each plan id, for each local
 * date, the day's record. Progress of a plan or an item that is not active is kept, never pruned.
 *
 * @property plans the records by plan id, then by date.
 */
data class StoredProgress(
    val plans: Map<String, Map<LocalDate, DayRecord>> = emptyMap(),
) {
    // Made on first use for each plan, so a screen that asks again for the same state does not
    // index its values again. Not part of equality: it is derived from [plans].
    private val histories = ConcurrentHashMap<String, PlanHistory>()

    /** The counts of [planId] on [date] by item id, each clamped to 0..10 when it was read. */
    fun counts(
        planId: String,
        date: LocalDate,
    ): Map<String, Int> = plans[planId]?.get(date)?.items.orEmpty()

    /** The records of [planId] by date; none for a plan that has no progress. */
    fun records(planId: String): Map<LocalDate, DayRecord> = plans[planId].orEmpty()

    /** The tracked values of [planId] (spec F-20): what each date holds, and the latest earlier value of a field. */
    fun history(planId: String): TrackedHistory = histories.getOrPut(planId) { PlanHistory(records(planId)) }

    /**
     * The progress with the count of [itemId] of [planId] on [date] set to [count], clamped to
     * 0..10. A count of 0 removes the entry, and a record left with nothing is removed with it.
     */
    fun withCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        count: Int,
    ): StoredProgress = withRecord(planId, date) { it.withCount(itemId, count) }

    /**
     * The progress with the value of [key] of [itemId] of [planId] on [date] set to [value], or
     * removed when it is null. A value that is not a number from 0 to 100000 changes nothing; a
     * valid one is kept with two decimals.
     */
    fun withValue(
        planId: String,
        date: LocalDate,
        itemId: String,
        key: String,
        value: Double?,
    ): StoredProgress {
        val kept = value?.let { TrackedValues.normalized(it) ?: return this }
        return withRecord(planId, date) { it.withValue(itemId, key, kept) }
    }

    /**
     * The progress after [item]'s count of [planId] on [date] was changed by [change], which gets
     * the stored count (0 when there is none) and returns the new one, clamped to 0..10. When the
     * count goes up (a set is gained, a check is marked done) the day also keeps the item's shown
     * values that it has none for (spec F-20, [TrackedValues.writtenOnProgress]).
     */
    fun withProgress(
        planId: String,
        date: LocalDate,
        item: Item,
        change: (Int) -> Int,
    ): StoredProgress {
        val before = counts(planId, date)[item.id] ?: 0
        val after = Tracking.clamp(change(before).toLong())
        val counted = withCount(planId, date, item.id, after)
        if (after <= before || item.track.isEmpty()) return counted
        val written = TrackedValues.writtenOnProgress(item, date, history(planId))
        return if (written.isEmpty()) counted else counted.withRecord(planId, date) { it.withValues(item.id, written) }
    }

    private fun withRecord(
        planId: String,
        date: LocalDate,
        change: (DayRecord) -> DayRecord,
    ): StoredProgress {
        val dates = plans[planId].orEmpty()
        val changed = change(dates[date] ?: DayRecord())
        val newDates = if (changed.isEmpty) dates - date else dates + (date to changed)
        return StoredProgress(if (newDates.isEmpty()) plans - planId else plans + (planId to newDates))
    }
}

/**
 * The tracked values of one plan as [TrackedHistory]. The dates of one field are indexed on the
 * first question about that field, one walk over the plan's dates, so a query after that is a
 * lookup; only the fields a screen asks about are indexed, so memory follows the plan, never the
 * size of a hostile file.
 */
private class PlanHistory(
    private val days: Map<LocalDate, DayRecord>,
) : TrackedHistory {
    private val index = ConcurrentHashMap<Pair<String, String>, TreeMap<LocalDate, Double>>()

    override fun storedOn(date: LocalDate): Map<String, Map<String, Double>> = days[date]?.values.orEmpty()

    override fun lastBefore(
        date: LocalDate,
        itemId: String,
        key: String,
    ): DatedValue? =
        index
            .getOrPut(itemId to key) {
                TreeMap<LocalDate, Double>().also { dates ->
                    for ((day, record) in days) record.values[itemId]?.get(key)?.let { dates[day] = it }
                }
            }.lowerEntry(date)
            ?.let { DatedValue(it.key, it.value) }
}

/** The progress store (spec section 6), behind an interface so the user interface does not see DataStore. */
interface ProgressStore {
    /** The stored progress; a new value after each change. */
    val progress: Flow<StoredProgress>

    /**
     * Changes the count of [itemId] of [planId] on [date] in one transaction: [change] gets the
     * stored count (0 when there is none) and returns the new one, which is clamped to 0..10 and
     * stored. Returns the stored count. The write finishes even when the caller is cancelled.
     *
     * @throws IOException when the store cannot be written, or the file would grow past what the
     *   store reads ([StoreFiles.MAX_BYTES], [StoreFiles.MAX_VALUES]); the stored progress is unchanged.
     */
    suspend fun updateCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        change: (Int) -> Int,
    ): Int

    /**
     * Changes the count of [item] as [updateCount] does and, when it goes up (a set is gained, a
     * check is marked done), keeps the item's shown tracked values that the day has none for, in
     * the same transaction (spec F-20). Returns the stored count.
     *
     * @throws IOException as [updateCount] does.
     */
    suspend fun updateItem(
        planId: String,
        date: LocalDate,
        item: Item,
        change: (Int) -> Int,
    ): Int

    /**
     * Sets the value of [key] of [itemId] of [planId] on [date], or removes it when [value] is
     * null, in one transaction (spec F-20). Returns whether the day now holds what was asked for: a
     * [value] that is not a number from 0 to 100000 changes nothing and is not kept, and neither is
     * one that would take the day past the most items or the item past the most fields
     * ([TrackedValues.MAX_ITEMS_PER_DAY], [TrackedValues.MAX_FIELDS_PER_ITEM]).
     *
     * @throws IOException as [updateCount] does.
     */
    suspend fun setValue(
        planId: String,
        date: LocalDate,
        itemId: String,
        key: String,
        value: Double?,
    ): Boolean
}

/**
 * The progress store over Jetpack DataStore (spec K-04): one JSON file, written whole and atomically
 * (DataStore writes a temporary file and renames it over the old one) on every change.
 *
 * @param store the DataStore of the file; one per file in the process.
 * @param scope the store's own scope, in which writes run, so a write a caller started finishes.
 *   A write starts undispatched: DataStore queues its update before the first suspension, on the
 *   caller's thread, so writes reach the file in the order they were asked for, not in the order a
 *   thread pool happens to run them (an older value would otherwise win over a newer one).
 */
class DataStoreProgressStore internal constructor(
    private val store: DataStore<StoredProgress>,
    private val scope: CoroutineScope,
) : ProgressStore {
    // A file that cannot be read at all (an I/O error, not corruption) shows as no progress, and it
    // is read again a second later, so the screen follows the store once the error goes away; an
    // error that stays is read once a second for as long as someone collects.
    override val progress: Flow<StoredProgress> =
        store.data.retryWhen { failure, _ ->
            (failure is IOException).also { unreadable ->
                if (unreadable) {
                    emit(StoredProgress())
                    delay(StoreFiles.READ_RETRY_MS)
                }
            }
        }

    override suspend fun updateCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        change: (Int) -> Int,
    ): Int =
        scope
            .async(start = CoroutineStart.UNDISPATCHED) {
                store
                    .updateData { stored ->
                        stored.withCount(planId, date, itemId, change(stored.counts(planId, date)[itemId] ?: 0))
                    }.counts(planId, date)[itemId] ?: 0
            }.await()

    override suspend fun updateItem(
        planId: String,
        date: LocalDate,
        item: Item,
        change: (Int) -> Int,
    ): Int =
        scope
            .async(start = CoroutineStart.UNDISPATCHED) {
                store
                    .updateData { stored -> stored.withProgress(planId, date, item, change) }
                    .counts(planId, date)[item.id] ?: 0
            }.await()

    override suspend fun setValue(
        planId: String,
        date: LocalDate,
        itemId: String,
        key: String,
        value: Double?,
    ): Boolean {
        val wanted = value?.let { TrackedValues.normalized(it) ?: return false }
        val stored =
            scope
                .async(start = CoroutineStart.UNDISPATCHED) {
                    store.updateData { stored -> stored.withValue(planId, date, itemId, key, value) }
                }.await()
        return stored
            .records(planId)[date]
            ?.values
            ?.get(itemId)
            ?.get(key) == wanted
    }

    /** How the app container makes the one progress store of the process. */
    companion object {
        /**
         * The progress store of [file]. A file that cannot be read as a progress file of this
         * version is replaced with empty progress, and [resets] tells the user once (spec section 6).
         * Create one per file in the process: DataStore refuses a second active one.
         */
        fun create(
            file: File,
            scope: CoroutineScope,
            resets: StoreResets,
        ): DataStoreProgressStore =
            DataStoreProgressStore(stateDataStore(file, scope, resets, ProgressSerializer), scope)
    }
}

/**
 * The progress file (spec section 6): `{ "version": 1, "plans": { "<planId>": { "<yyyy-MM-dd>":
 * { "items": { "<itemId>": <count> }, "values": { "<itemId>": { "<fieldKey>": <number> } } } } } }`.
 * Counts are clamped to 0..10 when read, tracked values are kept only as finite numbers from 0 to
 * 100000 under an item id and a field key, and a day keeps the counts and the values of at most
 * [TrackedValues.MAX_ITEMS_PER_DAY] items; an entry that cannot be used is dropped (see [StoreFiles]).
 */
internal object ProgressSerializer : Serializer<StoredProgress> {
    override val defaultValue: StoredProgress = StoredProgress()

    override suspend fun readFrom(input: InputStream): StoredProgress {
        val root = StoreFiles.read(input)
        return StoreFiles.decoding {
            val plans = root[PLANS]
            if (plans != null && plans !is JsonObject) throw CorruptionException("plans is not an object")
            StoredProgress(
                StoreFiles
                    .byId(plans)
                    .mapValues { (_, dates) -> StoreFiles.byDate(dates).mapValues { (_, day) -> record(day) } }
                    .mapValues { (_, dates) -> dates.filterValues { !it.isEmpty } }
                    .filterValues { it.isNotEmpty() },
            )
        }
    }

    override suspend fun writeTo(
        t: StoredProgress,
        output: OutputStream,
    ) {
        val plans =
            t.plans.mapValues { (_, dates) ->
                JsonObject(dates.entries.associate { (date, record) -> date.toString() to recordJson(record) })
            }
        StoreFiles.write(mapOf(PLANS to JsonObject(plans)), output)
    }

    private fun record(day: JsonElement): DayRecord {
        val members = day as? JsonObject ?: return DayRecord()
        return DayRecord(counts(members[ITEMS]), values(members[VALUES]))
    }

    /**
     * Item id, then a count clamped to 0..10; an entry that is not one, or a count of 0, is dropped.
     * Past the most items of a day ([TrackedValues.MAX_ITEMS_PER_DAY], the first ones in the file's
     * order) the object is not read any further, as for values: a day of a quarter million counts
     * held the Log's first frame for more than a second.
     */
    private fun counts(element: JsonElement?): Map<String, Int> {
        val kept = LinkedHashMap<String, Int>()
        for ((id, number) in (element as? JsonObject).orEmpty()) {
            if (kept.size >= TrackedValues.MAX_ITEMS_PER_DAY) break
            val count = if (JsonValues.SLUG.matches(id)) StoreFiles.wholeNumber(number)?.let(Tracking::clamp) else null
            if (count != null && count > 0) kept[id] = count
        }
        return kept
    }

    /**
     * Item id, then field key, then a number; everything else is dropped one entry at a time, and
     * so is whatever a plan cannot have: past the most items of a day and the most fields of an
     * item ([TrackedValues.MAX_ITEMS_PER_DAY], [TrackedValues.MAX_FIELDS_PER_ITEM]) a hostile object
     * is not read any further, so it neither holds the start nor fills the heap with entries.
     */
    private fun values(element: JsonElement?): Map<String, Map<String, Double>> {
        val kept = LinkedHashMap<String, Map<String, Double>>()
        for ((id, fields) in (element as? JsonObject).orEmpty()) {
            if (kept.size >= TrackedValues.MAX_ITEMS_PER_DAY) break
            val numbers = if (JsonValues.SLUG.matches(id)) numbersOf(fields) else emptyMap()
            if (numbers.isNotEmpty()) kept[id] = numbers
        }
        return kept
    }

    private fun numbersOf(element: JsonElement): Map<String, Double> {
        val kept = LinkedHashMap<String, Double>()
        for ((key, number) in (element as? JsonObject).orEmpty()) {
            if (kept.size >= TrackedValues.MAX_FIELDS_PER_ITEM) break
            val value = if (JsonValues.SLUG.matches(key)) TrackedNumbers.read(number) else null
            if (value != null) kept[key] = value
        }
        return kept
    }

    private fun recordJson(record: DayRecord): JsonObject {
        val items = JsonObject(record.items.mapValues { (_, count) -> JsonPrimitive(count) })
        if (record.values.isEmpty()) return JsonObject(mapOf(ITEMS to items))
        val values =
            JsonObject(
                record.values.mapValues { (_, fields) ->
                    JsonObject(fields.mapValues { (_, value) -> JsonPrimitive(value) })
                },
            )
        return JsonObject(mapOf(ITEMS to items, VALUES to values))
    }

    private const val PLANS = "plans"
    private const val ITEMS = "items"
    private const val VALUES = "values"
}
