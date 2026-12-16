package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.infiniteroomlabs.yawta.domain.plan.ErrorSink
import com.infiniteroomlabs.yawta.domain.plan.JsonNumbers
import com.infiniteroomlabs.yawta.domain.plan.JsonShapeScan
import com.infiniteroomlabs.yawta.domain.plan.JsonValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.DateTimeException
import java.time.LocalDate

/**
 * What the state stores (progress, settings, timer) share (spec section 6, K-04): a store file is one
 * JSON object with `"version": 1`, read and written with kotlinx.serialization JSON.
 *
 * A file this version cannot read is corrupt, and [read] throws [CorruptionException], which the
 * store's corruption handler turns into a reset to defaults: a file larger than [MAX_BYTES] (or the
 * store's own smaller limit) or holding more than [MAX_VALUES] values, not UTF-8, nested deeper than
 * a plan file may be or naming a member twice in one object (the plan parser's own pass,
 * `JsonShapeScan`, which keeps the JSON parser from recursing on hostile nesting), not JSON, not an
 * object, or of another version. Inside a readable file each store drops what it cannot use, entry
 * by entry, without a reset: a key that is not an id or a date, a value of the wrong kind, a number
 * written with more than
 * [MAX_NUMBER_CHARS] characters (reading a long digit string costs quadratic time, spec section 5).
 * A failure to read the file at all (an I/O error) is not corruption and is not handled here. The
 * store never writes a file it would refuse to read: such a write fails (see [write]).
 */
internal object StoreFiles {
    /** The format version of every store file. */
    const val VERSION = 1

    /**
     * The largest store file read or written, 2 MiB. Real use writes about 150 bytes a day for the
     * sample plan, so this is decades of daily use (F-17 never prunes); a larger file, which only a
     * hand or an attacker makes, is refused before it is parsed into memory (spec section 6,
     * callout of 2026-12-15: an 8 MiB file of valid entries filled a 192 MB heap).
     */
    const val MAX_BYTES = 2 * 1024 * 1024

    /**
     * The most values a store file may hold: every member of an object and every element of an
     * array, at any depth. They are counted in the text before anything is built from it, since
     * each costs about 185 bytes of heap as a tree. The densest file of valid entries that fits in
     * [MAX_BYTES] (one day of about 233000 items with four-character ids) holds fewer; a denser one,
     * such as an array of a million zeros, is refused instead of filling the heap.
     */
    const val MAX_VALUES = 250_000

    /** The most characters a number may be written with; no value a store holds needs more. */
    const val MAX_NUMBER_CHARS = 40

    /** How long a store waits before it reads again a file it could not read (an I/O error). */
    const val READ_RETRY_MS = 1_000L

    private val json = Json

    private val isoDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    /**
     * The top-level object of a store file of this version, or [CorruptionException]. A file larger
     * than [maxBytes] is corrupt; a store whose valid files are small passes its own limit.
     */
    fun read(
        input: InputStream,
        maxBytes: Int = MAX_BYTES,
    ): JsonObject {
        // An I/O error here is not corruption: it reaches the store's reader as it is.
        val bytes = input.readAtMost(maxBytes + 1)
        // Inside `decoding`: nothing unchecked may leave a read, or that file fails every start.
        return decoding { bytes.takeIf { it.size <= maxBytes }?.let(::rootOf) }
            ?: throw CorruptionException("the file is not a store file of version $VERSION")
    }

    /** The top-level object of [bytes] when they are a store file of this version, else null. */
    private fun rootOf(bytes: ByteArray): JsonObject? =
        utf8(bytes)
            // Counted before anything is built from the text, the shape scan's names included.
            ?.takeIf { jsonValuesAtMost(it, MAX_VALUES) }
            // Before the parser, which recurses once per level: no deeper than a plan file may be,
            // and no member named twice in one object.
            ?.takeIf { JsonShapeScan(it, ErrorSink()).scan() }
            ?.let(::parsed)
            ?.let { it as? JsonObject }
            ?.takeIf { wholeNumber(it[VERSION_KEY]) == VERSION.toLong() }

    /** [text] parsed as JSON, or null when it is not JSON. */
    private fun parsed(text: String): JsonElement? =
        try {
            json.parseToJsonElement(text)
        } catch (ignored: SerializationException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }

    /**
     * Writes [members] after `"version": 1` as the whole file. A file [read] would refuse (larger
     * than [maxBytes], which is the limit the store reads with, or with more than [MAX_VALUES]
     * values) is not written: the write fails with [IOException] before a byte is written, so the
     * stored state, and the screen, stay as they were.
     */
    fun write(
        members: Map<String, JsonElement>,
        output: OutputStream,
        maxBytes: Int = MAX_BYTES,
    ) {
        val root = JsonObject(mapOf(VERSION_KEY to JsonPrimitive(VERSION)) + members)
        val text = json.encodeToString(JsonObject.serializer(), root)
        val bytes = text.encodeToByteArray()
        if (bytes.size > maxBytes || !jsonValuesAtMost(text, MAX_VALUES)) {
            throw IOException("the store file would be larger than this version reads")
        }
        output.write(bytes)
    }

    /**
     * Turns an unchecked failure of [decode] into [CorruptionException]: the decoding is written
     * not to fail, and if it ever does on some file, that file is reset rather than failing every
     * read of the store, which would fail every start of the app.
     */
    inline fun <T> decoding(decode: () -> T): T =
        try {
            decode()
        } catch (ignored: RuntimeException) {
            throw CorruptionException("the file could not be decoded")
        }

