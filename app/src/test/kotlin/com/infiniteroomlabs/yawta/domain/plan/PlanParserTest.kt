package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.found
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.minimal
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.parse
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.planOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.sample
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Valid plan files and the limits they may reach (spec section 5, Appendix B "happy", "edge", "corner"). */
class PlanParserTest {
    private val plan = planOf(PlanParser.parse(PlanFixtures.sampleBytes))

    @Test
    fun happy_the_sample_plan_parses_and_validates() {
        assertEquals("sample-week", plan.id)
        assertEquals("Sample Week", plan.name)
        assertEquals("Synthetic sample plan", plan.tagline)
        assertEquals(listOf("strength", "walk", "rest"), plan.dayTypes.keys.toList())
        val blockIds = listOf("strength-circuit", "cooldown-walk", "walk-day", "daily-mobility")
        assertEquals(blockIds, plan.blocks.keys.toList())
        assertEquals(9, plan.itemCount)
        assertEquals(60, plan.defaultRestSeconds)
        assertEquals(30, plan.reminderLeadMinutes)
        val choices = listOf(SetsChoice(2, "2 (first week)"), SetsChoice(3, "3"))
        assertEquals(SetsOption("Sets per exercise", choices, 3), plan.setsOption)
        assertEquals(
            listOf("strength", "walk", "strength", "walk", "strength", "rest", "rest"),
            Weekday.entries.map { plan.week.getValue(it) },
        )
        assertEquals(Session(ClockTime(18, 0), ClockTime(18, 45)), plan.dayTypes.getValue("strength").session)
        assertNull(plan.dayTypes.getValue("rest").session)
        assertEquals(5, plan.notes.size)
    }

    @Test
    fun happy_items_carry_every_field_the_file_gives() {
        val row = plan.blocks.getValue("strength-circuit").items[2]
        val walk = plan.blocks.getValue("cooldown-walk").items[0]
        val plank = plan.blocks.getValue("daily-mobility").items[0]

        assertEquals(ItemKind.SETS, row.kind)
        assertEquals(45, row.restSeconds)
        assertEquals("10 reps per side", row.dose)
        assertEquals(TrackField("weight", "Weight", "lbs per hand", 15.0, 5.0, carry = true), row.track.single())
        assertEquals(ItemKind.CHECK, walk.kind)
        assertNull(walk.restSeconds)
        assertEquals(listOf(2.5, 0.0, null), walk.track.map { it.start })
        assertEquals(listOf(true, true, false), walk.track.map { it.carry })
        assertEquals(listOf(ItemTimer(20, "Plank hold")), plank.timers)
        assertTrue(plan.blocks.getValue("strength-circuit").showSetsOption)
        assertFalse(plan.blocks.getValue("walk-day").showSetsOption)
        assertNull(plan.blocks.getValue("cooldown-walk").meta)
    }

    @Test
    fun happy_every_note_block_type_parses_in_order() {
        val notes = plan.notes
        val titles = listOf("Rules", "Leave these out", "When you miss a session", "Timing", "Later, from week 5")

        assertEquals(titles, notes.map { it.title })
        val rules = notes[0].blocks
        val numbered = rules[0] as NoteBlock.Numbered
        assertEquals(ListEntry("Breathe out on the hard part", "of each rep."), numbered.entries[2])
        assertEquals(NoteBlock.Footnote("Repeat this same week for 8 weeks. Only the weights change."), rules[1])
        val bulleted = notes[1].blocks[0] as NoteBlock.Bulleted
        assertEquals(ListEntry(null, "Training through sharp pain."), bulleted.entries[1])
        val missed = notes[2].blocks
        assertEquals(NoteBlock.Subheading("Reasons that count"), missed[0])
        val anything = "Anything else means you go, even if you only do half the session."
        assertEquals(NoteBlock.Paragraph(null, anything), missed[2])
        assertEquals(NoteBlock.Paragraph("On any day:", "do the daily mobility block. That still counts."), missed[4])
        val timing = notes[3].blocks[0] as NoteBlock.Definitions
        assertEquals(Definition("Backup", "7:00 AM, before the day gets busy."), timing.entries[1])
    }

    @Test
    fun happy_day_resolution_follows_the_week_and_the_plan_order() {
        val monday = plan.dayTypeOn(Weekday.MONDAY)
        val items = listOf("goblet-squat", "incline-push-up", "one-arm-row", "glute-bridge", "walk-10")

        assertEquals("Lift", monday.label)
        val titles = listOf("Strength circuit", "Walk after strength", "Daily mobility")
        assertEquals(titles, plan.blocksOf(monday).map { it.title })
        assertEquals(items + listOf("plank", "cat-cow", "hip-flexor-stretch"), plan.itemsOf(monday).map { it.id })
        assertEquals(emptyList<Item>(), plan.itemsOf(plan.dayTypeOn(Weekday.SUNDAY)))
    }

