package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.infiniteroomlabs.yawta.domain.plan.ErrorSink
import com.infiniteroomlabs.yawta.domain.plan.JsonValues
import com.infiniteroomlabs.yawta.domain.plan.Pointer
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits
import com.infiniteroomlabs.yawta.domain.timer.Timer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * What the timer store holds (spec section 6): the one active timer, or none.
 *
 * @property timer the timer, or null.
 */
data class StoredTimer(
    val timer: Timer? = null,
)

/** The timer store (spec section 6), behind an interface so the rest of the app does not see DataStore. */
interface TimerStore {
    /** The stored timer, or null; a new value after each change. */
    val timer: Flow<Timer?>

    /**
     * Stores [timer] as the one timer, replacing any other. The write finishes even when the caller
     * is cancelled, and writes reach the file in the order they were asked for.
     *
     * @throws IOException when the store cannot be written; the stored timer is unchanged.
     */
    suspend fun save(timer: Timer)

    /**
     * Removes the stored timer; with [only], only when the stored timer is that one, so a timer that
     * replaced it in the meantime stays.
     *
     * @throws IOException when the store cannot be written; the stored timer is unchanged.
     */
    suspend fun clear(only: Timer? = null)
}

/**
 * The timer store over Jetpack DataStore (spec K-04), `files/datastore/timer.json`, with the rules of
 * the other state stores (spec section 6): a file this version cannot read is reset with the one-shot
 * message, and writes start undispatched in the store's own scope, so they keep their order and
 * finish when their caller is cancelled.
 *
 * @param store the DataStore of the file; one per file in the process.
 * @param scope the store's own scope, in which writes run.
 */
class DataStoreTimerStore internal constructor(
    private val store: DataStore<StoredTimer>,
    private val scope: CoroutineScope,
) : TimerStore {
    // A file that cannot be read at all (an I/O error, not corruption) shows as no timer, and it is
    // read again a second later, as the other stores do.
    override val timer: Flow<Timer?> =
        store.data
            .map { it.timer }
            .retryWhen { failure, _ ->
                (failure is IOException).also { unreadable ->
                    if (unreadable) {
                        emit(null)
                        delay(StoreFiles.READ_RETRY_MS)
                    }
                }
            }

    override suspend fun save(timer: Timer) {
        scope.async(start = CoroutineStart.UNDISPATCHED) { store.updateData { StoredTimer(timer) } }.await()
    }

    override suspend fun clear(only: Timer?) {
        scope
            .async(start = CoroutineStart.UNDISPATCHED) {
                store.updateData { stored -> if (only == null || stored.timer == only) StoredTimer() else stored }
            }.await()
    }

    /** How the app container makes the one timer store of the process. */
    companion object {
        /**
         * The timer store of [file]. A file that cannot be read as a timer file of this version is
         * replaced with no timer, and [resets] tells the user once (spec section 6). Create one per
         * file in the process: DataStore refuses a second active one.
         */
        fun create(
            file: File,
            scope: CoroutineScope,
            resets: StoreResets,
        ): DataStoreTimerStore = DataStoreTimerStore(stateDataStore(file, scope, resets, TimerSerializer), scope)
    }
}

/**
 * The timer file (spec section 6): `{ "version": 1, "timer": { "label": "Rest", "seconds": 60,
 * "endsAtElapsedMs": 4567890, "bootCount": 12 } }`, or `{ "version": 1 }` with no timer.
 *
 * A file that is not a store file of this version, or whose `timer` is neither an object nor
 * `null`, is corrupt and is reset with the message. A timer the app could not have started is
 * dropped without a reset, so no file can show a timer the user did not start: a label that a plan
 * could not hold (empty, more than 80 characters, a control character, a line or paragraph separator,
 * or a lone surrogate; direction controls stay, since a plan may have them, and every place that
 * shows the label isolates it), a duration that is not 1 to 3600 seconds, an end that would put the
 * start before boot, or a boot count below 0 or above the largest Int. The three numbers must be
 * written as the app writes them, plain integer digits that fit a Long: the plan parser's number
 * rule reads an exponent of more than six digits as 1e7, "far outside every range" of the plan
 * format but a plausible elapsed time, so `1000e2147483647` would have become an end 10000 seconds
 * after boot (a second user of a parser inherits none of the first one's guards). An end far in the
 * future written in digits is read, and the start rules discard it, since its start lies after now
 * (`TimerRules.onStart`).
 */
