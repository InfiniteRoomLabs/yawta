package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_BLOCKS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_ITEMS_PER_BLOCK
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_REST_SECONDS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_TIMERS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_TIMER_SECONDS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_TRACK_FIELDS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_TRACK_START
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_TRACK_STEP
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.SHORT_TEXT
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.TEXT
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.UNIT
import kotlinx.serialization.json.JsonElement
import java.math.BigDecimal.ZERO

/**
 * Reads the plan's `blocks` object, and checks V-03 (item ids unique), V-07
 * (item count), and V-09 (track keys unique).
 */
internal class BlockReader(
    private val sink: ErrorSink,
    private val values: JsonValues,
    private val numbers: JsonNumbers,
) {
    // V-03: where each item id was first seen.
    private val itemIds = HashMap<String, Pointer>()
    private var itemCount = 0

    /** The blocks by id, or null when `blocks` is not an object. */
    fun blocks(
        element: JsonElement?,
        at: Pointer,
    ): Map<String, Block>? {
        val obj = values.obj(element, at) ?: return null
        if (obj.size > MAX_BLOCKS) {
            sink.report(at, "maxProperties", "allows at most $MAX_BLOCKS blocks, has ${obj.size}")
        }
        val blocks =
            obj.entries.mapNotNull { (id, value) ->
                val named = values.propertyName(id, at)
                block(id, value, at.child(id))?.takeIf { named }
            }
        if (itemCount > PlanRules.MAX_ITEMS) {
            sink.report(at, "V-07", "a plan holds at most ${PlanRules.MAX_ITEMS} items, this one has $itemCount")
        }
        return blocks.associateBy { it.id }
    }

    private fun block(
        id: String,
        element: JsonElement,
        at: Pointer,
    ): Block? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("title", "items"), optional = listOf("meta", "showSetsOption"))
        val title = values.string(obj["title"], at.child("title"), 1, SHORT_TEXT)
        val meta = obj["meta"]?.let { values.string(it, at.child("meta"), 1, TEXT) }
        val showSetsOption = obj["showSetsOption"]?.let { values.boolean(it, at.child("showSetsOption")) }
        val itemsAt = at.child("items")
        val items =
            values.array(obj["items"], itemsAt, 1, MAX_ITEMS_PER_BLOCK)?.let { array ->
                itemCount += array.size
                array.mapIndexedNotNull { index, item -> item(item, itemsAt.child(index)) }
            }
        return if (title != null && items != null) Block(id, title, meta, showSetsOption ?: false, items) else null
    }

    private fun item(
        element: JsonElement,
        at: Pointer,
    ): Item? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("id", "name", "kind"), optional = ITEM_OPTIONAL)
        val id = values.slug(obj["id"], at.child("id"))?.also { unique(it, at.child("id")) }
        val name = values.string(obj["name"], at.child("name"), 1, SHORT_TEXT)
        val kind = values.stringIn(obj["kind"], at.child("kind"), KINDS.keys.toList())?.let { KINDS.getValue(it) }
        val item =
            Item(
                id = id.orEmpty(),
                name = name.orEmpty(),
                dose = obj["dose"]?.let { values.string(it, at.child("dose"), 1, SHORT_TEXT) },
                cue = obj["cue"]?.let { values.string(it, at.child("cue"), 1, TEXT) },
                kind = kind ?: ItemKind.CHECK,
                restSeconds =
                    obj["restSeconds"]?.let { numbers.integer(it, at.child("restSeconds"), 0, MAX_REST_SECONDS) },
                timers = obj["timers"]?.let { timers(it, at.child("timers")) }.orEmpty(),
                track = obj["track"]?.let { track(it, at.child("track")) }.orEmpty(),
            )
        return item.takeIf { id != null && name != null && kind != null }
    }

    /** V-03: reports an item id seen before. */
    private fun unique(
        id: String,
        at: Pointer,
    ) {
        val first = itemIds.putIfAbsent(id, at)
        if (first != null) sink.report(at, "V-03", "the item id '$id' is already used at $first")
    }

    private fun timers(
        element: JsonElement,
        at: Pointer,
    ): List<ItemTimer> =
        values.array(element, at, 0, MAX_TIMERS).orEmpty().mapIndexedNotNull { index, timer ->
            val timerAt = at.child(index)
            values.obj(timer, timerAt)?.let { obj ->
                values.members(obj, timerAt, required = listOf("seconds", "label"))
                val seconds = numbers.integer(obj["seconds"], timerAt.child("seconds"), 1, MAX_TIMER_SECONDS)
                val label = values.string(obj["label"], timerAt.child("label"), 1, SHORT_TEXT)
                if (seconds != null && label != null) ItemTimer(seconds, label) else null
            }
        }

    private fun track(
        element: JsonElement,
        at: Pointer,
    ): List<TrackField> {
        val keys = HashSet<String>()
        return values.array(element, at, 0, MAX_TRACK_FIELDS).orEmpty().mapIndexedNotNull { index, field ->
            trackField(field, at.child(index))?.also { field ->
                if (!keys.add(field.key)) {
                    val message = "the tracked field key '${field.key}' is already used in this item"
                    sink.report(at.child(index).child("key"), "V-09", message)
                }
            }
        }
    }

    private fun trackField(
        element: JsonElement,
        at: Pointer,
    ): TrackField? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("key", "label"), optional = listOf("unit", "start", "step", "carry"))
        val key = values.slug(obj["key"], at.child("key"))
        val label = values.string(obj["label"], at.child("label"), 1, SHORT_TEXT)
        val field =
            TrackField(
                key = key.orEmpty(),
                label = label.orEmpty(),
                unit = obj["unit"]?.let { values.string(it, at.child("unit"), 1, UNIT) },
                start = obj["start"]?.let { numbers.number(it, at.child("start"), ZERO, false, MAX_TRACK_START) },
                step = obj["step"]?.let { numbers.number(it, at.child("step"), ZERO, true, MAX_TRACK_STEP) },
                carry = obj["carry"]?.let { values.boolean(it, at.child("carry")) } ?: true,
            )
        return field.takeIf { key != null && label != null }
    }

    private companion object {
        val ITEM_OPTIONAL = listOf("dose", "cue", "restSeconds", "timers", "track")
        val KINDS = linkedMapOf("sets" to ItemKind.SETS, "check" to ItemKind.CHECK)
    }
}
