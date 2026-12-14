package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The plan the app shows, and where it came from.
 *
 * @property plan the plan.
 * @property isSample whether it is the bundled sample plan.
 * @property recovered whether an unreadable or invalid imported plan was set aside on this read,
 *   so the sample is shown instead; the user is told once (spec section 6).
 */
data class ActivePlan(
    val plan: Plan,
    val isSample: Boolean,
    val recovered: Boolean,
)

/**
 * The plan store, read path (spec section 6): `files/plan/active.json` holds the imported plan's
 * text exactly as validated, and its absence means the bundled sample is active. Import, the
 * write path, arrives in Phase 5.
 *
 * A file that cannot be read or does not validate is moved to `active.json.bad`, replacing an
 * earlier one, and the sample is returned with [ActivePlan.recovered] set; the next read finds no
 * `active.json` and returns the sample without it, so the message shows once. A stored file on
 * which reading or parsing fails in any other way (an unchecked exception, or a stack overflow)
 * is treated the same, so no file can make every start fail (spec section 6).
 *
 * @param filesDir the app's private files directory.
 * @param parseActive parses the active file's bytes; tests plant one that fails.
 * @param sample reads the bundled sample plan's bytes.
 */
class PlanStore(
    filesDir: File,
    private val parseActive: (ByteArray) -> PlanParseResult = PlanParser::parse,
    private val sample: () -> ByteArray,
) {
    private val directory = File(filesDir, DIRECTORY)

    /** Where the active imported plan lives. */
    val activeFile: File = File(directory, ACTIVE)

    /** Where an unreadable or invalid plan is kept for inspection. */
    val badFile: File = File(directory, BAD)

    private val samplePlan: Plan by lazy {
        when (val result = PlanParser.parse(sample())) {
            is PlanParseResult.Valid -> result.plan

            // The bundled sample is part of the app and a unit test keeps it valid.
            is PlanParseResult.Invalid -> error("the bundled sample plan is invalid: ${result.errors}")
        }
    }

    /** Reads the active plan; call it off the main thread. */
    fun read(): ActivePlan {
        val result = if (activeFile.exists()) parseStored() else null
        return when {
            result is PlanParseResult.Valid -> {
                ActivePlan(result.plan, isSample = false, recovered = false)
            }

            activeFile.exists() -> {
                setAside()
                ActivePlan(samplePlan, isSample = true, recovered = true)
            }

            else -> {
                ActivePlan(samplePlan, isSample = true, recovered = false)
            }
        }
    }

    /**
     * The active file read and parsed, or null when that fails in any way. The parser reports every
     * flaw of a file as an error and is not known to throw; this is the trust boundary's belt for
     * a failure nobody planted a test for. An unchecked exception or a stack overflow leaves the
     * process sound, so the file is set aside like an invalid one; any other error (out of memory,
     * a linkage error) is not caught.
     */
    private fun parseStored(): PlanParseResult? =
        try {
            readActive()?.let(parseActive)
        } catch (ignored: RuntimeException) {
            null
        } catch (ignored: StackOverflowError) {
            null
        }

    /**
     * The active file's bytes, at most one more than a plan may have (enough for the parser to
     * report V-08 without reading a larger file whole), or null when it cannot be read.
     */
    private fun readActive(): ByteArray? =
        try {
            activeFile.inputStream().use { readAtMost(it, PlanRules.MAX_BYTES + 1) }
        } catch (ignored: IOException) {
            null
        }

    /** Up to [limit] bytes of [input]; `InputStream.readNBytes` needs API 33. */
    private fun readAtMost(
        input: InputStream,
        limit: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var read = 0
        while (read >= 0 && out.size() < limit) {
            read = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read > 0) out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** Moves the active file to [badFile], replacing an earlier one. */
    private fun setAside() {
        try {
            Files.move(activeFile.toPath(), badFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (ignored: IOException) {
            // For example a directory named active.json that cannot replace a .bad directory:
            // the sample is still shown, and since the file is still there, the message shows
            // again on the next start instead of the app failing.
        }
    }

    private companion object {
        const val DIRECTORY = "plan"
        const val ACTIVE = "active.json"
        const val BAD = "active.json.bad"
        const val BUFFER_BYTES = 8192
    }
}
