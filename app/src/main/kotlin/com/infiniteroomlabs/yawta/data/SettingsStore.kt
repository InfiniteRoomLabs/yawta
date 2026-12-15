package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.infiniteroomlabs.yawta.domain.progress.Tracking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The user's settings (spec section 6). This version stores the sets choice and the timer sound;
 * the reminder settings and whether the reminder prompt was shown arrive with their phase as
 * further members of the same file, which this version reads past, so adding them is no format
 * change.
 *
 * @property setsChoice the chosen sets value by plan id (spec F-11); a plan without an entry uses
 *   its default.
 * @property timerSound whether the timer finished alert makes a sound (spec F-13); off by default.
 */
data class Settings(
    val setsChoice: Map<String, Int> = emptyMap(),
    val timerSound: Boolean = false,
)

/** The settings store (spec section 6), behind an interface so the user interface does not see DataStore. */
interface SettingsStore {
    /** The stored settings; a new value after each change. */
    val settings: Flow<Settings>

    /**
     * Stores [value] as the sets choice of [planId]. The caller checks that the plan offers it;
     * a value outside 1..10, which no plan offers, is not stored.
     *
     * @throws IOException when the store cannot be written, or the file would grow past what the
     *   store reads; the settings are unchanged.
     */
    suspend fun setSetsChoice(
        planId: String,
        value: Int,
    )

    /**
     * Stores whether the timer finished alert makes a sound (spec F-13).
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setTimerSound(enabled: Boolean)
}

/**
 * The settings store over Jetpack DataStore (spec K-04), one JSON file written whole and atomically.
 *
 * @param store the DataStore of the file; one per file in the process.
 * @param scope the store's own scope, in which writes run, so a write a caller started finishes.
 */
class DataStoreSettingsStore internal constructor(
    private val store: DataStore<Settings>,
    private val scope: CoroutineScope,
) : SettingsStore {
    // A file that cannot be read at all (an I/O error, not corruption) shows as the defaults, and it
    // is read again a second later, as the progress store does.
    override val settings: Flow<Settings> =
        store.data.retryWhen { failure, _ ->
            (failure is IOException).also { unreadable ->
                if (unreadable) {
                    emit(Settings())
                    delay(StoreFiles.READ_RETRY_MS)
                }
            }
        }

    override suspend fun setSetsChoice(
        planId: String,
        value: Int,
    ) {
        if (value !in 1..Tracking.MAX_COUNT) return
        scope.async { store.updateData { it.copy(setsChoice = it.setsChoice + (planId to value)) } }.await()
    }

    // Starts undispatched, as the progress store's writes do, so two switches flipped one after the
    // other reach the file in that order.
    override suspend fun setTimerSound(enabled: Boolean) {
        scope.async(start = CoroutineStart.UNDISPATCHED) { store.updateData { it.copy(timerSound = enabled) } }.await()
    }

    /** How the app container makes the one settings store of the process. */
    companion object {
        /**
         * The settings store of [file]. A file that cannot be read as a settings file of this
         * version is replaced with the defaults, and [resets] tells the user once (spec section 6).
         * Create one per file in the process: DataStore refuses a second active one.
         */
        fun create(
            file: File,
            scope: CoroutineScope,
            resets: StoreResets,
        ): DataStoreSettingsStore =
            DataStoreSettingsStore(stateDataStore(file, scope, resets, SettingsSerializer), scope)
    }
}

/**
 * The settings file (spec section 6): `{ "version": 1, "setsChoice": { "<planId>": <sets> },
 * "timerSound": true }`. A choice that is not a whole number from 1 to 10 is dropped; the timer
 * sound is on only when the member is the JSON literal `true`, and it is written only when it is on,
 * so a file of the last release reads as it is and a write leaves it the same until the sound is
 * turned on. Members this version does not know are read past (see [Settings]).
 */
internal object SettingsSerializer : Serializer<Settings> {
    override val defaultValue: Settings = Settings()

    override suspend fun readFrom(input: InputStream): Settings {
        val root = StoreFiles.read(input)
        return StoreFiles.decoding {
            val choices = root[SETS_CHOICE]
            if (choices != null && choices !is JsonObject) throw CorruptionException("setsChoice is not an object")
            Settings(
                StoreFiles
                    .byId(choices)
                    .mapNotNull { (id, value) ->
                        StoreFiles.wholeNumber(value)?.takeIf { it in 1..Tracking.MAX_COUNT }?.let { id to it.toInt() }
                    }.toMap(),
                timerSound = root[TIMER_SOUND].let { it is JsonPrimitive && !it.isString && it.content == "true" },
            )
        }
    }

    override suspend fun writeTo(
        t: Settings,
        output: OutputStream,
    ) {
        val choices = JsonObject(t.setsChoice.mapValues { (_, value) -> JsonPrimitive(value) })
        val sound = if (t.timerSound) mapOf(TIMER_SOUND to JsonPrimitive(true)) else emptyMap()
        StoreFiles.write(mapOf(SETS_CHOICE to choices) + sound, output)
    }

    private const val SETS_CHOICE = "setsChoice"
    private const val TIMER_SOUND = "timerSound"
}
