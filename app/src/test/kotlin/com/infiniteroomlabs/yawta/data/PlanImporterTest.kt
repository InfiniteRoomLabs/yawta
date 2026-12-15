package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanRule
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.rawNumber
import com.infiniteroomlabs.yawta.domain.plan.str
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** The import check (spec F-14): a bounded read, the Phase 4 parser, and no outcome that throws. */
class PlanImporterTest {
    private val sample = PlanFixtures.sampleBytes

    private fun check(bytes: ByteArray): ImportCheck = PlanImporter.check { ByteArrayInputStream(bytes) }

    private fun refused(check: ImportCheck): ImportCheck.Refused = check as ImportCheck.Refused

    @Test
    fun happy_the_sample_plan_is_accepted_and_its_bytes_are_kept() {
        val accepted = check(sample) as ImportCheck.Accepted

        assertEquals("sample-week", accepted.candidate.plan.id)
        assertEquals(sample.size, accepted.candidate.size)
        assertArrayEquals(sample, accepted.candidate.bytes())
    }

    @Test
    fun happy_a_plan_with_a_byte_order_mark_is_accepted_as_it_is() {
        val withMark = PlanFixtures.BOM + sample

        val accepted = check(withMark) as ImportCheck.Accepted

        assertArrayEquals(withMark, accepted.candidate.bytes())
    }

    @Test
    fun sad_a_plan_that_breaks_a_rule_is_refused_with_its_errors() {
        val bytes = PlanFixtures.bytesOf(PlanFixtures.sample().edit("/week/monday", str("nope")))

        val errors = refused(check(bytes)).errors

        assertEquals(listOf("/week/monday" to "V-01"), errors.map { it.path to it.rule })
        assertEquals(PlanRule.V01, errors.first().known)
    }

    @Test
    fun sad_text_that_is_not_json_is_refused() {
        assertEquals(PlanRules.JSON, refused(check("not json".encodeToByteArray())).errors.first().rule)
    }

    @Test
    fun sad_an_empty_file_is_refused_not_unreadable() {
        assertEquals(PlanRules.JSON, refused(check(ByteArray(0))).errors.first().rule)
    }

    @Test
    fun sad_a_source_with_nothing_to_read_is_unreadable() {
        val result = PlanImporter.check { null }

        assertEquals(ImportCheck.Unreadable(UnreadableReason.NO_ACCESS), result)
    }

    @Test
    fun sad_a_source_that_cannot_be_opened_is_unreadable_whatever_it_throws() {
        val failures =
            listOf<Throwable>(
                FileNotFoundException("planted"),
                SecurityException("planted: no grant"),
                IllegalArgumentException("planted: unknown URI"),
                UnsupportedOperationException("planted"),
                IOException("planted"),
            )
        for (failure in failures) {
            assertEquals(ImportCheck.Unreadable(UnreadableReason.NO_ACCESS), PlanImporter.check { throw failure })
        }
    }

    @Test
    fun sad_a_stream_that_fails_while_it_is_read_is_unreadable_and_is_closed() {
        val stream = FailingStream()

        val result = PlanImporter.check { stream }

        assertEquals(ImportCheck.Unreadable(UnreadableReason.READ_FAILED), result)
        assertTrue("the stream is closed", stream.closed)
    }

    @Test
    fun edge_a_plan_of_exactly_the_size_limit_is_accepted_and_one_byte_more_is_refused() {
        val atLimit = sample + ByteArray(PlanRules.MAX_BYTES - sample.size) { ' '.code.toByte() }
        val over = atLimit + byteArrayOf(' '.code.toByte())

        assertTrue(check(atLimit) is ImportCheck.Accepted)
        assertEquals(listOf("" to "V-08"), refused(check(over)).errors.map { it.path to it.rule })
    }

    @Test
    fun raging_a_stream_that_never_ends_is_cut_after_one_byte_more_than_a_plan_may_have() {
        val endless = EndlessStream()

        val result = PlanImporter.check { endless }

        assertEquals("V-08", refused(result).errors.first().rule)
        assertEquals((PlanRules.MAX_BYTES + 1).toLong(), endless.served)
        assertTrue("the stream is closed", endless.closed)
    }

    @Test
    fun raging_a_stream_that_gives_one_byte_at_a_time_is_read_to_the_same_limit() {
        val slow = EndlessStream(chunk = 1)

        val result = PlanImporter.check { slow }

        assertEquals("V-08", refused(result).errors.first().rule)
        assertEquals((PlanRules.MAX_BYTES + 1).toLong(), slow.served)
    }

