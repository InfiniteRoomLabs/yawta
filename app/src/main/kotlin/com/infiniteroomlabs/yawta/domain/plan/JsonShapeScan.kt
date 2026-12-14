package com.infiniteroomlabs.yawta.domain.plan

/**
 * A pass over the raw JSON text before the JSON parser reads it. The parser
 * recurses once per level of nesting and keeps the last of two members with
 * the same name without saying so; this pass refuses both cases first:
 *
 * - nesting deeper than [PlanRules.MAX_DEPTH] (rule [PlanRules.DEPTH]); the
 *   pass stops at the first such level;
 * - a member name used twice in one object (rule [PlanRules.DUPLICATE_KEY]),
 *   compared after escapes are decoded, so `"a"` and `"a"` are the same.
 *
 * It checks nothing else: malformed text is left for the parser to report.
 */
internal class JsonShapeScan(
    private val text: String,
    private val sink: ErrorSink,
) {
    private class Frame(
        val isObject: Boolean,
    ) {
        val names = HashSet<String>()
        var name: String? = null
        var index = 0
    }

    private val frames = ArrayList<Frame>()
    private var position = 0

    /** Scans the whole text; returns whether it may go to the parser (nothing was reported). */
    fun scan(): Boolean {
        var tooDeep = false
        while (position < text.length && !tooDeep) {
            val c = text[position]
            position++
            when (c) {
                '"' -> onString(readString())
                '{', '[' -> tooDeep = !open(isObject = c == '{')
                '}', ']' -> frames.removeLastOrNull()
                ',' -> nextElement()
            }
        }
        return sink.isEmpty
    }

    /** A comma: in an array it starts the next element; in an object the next member's name says where it is. */
    private fun nextElement() {
        val frame = frames.lastOrNull()
        if (frame != null && !frame.isObject) frame.index++
    }

    /** Pushes a frame; reports and returns false when that is one level too deep. */
    private fun open(isObject: Boolean): Boolean {
        val ok = frames.size < PlanRules.MAX_DEPTH
        if (ok) {
            frames += Frame(isObject)
        } else {
            sink.report(here(), PlanRules.DEPTH, "nested deeper than ${PlanRules.MAX_DEPTH} levels")
        }
        return ok
    }

    /** A string just ended: when a colon follows, it names a member of the object it is in. */
    private fun onString(value: String) {
        val frame = frames.lastOrNull()
        if (frame != null && frame.isObject && nextSignificant() == ':') {
            frame.name = value
            if (!frame.names.add(value)) {
                val message = "the property '${excerpt(value)}' appears twice in one object"
                sink.report(here(), PlanRules.DUPLICATE_KEY, message)
            }
        }
    }

    /** The next character that is not JSON white space, without consuming it. */
    private fun nextSignificant(): Char? {
        var at = position
        while (at < text.length && text[at] in JSON_WHITESPACE) at++
        return text.getOrNull(at)
    }

    /** Reads a string body after its opening quote, decoding escapes; stops at the closing quote or the end. */
    private fun readString(): String {
        val out = StringBuilder()
        var closed = false
        while (position < text.length && !closed) {
            val c = text[position]
            position++
            when (c) {
                '"' -> closed = true
                '\\' -> out.append(readEscape())
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    /** Decodes the escape after a backslash; an unknown or short escape stands for itself. */
    private fun readEscape(): String {
        val c = text.getOrNull(position) ?: return ""
        position++
        val simple = SIMPLE_ESCAPES[c]
        return when {
            simple != null -> simple.toString()
            c == 'u' -> readUnicodeEscape()
            else -> c.toString()
        }
    }

    private fun readUnicodeEscape(): String {
        val hex = text.substring(position, minOf(position + UNICODE_ESCAPE_DIGITS, text.length))
        val code = hex.takeIf { it.length == UNICODE_ESCAPE_DIGITS }?.toIntOrNull(HEX_RADIX)
        if (code != null) position += UNICODE_ESCAPE_DIGITS
        return code?.toChar()?.toString() ?: "u"
    }

    /** The pointer to the current position: each open container and the member or element it is at. */
    private fun here(): Pointer =
        frames
            .dropLast(1)
            .fold(Pointer.ROOT) { at, frame ->
                if (frame.isObject) at.child(frame.name.orEmpty()) else at.child(frame.index)
            }.let { at ->
                val top = frames.lastOrNull()
                when {
                    top == null -> at
                    top.isObject -> top.name?.let { at.child(it) } ?: at
                    else -> at.child(top.index)
                }
            }

    private companion object {
        const val UNICODE_ESCAPE_DIGITS = 4
        const val HEX_RADIX = 16
        val JSON_WHITESPACE = setOf(' ', '\t', '\n', '\r')
        val SIMPLE_ESCAPES =
            mapOf(
                '"' to '"',
                '\\' to '\\',
                '/' to '/',
                'b' to '\b',
                'f' to '\u000C',
                'n' to '\n',
                'r' to '\r',
                't' to '\t',
            )
    }
}
