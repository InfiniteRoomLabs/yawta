package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanError
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import java.io.IOException
import java.io.InputStream

/**
 * A plan file that passed the parser, ready to become the active plan. It holds the bytes exactly
 * as they were validated; [PlanStore.replace] writes those bytes and nothing else, so what is
 * stored is what was checked (spec section 6). Only [PlanImporter] makes one.
 *
 * @property plan the plan the bytes hold.
 */
class PlanCandidate internal constructor(
    val plan: Plan,
    bytes: ByteArray,
) {
    private val content: ByteArray = bytes.copyOf()

    init {
        require(content.size <= PlanRules.MAX_BYTES) { "a plan file is at most ${PlanRules.MAX_BYTES} bytes" }
    }

    /** The number of bytes. */
    val size: Int get() = content.size

    /** The validated bytes, copied. */
    internal fun bytes(): ByteArray = content.copyOf()
}

/** Why a source gave no bytes to check. */
enum class UnreadableReason {
    /** The source could not be opened: not found, not allowed, or nothing to read. */
    NO_ACCESS,

    /** Opening worked and reading failed. */
    READ_FAILED,
}

/** The outcome of [PlanImporter.check]. */
sealed interface ImportCheck {
    /**
     * The file is a valid plan.
     *
     * @property candidate the plan and the bytes that were validated.
     */
    data class Accepted(
        val candidate: PlanCandidate,
    ) : ImportCheck

    /**
     * The file was refused.
     *
     * @property errors one to [PlanRules.MAX_ERRORS] reasons; their `message` quotes the file and
     *   is never shown (spec section 5).
     */
    data class Refused(
        val errors: List<PlanError>,
    ) : ImportCheck

    /**
     * No bytes could be read.
     *
     * @property reason what failed.
     */
    data class Unreadable(
        val reason: UnreadableReason,
    ) : ImportCheck
}

/**
 * Reads and checks a candidate plan file (spec F-14): at most one byte more than a plan may have is
 * read, so a larger or endless source is refused by V-08 without being read whole. It blocks, so
 * call it off the main thread. It never throws: a source that cannot be opened or read, and a
 * parser that fails in an unforeseen way, are outcomes. The file's name and type are never looked
 * at; only its content decides.
 */
object PlanImporter {
    /**
     * Opens the source through [open], reads it, and parses it. [open] returns null when the
     * source has nothing to read.
     */
    fun check(open: () -> InputStream?): ImportCheck = check(open, PlanParser::parse)

    /** [check] with the [parser] given; tests plant one that fails. */
    internal fun check(
        open: () -> InputStream?,
        parser: (ByteArray) -> PlanParseResult,
    ): ImportCheck =
        when (val read = readBytes(open)) {
            is Read.Failed -> ImportCheck.Unreadable(read.reason)
            is Read.Bytes -> parse(read.bytes, parser)
        }

    /** What reading the source gave. */
    private sealed interface Read {
        class Bytes(
            val bytes: ByteArray,
        ) : Read

        class Failed(
            val reason: UnreadableReason,
        ) : Read
    }

    private fun readBytes(open: () -> InputStream?): Read {
        // A content resolver reports a source it cannot give as null, a FileNotFoundException, a
        // SecurityException (no grant), or an IllegalArgumentException; a stream can fail anywhere.
        val stream =
            try {
                open()
            } catch (ignored: IOException) {
                null
            } catch (ignored: RuntimeException) {
                null
            }
        return if (stream == null) {
            Read.Failed(UnreadableReason.NO_ACCESS)
        } else {
            try {
                Read.Bytes(stream.use { it.readAtMost(PlanRules.MAX_BYTES + 1) })
            } catch (ignored: IOException) {
                Read.Failed(UnreadableReason.READ_FAILED)
            } catch (ignored: RuntimeException) {
                Read.Failed(UnreadableReason.READ_FAILED)
            }
        }
    }

    /**
     * The parser reports every flaw of a file as an error and is not known to throw; as in the
     * plan store, an unchecked exception or a stack overflow from it is a refusal too.
     */
    private fun parse(
        bytes: ByteArray,
        parser: (ByteArray) -> PlanParseResult,
    ): ImportCheck {
        val result =
            try {
                parser(bytes)
            } catch (ignored: RuntimeException) {
                null
            } catch (ignored: StackOverflowError) {
                null
            }
        return when (result) {
            is PlanParseResult.Valid -> ImportCheck.Accepted(PlanCandidate(result.plan, bytes))
            is PlanParseResult.Invalid -> ImportCheck.Refused(result.errors)
            null -> ImportCheck.Refused(listOf(PlanError("", PlanRules.JSON, "the file could not be checked")))
        }
    }
}
