package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_NOTE_BLOCKS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_NOTE_ENTRIES
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.MAX_NOTE_SECTIONS
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.SHORT_TEXT
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits.TEXT
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Reads the plan's `notes` array: sections of typed blocks (the schema's `noteSection` and `noteBlock`). */
internal class NoteReader(
    private val sink: ErrorSink,
    private val values: JsonValues,
) {
    /** The note sections, in order; an invalid section is reported and left out. */
    fun notes(
        element: JsonElement,
        at: Pointer,
    ): List<NoteSection> =
        values.array(element, at, 0, MAX_NOTE_SECTIONS).orEmpty().mapIndexedNotNull { index, section ->
            section(section, at.child(index))
        }

    private fun section(
        element: JsonElement,
        at: Pointer,
    ): NoteSection? {
        val obj = values.obj(element, at) ?: return null
        values.members(obj, at, required = listOf("title", "blocks"))
        val title = values.string(obj["title"], at.child("title"), 1, SHORT_TEXT)
        val blocksAt = at.child("blocks")
        val blocks =
            values.array(obj["blocks"], blocksAt, 1, MAX_NOTE_BLOCKS)?.mapIndexedNotNull { index, block ->
                noteBlock(block, blocksAt.child(index))
            }
        return if (title != null && blocks != null) NoteSection(title, blocks) else null
    }

    /** One block; its `type` selects which of the schema's `oneOf` branches applies. */
    private fun noteBlock(
        element: JsonElement,
        at: Pointer,
    ): NoteBlock? {
        val obj = values.obj(element, at) ?: return null
        val type =
            if ("type" in obj) {
                values.stringIn(obj["type"], at.child("type"), TYPES, rule = PlanRule.ONE_OF)
            } else {
                sink.report(at, PlanRule.REQUIRED, "missing property 'type'")
                null
            }
        return when (type) {
            "subheading" -> textBlock(obj, at, SHORT_TEXT, multiline = false)?.let { NoteBlock.Subheading(it) }
            "footnote" -> textBlock(obj, at, TEXT, multiline = true)?.let { NoteBlock.Footnote(it) }
            "paragraph" -> paragraph(obj, at)
            "numbered" -> listEntries(obj, at)?.let { NoteBlock.Numbered(it) }
            "bulleted" -> listEntries(obj, at)?.let { NoteBlock.Bulleted(it) }
            "definitions" -> definitions(obj, at)
            else -> null
        }
    }

    /** The `text` of a subheading or a footnote, which have nothing else. */
    private fun textBlock(
        obj: JsonObject,
        at: Pointer,
        maxLength: Int,
        multiline: Boolean,
    ): String? {
        values.members(obj, at, required = listOf("type", "text"))
        return values.string(obj["text"], at.child("text"), 1, maxLength, multiline)
    }

    private fun paragraph(
        obj: JsonObject,
        at: Pointer,
    ): NoteBlock.Paragraph? {
        values.members(obj, at, required = listOf("type", "text"), optional = listOf("lead"))
        val lead = values.string(obj["lead"], at.child("lead"), 1, TEXT)
        return values.freeText(obj["text"], at.child("text"))?.let { NoteBlock.Paragraph(lead, it) }
    }

    private fun listEntries(
        obj: JsonObject,
        at: Pointer,
    ): List<ListEntry>? {
        values.members(obj, at, required = listOf("type", "entries"))
        val entriesAt = at.child("entries")
        return values.array(obj["entries"], entriesAt, 1, MAX_NOTE_ENTRIES)?.mapIndexedNotNull { index, entry ->
            val entryAt = entriesAt.child(index)
            values.obj(entry, entryAt)?.let { entryObj ->
                values.members(entryObj, entryAt, required = listOf("text"), optional = listOf("lead"))
                val lead = values.string(entryObj["lead"], entryAt.child("lead"), 1, TEXT)
                values.freeText(entryObj["text"], entryAt.child("text"))?.let { ListEntry(lead, it) }
            }
        }
    }

    private fun definitions(
        obj: JsonObject,
        at: Pointer,
    ): NoteBlock.Definitions? {
        values.members(obj, at, required = listOf("type", "entries"))
        val entriesAt = at.child("entries")
        return values
            .array(obj["entries"], entriesAt, 1, MAX_NOTE_ENTRIES)
            ?.mapIndexedNotNull { index, entry ->
                val entryAt = entriesAt.child(index)
                values.obj(entry, entryAt)?.let { entryObj ->
                    values.members(entryObj, entryAt, required = listOf("term", "text"))
                    val term = values.string(entryObj["term"], entryAt.child("term"), 1, SHORT_TEXT)
                    val text = values.freeText(entryObj["text"], entryAt.child("text"))
                    if (term != null && text != null) Definition(term, text) else null
                }
            }?.let { NoteBlock.Definitions(it) }
    }

    private companion object {
        val TYPES = listOf("subheading", "paragraph", "numbered", "bulleted", "definitions", "footnote")
    }
}
