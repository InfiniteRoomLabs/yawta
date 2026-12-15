package com.infiniteroomlabs.yawta.domain.plan

/**
 * One reason a plan file was refused (spec section 5).
 *
 * @property path where in the file, as a JSON pointer (RFC 6901); the empty string is the whole file.
 * @property rule which rule failed: a JSON Schema keyword such as `required` or `maxLength`, one of
 *   V-01 to V-09, or one of the parser's own rules in [PlanRules].
 * @property message an English description for logs and tests. The user interface shows its own
 *   text, chosen by [rule]. Text from the file appears in it only as an [excerpt].
 */
data class PlanError(
    val path: String,
    val rule: String,
    val message: String,
) {
    /** [rule] as a [PlanRule], or null for an id this app does not know. */
    val known: PlanRule? get() = PlanRule.of(rule)
}

/** The outcome of [PlanParser.parse]. */
sealed interface PlanParseResult {
    /**
     * The file is a valid plan.
     *
     * @property plan the plan it holds.
     */
    data class Valid(
        val plan: Plan,
    ) : PlanParseResult

    /**
     * The file was refused.
     *
     * @property errors one to [PlanRules.MAX_ERRORS] reasons: the structural ones in the order of
     *   the file, then the ones of the rules V-01 to V-09 that span several places.
     */
    data class Invalid(
        val errors: List<PlanError>,
    ) : PlanParseResult
}

/** The limits and rule ids of the plan parser beyond the JSON Schema keywords. */
object PlanRules {
    /** The only `schemaVersion` this app reads. */
    const val SUPPORTED_SCHEMA_VERSION = 1

    /** V-08: the largest plan file, in bytes. */
    const val MAX_BYTES = 262_144

    /** V-07: the most items a plan may hold. */
    const val MAX_ITEMS = 200

    /** The most errors one parse reports. */
    const val MAX_ERRORS = 20

    /**
     * The deepest nesting of objects and arrays accepted. A valid plan nests seven levels; the
     * limit is checked before the JSON parser, which recurses, ever sees the text.
     */
    const val MAX_DEPTH = 16

    /** Rule id: the file is not UTF-8. */
    const val ENCODING = "encoding"

    /** Rule id: the file is empty or not JSON. */
    const val JSON = "json"

    /** Rule id: the file nests deeper than [MAX_DEPTH]. */
    const val DEPTH = "depth"

    /** Rule id: one object names the same property twice. */
    const val DUPLICATE_KEY = "duplicateKey"

    /** Rule id: `schemaVersion` names a version this app does not read. */
    const val SCHEMA_VERSION = "schemaVersion"

    /** Rule id: a string holds a control character or a lone surrogate. */
    const val CHARACTERS = "characters"

    /**
     * The most characters a number may be written with. No value the schema allows needs more,
     * and a longer digit string costs quadratic time to read.
     */
    const val MAX_NUMBER_LENGTH = 40

    /** Rule id: a number is written with more than [MAX_NUMBER_LENGTH] characters. */
    const val NUMBER = "number"
}

/**
 * [text] from a plan file as an error message quotes it: whole when it is short, otherwise its
 * first [MAX_EXCERPT_LENGTH] characters and "...", so a message never carries much of the file.
 */
internal fun excerpt(text: String): String =
    if (text.length <= MAX_EXCERPT_LENGTH) {
        text
    } else {
        // Never ends on the first half of a surrogate pair.
        text.take(MAX_EXCERPT_LENGTH).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it } + "..."
    }

private const val MAX_EXCERPT_LENGTH = 40

/** A JSON pointer (RFC 6901), built one segment at a time. */
internal class Pointer private constructor(
    private val segments: List<String>,
) {
    /** The pointer to member [name] of the object here. */
    fun child(name: String): Pointer = Pointer(segments + name)

    /** The pointer to element [index] of the array here. */
    fun child(index: Int): Pointer = Pointer(segments + index.toString())

    override fun toString(): String = segments.joinToString("") { "/" + it.replace("~", "~0").replace("/", "~1") }

    companion object {
        /** The whole document. */
        val ROOT = Pointer(emptyList())
    }
}

/** Collects up to [PlanRules.MAX_ERRORS] errors and ignores the rest. */
internal class ErrorSink {
    private val collected = mutableListOf<PlanError>()

    /** The errors so far, in the order they were reported. */
    val errors: List<PlanError> get() = collected

    /** Whether no error was reported. */
    val isEmpty: Boolean get() = collected.isEmpty()

    /** Whether the limit is reached; later reports are dropped. */
    val isFull: Boolean get() = collected.size >= PlanRules.MAX_ERRORS

    /** Reports an error at [at] unless the limit is reached; [PlanError.rule] is the rule's [PlanRule.id]. */
    fun report(
        at: Pointer,
        rule: PlanRule,
        message: String,
    ) {
        if (!isFull) collected += PlanError(at.toString(), rule.id, message)
    }
}
