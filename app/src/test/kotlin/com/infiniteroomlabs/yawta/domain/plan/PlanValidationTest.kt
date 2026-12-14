package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.errorsOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.found
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.parse
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.sample
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Invalid plan files (spec section 5, Appendix B "sad"): each case changes one
 * thing in the sample plan and expects exactly one error, with its JSON
 * pointer and its rule id.
 */
class PlanValidationTest {
    private data class Case(
        val name: String,
        val input: JsonElement,
        val path: String,
        val rule: String,
    )

    /** Sets [path] in the sample to [value] (removes it when null) and expects [rule] at [path]. */
    private fun at(
        rule: String,
        path: String,
        value: JsonElement?,
    ) = Case("$rule at $path = $value", sample().edit(path, value), path, rule)

    /** Applies [edits] to the sample and expects [rule] at [path]. */
    private fun on(
        rule: String,
        path: String,
        vararg edits: Pair<String, JsonElement?>,
    ): Case {
        var input: JsonElement = sample()
        for ((where, value) in edits) input = input.edit(where, value)
        return Case("$rule at $path after ${edits.toList()}", input, path, rule)
    }

    /** Runs every case and fails once, listing every case that did not report exactly its one error. */
    private fun assertEachReportsOnly(vararg cases: Case) {
        val failures =
            cases.mapNotNull { case ->
                val errors = found(case.input)
                if (errors == listOf(case.path to case.rule)) null else "${case.name}: got $errors"
            }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun sad_each_semantic_rule_reports_its_rule_id_and_pointer() =
        assertEachReportsOnly(
            at("V-01", "/week/monday", str("nope")),
            at("V-02", "/dayTypes/strength/blocks/0", str("nope")),
            at("V-03", "/blocks/cooldown-walk/items/0/id", str("goblet-squat")),
            on("V-04", "", "/setsOption" to null),
            on("V-04", "$CHOICES/1/value", "$CHOICES/0/value" to num(4)),
            on("V-04", "$CHOICES/1/value", "$CHOICES/0/value" to num(3)),
            at("V-04", "/setsOption/default", num(5)),
            at("V-05", "$SESSION/end", str("17:59")),
            at("V-05", "$SESSION/end", str("18:00")),
            at("V-06", "/dayTypes/walk/blocks/1", str("walk-day")),
            at("V-09", "/blocks/cooldown-walk/items/0/track/1/key", str("speed")),
        )

    @Test
    fun sad_a_missing_required_property_is_reported_on_its_parent() =
        assertEachReportsOnly(
            on("required", "/week", "/week/monday" to null),
            on("required", "", "/schemaVersion" to null),
            on("required", "", "/id" to null),
            on("required", "/dayTypes/rest", "/dayTypes/rest/label" to null),
            on("required", SESSION, "$SESSION/start" to null),
            on("required", "/blocks/walk-day", "/blocks/walk-day/title" to null),
            on("required", WALK_ITEM, "$WALK_ITEM/kind" to null),
            on("required", "$PLANK/timers/0", "$PLANK/timers/0/label" to null),
            on("required", SPEED, "$SPEED/label" to null),
            on("required", "$CHOICES/0", "$CHOICES/0/label" to null),
            on("required", "/notes/0", "/notes/0/title" to null),
            on("required", "/notes/0/blocks/1", "/notes/0/blocks/1/type" to null),
            on("required", "/notes/1/blocks/0/entries/0", "/notes/1/blocks/0/entries/0/text" to null),
            on("required", "$DEFINITIONS/0", "$DEFINITIONS/0/term" to null),
            on("required", "/notes/2/blocks/0", "/notes/2/blocks/0/text" to null),
            on("required", "/notes/2/blocks/2", "/notes/2/blocks/2/text" to null),
            on("required", "$DEFINITIONS/1", "$DEFINITIONS/1/text" to null),
        )

    @Test
    fun sad_an_unknown_property_is_refused_at_every_level() {
        val places =
            listOf(
                "",
                "/week",
                "/setsOption",
                "$CHOICES/0",
                "/dayTypes/walk",
                SESSION,
                "/blocks/walk-day",
                WALK_ITEM,
                "$PLANK/timers/0",
                SPEED,
                "/notes/0",
                "/notes/0/blocks/0",
                "/notes/0/blocks/0/entries/0",
                "/notes/0/blocks/1",
                "/notes/2/blocks/0",
                "/notes/2/blocks/2",
                "/notes/3/blocks/0",
                "$DEFINITIONS/0",
            )
        assertEachReportsOnly(*places.map { at("additionalProperties", "$it/extra", str("x")) }.toTypedArray())
    }

    @Test
    fun sad_a_value_of_the_wrong_type_is_a_type_error() =
        assertEachReportsOnly(
            at("type", "/name", num(5)),
            at("type", "/id", JsonNull),
            at("type", "/week", JsonArray(emptyList())),
            at("type", "/setsOption", str("3")),
            at("type", "$CHOICES/0", num(2)),
            at("type", "/dayTypes", str("x")),
            at("type", "/dayTypes/rest", JsonArray(emptyList())),
            at("type", SESSION, JsonPrimitive(true)),
            at("type", "$SESSION/start", num(1800)),
            at("type", "/blocks", JsonArray(emptyList())),
            at("type", "/blocks/walk-day", str("x")),
            at("type", "/blocks/walk-day/items", JsonObject(emptyMap())),
            at("type", WALK_ITEM, JsonNull),
            at("type", "/blocks/strength-circuit/showSetsOption", str("yes")),
            at("type", "/blocks/strength-circuit/showSetsOption", JsonNull),
            at("type", "$WALK_ITEM/track/2/carry", num(1)),
            at("type", "$SPEED/start", str("3")),
            at("type", SPEED, str("x")),
            at("type", "$ROW/restSeconds", num(1.5)),
            at("type", "$ROW/restSeconds", JsonPrimitive(false)),
            at("type", "$PLANK/timers/0", num(20)),
            at("type", "/notes", JsonObject(emptyMap())),
            at("type", "/notes/0", str("x")),
            at("type", "/notes/0/blocks/0", num(1)),
            at("type", "/notes/0/blocks/0/type", num(1)),
            at("type", "/notes/1/blocks/0/entries/0", str("x")),
            at("type", "$DEFINITIONS/0", str("x")),
            at("type", "/reminderLeadMinutes", num(30.5)),
            at("type", "/dayTypes/walk/blocks/0", num(1)),
        )

    @Test
    fun sad_a_nested_value_of_the_wrong_type_is_a_type_error() =
        assertEachReportsOnly(
            at("type", "$PLANK/id", num(1)),
            at("type", "$PLANK/timers/0/seconds", str("20")),
            at("type", "$PLANK/timers", JsonObject(emptyMap())),
            at("type", "$WALK_ITEM/track", str("x")),
            at("type", "/blocks/walk-day/meta", num(3)),
            at("type", "/dayTypes/rest/blocks", str("x")),
            at("type", "$CHOICES/0/label", num(2)),
            at("type", CHOICES, JsonObject(emptyMap())),
            at("type", "/notes/0/blocks", str("x")),
            at("type", "/notes/0/blocks/0/entries/0/lead", num(1)),
            at("type", "/notes/0/blocks/0/entries", str("x")),
            at("type", DEFINITIONS, num(1)),
        )

    @Test
    fun sad_a_value_outside_its_enum_or_pattern_is_refused() =
        assertEachReportsOnly(
            at("enum", "$WALK_ITEM/kind", str("reps")),
            at("oneOf", "/notes/0/blocks/1/type", str("table")),
            at("enum", "/reminderLeadMinutes", num(20)),
            at("pattern", "/id", str("Sample")),
            at("pattern", "/id", str("-sample")),
            at("pattern", "/week/monday", str("a b")),
            at("pattern", "$SPEED/key", str("k".repeat(41))),
            at("pattern", "$SPEED/key", str("Speed")),
            at("pattern", "$SESSION/start", str("6:00")),
            at("pattern", "$SESSION/end", str("24:00")),
            at("pattern", "$SESSION/end", str("late")),
        )

    @Test
    fun sad_a_string_outside_its_length_is_refused() =
        assertEachReportsOnly(
            at("minLength", "/name", str("")),
            at("maxLength", "/name", str("n".repeat(81))),
            at("minLength", "/tagline", str("")),
            at("maxLength", "/summary", str("s".repeat(501))),
            at("maxLength", "/dayTypes/rest/label", str("l".repeat(13))),
            at("minLength", "/dayTypes/rest/summary", str("")),
            at("maxLength", "$SPEED/unit", str("u".repeat(25))),
            at("minLength", "$SPEED/unit", str("")),
            at("minLength", "$WALK_ITEM/cue", str("")),
            at("minLength", "$PLANK/name", str("")),
            at("maxLength", "$PLANK/dose", str("d".repeat(81))),
            at("minLength", "$PLANK/timers/0/label", str("")),
            at("maxLength", "/blocks/walk-day/title", str("t".repeat(81))),
            at("minLength", "/setsOption/label", str("")),
            at("minLength", "/notes/0/title", str("")),
            at("minLength", "/notes/2/blocks/4/lead", str("")),
            at("maxLength", "/notes/2/blocks/0/text", str("h".repeat(81))),
            at("maxLength", "/notes/0/blocks/1/text", str("f".repeat(501))),
            at("minLength", "$DEFINITIONS/1/term", str("")),
        )

    @Test
    fun sad_a_number_outside_its_range_is_refused() =
        assertEachReportsOnly(
            at("minimum", "/defaultRestSeconds", num(-1)),
            at("maximum", "/defaultRestSeconds", num(601)),
            at("minimum", "$PLANK/timers/0/seconds", num(0)),
            at("maximum", "$PLANK/timers/0/seconds", num(3601)),
            at("exclusiveMinimum", "$SPEED/step", num(0)),
            at("maximum", "$SPEED/step", num(1000.5)),
            at("minimum", "$SPEED/start", num(-0.5)),
            at("maximum", "$SPEED/start", num(100_001)),
            at("maximum", "$CHOICES/1/value", num(11)),
            at("minimum", "/setsOption/default", num(0)),
        )

    @Test
    fun sad_a_collection_outside_its_size_is_refused() =
        assertEachReportsOnly(
            at("minItems", "/blocks/walk-day/items", JsonArray(emptyList())),
            at("maxItems", "/blocks/walk-day/items", JsonArray((1..51).map { item("extra-$it") })),
            at(
                "maxItems",
                "$PLANK/timers",
                objects(4) {
                    put("seconds", it)
                    put("label", "Timer $it")
                },
            ),
            at(
                "maxItems",
                "$WALK_ITEM/track",
                objects(5) {
                    put("key", "k$it")
                    put("label", "Field $it")
                },
            ),
            at("minItems", CHOICES, JsonArray(emptyList())),
            at(
                "maxItems",
                CHOICES,
                objects(6) {
                    put("value", it)
                    put("label", "$it")
                },
            ),
            at(
                "maxItems",
                "/notes",
                objects(21) {
                    put("title", "N")
                    put("blocks", JsonArray(listOf(footnote())))
                },
            ),
            at("minItems", "/notes/0/blocks", JsonArray(emptyList())),
            at("maxItems", "/notes/0/blocks", JsonArray(List(51) { footnote() })),
            at("minItems", "/notes/1/blocks/0/entries", JsonArray(emptyList())),
            at("maxItems", "/notes/1/blocks/0/entries", objects(31) { put("text", "Entry $it.") }),
            at("minItems", DEFINITIONS, JsonArray(emptyList())),
        )

    @Test
    fun sad_a_map_outside_its_size_is_refused() {
        val dayType =
            buildJsonObject {
                put("label", "Extra")
                put("summary", "Extra.")
                put("blocks", JsonArray(emptyList()))
            }
        val thirteen = (1..13).map { "b$it" }
        val withBlocks = { ids: List<String> ->
            var json: JsonElement = sample()
            for (id in ids) json = json.edit("/blocks/$id", PlanFixtures.block(listOf(item("$id-item"))))
            json
        }
        assertEachReportsOnly(
            Case("41 blocks", withBlocks((1..41).map { "x$it" }), "/blocks", "maxProperties"),
            Case(
                "a day type with 13 blocks",
                withBlocks(thirteen).edit("/dayTypes/rest/blocks", JsonArray(thirteen.map { str(it) })),
                "/dayTypes/rest/blocks",
                "maxItems",
            ),
            // The sample's three day types and five more.
            Case(
                "eight day types",
                (1..5).fold<Int, JsonElement>(sample()) { json, n -> json.edit("/dayTypes/d$n", dayType) },
                "/dayTypes",
                "maxProperties",
            ),
        )
        // With no day types every weekday names an unknown one as well.
        val noDayTypes = errorsOf(parse(sample().edit("/dayTypes", JsonObject(emptyMap())))).map { it.rule }
        assertTrue("no day types: $noDayTypes", "minProperties" in noDayTypes && "V-01" in noDayTypes)
    }

    @Test
    fun sad_a_map_key_that_is_not_a_slug_is_a_property_names_error() =
        assertEachReportsOnly(
            at("propertyNames", "/dayTypes/Bad Key", dayTypeOf("walk")),
            at("propertyNames", "/blocks/-x", PlanFixtures.block(listOf(item("x-1")))),
        )

    @Test
    fun sad_another_schema_version_is_refused_alone_with_the_supported_version_named() {
        for (version in listOf(num(2), num(0), str("1"), JsonNull, num(1.5), JsonArray(emptyList()))) {
            val broken = sample().edit("/schemaVersion", version).edit("/name", num(5)).edit("/extra", str("x"))
            val errors = errorsOf(parse(broken))
            val expected = listOf("/schemaVersion" to PlanRules.SCHEMA_VERSION)
            assertEquals("schemaVersion $version: $errors", expected, errors.map { it.path to it.rule })
            val message = errors.single().message
            assertTrue("message names version 1: $message", "schemaVersion 1" in message)
        }
    }

    @Test
    fun sad_a_schema_version_that_is_not_a_json_number_is_refused() {
        // The JSON library keeps such unquoted text as written; none of it is a JSON number.
        for (literal in listOf("01", "+1", "1.", ".1e1", "001.000")) {
            assertEquals(literal, listOf("/schemaVersion" to PlanRules.SCHEMA_VERSION), found(withVersion(literal)))
        }
    }

    @Test
    fun edge_a_schema_version_written_as_another_json_number_equal_to_one_is_version_one() {
        for (literal in listOf("1", "1.0", "1e0", "10e-1")) {
            assertEquals(literal, emptyList<Pair<String, String>>(), found(withVersion(literal)))
        }
    }

    /** The sample plan's text with its `schemaVersion` written exactly as [literal]. */
    private fun withVersion(literal: String): String =
        sample().edit("/schemaVersion", str("VERSION")).toString().replace("\"VERSION\"", literal)

    @Test
    fun sad_an_empty_file_or_text_that_is_not_json_is_refused() {
        val cases =
            mapOf(
                "" to PlanRules.JSON,
                "   \n\t " to PlanRules.JSON,
                Char(0xFEFF).toString() to PlanRules.JSON,
                "{" to PlanRules.JSON,
                "{\"id\": }" to PlanRules.JSON,
                "{} trailing" to PlanRules.JSON,
                "{\"a\": 1,}" to PlanRules.JSON,
                "// a comment\n{}" to PlanRules.JSON,
                "[]" to "type",
                "\"plan\"" to "type",
                "42" to "type",
                "null" to "type",
            )
        for ((text, rule) in cases) {
            val errors = found(text)
            assertEquals("'$text': $errors", listOf("" to rule), errors)
        }
    }

    @Test
    fun sad_a_plan_with_a_sets_item_and_no_sets_option_breaks_v04() {
        val plan = PlanFixtures.minimal().edit("/blocks/main/items/0/kind", str("sets"))

        assertEquals(listOf("" to "V-04"), found(plan))
    }

    @Test
    fun sad_a_block_key_that_is_not_a_slug_is_reported_once() {
        // The day type that lists it is checked against the keys of the file, so V-02 does not
        // report the same block a second time.
        val walkDay = (sample().getValue("blocks") as JsonObject).getValue("walk-day")
        val plan =
            sample()
                .edit("/blocks/walk-day", null)
                .edit("/blocks/Walk Day", walkDay)
                .edit("/dayTypes/walk/blocks/0", str("Walk Day"))
        val errors = found(plan)

        assertEquals(listOf("/dayTypes/walk/blocks/0" to "pattern", "/blocks/Walk Day" to "propertyNames"), errors)
    }

    private fun dayTypeOf(key: String): JsonElement = (sample().getValue("dayTypes") as JsonObject).getValue(key)

    private fun footnote(): JsonObject =
        buildJsonObject {
            put("type", "footnote")
            put("text", "Note.")
        }

    /** An array of [count] objects, the n-th (from 1) built by [build]. */
    private fun objects(
        count: Int,
        build: kotlinx.serialization.json.JsonObjectBuilder.(Int) -> Unit,
    ): JsonArray = JsonArray((1..count).map { n -> buildJsonObject { build(n) } })

    private companion object {
        const val WALK_ITEM = "/blocks/walk-day/items/0"
        const val SPEED = "$WALK_ITEM/track/0"
        const val PLANK = "/blocks/daily-mobility/items/0"
        const val ROW = "/blocks/strength-circuit/items/2"
        const val SESSION = "/dayTypes/walk/session"
        const val CHOICES = "/setsOption/choices"
        const val DEFINITIONS = "/notes/3/blocks/0/entries"
    }
}
