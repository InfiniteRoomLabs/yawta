package com.infiniteroomlabs.yawta.ui.settings

import androidx.annotation.StringRes
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.PlanRule
import com.infiniteroomlabs.yawta.domain.plan.PlanRules

/**
 * The text of a refused file's first problem: a string resource and the one number its format
 * takes, if any.
 *
 * @property id the string resource.
 * @property number the number the text names (a limit), or null when it names none.
 */
data class ProblemText(
    @param:StringRes val id: Int,
    val number: Int? = null,
)

private const val BYTES_PER_KILOBYTE = 1024

/** The text of each rule of the plan format (spec section 5), by [PlanRule]. */
private val PROBLEM_TEXTS: Map<PlanRule, ProblemText> =
    mapOf(
        PlanRule.TYPE to ProblemText(R.string.problem_type),
        PlanRule.REQUIRED to ProblemText(R.string.problem_required),
        PlanRule.ADDITIONAL_PROPERTIES to ProblemText(R.string.problem_additional_properties),
        PlanRule.PATTERN to ProblemText(R.string.problem_pattern),
        PlanRule.MIN_LENGTH to ProblemText(R.string.problem_min_length),
        PlanRule.MAX_LENGTH to ProblemText(R.string.problem_max_length),
        PlanRule.MINIMUM to ProblemText(R.string.problem_minimum),
        PlanRule.MAXIMUM to ProblemText(R.string.problem_maximum),
        PlanRule.EXCLUSIVE_MINIMUM to ProblemText(R.string.problem_exclusive_minimum),
        PlanRule.ENUM to ProblemText(R.string.problem_enum),
        PlanRule.MIN_ITEMS to ProblemText(R.string.problem_min_items),
        PlanRule.MAX_ITEMS to ProblemText(R.string.problem_max_items),
        PlanRule.MIN_PROPERTIES to ProblemText(R.string.problem_min_properties),
        PlanRule.MAX_PROPERTIES to ProblemText(R.string.problem_max_properties),
        PlanRule.PROPERTY_NAMES to ProblemText(R.string.problem_property_names),
        PlanRule.ONE_OF to ProblemText(R.string.problem_one_of),
        PlanRule.V01 to ProblemText(R.string.problem_v01),
        PlanRule.V02 to ProblemText(R.string.problem_v02),
        PlanRule.V03 to ProblemText(R.string.problem_v03),
        PlanRule.V04 to ProblemText(R.string.problem_v04),
        PlanRule.V05 to ProblemText(R.string.problem_v05),
        PlanRule.V06 to ProblemText(R.string.problem_v06),
        PlanRule.V07 to ProblemText(R.string.problem_v07, PlanRules.MAX_ITEMS),
        PlanRule.V08 to ProblemText(R.string.problem_v08, PlanRules.MAX_BYTES / BYTES_PER_KILOBYTE),
        PlanRule.V09 to ProblemText(R.string.problem_v09),
        PlanRule.ENCODING to ProblemText(R.string.problem_encoding),
        PlanRule.JSON to ProblemText(R.string.problem_json),
        PlanRule.DEPTH to ProblemText(R.string.problem_depth, PlanRules.MAX_DEPTH),
        PlanRule.DUPLICATE_KEY to ProblemText(R.string.problem_duplicate_key),
        PlanRule.SCHEMA_VERSION to ProblemText(R.string.problem_schema_version, PlanRules.SUPPORTED_SCHEMA_VERSION),
        PlanRule.CHARACTERS to ProblemText(R.string.problem_characters),
        PlanRule.NUMBER to ProblemText(R.string.problem_number, PlanRules.MAX_NUMBER_LENGTH),
    )

private val UNKNOWN_PROBLEM = ProblemText(R.string.problem_unknown)

/**
 * The user-facing text for [rule], chosen by the rule alone (spec section 5): what the file says
 * never reaches the screen through here. A rule without a text of its own, or an id this app does
 * not know ([rule] null), gets the general text; a unit test fails when a [PlanRule] has none.
 */
fun problemText(rule: PlanRule?): ProblemText = rule?.let { PROBLEM_TEXTS[it] } ?: UNKNOWN_PROBLEM

/** The longest a JSON pointer is shown, in characters, before it is cut. */
const val MAX_SHOWN_PATH = 60

/**
 * [path], a JSON pointer from a refused file, made safe to show: a pointer is built from the file's
 * own property names, so it is cut to [MAX_SHOWN_PATH] characters (with "..." after a cut), and a
 * character that cannot be seen (a control or direction character, a separator, a lone surrogate,
 * or an unassigned code point) is written as `\u` and its code in hexadecimal instead of being
 * drawn. A pointer to a deeper place keeps its beginning, which is the more useful half.
 */
fun displayPath(path: String): String {
    val out = StringBuilder()
    var index = 0
    var cut = false
    while (index < path.length && !cut) {
        val code = Character.codePointAt(path, index)
        val piece = if (visible(code)) String(Character.toChars(code)) else escaped(code)
        if (out.length + piece.length > MAX_SHOWN_PATH) {
            cut = true
        } else {
            out.append(piece)
            index += Character.charCount(code)
        }
    }
    return if (cut) "$out..." else out.toString()
}

private const val HEX = 16
private const val MIN_HEX = 4

private fun escaped(code: Int): String = "\\u" + code.toString(HEX).padStart(MIN_HEX, '0')

/** Whether a reader can see [code] as itself. */
private fun visible(code: Int): Boolean =
    when (Character.getType(code).toByte()) {
        Character.CONTROL,
        Character.FORMAT,
        Character.SURROGATE,
        Character.UNASSIGNED,
        Character.PRIVATE_USE,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
        Character.SPACE_SEPARATOR,
        -> false

        else -> true
    }
