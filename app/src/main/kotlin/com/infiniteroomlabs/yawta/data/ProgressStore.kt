package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.infiniteroomlabs.yawta.domain.progress.Tracking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/**
 * The progress of one plan on one date.
 *
 * @property items the count of each item id; an item without progress has no entry.
 * @property values the day's tracked values (spec F-20), kept exactly as read. Phase 7 reads and
 *   writes them; this version only carries them through a write, so the stored shape is the one
 *   spec section 6 gives without a format change.
 */
data class DayRecord(
    val items: Map<String, Int> = emptyMap(),
    val values: JsonObject = NO_VALUES,
) {
    /** Whether the record holds nothing to keep. */
    val isEmpty: Boolean get() = items.isEmpty() && values.isEmpty()

    private companion object {
        val NO_VALUES = JsonObject(emptyMap())
    }
}

/**
 * Everything the progress store holds (spec section 6, F-17): for each plan id, for each local
 * date, the day's record. Progress of a plan or an item that is not active is kept, never pruned.
 *
 * @property plans the records by plan id, then by date.
 */
data class StoredProgress(
    val plans: Map<String, Map<LocalDate, DayRecord>> = emptyMap(),
) {
    /** The counts of [planId] on [date] by item id, each clamped to 0..10 when it was read. */
    fun counts(
        planId: String,
        date: LocalDate,
    ): Map<String, Int> = plans[planId]?.get(date)?.items.orEmpty()

    /**
     * The progress with the count of [itemId] of [planId] on [date] set to [count], clamped to
     * 0..10. A count of 0 removes the entry, and a record left with nothing is removed with it.
     */
    fun withCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        count: Int,
    ): StoredProgress {
        val clamped = Tracking.clamp(count.toLong())
        val dates = plans[planId].orEmpty()
        val record = dates[date] ?: DayRecord()
        val items = if (clamped == 0) record.items - itemId else record.items + (itemId to clamped)
        val changed = record.copy(items = items)
        val newDates = if (changed.isEmpty) dates - date else dates + (date to changed)
        return StoredProgress(if (newDates.isEmpty()) plans - planId else plans + (planId to newDates))
    }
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
     * @throws IOException when the store cannot be written; the stored progress is unchanged.
     */
    suspend fun updateCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        change: (Int) -> Int,
    ): Int
}

/**
 * The progress store over Jetpack DataStore (spec K-04): one JSON file, written whole and atomically
 * (DataStore writes a temporary file and renames it over the old one) on every change.
 *
 * @param store the DataStore of the file; one per file in the process.
 * @param scope the store's own scope, in which writes run, so a write a caller started finishes.
 */
class DataStoreProgressStore internal constructor(
    private val store: DataStore<StoredProgress>,
    private val scope: CoroutineScope,
) : ProgressStore {
    // A file that cannot be read at all (an I/O error, not corruption) shows as no progress.
    override val progress: Flow<StoredProgress> =
        store.data.catch { failure -> if (failure is IOException) emit(StoredProgress()) else throw failure }

    override suspend fun updateCount(
        planId: String,
        date: LocalDate,
        itemId: String,
        change: (Int) -> Int,
    ): Int =
        scope
            .async {
                store
                    .updateData { stored ->
                        stored.withCount(planId, date, itemId, change(stored.counts(planId, date)[itemId] ?: 0))
                    }.counts(planId, date)[itemId] ?: 0
            }.await()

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
            DataStoreProgressStore(
                DataStoreFactory.create(
                    serializer = ProgressSerializer,
                    corruptionHandler =
                        ReplaceFileCorruptionHandler {
                            resets.raise()
                            StoredProgress()
                        },
                    scope = scope,
                    produceFile = { file },
                ),
                scope,
            )
    }
}

/**
 * The progress file (spec section 6): `{ "version": 1, "plans": { "<planId>": { "<yyyy-MM-dd>":
 * { "items": { "<itemId>": <count> }, "values": { "<itemId>": { "<fieldKey>": <number> } } } } } }`.
 * Counts are clamped to 0..10 when read; an entry that cannot be used is dropped (see [StoreFiles]).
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
        val items =
            StoreFiles
                .byId(members[ITEMS])
                .mapNotNull { (id, count) -> StoreFiles.wholeNumber(count)?.let { id to Tracking.clamp(it) } }
                .filter { (_, count) -> count > 0 }
                .toMap()
        return DayRecord(items, members[VALUES] as? JsonObject ?: JsonObject(emptyMap()))
    }

    private fun recordJson(record: DayRecord): JsonObject {
        val items = JsonObject(record.items.mapValues { (_, count) -> JsonPrimitive(count) })
        return JsonObject(
            if (record.values.isEmpty()) {
                mapOf(ITEMS to items)
            } else {
                mapOf(
                    ITEMS to items,
                    VALUES to record.values,
                )
            },
        )
    }

    private const val PLANS = "plans"
    private const val ITEMS = "items"
    private const val VALUES = "values"
}