    @Test
    fun raging_a_parser_that_throws_is_a_refusal_not_a_crash() {
        for (failure in listOf<() -> Nothing>(
            { throw IllegalStateException("planted") },
            { throw StackOverflowError("planted") },
        )) {
            val result = PlanImporter.check({ ByteArrayInputStream(sample) }) { failure() }

            assertEquals(PlanRules.JSON, refused(result).errors.single().rule)
        }
    }

    @Test
    fun raging_a_parser_that_reports_no_reason_for_an_invalid_file_is_a_refusal_with_one() {
        // The import flow shows the first reason; an empty list once meant a crash on the main thread.
        val result = PlanImporter.check({ ByteArrayInputStream(sample) }) { PlanParseResult.Invalid(emptyList()) }

        assertEquals(PlanRules.JSON, refused(result).errors.single().rule)
    }

    @Test
    fun sad_a_refusal_without_a_reason_cannot_be_made() {
        val failure = runCatching { ImportCheck.Refused(emptyList()) }.exceptionOrNull()

        assertTrue("got $failure", failure is IllegalArgumentException)
    }

    @Test
    fun raging_a_parser_that_runs_out_of_memory_is_not_swallowed() {
        val error =
            runCatching { PlanImporter.check({ ByteArrayInputStream(sample) }) { throw OutOfMemoryError("planted") } }
                .exceptionOrNull()

        assertTrue("got $error", error is OutOfMemoryError)
    }

    @Test
    fun raging_a_schema_version_text_of_two_hundred_thousand_characters_is_refused_by_that_rule_alone() {
        val long = "9".repeat(SCHEMA_VERSION_LENGTH)
        val bytes = PlanFixtures.bytesOf(PlanFixtures.sample().edit("/schemaVersion", str(long)))

        val errors = timed { refused(check(bytes)).errors }

        assertEquals(listOf("/schemaVersion" to PlanRules.SCHEMA_VERSION), errors.map { it.path to it.rule })
        assertTrue("a message quotes at most a short excerpt", errors.all { it.message.length < MAX_MESSAGE })
    }

    @Test
    fun raging_a_property_named_with_a_hundred_thousand_characters_used_twice_is_a_duplicate() {
        val name = "k".repeat(NAME_LENGTH)
        val bytes = "{\"$name\":1,\"$name\":2}".encodeToByteArray()

        val errors = timed { refused(check(bytes)).errors }

        assertEquals(PlanRules.DUPLICATE_KEY, errors.first().rule)
        assertTrue("a message quotes at most a short excerpt", errors.all { it.message.length < MAX_MESSAGE })
    }

    @Test
    fun raging_the_long_number_plan_of_phase_four_is_refused_at_import() {
        // "1." followed by as many zeros as fit under the size limit: valid by JSON Schema, and
        // 154 seconds per start on the managed device before the `number` rule.
        val zeros = PlanRules.MAX_BYTES - sample.size - NUMBER_SLACK
        val text =
            PlanFixtures
                .sample()
                .edit("/defaultRestSeconds", rawNumber("1." + "0".repeat(zeros)))
                .toString()
        val bytes = text.encodeToByteArray()
        assertTrue("fits the size limit", bytes.size <= PlanRules.MAX_BYTES)

        val errors = timed { refused(check(bytes)).errors }

        assertEquals(listOf("/defaultRestSeconds" to PlanRules.NUMBER), errors.map { it.path to it.rule })
    }

    @Test
    fun corner_a_refused_file_never_becomes_a_candidate_even_when_most_of_it_is_valid() {
        val almost = PlanFixtures.sample().edit("/blocks/walk-day/items/0/id", str("goblet-squat")).toString()

        val result = check(almost.encodeToByteArray())

        assertEquals("V-03", refused(result).errors.first().rule)
    }

    /** Runs [block] and fails when it takes more than a few seconds on the development machine. */
    private fun <T> timed(block: () -> T): T {
        val start = System.nanoTime()
        val result = block()
        val seconds = (System.nanoTime() - start) / NANOS_PER_SECOND
        assertTrue("took $seconds s", seconds < MAX_SECONDS)
        return result
    }

    /** A stream that fails on the first read. */
    private class FailingStream : InputStream() {
        var closed = false

        override fun read(): Int = throw IOException("planted")

        override fun close() {
            closed = true
        }
    }

    /** A stream of spaces that never ends and counts what it served. */
    private class EndlessStream(
        private val chunk: Int = Int.MAX_VALUE,
    ) : InputStream() {
        var served = 0L
        var closed = false

        override fun read(): Int {
            served++
            return ' '.code
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val count = minOf(length, chunk)
            buffer.fill(' '.code.toByte(), offset, offset + count)
            served += count
            return count
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        const val SCHEMA_VERSION_LENGTH = 200_000
        const val NAME_LENGTH = 100_000
        const val MAX_MESSAGE = 300
        const val NUMBER_SLACK = 64
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val MAX_SECONDS = 5
    }
}
