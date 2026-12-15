package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.errorsOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.sample
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PlanRule] is the one form of the rule ids: every id the parser reports is in it, and each entry is reported. */
class PlanRuleTest {
    private val step = "/blocks/strength-circuit/items/0/track/0/step"
    private val choices = "/setsOption/choices"

    /** One invalid file for each rule, as bytes. */
    private val inputs: Map<PlanRule, () -> ByteArray> =
        mapOf(
            PlanRule.TYPE to { json(sample().edit("/name", num(1))) },
            PlanRule.REQUIRED to { json(sample().edit("/id", null)) },
            PlanRule.ADDITIONAL_PROPERTIES to { json(sample().edit("/extra", str("x"))) },
            PlanRule.PATTERN to { json(sample().edit("/id", str("Bad Id"))) },
            PlanRule.MIN_LENGTH to { json(sample().edit("/name", str(""))) },
            PlanRule.MAX_LENGTH to { json(sample().edit("/name", str("x".repeat(SchemaLimits.SHORT_TEXT + 1)))) },
            PlanRule.MINIMUM to { json(sample().edit("/defaultRestSeconds", num(-1))) },
            PlanRule.MAXIMUM to { json(sample().edit("/defaultRestSeconds", num(SchemaLimits.MAX_REST_SECONDS + 1))) },
            PlanRule.EXCLUSIVE_MINIMUM to { json(sample().edit(step, num(0))) },
            PlanRule.ENUM to { json(sample().edit("/blocks/strength-circuit/items/0/kind", str("other"))) },
            PlanRule.MIN_ITEMS to { json(sample().edit(choices, JsonArray(emptyList()))) },
            PlanRule.MAX_ITEMS to { json(sample().edit(choices, JsonArray(List(6) { num(it + 1) }))) },
            PlanRule.MIN_PROPERTIES to { json(sample().edit("/dayTypes", JsonObject(emptyMap()))) },
            PlanRule.MAX_PROPERTIES to { json(sample().edit("/dayTypes", manyDayTypes())) },
            PlanRule.PROPERTY_NAMES to
                { json(sample().edit("/blocks/Bad Name", PlanFixtures.block(listOf(item("x"))))) },
            PlanRule.ONE_OF to { json(sample().edit("/notes/0/blocks/0/type", str("table"))) },
            PlanRule.V01 to { json(sample().edit("/week/monday", str("nope"))) },
            PlanRule.V02 to { json(sample().edit("/dayTypes/walk/blocks/0", str("missing"))) },
            PlanRule.V03 to { json(sample().edit("/blocks/walk-day/items/0/id", str("goblet-squat"))) },
            PlanRule.V04 to { json(sample().edit("/setsOption", null)) },
            PlanRule.V05 to { json(sample().edit("/dayTypes/strength/session/end", str("17:00"))) },
            PlanRule.V06 to {
                json(sample().edit("/dayTypes/walk/blocks", JsonArray(List(2) { str("daily-mobility") })))
            },
            PlanRule.V07 to { json(crowded()) },
            PlanRule.V08 to { ByteArray(PlanRules.MAX_BYTES + 1) { ' '.code.toByte() } },
            PlanRule.V09 to { json(sample().edit("/blocks/strength-circuit/items/0/track/-", trackWeight())) },
            PlanRule.ENCODING to { byteArrayOf(0xFF.toByte(), 0xFE.toByte()) },
            PlanRule.JSON to { "not json".encodeToByteArray() },
            PlanRule.DEPTH to { ("[".repeat(PlanRules.MAX_DEPTH + 1)).encodeToByteArray() },
            PlanRule.DUPLICATE_KEY to { "{\"a\":1,\"a\":2}".encodeToByteArray() },
            PlanRule.SCHEMA_VERSION to { json(sample().edit("/schemaVersion", num(2))) },
            PlanRule.CHARACTERS to {
                json(
                    sample().edit("/name", str("MARK")),
                ).decodeToString().replace("MARK", "a\\u0000b").encodeToByteArray()
            },
            PlanRule.NUMBER to { json(sample().edit("/defaultRestSeconds", rawNumber("1".repeat(41)))) },
        )

    @Test
    fun happy_every_rule_has_an_input_that_reports_it() {
        assertEquals(PlanRule.entries.toSet(), inputs.keys)
        for ((rule, input) in inputs) {
            val rules = errorsOf(PlanParser.parse(input())).map { it.rule }

            assertTrue("$rule is not reported, got $rules", rule.id in rules)
        }
    }

    @Test
    fun happy_every_rule_the_parser_reports_is_known() {
        for ((rule, input) in inputs) {
            for (error in errorsOf(PlanParser.parse(input()))) {
                assertTrue("$rule: the id '${error.rule}' is in no entry of PlanRule", error.known != null)
                assertEquals(error.rule, error.known?.id)
            }
        }
    }

    @Test
    fun happy_rule_ids_are_unique_and_found_by_id() {
        assertEquals(
            PlanRule.entries.size,
            PlanRule.entries
                .map { it.id }
                .toSet()
                .size,
        )
        for (rule in PlanRule.entries) assertEquals(rule, PlanRule.of(rule.id))
    }

    @Test
    fun sad_an_unknown_id_is_no_rule() {
        assertNull(PlanRule.of("nope"))
        assertNull(PlanRule.of(""))
        assertNull(PlanError("", "nope", "").known)
    }

    private fun json(element: JsonElement): ByteArray = element.toString().encodeToByteArray()

    private fun item(id: String) = PlanFixtures.item(id)

    /** The first tracked field of the sample's first item, to be added a second time (V-09). */
    private fun trackWeight(): JsonElement =
        sample()
            .let { it["blocks"] as JsonObject }
            .let { it["strength-circuit"] as JsonObject }
            .let { it["items"] as JsonArray }
            .first()
            .let { (it as JsonObject)["track"] as JsonArray }
            .first()

    private fun manyDayTypes(): JsonElement {
        val one = (sample()["dayTypes"] as JsonObject).getValue("rest")
        return JsonObject((1..8).associate { "day-$it" to one })
    }

    private fun crowded(): JsonElement =
        (1..36).fold<Int, JsonElement>(sample()) { json, b ->
            json.edit("/blocks/hostile-$b", PlanFixtures.block((1..50).map { PlanFixtures.item("h$b-$it") }))
        }
}
