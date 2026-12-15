package com.infiniteroomlabs.yawta.domain.plan

/**
 * A validated plan file, format version 1 (spec section 5). Only [PlanParser]
 * makes one, so every instance satisfies the schema and the rules V-01 to
 * V-09: each weekday names a day type, each block a day type lists exists,
 * item ids are unique, and so on.
 *
 * Maps keep the order of the file.
 *
 * @property id the plan's id, a slug; progress is keyed by it.
 * @property name the plan's name, shown in the header.
 * @property tagline an optional line shown above the name.
 * @property summary an optional paragraph shown under the name.
 * @property setsOption the plan-level sets choice; present when any item has kind [ItemKind.SETS] (V-04).
 * @property defaultRestSeconds the rest after a set when an item sets none.
 * @property reminderLeadMinutes the reminder lead the plan suggests.
 * @property week the day type key of each weekday (V-01).
 * @property dayTypes the day types by key.
 * @property blocks the blocks by id.
 * @property notes the note sections, in order.
 */
data class Plan(
    val id: String,
    val name: String,
    val tagline: String?,
    val summary: String?,
    val setsOption: SetsOption?,
    val defaultRestSeconds: Int?,
    val reminderLeadMinutes: Int?,
    val week: Map<Weekday, String>,
    val dayTypes: Map<String, DayType>,
    val blocks: Map<String, Block>,
    val notes: List<NoteSection>,
) {
    /** The day type of [weekday]; V-01 guarantees there is one. */
    fun dayTypeOn(weekday: Weekday): DayType = dayTypes.getValue(week.getValue(weekday))

    /** The blocks of [dayType], in the day type's order; V-02 guarantees each exists. */
    fun blocksOf(dayType: DayType): List<Block> = dayType.blockIds.map { blocks.getValue(it) }

    /** The number of items in the whole plan (V-07 caps it). */
    val itemCount: Int get() = blocks.values.sumOf { it.items.size }

    /** The number of weekdays whose day type has at least one item: the days the plan trains on. */
    val trainingDays: Int
        get() = Weekday.entries.count { weekday -> blocksOf(dayTypeOn(weekday)).any { it.items.isNotEmpty() } }
}

/** The seven keys of the plan's `week` object, Monday first (spec F-02). */
enum class Weekday(
    /** The property name in the plan file. */
    val key: String,
) {
    /** Monday, the first day of the week. */
    MONDAY("monday"),

    /** Tuesday. */
    TUESDAY("tuesday"),

    /** Wednesday. */
    WEDNESDAY("wednesday"),

    /** Thursday. */
    THURSDAY("thursday"),

    /** Friday. */
    FRIDAY("friday"),

    /** Saturday. */
    SATURDAY("saturday"),

    /** Sunday, the last day of the week. */
    SUNDAY("sunday"),
}

/**
 * A wall-clock time of day in the plan file (`HH:mm`, 24-hour, local time).
 *
 * @property hour 0 to 23.
 * @property minute 0 to 59.
 */
data class ClockTime(
    val hour: Int,
    val minute: Int,
) : Comparable<ClockTime> {
    /** Minutes since midnight. */
    val minuteOfDay: Int get() = hour * MINUTES_PER_HOUR + minute

    override fun compareTo(other: ClockTime): Int = minuteOfDay.compareTo(other.minuteOfDay)

    private companion object {
        const val MINUTES_PER_HOUR = 60
    }
}

/**
 * One kind of day in the week.
 *
 * @property key the key in `dayTypes`.
 * @property label a short label, shown in the week strip.
 * @property summary one paragraph about the day.
 * @property blockIds the ids of the day's blocks, in order, each once (V-02, V-06).
 * @property session the day's session time, if it has one.
 */
data class DayType(
    val key: String,
    val label: String,
    val summary: String,
    val blockIds: List<String>,
    val session: Session?,
)

/**
 * When a day type's session takes place.
 *
 * @property start the start time.
 * @property end the end time, later than [start] when present (V-05).
 */
data class Session(
    val start: ClockTime,
    val end: ClockTime?,
)