    /**
     * The members of [element] whose names are ids (a plan's or an item's slug, the plan parser's own
     * pattern); empty when it is no object.
     */
    fun byId(element: JsonElement?): Map<String, JsonElement> =
        (element as? JsonObject).orEmpty().filterKeys { JsonValues.SLUG.matches(it) }

    /** The members of [element] whose names are ISO local dates, by date; empty when it is no object. */
    fun byDate(element: JsonElement?): Map<LocalDate, JsonElement> =
        (element as? JsonObject)
            .orEmpty()
            .mapNotNull { (key, value) -> dateOf(key)?.let { it to value } }
            .toMap()

    /** [element] as a whole number, or null when it is not one (text, a fraction, too long, not a number). */
    fun wholeNumber(element: JsonElement?): Long? {
        val number = storeDecimalOf(element)
        return when {
            number == null -> null
            number.signum() != 0 && number.stripTrailingZeros().scale() > 0 -> null
            number > LONG_MAX -> Long.MAX_VALUE
            number < LONG_MIN -> Long.MIN_VALUE
            else -> number.toLong()
        }
    }

    private fun dateOf(key: String): LocalDate? =
        if (isoDate.matches(key)) {
            try {
                LocalDate.parse(key)
            } catch (ignored: DateTimeException) {
                null
            }
        } else {
            null
        }

    private fun utf8(bytes: ByteArray): String? =
        try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (ignored: CharacterCodingException) {
            null
        }

    private const val VERSION_KEY = "version"
    private val LONG_MAX = BigDecimal.valueOf(Long.MAX_VALUE)
    private val LONG_MIN = BigDecimal.valueOf(Long.MIN_VALUE)
}

/**
 * The DataStore of [file] for a state store: a file [serializer] cannot read is replaced with its
 * default value, and [resets] tells the user once (spec section 6).
 */
internal fun <T> stateDataStore(
    file: File,
    scope: CoroutineScope,
    resets: StoreResets,
    serializer: Serializer<T>,
): DataStore<T> =
    DataStoreFactory.create(
        serializer = serializer,
        corruptionHandler =
            ReplaceFileCorruptionHandler {
                resets.raise()
                serializer.defaultValue
            },
        scope = scope,
        produceFile = { file },
    )

/**
 * Runs [write] in this scope and waits for it, so it finishes even when its caller is cancelled. It
 * starts undispatched: DataStore queues its update before the first suspension, on the caller's
 * thread, so writes reach the file in the order they were asked for.
 */
internal suspend fun <T> CoroutineScope.queued(write: suspend () -> T): T =
    async(start = CoroutineStart.UNDISPATCHED) { write() }.await()

/**
 * The store's values. A file that cannot be read at all (an I/O error, not corruption) shows as
 * [unreadable], and it is read again a second later, so the screen follows the store once the error
 * goes away; an error that stays is read once a second for as long as someone collects.
 */
internal fun <T> DataStore<T>.valuesOr(unreadable: T): Flow<T> =
    data.retryWhen { failure, _ ->
        (failure is IOException).also { retry ->
            if (retry) {
                emit(unreadable)
                delay(StoreFiles.READ_RETRY_MS)
            }
        }
    }

/**
 * Whether [text] holds at most [limit] JSON values: every member of an object and every element of
 * an array, at any depth (the top-level value itself is not counted). It reads the text once and
 * builds nothing, and stops as soon as the count passes [limit]. Text that is not JSON is counted
 * the same way and refused later by the parser.
 */
internal fun jsonValuesAtMost(
    text: String,
    limit: Int,
): Boolean {
    var count = 0
    var at = 0
    while (at < text.length && count <= limit) {
        when (text[at]) {
            '"' -> at = closingQuote(text, at)

            // One more member or element after the first.
            ',' -> count++

            // The first member or element, unless the container is empty.
            '{', '[' -> if (holdsAValue(text, at + 1)) count++
        }
        at++
    }
    return count <= limit
}

/** Where the string opened at [opening] ends: its closing quote, or past the end of [text]. */
private fun closingQuote(
    text: String,
    opening: Int,
): Int {
    var at = opening + 1
    while (at < text.length && text[at] != '"') {
        // An escape takes the character after the backslash with it, so `\"` does not close.
        at += if (text[at] == '\\') 2 else 1
    }
    return at
}

/** Whether the container opened just before [from] holds a value: its next character is not its end. */
private fun holdsAValue(
    text: String,
    from: Int,
): Boolean {
    var at = from
    while (at < text.length && text[at] in JSON_WHITESPACE) at++
    return at < text.length && text[at] != '}' && text[at] != ']'
}

private val JSON_WHITESPACE = setOf(' ', '\t', '\n', '\r')

/**
 * [element] as the store reads a number, for counts and tracked values alike: the plan parser's
 * reading, RFC 8259 only, never text, at most [StoreFiles.MAX_NUMBER_CHARS] characters, and an
 * exponent of more than six digits never reaches BigDecimal (its scale is an Int, and stripping the
 * zeros of 1000e2147483647 overflows it); such a number reads as 1e7, far outside every range of the
 * plan format, of a count, and of a tracked value. A store whose valid values reach 1e7 must not use
 * it (see `TimerSerializer`). Null when it is not a number.
 */
internal fun storeDecimalOf(element: JsonElement?): BigDecimal? =
    (element as? JsonPrimitive)
        ?.takeIf { !it.isString && it.content.length <= StoreFiles.MAX_NUMBER_CHARS }
        ?.let { JsonNumbers.numberOf(it) }
