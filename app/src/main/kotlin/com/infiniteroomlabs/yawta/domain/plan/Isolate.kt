package com.infiniteroomlabs.yawta.domain.plan

/**
 * [text] from the plan wrapped in a first-strong isolate (U+2068 ... U+2069), for placing it in
 * one of the app's own sentences: a direction control in the plan text, such as a right-to-left
 * override, then cannot reorder the app's words and punctuation around it (spec section 8).
 *
 * The isolate holds whatever the text says. A pop directional isolate in the text that closes no
 * isolate the text opened is dropped, since it would close this isolate early and let a later
 * override reorder the app's own words; an isolate the text opens and never closes is closed
 * before the end.
 *
 * It lives in `domain.plan`, not in `ui`, because the timer's notifications (`alerts`) place a
 * plan's timer label in the app's own sentences too, and `alerts` does not depend on `ui`.
 */
fun isolate(text: String): String {
    val out = StringBuilder(text.length + 2).append(Char(FIRST_STRONG_ISOLATE))
    var open = 0
    for (c in text) {
        when (c.code) {
            LEFT_TO_RIGHT_ISOLATE, RIGHT_TO_LEFT_ISOLATE, FIRST_STRONG_ISOLATE -> {
                open++
                out.append(c)
            }

            POP_DIRECTIONAL_ISOLATE -> {
                if (open > 0) {
                    open--
                    out.append(c)
                }
            }

            else -> {
                out.append(c)
            }
        }
    }
    repeat(open) { out.append(Char(POP_DIRECTIONAL_ISOLATE)) }
    return out.append(Char(POP_DIRECTIONAL_ISOLATE)).toString()
}

// Code points, not string literals: Lint's BidiSpoofing check reads a string literal that opens
// an isolate without closing it as hidden text, even when it is written as an escape, and ktlint
// rewrites an escape of a direction control into the raw character (CLAUDE.md Gotchas).
private const val LEFT_TO_RIGHT_ISOLATE = 0x2066
private const val RIGHT_TO_LEFT_ISOLATE = 0x2067
private const val FIRST_STRONG_ISOLATE = 0x2068
private const val POP_DIRECTIONAL_ISOLATE = 0x2069
