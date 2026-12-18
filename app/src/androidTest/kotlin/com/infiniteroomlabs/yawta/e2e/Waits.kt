package com.infiniteroomlabs.yawta.e2e

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * `waitUntil` that says what it waited for. Compose's own timeout reads only "Condition still not
 * satisfied after N ms", so a red run names no text (Phase 9.2 QA, finding 7); this one throws an
 * `AssertionError` that names [what], with the Compose exception as its cause.
 */
fun ComposeTestRule.waitUntilNamed(
    what: String,
    timeoutMillis: Long,
    condition: () -> Boolean,
) {
    try {
        waitUntil(timeoutMillis, condition)
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("waited $timeoutMillis ms for $what", e)
    }
}
