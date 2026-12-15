package com.infiniteroomlabs.yawta.data

/**
 * [block], or null when it fails in a way the parser is not known to fail: an unchecked exception
 * or a stack overflow from reading or parsing a plan file leaves the process sound, so it counts as
 * a refusal (spec section 6). Any other error (out of memory, a linkage error) is not caught.
 */
internal inline fun <T : Any> orNullWhenItFails(block: () -> T?): T? =
    try {
        block()
    } catch (ignored: RuntimeException) {
        null
    } catch (ignored: StackOverflowError) {
        null
    }
