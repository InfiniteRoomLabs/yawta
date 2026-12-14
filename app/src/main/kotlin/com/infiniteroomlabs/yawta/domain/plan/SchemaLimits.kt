package com.infiniteroomlabs.yawta.domain.plan

import java.math.BigDecimal

/** The limits of `docs/reference/plan.schema.json`, by the definition or property they belong to. */
internal object SchemaLimits {
    /** `shortText`: names, titles, labels. */
    const val SHORT_TEXT = 80

    /** `text`: summaries, cues, paragraphs. */
    const val TEXT = 500

    /** A day type's `label`, shown in the week strip. */
    const val DAY_LABEL = 12

    /** A tracked field's `unit`. */
    const val UNIT = 24

    /** `dayTypes`: at most one per weekday. */
    const val MAX_DAY_TYPES = 7

    /** `blocks`. */
    const val MAX_BLOCKS = 40

    /** A day type's `blocks`. */
    const val MAX_BLOCKS_PER_DAY = 12

    /** A block's `items`. */
    const val MAX_ITEMS_PER_BLOCK = 50

    /** An item's `timers`. */
    const val MAX_TIMERS = 3

    /** An item's `track`. */
    const val MAX_TRACK_FIELDS = 4

    /** `defaultRestSeconds` and an item's `restSeconds`. */
    const val MAX_REST_SECONDS = 600

    /** A timer's `seconds`. */
    const val MAX_TIMER_SECONDS = 3600

    /** A sets choice's `value` and the `default`. */
    const val MAX_SETS = 10

    /** `setsOption.choices`. */
    const val MAX_SETS_CHOICES = 5

    /** `notes`. */
    const val MAX_NOTE_SECTIONS = 20

    /** A note section's `blocks`. */
    const val MAX_NOTE_BLOCKS = 50

    /** A list's or a definition block's `entries`. */
    const val MAX_NOTE_ENTRIES = 30

    private const val LEAD_STEP_MINUTES = 15
    private const val MAX_LEAD_MINUTES = 60
    private const val MAX_START = 100_000
    private const val MAX_STEP = 1_000

    /** `reminderLeadMinutes`: 0, 15, 30, 45, or 60. */
    val LEAD_MINUTES: List<Int> = (0..MAX_LEAD_MINUTES step LEAD_STEP_MINUTES).toList()

    /** A tracked field's `start`: 0 to this. */
    val MAX_TRACK_START: BigDecimal = BigDecimal(MAX_START)

    /** A tracked field's `step`: above 0, up to this. */
    val MAX_TRACK_STEP: BigDecimal = BigDecimal(MAX_STEP)
}
