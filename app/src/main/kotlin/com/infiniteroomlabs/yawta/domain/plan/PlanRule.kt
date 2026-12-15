package com.infiniteroomlabs.yawta.domain.plan

/**
 * Every rule id a [PlanError] can carry, in one form: the parser reports each error through this
 * enum (`ErrorSink.report` takes one), so it cannot emit an id outside it, and [PlanError.rule] is
 * the entry's [id]. The user interface maps each entry to a text of its own; a unit test fails
 * when one has none (spec section 5).
 *
 * @property id the id as it appears in [PlanError.rule].
 */
enum class PlanRule(
    val id: String,
) {
    /** A JSON Schema `type` error: a value of the wrong kind. */
    TYPE("type"),

    /** A property the schema requires is missing. */
    REQUIRED("required"),

    /** A property the schema does not know. */
    ADDITIONAL_PROPERTIES("additionalProperties"),

    /** A string that does not match its pattern (a slug, a time). */
    PATTERN("pattern"),

    /** A string shorter than its minimum. */
    MIN_LENGTH("minLength"),

    /** A string longer than its maximum. */
    MAX_LENGTH("maxLength"),

    /** A number below its minimum. */
    MINIMUM("minimum"),

    /** A number above its maximum. */
    MAXIMUM("maximum"),

    /** A number that must be above a bound. */
    EXCLUSIVE_MINIMUM("exclusiveMinimum"),

    /** A value outside the allowed set. */
    ENUM("enum"),

    /** A list with too few entries. */
    MIN_ITEMS("minItems"),

    /** A list with too many entries. */
    MAX_ITEMS("maxItems"),

    /** An object with too few properties. */
    MIN_PROPERTIES("minProperties"),

    /** An object with too many properties. */
    MAX_PROPERTIES("maxProperties"),

    /** A property name that is not a slug. */
    PROPERTY_NAMES("propertyNames"),

    /** A note block of an unknown type. */
    ONE_OF("oneOf"),

    /** V-01: a weekday names a day type that does not exist. */
    V01("V-01"),

    /** V-02: a day type lists a block that does not exist. */
    V02("V-02"),

    /** V-03: an item id is used twice. */
    V03("V-03"),

    /** V-04: the sets option is missing, unordered, or its default is not a choice. */
    V04("V-04"),

    /** V-05: a session ends before it starts. */
    V05("V-05"),

    /** V-06: a block is listed twice in one day type. */
    V06("V-06"),

    /** V-07: more items than a plan may hold. */
    V07("V-07"),

    /** V-08: a file larger than a plan may be. */
    V08("V-08"),

    /** V-09: a tracked field key is used twice in one item. */
    V09("V-09"),

    /** The file is not UTF-8. */
    ENCODING(PlanRules.ENCODING),

    /** The file is empty or not JSON. */
    JSON(PlanRules.JSON),

    /** The file nests deeper than [PlanRules.MAX_DEPTH]. */
    DEPTH(PlanRules.DEPTH),

    /** One object names the same property twice. */
    DUPLICATE_KEY(PlanRules.DUPLICATE_KEY),

    /** `schemaVersion` names a version this app does not read. */
    SCHEMA_VERSION(PlanRules.SCHEMA_VERSION),

    /** A string holds a control character or a lone surrogate. */
    CHARACTERS(PlanRules.CHARACTERS),

    /** A number is written with too many characters. */
    NUMBER(PlanRules.NUMBER),
    ;

    /** How a rule id is looked up. */
    companion object {
        private val byId: Map<String, PlanRule> = entries.associateBy { it.id }

        /** The rule with this [id], or null for an id this app does not know. */
        fun of(id: String): PlanRule? = byId[id]
    }
}