    @Test
    fun happy_a_plan_with_only_the_required_properties_is_valid() {
        val minimal = planOf(parse(minimal()))

        assertNull(minimal.tagline)
        assertNull(minimal.summary)
        assertNull(minimal.setsOption)
        assertNull(minimal.defaultRestSeconds)
        assertNull(minimal.reminderLeadMinutes)
        assertEquals(emptyList<NoteSection>(), minimal.notes)
        assertEquals(1, minimal.itemCount)
    }

    @Test
    fun happy_clock_times_compare_by_minute_of_day() {
        assertTrue(ClockTime(9, 5) < ClockTime(10, 0))
        assertEquals(18 * 60 + 45, ClockTime(18, 45).minuteOfDay)
    }

    @Test
    fun edge_a_leading_byte_order_mark_is_stripped() {
        assertEquals("sample-week", planOf(PlanParser.parse(BOM + PlanFixtures.sampleBytes)).id)
    }

    @Test
    fun edge_a_second_byte_order_mark_is_not_stripped() {
        assertEquals(listOf("" to PlanRules.JSON), found(BOM + BOM + PlanFixtures.sampleBytes))
    }

    @Test
    fun edge_a_file_of_exactly_the_size_limit_is_read_and_one_byte_more_is_refused() {
        val json = PlanFixtures.sampleBytes
        val atLimit = json + ByteArray(PlanRules.MAX_BYTES - json.size) { ' '.code.toByte() }
        val overLimit = atLimit + ' '.code.toByte()
        val markAtLimit = BOM + atLimit.copyOf(PlanRules.MAX_BYTES - BOM.size)

        assertEquals(PlanRules.MAX_BYTES, atLimit.size)
        assertEquals("sample-week", planOf(PlanParser.parse(atLimit)).id)
        assertEquals("sample-week", planOf(PlanParser.parse(markAtLimit)).id)
        assertEquals(listOf("" to "V-08"), found(overLimit))
    }

    @Test
    fun edge_two_hundred_items_are_allowed_and_one_more_is_refused() {
        assertEquals(PlanRules.MAX_ITEMS, planOf(parse(withItems(PlanRules.MAX_ITEMS))).itemCount)
        assertEquals(listOf("/blocks" to "V-07"), found(withItems(PlanRules.MAX_ITEMS + 1)))
    }

    @Test
    fun edge_a_single_sets_choice_of_one_is_valid() {
        val one =
            buildJsonObject {
                put("value", 1)
                put("label", "1")
            }
        val single = sample().edit("/setsOption/choices", JsonArray(listOf(one))).edit("/setsOption/default", num(1))

        assertEquals(listOf(1), planOf(parse(single)).setsOption?.choices?.map { it.value })
    }

    @Test
    fun edge_one_day_type_on_all_seven_days_is_valid() {
        val minimal = planOf(parse(minimal()))

        assertEquals(setOf("day"), minimal.week.values.toSet())
        assertEquals(Weekday.entries.toSet(), minimal.week.keys)
    }

    @Test
    fun edge_a_day_with_a_session_and_no_blocks_is_valid() {
        val restSession = planOf(parse(sample().edit("/dayTypes/rest/session", session("00:00"))))

        assertEquals(Session(ClockTime(0, 0), null), restSession.dayTypes.getValue("rest").session)
        assertEquals(emptyList<String>(), restSession.dayTypes.getValue("rest").blockIds)
    }

    @Test
    fun edge_the_limits_of_each_range_are_inside_it() {
        val walk = "/blocks/walk-day/items/0"
        val atLimits =
            sample()
                .edit("/defaultRestSeconds", num(0))
                .edit("/reminderLeadMinutes", num(60))
                .edit("/blocks/strength-circuit/items/2/restSeconds", num(600))
                .edit("/blocks/daily-mobility/items/0/timers/0/seconds", num(3600))
                .edit("$walk/track/0/start", num(100_000))
                .edit("$walk/track/0/step", num(1000))
                .edit("$walk/track/1/step", num(0.01))
                .edit("/dayTypes/walk/session", session("23:58", "23:59"))
        val limits = planOf(parse(atLimits))

        assertEquals(0, limits.defaultRestSeconds)
        assertEquals(60, limits.reminderLeadMinutes)
        assertEquals(
            100_000.0,
            limits.blocks
                .getValue("walk-day")
                .items[0]
                .track[0]
                .start,
        )
        assertEquals(Session(ClockTime(23, 58), ClockTime(23, 59)), limits.dayTypes.getValue("walk").session)
    }

