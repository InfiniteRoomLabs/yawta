package com.infiniteroomlabs.yawta.data

import androidx.datastore.core.CorruptionException
import com.infiniteroomlabs.yawta.domain.plan.ErrorSink
import com.infiniteroomlabs.yawta.domain.plan.JsonShapeScan
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.DateTimeException
import java.time.LocalDate

/**
 * What the progress store and the settings store share (spec section 6, K-04): a store file is one
 * JSON object with `"version": 1`, read and written with kotlinx.serialization JSON.
 *
 * A file this version cannot read is corrupt, and [read] throws [CorruptionException], which the
 * store's corruption handler turns into a reset to defaults: a file larger than [MAX_BYTES], not
 * UTF-8, nested deeper than a plan file may be or naming a member twice in one object (the plan
 * parser's own pass, `JsonShapeScan`, which keeps the JSON parser from recursing on hostile
 * nesting), not JSON, not an object, or of another version. Inside a readable file each store
 * drops what it cannot use, entry by entry, without a reset: a key that is not an id or a date, a
 * value of the wrong kind, a number written with more than [MAX_NUMBER_CHARS] characters (reading
 * a long digit string costs quadratic time, spec section 5). A failure to read the file at all
 * (an I/O error) is not corruption and is not handled here.
 */
internal object StoreFiles {
    /** The format version of both store files. */
    const val VERSION = 1

    /**
     * The largest store file read, 8 MiB. A day of progress takes well under a kilobyte, so this
     * is more than twenty years of daily use (F-17 never prunes), and a larger file, which only a
     * hand or an attacker makes, is refused before it is parsed into memory.
     */
    const val MAX_BYTES = 8 * 1024 * 1024

    /** The most characters a number may be written with; no value a store holds needs more. */
    const val MAX_NUMBER_CHARS = 40

    private val json = Json

    private val slug = Regex("[a-z0-9][a-z0-9-]{0,39}")

    private val isoDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    /** The top-level object of a store file of this version, or [CorruptionException]. */
    fun read(input: InputStream): JsonObject {
        // An I/O error here is not corruption: it reaches the store's reader as it is.
        val bytes = input.readAtMost(MAX_BYTES + 1)
        return rootOf(bytes) ?: throw CorruptionException("the file is not a store file of version $VERSION")
    }

    /** The top-level object of [bytes] when they are a store file of this version, else null. */
    private fun rootOf(bytes: ByteArray): JsonObject? =
        bytes
            .takeIf { it.size <= MAX_BYTES }
            ?.let(::utf8)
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

    /** Writes [members] after `"version": 1` as the whole file. */
    fun write(
        members: Map<String, JsonElement>,
        output: OutputStream,
    ) {
        val root = JsonObject(mapOf(VERSION_KEY to JsonPrimitive(VERSION)) + members)
        output.write(json.encodeToString(JsonObject.serializer(), root).encodeToByteArray())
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

    /** The members of [element] whose names are ids (a plan's or an item's slug); empty when it is no object. */
    fun byId(element: JsonElement?): Map<String, JsonElement> =
        (element as? JsonObject).orEmpty().filterKeys { slug.matches(it) }

    /** The members of [element] whose names are ISO local dates, by date; empty when it is no object. */
    fun byDate(element: JsonElement?): Map<LocalDate, JsonElement> =
        (element as? JsonObject)
            .orEmpty()
            .mapNotNull { (key, value) -> dateOf(key)?.let { it to value } }
            .toMap()

    /** [element] as a whole number, or null when it is not one (text, a fraction, too long, not a number). */
    fun wholeNumber(element: JsonElement?): Long? {
        val number =
            (element as? JsonPrimitive)
                ?.takeIf { !it.isString && it.content.length <= MAX_NUMBER_CHARS }
                ?.content
                ?.toBigDecimalOrNull()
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
