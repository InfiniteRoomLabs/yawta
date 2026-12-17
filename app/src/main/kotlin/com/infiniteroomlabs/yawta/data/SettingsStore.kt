package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.infiniteroomlabs.yawta.domain.progress.Tracking
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

/**
 * The user's settings (spec section 6): the sets choice, the timer sound, and the reminder
 * settings, all members of one file. A member this version does not know is read past, so a later
 * one is no format change.
 *
 * @property setsChoice the chosen sets value by plan id (spec F-11); a plan without an entry uses
 *   its default.
 * @property timerSound whether the timer finished alert makes a sound (spec F-13); off by default.
 * @property reminders the session reminder settings (spec F-13, F-15, K-22).
 * @property lastReminder the session whose reminder was handled last (spec F-15); null from the moment
 *   reminders are turned on until the scheduler's next step.
 */
data class Settings(
    val setsChoice: Map<String, Int> = emptyMap(),
    val timerSound: Boolean = false,
    val reminders: ReminderSettings = ReminderSettings(),
    val lastReminder: ReminderId? = null,
)

/**
 * The session reminder settings (spec F-13, F-15, K-22).
 *
 * @property enabled whether reminders are on; off until the user turns them on (K-22).
 * @property leadMinutes the lead the user chose, one of `Reminders.LEADS`; null while the user chose
 *   none, and then the plan's `reminderLeadMinutes` applies, else 30 minutes.
 * @property promptShown whether the one-time question after the first import of a plan with a
 *   session was shown (spec section 7); it is never asked again.
 */
data class ReminderSettings(
    val enabled: Boolean = false,
    val leadMinutes: Int? = null,
    val promptShown: Boolean = false,
)