/**
 * A titled group of items.
 *
 * @property id the key in `blocks`.
 * @property title the block's title.
 * @property meta an optional line under the title.
 * @property showSetsOption whether the block shows the plan's sets choice.
 * @property items one or more items, in order.
 */
data class Block(
    val id: String,
    val title: String,
    val meta: String?,
    val showSetsOption: Boolean,
    val items: List<Item>,
)

/** How an item is tracked (spec F-07, F-08). */
enum class ItemKind {
    /** N set circles, where N is the plan's sets choice. */
    SETS,

    /** One done toggle. */
    CHECK,
}

/**
 * One exercise or task.
 *
 * @property id unique across the plan (V-03).
 * @property name the item's name.
 * @property dose an optional dose, such as a rep range.
 * @property cue an optional how-to line.
 * @property kind sets or check.
 * @property restSeconds the rest after a set, overriding the plan's default.
 * @property timers up to three countdowns the item offers.
 * @property track up to four tracked fields, keys unique within the item (V-09).
 */
data class Item(
    val id: String,
    val name: String,
    val dose: String?,
    val cue: String?,
    val kind: ItemKind,
    val restSeconds: Int?,
    val timers: List<ItemTimer>,
    val track: List<TrackField>,
)

/**
 * A countdown an item offers.
 *
 * @property seconds 1 to 3600.
 * @property label the timer's label.
 */
data class ItemTimer(
    val seconds: Int,
    val label: String,
)

/**
 * A number recorded for an item each session (spec F-20).
 *
 * @property key unique within the item.
 * @property label the field's label.
 * @property unit an optional unit.
 * @property start the value shown before any is recorded.
 * @property step the size of one minus or plus press.
 * @property carry whether an earlier session's value is shown when the day has none.
 */
data class TrackField(
    val key: String,
    val label: String,
    val unit: String?,
    val start: Double?,
    val step: Double?,
    val carry: Boolean,
)

/**
 * The plan-level choice of how many sets a sets item has (spec F-11).
 *
 * @property label the control's label.
 * @property choices one to five choices, values unique and ascending (V-04).
 * @property default one of the choices' values (V-04).
 */
data class SetsOption(
    val label: String,
    val choices: List<SetsChoice>,
    val default: Int,
)

/**
 * One sets choice.
 *
 * @property value 1 to 10 sets.
 * @property label how the choice is shown.
 */
data class SetsChoice(
    val value: Int,
    val label: String,
)

/**
 * A titled section of the Notes screen (spec F-12).
 *
 * @property title the section's heading.
 * @property blocks one or more blocks, in order.
 */
data class NoteSection(
    val title: String,
    val blocks: List<NoteBlock>,
)

/** One block of a note section; the `type` property of the file selects the kind. */
sealed interface NoteBlock {
    /**
     * A heading inside a section.
     *
     * @property text the heading.
     */
    data class Subheading(
        val text: String,
    ) : NoteBlock

    /**
     * A paragraph, optionally led by a bold phrase.
     *
     * @property lead the bold lead, if any.
     * @property text the rest of the paragraph.
     */
    data class Paragraph(
        val lead: String?,
        val text: String,
    ) : NoteBlock

    /**
     * A numbered list.
     *
     * @property entries one or more entries.
     */
    data class Numbered(
        val entries: List<ListEntry>,
    ) : NoteBlock

    /**
     * A bulleted list.
     *
     * @property entries one or more entries.
     */
    data class Bulleted(
        val entries: List<ListEntry>,
    ) : NoteBlock

    /**
     * A list of terms and their explanations.
     *
     * @property entries one or more definitions.
     */
    data class Definitions(
        val entries: List<Definition>,
    ) : NoteBlock

    /**
     * A small closing remark.
     *
     * @property text the remark.
     */
    data class Footnote(
        val text: String,
    ) : NoteBlock
}

/**
 * An entry of a numbered or bulleted list.
 *
 * @property lead an optional bold lead.
 * @property text the rest of the entry.
 */
data class ListEntry(
    val lead: String?,
    val text: String,
)

/**
 * A term and its explanation.
 *
 * @property term the term.
 * @property text the explanation.
 */
data class Definition(
    val term: String,
    val text: String,
)
