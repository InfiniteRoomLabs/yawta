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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The user's settings (spec section 6). This version stores the sets choice only; the reminder
 * settings, the timer sound, and whether the reminder prompt was shown arrive with their phases as
 * further members of the same file, which this version reads past, so adding them is no format
 * change.
 *
 * @property setsChoice the chosen sets value by plan id (spec F-11); a plan without an entry uses
 *   its default.
 */
data class Settings(
    val setsChoice: Map<String, Int> = emptyMap(),
)

/** The settings store (spec section 6), behind an interface so the user interface does not see DataStore. */
interface SettingsStore {
    /** The stored settings; a new value after each change. */
    val settings: Flow<Settings>

    /**
     * Stores [value] as the sets choice of [planId]. The caller checks that the plan offers it;
     * a value outside 1..10, which no plan offers, is not stored.
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setSetsChoice(
        planId: String,
        value: Int,
    )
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
    // A file that cannot be read at all (an I/O error, not corruption) shows as the defaults.
    override val settings: Flow<Settings> =
        store.data.catch { failure -> if (failure is IOException) emit(Settings()) else throw failure }

    override suspend fun setSetsChoice(
        planId: String,
        value: Int,
    ) {
        if (value !in 1..Tracking.MAX_COUNT) return
        scope.async { store.updateData { it.copy(setsChoice = it.setsChoice + (planId to value)) } }.await()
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
            DataStoreSettingsStore(
                DataStoreFactory.create(
                    serializer = SettingsSerializer,
                    corruptionHandler =
                        ReplaceFileCorruptionHandler {
                            resets.raise()
                            Settings()
                        },
                    scope = scope,
                    produceFile = { file },
                ),
                scope,
            )
    }
}

/**
 * The settings file (spec section 6): `{ "version": 1, "setsChoice": { "<planId>": <sets> } }`. A
 * choice that is not a whole number from 1 to 10 is dropped; members this version does not know
 * are read past (see [Settings]).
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
            )
        }
    }

    override suspend fun writeTo(
        t: Settings,
        output: OutputStream,
    ) {
        StoreFiles.write(
            mapOf(
                SETS_CHOICE to
                    JsonObject(
                        t.setsChoice.mapValues { (_, value) ->
                            JsonPrimitive(value)
                        },
                    ),
            ),
            output,
        )
    }

    private const val SETS_CHOICE = "setsChoice"
}