/** These settings with reminders turned on or off; a change forgets the last reminder. */
internal fun Settings.withReminders(enabled: Boolean): Settings =
    if (reminders.enabled == enabled) this else copy(reminders = reminders.copy(enabled = enabled), lastReminder = null)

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

    /**
     * The stored settings once, for a reader that must tell a failed read from the defaults (the
     * reminder scheduler, which must not take an unreadable file for "reminders off").
     *
     * @throws IOException when the store cannot be read.
     */
    suspend fun current(): Settings

    /**
     * Stores whether session reminders are on (spec F-13, F-15). A change forgets the last reminder
     * in the same write, so that turning them on is known as such.
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setReminders(enabled: Boolean)

    /**
     * Stores [minutes] as the reminder lead the user chose (spec F-13); a value that is not one of
     * `Reminders.LEADS` is not stored.
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setReminderLead(minutes: Int)

    /**
     * Stores that the one-time reminder question was shown (spec section 7, K-22).
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setReminderPromptShown()

    /**
     * Stores [id] as the session whose reminder was handled last (spec F-15).
     *
     * @throws IOException when the store cannot be written; the settings are unchanged.
     */
    suspend fun setLastReminder(id: ReminderId)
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
    override val settings: Flow<Settings> = store.valuesOr(Settings())

    override suspend fun setSetsChoice(
        planId: String,
        value: Int,
    ) {
        if (value !in 1..Tracking.MAX_COUNT) return
        scope.queued { store.updateData { it.copy(setsChoice = it.setsChoice + (planId to value)) } }
    }

    // Queued, as every store write is, so two switches flipped one after the other reach the file in
    // that order.
    override suspend fun setTimerSound(enabled: Boolean) {
        scope.queued { store.updateData { it.copy(timerSound = enabled) } }
    }

    override suspend fun current(): Settings = store.data.first()

    override suspend fun setReminders(enabled: Boolean) {
        scope.queued { store.updateData { it.withReminders(enabled) } }
    }

    override suspend fun setLastReminder(id: ReminderId) {
        scope.queued { store.updateData { it.copy(lastReminder = id) } }
    }

    override suspend fun setReminderLead(minutes: Int) {
        if (minutes !in Reminders.LEADS) return
        reminders { it.copy(leadMinutes = minutes) }
    }

    override suspend fun setReminderPromptShown() {
        reminders { it.copy(promptShown = true) }
    }

    private suspend fun reminders(change: (ReminderSettings) -> ReminderSettings) {
        scope.queued { store.updateData { it.copy(reminders = change(it.reminders)) } }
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
 * "timerSound": true, "remindersEnabled": true, "reminderLeadMinutes": 15,
 * "reminderPromptShown": true, "lastReminder": { "date": "2026-12-16", "start": "18:00",
 * "label": "Lift" } }`. A choice that is not a whole number from 1 to 10 is dropped. A
 * switch (the timer sound, reminders on, the prompt shown) is on only when its member is the JSON
 * literal `true`, and it is written only when it is on; the lead is kept only when it is a whole
 * number that is one of `Reminders.LEADS`, and written only when the user chose one. So a file of an
 * earlier release reads as it is, and a write leaves it the same until one of these is changed. A
 * member of the wrong kind or value is dropped alone, never the whole file. Members this version
 * does not know are read past (see [Settings]).
 */
internal object SettingsSerializer : Serializer<Settings> {
    override val defaultValue: Settings = Settings()

    override suspend fun readFrom(input: InputStream): Settings {
        val root = StoreFiles.read(input, MAX_SETTINGS_BYTES)
        return StoreFiles.decoding {
            val choices = root[SETS_CHOICE]
            if (choices != null && choices !is JsonObject) throw CorruptionException("setsChoice is not an object")
            Settings(
                StoreFiles
                    .byId(choices)
                    .mapNotNull { (id, value) ->
                        StoreFiles.wholeNumber(value)?.takeIf { it in 1..Tracking.MAX_COUNT }?.let { id to it.toInt() }
                    }.toMap(),
                timerSound = isTrue(root[TIMER_SOUND]),
                reminders =
                    ReminderSettings(
                        enabled = isTrue(root[REMINDERS_ENABLED]),
                        leadMinutes =
                            StoreFiles
                                .wholeNumber(root[REMINDER_LEAD])
                                ?.takeIf { lead -> Reminders.LEADS.any { it.toLong() == lead } }
                                ?.toInt(),
                        promptShown = isTrue(root[REMINDER_PROMPT_SHOWN]),
                    ),
                lastReminder = reminderId(root[LAST_REMINDER]),
            )
        }
    }

    /** Whether [element] is the JSON literal `true`; anything else, the text "true" included, is not. */
    private fun isTrue(element: JsonElement?): Boolean =
        element is JsonPrimitive && !element.isString && element.content == "true"

    /** The session [element] names, or null when any part of it is not what the app writes. */
    private fun reminderId(element: JsonElement?): ReminderId? {
        val parts =
            LAST_PARTS.map { part ->
                ((element as? JsonObject)?.get(part) as? JsonPrimitive)?.takeIf { it.isString }
            }
        val (date, start, label) = parts.map { it?.content ?: return null }
        return try {
            ReminderId(LocalDate.parse(date), LocalTime.parse(start), label)
        } catch (ignored: DateTimeException) {
            null
        }
    }

    override suspend fun writeTo(
        t: Settings,
        output: OutputStream,
    ) {
        val choices = JsonObject(t.setsChoice.mapValues { (_, value) -> JsonPrimitive(value) })
        val reminders = t.reminders
        val members =
            buildMap {
                put(SETS_CHOICE, choices)
                if (t.timerSound) put(TIMER_SOUND, JsonPrimitive(true))
                if (reminders.enabled) put(REMINDERS_ENABLED, JsonPrimitive(true))
                reminders.leadMinutes?.let { put(REMINDER_LEAD, JsonPrimitive(it)) }
                if (reminders.promptShown) put(REMINDER_PROMPT_SHOWN, JsonPrimitive(true))
                t.lastReminder?.let { last ->
                    val parts = listOf("${last.date}", "${last.start}", last.label).map(::JsonPrimitive)
                    put(LAST_REMINDER, JsonObject(LAST_PARTS.zip(parts).toMap()))
                }
            }
        StoreFiles.write(members, output, MAX_SETTINGS_BYTES)
    }

    // Real use is under 1 KiB; this holds about 1400 sets choices with the longest plan ids. Every
    // alarm, boot, and clock change reads the file before its broadcast can finish.
    private const val MAX_SETTINGS_BYTES = 64 * 1024

    private const val SETS_CHOICE = "setsChoice"
    private const val TIMER_SOUND = "timerSound"
    private const val REMINDERS_ENABLED = "remindersEnabled"
    private const val REMINDER_LEAD = "reminderLeadMinutes"
    private const val REMINDER_PROMPT_SHOWN = "reminderPromptShown"
    private const val LAST_REMINDER = "lastReminder"
    private val LAST_PARTS = listOf("date", "start", "label")
}
