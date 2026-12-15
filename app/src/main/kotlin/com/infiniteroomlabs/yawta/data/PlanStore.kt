package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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
 * The plan store (spec section 6): `files/plan/active.json` holds the imported plan's text exactly
 * as validated, and its absence means the bundled sample is active.
 *
 * **Read path.** A file that cannot be read or does not validate is moved to `active.json.bad`,
 * replacing an earlier one, and the sample is returned with [ActivePlan.recovered] set; the next
 * read finds no `active.json` and returns the sample without it, so the message shows once. A
 * stored file on which reading or parsing fails in any other way (an unchecked exception, or a
 * stack overflow) is treated the same, so no file can make every start fail (spec section 6).
 *
 * **Write path.** [replace] writes the bytes of a [PlanCandidate] to a temporary file in the same
 * directory and renames it over `active.json` in one atomic move, so a failed or interrupted write
 * leaves the old plan as it was, and a reader sees the old file or the new one, never a mixture.
 * [restoreSample] removes `active.json`. Neither touches any other store: progress stays (F-14).
 * Both bump [revision] when they change the active plan.
 *
 * Reads and writes of one instance are serialized, so a read cannot set aside a file that a write
 * has just put in place. Two instances over one directory share only the file system, where each
 * write is still one atomic rename.
 *
 * @param filesDir the app's private files directory.
 * @param parseActive parses the active file's bytes; tests plant one that fails.
 * @param commit moves the written temporary file over `active.json`; tests plant one that fails.
 * @param sample reads the bundled sample plan's bytes.
 */
class PlanStore(
    filesDir: File,
    private val parseActive: (ByteArray) -> PlanParseResult = PlanParser::parse,
    private val commit: (from: File, to: File) -> Unit = ::moveAtomically,
    private val sample: () -> ByteArray,
) {
    private val directory = File(filesDir, DIRECTORY)
    private val lock = Any()
    private val mutableRevision = MutableStateFlow(0)

    /** Where the active imported plan lives. */
    val activeFile: File = File(directory, ACTIVE)

    /** Where an unreadable or invalid plan is kept for inspection. */
    val badFile: File = File(directory, BAD)

    /**
     * A number that grows each time this instance changes the active plan ([replace],
     * [restoreSample]); whoever shows the plan reads it again when the number changes.
     */
    val revision: StateFlow<Int> = mutableRevision.asStateFlow()

    private val samplePlan: Plan by lazy {
        when (val result = PlanParser.parse(sample())) {
            is PlanParseResult.Valid -> result.plan

            // The bundled sample is part of the app and a unit test keeps it valid.
            is PlanParseResult.Invalid -> error("the bundled sample plan is invalid: ${result.errors}")
        }
    }

    /** Reads the active plan; call it off the main thread. */
    fun read(): ActivePlan =
        synchronized(lock) {
            val result = if (activeFile.exists()) parseStored() else null
            when {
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
     * Makes [candidate] the active plan; call it off the main thread. The bytes are written to a
     * temporary file next to `active.json`, flushed to storage, and moved over it atomically.
     * When anything fails the temporary file is removed and the old plan stays.
     *
     * @throws IOException when the plan could not be written; the old plan is untouched.
     */
    fun replace(candidate: PlanCandidate) {
        synchronized(lock) {
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw IOException("the plan directory cannot be created")
            }
            val temporary = File.createTempFile(TEMPORARY_PREFIX, TEMPORARY_SUFFIX, directory)
            var committed = false
            try {
                FileOutputStream(temporary).use { out ->
                    out.write(candidate.bytes())
                    out.fd.sync()
                }
                commit(temporary, activeFile)
                committed = true
            } finally {
                // Whatever went wrong, the temporary file does not stay and the old plan does.
                if (!committed) temporary.delete()
            }
            sweepStaleTemporaries()
            mutableRevision.update { it + 1 }
        }
    }

    /**
     * Removes temporary files that an interrupted write left behind. A file younger than
     * [STALE_AFTER_MS] may belong to a write of another instance that is still running.
     */
    private fun sweepStaleTemporaries() {
        val limit = System.currentTimeMillis() - STALE_AFTER_MS
        directory
            .listFiles { file -> file.name.startsWith(TEMPORARY_PREFIX) && file.name.endsWith(TEMPORARY_SUFFIX) }
            .orEmpty()
            .filter { it.lastModified() < limit }
            .forEach { it.delete() }
    }

    /**
     * Makes the bundled sample the active plan again by removing `active.json`; call it off the
     * main thread. Nothing else is removed: `active.json.bad` and every other store stay.
     *
     * @throws IOException when the file exists and cannot be removed; the plan stays as it was.
     */
    fun restoreSample() {
        synchronized(lock) {
            Files.deleteIfExists(activeFile.toPath())
            mutableRevision.update { it + 1 }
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
            activeFile.inputStream().use { it.readAtMost(PlanRules.MAX_BYTES + 1) }
        } catch (ignored: IOException) {
            null
        }

    /** Moves the active file to [badFile], replacing an earlier one, in one atomic move. */
    private fun setAside() {
        try {
            Files.move(activeFile.toPath(), badFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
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
        const val TEMPORARY_PREFIX = "active-"
        const val TEMPORARY_SUFFIX = ".json.tmp"
        const val STALE_AFTER_MS = 10 * 60 * 1000L
    }
}

/** The move that makes a written plan the active one: atomic, replacing what is there. */
private fun moveAtomically(
    from: File,
    to: File,
) {
    Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
}