    @Test
    fun edge_a_whole_number_written_with_a_fraction_or_an_exponent_is_an_integer() {
        val written =
            sample()
                .edit("/defaultRestSeconds", rawNumber("60.0"))
                .edit("/reminderLeadMinutes", rawNumber("3e1"))
                .edit("/blocks/strength-circuit/items/2/restSeconds", rawNumber("0.0"))
                .edit("/schemaVersion", rawNumber("1.0"))
        val whole = planOf(parse(written))

        assertEquals(60, whole.defaultRestSeconds)
        assertEquals(30, whole.reminderLeadMinutes)
        assertEquals(
            0,
            whole.blocks
                .getValue("strength-circuit")
                .items[2]
                .restSeconds,
        )
    }

    @Test
    fun edge_text_length_counts_characters_not_utf16_units() {
        val smile = String(Character.toChars(0x1F600))
        val eighty = smile.repeat(80)

        assertEquals(eighty, planOf(parse(sample().edit("/name", str(eighty)))).name)
        assertEquals(listOf("/name" to "maxLength"), found(sample().edit("/name", str(eighty + smile))))
    }

    @Test
    fun edge_text_in_other_scripts_and_direction_marks_is_kept_as_written() {
        // Right-to-left text and a right-to-left override are plan content, shown as written.
        val hebrew = String(intArrayOf(0x05D0, 0x05D1, 0x05D2), 0, 3)
        val override = Char(0x202E).toString() + "abc"
        val written = planOf(parse(sample().edit("/name", str(hebrew)).edit("/tagline", str(override))))

        assertEquals(hebrew, written.name)
        assertEquals(override, written.tagline)
    }

    @Test
    fun edge_a_pointer_escapes_tilde_and_slash_in_a_key() {
        val rest = (sample().getValue("dayTypes") as JsonObject).getValue("rest")

        assertEquals(listOf("/dayTypes/a~1b~0c" to "propertyNames"), found(sample().edit("/dayTypes/a~1b~0c", rest)))
    }

    @Test
    fun edge_a_block_no_day_lists_is_still_validated_and_kept() {
        val spare = planOf(parse(sample().edit("/blocks/spare", PlanFixtures.block(listOf(item("spare-item"))))))
        val repeated = sample().edit("/blocks/spare", PlanFixtures.block(listOf(item("plank"))))

        assertTrue("spare" in spare.blocks)
        assertEquals(listOf("/blocks/spare/items/0/id" to "V-03"), found(repeated))
    }

    @Test
    fun corner_errors_from_several_places_are_all_reported_in_file_order() {
        val broken =
            sample()
                .edit("/week/monday", null)
                .edit("/week/tuesday", str("nope"))
                .edit("/name", str(""))
                .edit("/blocks/walk-day/items/0/kind", str("reps"))
                .edit("/notes/0/title", num(1))

        assertEquals(
            listOf(
                "/name" to "minLength",
                "/week" to "required",
                "/week/tuesday" to "V-01",
                "/blocks/walk-day/items/0/kind" to "enum",
                "/notes/0/title" to "type",
            ),
            found(broken),
        )
    }

    @Test
    fun corner_at_most_twenty_errors_are_reported() {
        val broken = (1..30).fold<Int, JsonElement>(sample()) { json, n -> json.edit("/extra$n", num(n)) }
        val errors = found(broken)

        assertEquals(PlanRules.MAX_ERRORS, errors.size)
        assertEquals("/extra1" to "additionalProperties", errors.first())
        assertTrue(errors.all { it.second == "additionalProperties" })
    }

    @Test
    fun corner_a_byte_order_mark_with_an_invalid_plan_reports_the_plan_errors() {
        val bytes = BOM + sample().edit("/id", str("Bad Id")).toString().encodeToByteArray()

        assertEquals(listOf("/id" to "pattern"), found(bytes))
    }

    @Test
    fun corner_a_refused_sets_choice_does_not_also_make_the_default_an_error() {
        // The default may be the very choice that was refused, so it is only checked against a
        // complete list; with the list complete again, the same default is a V-04 error.
        val refused = sample().edit("/setsOption/choices/0/value", num(0)).edit("/setsOption/default", num(4))
        val complete = sample().edit("/setsOption/default", num(4))

        assertEquals(listOf("/setsOption/choices/0/value" to "minimum"), found(refused))
        assertEquals(listOf("/setsOption/default" to "V-04"), found(complete))
    }

    /** The minimal plan with [count] check items spread over blocks of at most 50. */
    private fun withItems(count: Int): JsonElement {
        val blocks =
            (0 until count).chunked(SchemaLimits.MAX_ITEMS_PER_BLOCK).withIndex().associate { (index, ids) ->
                "block-$index" to PlanFixtures.block(ids.map { item("item-$it") })
            }
        return minimal()
            .edit("/blocks", JsonObject(blocks))
            .edit("/dayTypes/day/blocks", JsonArray(blocks.keys.map { str(it) }))
    }

    private fun session(
        start: String,
        end: String? = null,
    ): JsonObject =
        buildJsonObject {
            put("start", start)
            if (end != null) put("end", end)
        }

    private companion object {
        // The byte order mark in UTF-8.
        val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}
