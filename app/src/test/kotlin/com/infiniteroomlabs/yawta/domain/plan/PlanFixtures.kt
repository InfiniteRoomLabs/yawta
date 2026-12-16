package com.infiniteroomlabs.yawta.domain.plan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File

/** Plan files for the parser tests, all derived from the synthetic sample plan. */
internal object PlanFixtures {
    /** The bytes of `docs/reference/sample.plan.json` (Gradle runs unit tests in the module directory). */
    val sampleBytes: ByteArray by lazy { File("../docs/reference/sample.plan.json").readBytes() }

    /** The sample plan, parsed once; a plan is immutable, so tests share it. */
    val samplePlan: Plan by lazy { planOf(PlanParser.parse(sampleBytes)) }

    /** The byte order mark in UTF-8. */
    val BOM: ByteArray = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    /** The sample plan as a JSON tree. */
    fun sample(): JsonObject = Json.parseToJsonElement(sampleBytes.decodeToString()).jsonObject

    /** The sample plan with another [id] and [name]. */
    fun renamed(
        id: String,
        name: String,
    ): JsonElement = sample().edit("/id", str(id)).edit("/name", str(name))

    /** [json] as the bytes of a plan file. */
    fun bytesOf(json: JsonElement): ByteArray = json.toString().encodeToByteArray()

    /** The smallest valid plan: only the required properties, one day type, one check item. */
    fun minimal(): JsonObject =
        buildJsonObject {
            put("schemaVersion", 1)
            put("id", "minimal")
            put("name", "Minimal")
            put("week", buildJsonObject { Weekday.entries.forEach { put(it.key, "day") } })
            put(
                "dayTypes",
                buildJsonObject {
                    put(
                        "day",
                        buildJsonObject {
                            put("label", "Day")
                            put("summary", "Every day.")
                            put("blocks", buildJsonArray { add(JsonPrimitive("main")) })
                        },
                    )
                },
            )
            put("blocks", buildJsonObject { put("main", block(listOf(item("one")))) })
        }

    /**
     * [minimal] with its one day type, on every weekday, holding a session at [start] (`HH:mm`; none
     * when null), and with [label], [summary], and the plan's reminder [lead] when they are given:
     * the plan the reminder tests start from.
     */
    fun everyDay(
        start: String?,
        label: String? = null,
        summary: String? = null,
        lead: Int? = null,
    ): JsonElement {
        var json: JsonElement = minimal()
        if (start != null) json = json.edit("/dayTypes/day/session", buildJsonObject { put("start", start) })
        if (label != null) json = json.edit("/dayTypes/day/label", str(label))
        if (summary != null) json = json.edit("/dayTypes/day/summary", str(summary))
        if (lead != null) json = json.edit("/reminderLeadMinutes", num(lead))
        return json
    }

    /** A block with [items]. */
    fun block(items: List<JsonElement>): JsonObject =
        buildJsonObject {
            put("title", "Main")
            put("items", JsonArray(items))
        }

    /** A check item with [id]. */
    fun item(
        id: String,
        kind: String = "check",
    ): JsonObject =
        buildJsonObject {
            put("id", id)
            put("name", "Item $id")
            put("kind", kind)
        }

    /** Parses [json] as a plan file. */
    fun parse(json: JsonElement): PlanParseResult = PlanParser.parse(json.toString().encodeToByteArray())

    /** Parses [text] as a plan file. */
    fun parse(text: String): PlanParseResult = PlanParser.parse(text.encodeToByteArray())

    /** The errors of [result], or an empty list when it is valid. */
    fun errorsOf(result: PlanParseResult): List<PlanError> = (result as? PlanParseResult.Invalid)?.errors.orEmpty()

    /** The plan of [result]; fails the test with the errors when it is invalid. */
    fun planOf(result: PlanParseResult): Plan =
        (result as? PlanParseResult.Valid)?.plan ?: throw AssertionError("expected a plan, got ${errorsOf(result)}")

    /** The path and rule of each error [json] gives, or nothing when it is a valid plan. */
    fun found(json: JsonElement): List<Pair<String, String>> = errorsOf(parse(json)).map { it.path to it.rule }

    /** The path and rule of each error [text] gives. */
    fun found(text: String): List<Pair<String, String>> = errorsOf(parse(text)).map { it.path to it.rule }

    /** The path and rule of each error [bytes] give. */
    fun found(bytes: ByteArray): List<Pair<String, String>> =
        errorsOf(PlanParser.parse(bytes)).map { it.path to it.rule }
}

/**
 * This tree with the value at the JSON pointer [path] replaced by [value], or removed when [value]
 * is null. A missing parent object is created; `-` appends to an array.
 */
internal fun JsonElement.edit(
    path: String,
    value: JsonElement?,
): JsonElement = editSegments(path.split('/').drop(1).map { it.replace("~1", "/").replace("~0", "~") }, value)

private fun JsonElement.editSegments(
    segments: List<String>,
    value: JsonElement?,
): JsonElement {
    val head = segments.first()
    val rest = segments.drop(1)
    return when (this) {
        is JsonArray -> {
            val list = toMutableList()
            val index = if (head == "-") list.size else head.toInt()
            when {
                rest.isNotEmpty() -> list[index] = list[index].editSegments(rest, value)
                value == null -> list.removeAt(index)
                index == list.size -> list.add(value)
                else -> list[index] = value
            }
            JsonArray(list)
        }

        else -> {
            val map = (this as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            when {
                rest.isNotEmpty() -> map[head] = (map[head] ?: JsonObject(emptyMap())).editSegments(rest, value)
                value == null -> map.remove(head)
                else -> map[head] = value
            }
            JsonObject(map)
        }
    }
}

/** A JSON string. */
internal fun str(value: String): JsonPrimitive = JsonPrimitive(value)

/** A JSON number. */
internal fun num(value: Number): JsonPrimitive = JsonPrimitive(value)

/** A JSON number written exactly as [literal], for numbers no Kotlin type can hold. */
internal fun rawNumber(literal: String): JsonElement = Json.parseToJsonElement(literal)

/** The item of this plan with [id], whichever block holds it. */
internal fun Plan.item(id: String): Item = blocks.values.flatMap { it.items }.single { it.id == id }
