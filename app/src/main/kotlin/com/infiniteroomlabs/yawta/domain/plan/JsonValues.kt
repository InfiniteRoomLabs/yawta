package com.infiniteroomlabs.yawta.domain.plan

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads typed values out of a JSON tree the way the plan schema
 * (`docs/reference/plan.schema.json`) describes them. Each reader reports what
 * is wrong to the [ErrorSink] and returns null; a null element (a member that
 * is absent, which [members] already reported when it is required) returns
 * null without a report. Numbers are read by [JsonNumbers].
 */
internal class JsonValues(
    private val sink: ErrorSink,
) {
    /** The element as an object, or a `type` error. */
    fun obj(
        element: JsonElement?,
        at: Pointer,
    ): JsonObject? = sink.typed(element, at, "an object") { it as? JsonObject }

    /** Reports each property of [required] that [obj] lacks and each property outside [required] and [optional]. */
    fun members(
        obj: JsonObject,
        at: Pointer,
        required: List<String>,
        optional: List<String> = emptyList(),
    ) {
        required.filter { it !in obj }.forEach { sink.report(at, PlanRule.REQUIRED, "missing property '$it'") }
        obj.keys
            .filter { it !in required && it !in optional }
            .forEach { sink.report(at.child(it), PlanRule.ADDITIONAL_PROPERTIES, "unknown property '${excerpt(it)}'") }
    }

    /** Whether [name], a property name of a map such as `blocks`, is a slug; reports `propertyNames` if not. */
    fun propertyName(
        name: String,
        at: Pointer,
    ): Boolean {
        val ok = SLUG.matches(name)
        if (!ok) sink.report(at.child(name), PlanRule.PROPERTY_NAMES, "the key must be a slug: $SLUG_RULE")
        return ok
    }

    /** The element as an array of [minItems] to [maxItems] elements. */
    fun array(
        element: JsonElement?,
        at: Pointer,
        minItems: Int,
        maxItems: Int,
    ): JsonArray? {
        val array = sink.typed(element, at, "an array") { it as? JsonArray }
        when {
            array == null -> {}

            array.size < minItems -> {
                sink.report(at, PlanRule.MIN_ITEMS, "needs at least $minItems entries, has ${array.size}")
            }

            array.size > maxItems -> {
                sink.report(at, PlanRule.MAX_ITEMS, "allows at most $maxItems entries, has ${array.size}")
            }
        }
        return array
    }

    /**
     * The element as a string of [minLength] to [maxLength] characters (code points), without a
     * control character or a lone surrogate. With [multiline], a line feed and a tab are allowed:
     * the free-text fields an author writes by hand (spec section 5, 2026-12-14); names, labels,
     * ids, and units stay on one line.
     */
    fun string(
        element: JsonElement?,
        at: Pointer,
        minLength: Int,
        maxLength: Int,
        multiline: Boolean = false,
    ): String? {
        val text = text(element, at)
        val length = text?.let { it.codePointCount(0, it.length) }
        val bad = text?.let { firstBadCharacter(it, multiline) }
        when {
            length == null -> {}

            length < minLength -> {
                sink.report(at, PlanRule.MIN_LENGTH, "needs at least $minLength characters, has $length")
            }

            length > maxLength -> {
                sink.report(at, PlanRule.MAX_LENGTH, "allows at most $maxLength characters, has $length")
            }

            bad != null -> {
                sink.report(at, PlanRule.CHARACTERS, "holds a control character or lone surrogate at $bad")
            }
        }
        return text
    }

    /** The element as a slug ([SLUG_RULE]); a string that is not one is reported and read as null. */
    fun slug(
        element: JsonElement?,
        at: Pointer,
    ): String? {
        val text = text(element, at)
        if (text != null && !SLUG.matches(text)) sink.report(at, PlanRule.PATTERN, "must be a slug: $SLUG_RULE")
        return text?.takeIf { SLUG.matches(it) }
    }

    /** The element as a 24-hour `HH:mm` time. */
    fun time(
        element: JsonElement?,
        at: Pointer,
    ): ClockTime? {
        val text = text(element, at)
        val match = text?.let { TIME.matchEntire(it) }
        if (text != null && match == null) sink.report(at, PlanRule.PATTERN, "must be a 24-hour time such as 18:00")
        return match?.let { ClockTime(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
    }

    /** The element as `true` or `false`. */
    fun boolean(
        element: JsonElement?,
        at: Pointer,
    ): Boolean? =
        sink.typed(element, at, "a boolean") {
            literalOf(it)?.toBooleanStrictOrNull()
        }

    /** The element as one of the strings [allowed]; a string outside them is a [rule] error. */
    fun stringIn(
        element: JsonElement?,
        at: Pointer,
        allowed: List<String>,
        rule: PlanRule = PlanRule.ENUM,
    ): String? {
        val text = text(element, at)
        if (text != null && text !in allowed) sink.report(at, rule, "must be one of ${allowed.joinToString()}")
        return text?.takeIf { it in allowed }
    }

    /** The element as a string, or a `type` error. */
    private fun text(
        element: JsonElement?,
        at: Pointer,
    ): String? = sink.typed(element, at, "a string") { stringOf(it) }

    /** The patterns of the schema's strings. */
    companion object {
        /**
         * A slug ([SLUG_RULE]): a plan's id, an item's id, and every key of a map. The state stores
         * take their keys by this pattern too (spec section 6), so the two cannot drift apart.
         */
        val SLUG = Regex("[a-z0-9][a-z0-9-]{0,39}")

        private const val SLUG_RULE = "1 to 40 lowercase letters, digits, or hyphens, not starting with a hyphen"
        private val TIME = Regex("([01][0-9]|2[0-3]):([0-5][0-9])")

        private fun stringOf(element: JsonElement): String? =
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

/** The text of an unquoted primitive (a number, `true`, `false`, or another bare word), or null for anything else. */
internal fun literalOf(element: JsonElement): String? =
    (element as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.content

/** Converts [element] with [read]; a non-null element it cannot convert is a `type` error. */
internal fun <T : Any> ErrorSink.typed(
    element: JsonElement?,
    at: Pointer,
    expected: String,
    read: (JsonElement) -> T?,
): T? {
    val value = element?.let(read)
    if (element != null && value == null) report(at, PlanRule.TYPE, "expected $expected, found ${describe(element)}")
    return value
}

/** What kind of JSON value [element] is, for a message. */
private fun describe(element: JsonElement): String =
    when {
        element is JsonNull -> "null"
        element is JsonObject -> "an object"
        element is JsonArray -> "an array"
        (element as JsonPrimitive).isString -> "a string"
        element.content == "true" || element.content == "false" -> "a boolean"
        else -> "a number"
    }

/**
 * The index of the first control character (Unicode category Cc), line or paragraph separator
 * (Zl, Zp: U+2028, U+2029, which a text layout may break a line at, so a name could hold a second
 * line) or lone surrogate in [text], or null. With [multiline], U+000A and U+0009 are not control
 * characters here; U+000D, U+2028, and U+2029 still are, since the line feed is the one break.
 */
private fun firstBadCharacter(
    text: String,
    multiline: Boolean,
): Int? {
    var index = 0
    var bad: Int? = null
    while (index < text.length && bad == null) {
        val c = text[index]
        val pair = c.isHighSurrogate() && text.getOrNull(index + 1)?.isLowSurrogate() == true
        val control = c.isISOControl() && !(multiline && (c == '\n' || c == '\t'))
        val separator = c.category == CharCategory.LINE_SEPARATOR || c.category == CharCategory.PARAGRAPH_SEPARATOR
        val lone = c.isSurrogate() && !pair
        if (control || separator || lone) bad = index
        index += if (pair) 2 else 1
    }
    return bad
}

/** The element as free text, up to [SchemaLimits.TEXT] characters, which may hold line feeds and tabs. */
internal fun JsonValues.freeText(
    element: JsonElement?,
    at: Pointer,
): String? = string(element, at, 1, SchemaLimits.TEXT, multiline = true)