internal object TimerSerializer : Serializer<StoredTimer> {
    override val defaultValue: StoredTimer = StoredTimer()

    override suspend fun readFrom(input: InputStream): StoredTimer {
        val root = StoreFiles.read(input)
        return StoreFiles.decoding {
            when (val member = root[TIMER]) {
                null, JsonNull -> StoredTimer()
                is JsonObject -> StoredTimer(timerOf(member))
                else -> throw CorruptionException("timer is not an object")
            }
        }
    }

    override suspend fun writeTo(
        t: StoredTimer,
        output: OutputStream,
    ) {
        val timer = t.timer
        val members =
            if (timer == null) {
                emptyMap()
            } else {
                val fields =
                    mapOf(
                        LABEL to JsonPrimitive(timer.label),
                        SECONDS to JsonPrimitive(timer.seconds),
                        ENDS_AT to JsonPrimitive(timer.endsAtMs),
                    ) + (timer.bootCount?.let { mapOf(BOOT_COUNT to JsonPrimitive(it)) } ?: emptyMap())
                mapOf(TIMER to JsonObject(fields))
            }
        StoreFiles.write(members, output)
    }

    /** The timer [timer] describes, or null when it is not one the app could have started. */
    private fun timerOf(timer: JsonObject): Timer? {
        val label = labelOf(timer[LABEL])
        val seconds = plainLong(timer[SECONDS])?.takeIf { it in Timer.MIN_SECONDS..Timer.MAX_SECONDS }
        val endsAt = plainLong(timer[ENDS_AT])
        val bootCount = timer[BOOT_COUNT].let { if (it == null || it is JsonNull) null else bootCountOf(it) }
        val valid =
            label != null &&
                seconds != null &&
                endsAt != null &&
                endsAt >= seconds * Timer.MS_PER_SECOND &&
                bootCount != BAD_BOOT_COUNT
        return if (valid) Timer(label, seconds.toInt(), endsAt, bootCount) else null
    }

    /** A label a plan could hold: the plan format's short text, read by the plan parser's own rule. */
    private fun labelOf(element: JsonElement?): String? {
        val sink = ErrorSink()
        val text = JsonValues(sink).string(element, Pointer.ROOT, 1, SchemaLimits.SHORT_TEXT)
        return text?.takeIf { sink.isEmpty }
    }

    private fun bootCountOf(element: JsonElement): Int =
        plainLong(element)?.takeIf { it in 0..Int.MAX_VALUE }?.toInt() ?: BAD_BOOT_COUNT

    /** [element] as the app writes a number here, plain integer digits that fit a Long, or null. */
    private fun plainLong(element: JsonElement?): Long? =
        (element as? JsonPrimitive)
            ?.takeIf { !it.isString }
            ?.content
            ?.takeIf { PLAIN_INTEGER.matches(it) }
            ?.toLongOrNull()

    // At most 19 digits, so the text is read without building a long number first.
    private val PLAIN_INTEGER = Regex("-?(0|[1-9][0-9]{0,18})")

    // Stands for a boot count that is there and is not one; a real count is never negative.
    private const val BAD_BOOT_COUNT = -1
    private const val TIMER = "timer"
    private const val LABEL = "label"
    private const val SECONDS = "seconds"
    private const val ENDS_AT = "endsAtElapsedMs"
    private const val BOOT_COUNT = "bootCount"
}
