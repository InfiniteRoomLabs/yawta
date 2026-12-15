package com.infiniteroomlabs.yawta.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val BUFFER_BYTES = 8192

/**
 * Up to [limit] bytes of this stream, and never more: a stream that does not end is cut at the
 * limit, and the rest is not read. `InputStream.readNBytes` needs API 33.
 */
internal fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(BUFFER_BYTES)
    var read = 0
    while (read >= 0 && out.size() < limit) {
        read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read > 0) out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
