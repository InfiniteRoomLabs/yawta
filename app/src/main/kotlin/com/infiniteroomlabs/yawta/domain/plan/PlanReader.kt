package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.DAY_LABEL
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.LEAD_MINUTES
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_BLOCKS_PER_DAY
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_DAY_TYPES
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_REST_SECONDS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_SETS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_SETS_CHOICES
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.SHORT_TEXT
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.TEXT
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

/**
 * Reads a whole plan out of a JSON tree: the top level, `week`, `setsOption`,
 * and `dayTypes` here, `blocks` and `notes` through [BlockReader] and
 * [NoteReader]. Checks V-01, V-02, V-04, V-05, and V-06 on the way.
 */
internal class PlanReader(
    private val sink: ErrorSink,
) {
    private val values = JsonValues(sink)
    private val numbers = JsonNumbers(sink)

    /** The plan, or null when anything was reported. */
    fun read(root: JsonElement): Plan? {
        val obj = values.obj(root, Pointer.ROOT) ?: return null
        return if (versionSupported(obj)) plan(obj)?.takeIf { sink.isEmpty } else null
    }

    /**
     * A `schemaVersion` other than 1 means a format this app does not know, so nothing else in the
     * file is checked; a missing one is an ordinary `required` error. The version is read like
     * every other number, so text that is not a JSON number (`01`, `+1`, `1.`) is not version 1.
     */
    private fun versionSupported(obj: JsonObject): Boolean {
        val version = obj["schemaVersion"]
        val number = version?.let { JsonNumbers.numberOf(it) }
        val supported = version == null || number?.compareTo(BigDecimal.ONE) == 0
        if (!supported) {
            val supportedVersion = PlanRules.SUPPORTED_SCHEMA_VERSION
            sink.report(
                Pointer.ROOT.child("schemaVersion"),
                PlanRule.SCHEMA_VERSION,
                "this app reads plan files of schemaVersion $supportedVersion only; " +
                    "this file says ${excerpt(version.toString())}",
            )
        }
        return supported
    }

    private fun plan(obj: JsonObject): Plan? {
        val root = Pointer.ROOT
        values.members(obj, root, required = REQUIRED, optional = OPTIONAL)
        val id = values.slug(obj["id"], root.child("id"))
        val name = values.string(obj["name"], root.child("name"), 1, SHORT_TEXT)
        val tagline = values.string(obj["tagline"], root.child("tagline"), 1, TEXT)
        val summary = values.freeText(obj["summary"], root.child("summary"))
        val setsOption = obj["setsOption"]?.let { setsOption(it, root.child("setsOption")) }
        val defaultRest =
            numbers.integer(obj["defaultRestSeconds"], root.child("defaultRestSeconds"), 0, MAX_REST_SECONDS)
        val lead = numbers.integerIn(obj["reminderLeadMinutes"], root.child("reminderLeadMinutes"), LEAD_MINUTES)
        val week = week(obj["week"], (obj["dayTypes"] as? JsonObject)?.keys)
        val dayTypes = dayTypes(obj["dayTypes"], (obj["blocks"] as? JsonObject)?.keys)
        val blocks = BlockReader(sink, values, numbers).blocks(obj["blocks"], root.child("blocks"))
        val notes = obj["notes"]?.let { NoteReader(sink, values).notes(it, root.child("notes")) }.orEmpty()
        val hasSetsItem = blocks.orEmpty().values.any { block -> block.items.any { it.kind == ItemKind.SETS } }
        if (hasSetsItem && "setsOption" !in obj) {
            sink.report(root, PlanRule.V04, "an item has kind sets, so the plan needs a setsOption")
        }
        return if (id != null && name != null) {
            if (week != null && dayTypes != null && blocks != null) {
                Plan(id, name, tagline, summary, setsOption, defaultRest, lead, week, dayTypes, blocks, notes)
            } else {
                null
            }
        } else {
            null
        }
    }

    /** `week` maps each weekday to a day type; V-01 is checked against [dayTypeKeys] when `dayTypes` is an object. */
    private fun week(
        element: JsonElement?,
        dayTypeKeys: Set<String>?,
    ): Map<Weekday, String>? {
        val at = Pointer.ROOT.child("week")
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = Weekday.entries.map { it.key })
        val week =
            Weekday.entries
                .mapNotNull { day -> values.slug(obj[day.key], at.child(day.key))?.let { day to it } }
                .toMap()
        week.forEach { (day, key) ->
            if (dayTypeKeys != null && key !in dayTypeKeys) {
                val message = "names the day type '$key', which dayTypes does not define"
                sink.report(at.child(day.key), PlanRule.V01, message)
            }
        }
        return week.takeIf { it.size == Weekday.entries.size }
    }

    private fun setsOption(
        element: JsonElement,
        at: Pointer,
    ): SetsOption? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("label", "choices", "default"))
        val label = values.string(obj["label"], at.child("label"), 1, SHORT_TEXT)
        val choicesAt = at.child("choices")
        val array = values.array(obj["choices"], choicesAt, 1, MAX_SETS_CHOICES)
        val choices =
            array?.mapIndexedNotNull { index, choice ->
                val choiceAt = choicesAt.child(index)
                values.obj(choice, choiceAt)?.let { choiceObj ->
                    values.members(choiceObj, choiceAt, required = listOf("value", "label"))
                    val value = numbers.integer(choiceObj["value"], choiceAt.child("value"), 1, MAX_SETS)
                    val choiceLabel = values.string(choiceObj["label"], choiceAt.child("label"), 1, SHORT_TEXT)
                    if (value != null && choiceLabel != null) Triple(index, value, choiceLabel) else null
                }
            }
        choices?.zipWithNext()?.forEach { (previous, next) ->
            if (next.second <= previous.second) {
                val message = "values must be unique and ascending"
                sink.report(choicesAt.child(next.first).child("value"), PlanRule.V04, message)
            }
        }
        val default = numbers.integer(obj["default"], at.child("default"), 1, MAX_SETS)
        // Only against a complete, non-empty list: a choice that was refused may be the default.
        val complete = choices?.takeIf { it.isNotEmpty() && it.size == array.size }
        if (default != null && complete != null && complete.none { it.second == default }) {
            sink.report(at.child("default"), PlanRule.V04, "the default must be the value of one of the choices")
        }
        return if (label != null && choices != null && default != null) {
            SetsOption(label, choices.map { SetsChoice(it.second, it.third) }, default)
        } else {
            null
        }
    }

    /** `dayTypes`; V-02 is checked against [blockKeys] when `blocks` is an object. */
    private fun dayTypes(
        element: JsonElement?,
        blockKeys: Set<String>?,
    ): Map<String, DayType>? {
        val at = Pointer.ROOT.child("dayTypes")
        val obj = values.obj(element, at) ?: return null
        if (obj.isEmpty()) sink.report(at, PlanRule.MIN_PROPERTIES, "needs at least one day type")
        if (obj.size > MAX_DAY_TYPES) {
            sink.report(at, PlanRule.MAX_PROPERTIES, "allows at most $MAX_DAY_TYPES day types, has ${obj.size}")
        }
        return obj.entries
            .mapNotNull { (key, value) ->
                val named = values.propertyName(key, at)
                dayType(key, value, at.child(key), blockKeys)?.takeIf { named }
            }.associateBy { it.key }
    }

    private fun dayType(
        key: String,
        element: JsonElement,
        at: Pointer,
        blockKeys: Set<String>?,
    ): DayType? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("label", "summary", "blocks"), optional = listOf("session"))
        val label = values.string(obj["label"], at.child("label"), 1, DAY_LABEL)
        val summary = values.freeText(obj["summary"], at.child("summary"))
        val blockIds = blockIds(obj["blocks"], at.child("blocks"), blockKeys)
        val session = obj["session"]?.let { session(it, at.child("session")) }
        return if (label != null && summary != null && blockIds != null) {
            DayType(key, label, summary, blockIds, session)
        } else {
            null
        }
    }

    /** A day type's `blocks`: each listed once (V-06) and, when `blocks` is an object, defined there (V-02). */
    private fun blockIds(
        element: JsonElement?,
        at: Pointer,
        blockKeys: Set<String>?,
    ): List<String>? {
        val seen = HashSet<String>()
        return values.array(element, at, 0, MAX_BLOCKS_PER_DAY)?.mapIndexedNotNull { index, id ->
            values.slug(id, at.child(index))?.also {
                when {
                    !seen.add(it) -> {
                        sink.report(at.child(index), PlanRule.V06, "the block '$it' is listed twice")
                    }

                    blockKeys != null && it !in blockKeys -> {
                        sink.report(at.child(index), PlanRule.V02, "no block '$it'")
                    }
                }
            }
        }
    }

    private fun session(
        element: JsonElement,
        at: Pointer,
    ): Session? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("start"), optional = listOf("end"))
        val start = values.time(obj["start"], at.child("start"))
        val end = values.time(obj["end"], at.child("end"))
        if (start != null && end != null && end <= start) {
            sink.report(at.child("end"), PlanRule.V05, "the session must end after it starts")
        }
        return start?.let { Session(it, end) }
    }

    private companion object {
        val REQUIRED = listOf("schemaVersion", "id", "name", "week", "dayTypes", "blocks")
        val OPTIONAL = listOf("tagline", "summary", "setsOption", "defaultRestSeconds", "reminderLeadMinutes", "notes")
    }
}
