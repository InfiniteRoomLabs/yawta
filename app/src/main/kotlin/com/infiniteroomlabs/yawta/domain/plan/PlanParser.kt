package com.infiniteroomlabs.yawta.domain.plan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Parses and validates a plan file, format version 1 (spec section 5): the
 * rules of `docs/reference/plan.schema.json`, unknown properties refused at
 * every level, and V-01 to V-09 on top.
 *
 * It never throws on what a file holds. Every way a file can be wrong is a
 * [PlanError]: too large (V-08) or not UTF-8, empty or not JSON, nested
 * deeper than [PlanRules.MAX_DEPTH] (checked before the recursive JSON parser
 * runs), a property named twice in one object, another `schemaVersion`, a
 * value of the wrong type or outside its range, a string holding a control
 * character or a lone surrogate. At most [PlanRules.MAX_ERRORS] errors are
 * reported. A leading byte order mark is stripped.
 */
object PlanParser {
    /** Parses [bytes], the whole content of a plan file. */
    fun parse(bytes: ByteArray): PlanParseResult {
        val sink = ErrorSink()
        val plan =
            text(bytes, sink)
                ?.takeIf { JsonShapeScan(it, sink).scan() }
                ?.let { json(it, sink) }
                ?.let { PlanReader(sink).read(it) }
        // PlanReader returns a plan only when nothing was reported.
        return plan?.let { PlanParseResult.Valid(it) } ?: PlanParseResult.Invalid(sink.errors)
    }

    /** The file as text without a leading byte order mark, or null when it is too large, not UTF-8, or blank. */
    private fun text(
        bytes: ByteArray,
        sink: ErrorSink,
    ): String? {
        val decoded =
            if (bytes.size > PlanRules.MAX_BYTES) {
                val limit = PlanRules.MAX_BYTES
                sink.report(Pointer.ROOT, "V-08", "the file is ${bytes.size} bytes; the limit is $limit")
                null
            } else {
                decodeUtf8(bytes, sink)
            }
        val text = decoded?.removePrefix(BYTE_ORDER_MARK)
        if (text != null && text.isBlank()) sink.report(Pointer.ROOT, PlanRules.JSON, "the file is empty")
        return text?.takeIf { it.isNotBlank() }
    }

    private fun decodeUtf8(
        bytes: ByteArray,
        sink: ErrorSink,
    ): String? =
        try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (ignored: CharacterCodingException) {
            sink.report(Pointer.ROOT, PlanRules.ENCODING, "the file is not UTF-8 text")
            null
        }

    private fun json(
        text: String,
        sink: ErrorSink,
    ): JsonElement? =
        try {
            Json.parseToJsonElement(text)
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization reports malformed JSON as a SerializationException, an
            // IllegalArgumentException. Its first line names the position and the problem.
            val detail =
                error.message
                    .orEmpty()
                    .lineSequence()
                    .first()
                    .take(MAX_DETAIL_LENGTH)
            sink.report(Pointer.ROOT, PlanRules.JSON, "the file is not valid JSON: $detail")
            null
        }

    // U+FEFF, the byte order mark (EF BB BF in UTF-8).
    private const val BYTE_ORDER_MARK_CODE = 0xFEFF
    private val BYTE_ORDER_MARK = Char(BYTE_ORDER_MARK_CODE).toString()
    private const val MAX_DETAIL_LENGTH = 200
}
