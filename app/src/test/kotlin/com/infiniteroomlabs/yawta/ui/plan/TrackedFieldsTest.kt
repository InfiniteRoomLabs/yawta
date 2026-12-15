package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.TrackedHistory
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.iso
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The tracked fields of the Plan screen (spec F-20, F-18) on Robolectric: what an input shows, what
 * typing sends and what it refuses, the step buttons, the device's decimal separator, and that the
 * text a user is typing survives a store emission, a scroll, and a rotation. A test of what a
 * keyboard does types one key at a time ([typeKeyByKey]): a refused text's first keys can be a number.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h3000dp")
class TrackedFieldsTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan
    private val squat = sample.item("goblet-squat")
    private val weight = squat.track.single()

    /** What the screen sent: field key and value, in order. */
    private val sent = mutableListOf<Pair<String, Double?>>()

    private val actions = PlanActions(onSetValue = { _, field, value -> sent += field.key to value })

    /** A history with the values stored by date and nothing else; each triple is a date, `item/key`, and a value. */
    private fun history(vararg stored: Triple<LocalDate, String, Double>): TrackedHistory =
        object : TrackedHistory {
            override fun storedOn(date: LocalDate): Map<String, Map<String, Double>> =
                stored
                    .filter { it.first == date }
                    .groupBy({ it.second.substringBefore('/') }, { it.second.substringAfter('/') to it.third })
                    .mapValues { it.value.toMap() }

            override fun lastBefore(
                date: LocalDate,
                itemId: String,
                key: String,
            ): DatedValue? =
                stored
                    .filter { it.first < date && it.second == "$itemId/$key" }
                    .maxByOrNull { it.first }
                    ?.let { DatedValue(it.first, it.third) }
        }

    private fun state(
        history: TrackedHistory = TrackedHistory.NONE,
        plan: Plan = sample,
    ) = PlanUiState.Ready.of(plan, isSample = true, today = WEDNESDAY, stored = StoredPlan(history = history))

    private fun show(
        state: PlanUiState.Ready = state(),
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { PlanScreen(state, actions) } }
    }

    private fun scrollTo(text: String) = compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(text))

    private fun scrollToSquat() = scrollTo("Goblet squat")

    private fun input(
        item: Item = squat,
        field: TrackField = weight,
    ) = compose.onNodeWithTag(trackedInputTag(item.id, field.key))

    /** How many nodes announce exactly [description]. */
    private fun announced(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private val weightLbs = "${iso("Weight")}, ${iso("lbs")}"

    @Test
    fun happy_a_field_shows_its_label_with_its_unit_its_start_and_no_earlier_session() {
        show()
        scrollToSquat()

        // Four items of the circuit have a weight field; the first is the squat's.
        compose.onAllNodesWithText("${iso("Weight")} (${iso("lbs")})").onFirst().assertIsDisplayed()
        input().assertTextEquals("20")
        // One line under each item that has a tracked field: the squat, the push-up, the row, the
        // bridge, and the easy walk.
        assertEquals(5, compose.onAllNodesWithText("No earlier session is logged.").fetchSemanticsNodes().size)
    }

    @Test
    fun happy_a_later_day_shows_the_last_earlier_value_and_the_last_time_line() {
        show(state(history(Triple(MONDAY, "goblet-squat/weight", 27.5))))
        scrollToSquat()

        input().assertTextEquals("27.5")
        compose.onNodeWithText("Last time: 27.5 ${iso("lbs")} on Dec 14, 2026.").assertExists()
    }

    @Test
    fun happy_the_value_stored_for_the_day_wins_and_a_field_without_a_unit_says_so_in_its_line() {
        val unitless = PlanFixtures.sample().edit("/blocks/strength-circuit/items/0/track/0/unit", null)
        val plan = PlanFixtures.planOf(PlanFixtures.parse(unitless))
        val stored =
            history(Triple(MONDAY, "goblet-squat/weight", 27.5), Triple(WEDNESDAY, "goblet-squat/weight", 30.0))
        show(state(stored, plan))
        scrollToSquat()

        input(plan.item("goblet-squat")).assertTextEquals("30")
        compose.onNodeWithText(iso("Weight")).assertExists()
        compose.onNodeWithText("Last time: 27.5 on Dec 14, 2026.").assertExists()
    }

    @Test
    fun edge_a_field_with_no_start_and_no_history_is_empty_and_one_with_a_start_shows_it() {
        show()
        scrollTo("Easy walk")

        val walk = sample.item("walk-10")
        input(walk, walk.track.single { it.key == "heart-rate" }).assertTextEquals("")
        input(walk, walk.track.single { it.key == "speed" }).assertTextEquals("2.5")
    }

    @Test
    fun happy_typing_a_number_sends_it_and_clearing_the_input_sends_null_so_the_store_removes_the_value() {
        show()
        scrollToSquat()

        input().performTextClearance()
        input().performTextInput("32.5")
        input().performTextClearance()

        assertEquals(listOf("weight" to null, "weight" to 32.5, "weight" to null), sent)
    }

    @Test
    fun sad_typed_negative_text_or_an_exponent_is_refused_says_so_and_puts_back_what_was_stored() {
        show(state(history(Triple(WEDNESDAY, "goblet-squat/weight", 30.0))))
        scrollToSquat()

        for (text in listOf("-5", "abc", "1e9", "100001", "1.2.3", "5 5")) {
            input().performTextClearance()
            input().performTextInput(text)
            compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
        }

        // The clearing before each text removed the value; each refused text put back the value
        // stored when the input gained the focus, and was never sent as a number.
        assertEquals(List(6) { listOf("weight" to null, "weight" to 30.0) }.flatten(), sent)
    }

    @Test
    fun raging_a_text_longer_than_any_number_is_refused_whole_and_the_text_stays() {
        show()
        scrollToSquat()
        input().performTextClearance()
        input().performTextInput("12")
        sent.clear()

        input().performTextInput("0".repeat(100_000))

        input().assertTextEquals("12")
        assertEquals(emptyList<Pair<String, Double?>>(), sent)
    }

    @Test
    fun happy_plus_and_minus_step_the_value_by_the_field_s_step() {
        show()
        scrollToSquat()

        // The squat's buttons are the first of each kind.
        compose.onAllNodesWithContentDescription("Increase $weightLbs").onFirst().performClick()
        input().assertTextEquals("25")
        compose.onAllNodesWithContentDescription("Decrease $weightLbs").onFirst().performClick()
        compose.onAllNodesWithContentDescription("Decrease $weightLbs").onFirst().performClick()

        assertEquals(listOf("weight" to 25.0, "weight" to 20.0, "weight" to 15.0), sent)
        input().assertTextEquals("15")
    }

    @Test
    fun edge_a_step_stays_from_zero_up_and_a_field_without_a_step_has_no_buttons() {
        show()
        scrollTo("Easy walk")

        compose.onNodeWithContentDescription("Decrease ${iso("Incline")}, ${iso("%")}").performClick()

        // The incline starts at 0 and cannot go below it; the heart rate has no step, so no buttons.
        assertEquals(listOf("incline" to 0.0), sent)
        assertEquals(0, announced("Increase ${iso("Heart rate")}, ${iso("bpm")}"))
        assertEquals(1, announced("Increase ${iso("Incline")}, ${iso("%")}"))
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun happy_a_device_that_writes_a_comma_shows_one_and_accepts_one_and_a_point_too() {
        show(state(history(Triple(MONDAY, "goblet-squat/weight", 27.5))))
        scrollToSquat()
        input().assertTextEquals("27,5")

        input().performTextClearance()
        input().performTextInput("12,25")
        input().performTextClearance()
        input().performTextInput("12.5")

        assertEquals(listOf("weight" to null, "weight" to 12.25, "weight" to null, "weight" to 12.5), sent)
    }

    @Test
    fun sad_a_group_separator_is_refused_and_never_read_as_the_decimal_separator() {
        show(state(history(Triple(WEDNESDAY, "goblet-squat/weight", 30.0))))
        scrollToSquat()

        input().performTextClearance()
        input().performTextInput("1,000")

        compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
        assertEquals(listOf("weight" to null, "weight" to 30.0), sent)
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun sad_a_device_that_groups_with_a_point_refuses_a_grouped_number_and_still_reads_a_point_as_a_decimal() {
        show(state(history(Triple(WEDNESDAY, "goblet-squat/weight", 30.0))))
        scrollToSquat()

        input().performTextClearance()
        input().performTextInput("1.000")
        compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
        input().performTextClearance()
        input().performTextInput("12.5")

        assertEquals(listOf("weight" to null, "weight" to 30.0, "weight" to null, "weight" to 12.5), sent)
    }

    /** What the store holds for the squat's weight on Wednesday in [showStore]; the screen shows it. */
    private var storedWeight by mutableStateOf<Double?>(null)

    /**
     * The screen over a store kept by this test: a value sent is stored at once and the screen
     * shows it, as the real store does a moment later; [wrap] goes around the screen.
     */
    private fun showStore(wrap: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        val store =
            PlanActions(
                onSetValue = { _, field, value ->
                    sent += field.key to value
                    storedWeight = value
                },
            )
        compose.setContent {
            val history = storedWeight?.let { history(Triple(WEDNESDAY, "goblet-squat/weight", it)) }
            wrap { YawtaTheme(darkTheme = false) { PlanScreen(state(history ?: TrackedHistory.NONE), store) } }
        }
        scrollToSquat()
    }

    /** Clears the input, then types [text] one key at a time, as a keyboard sends it, never in one change. */
    private fun typeKeyByKey(text: String) {
        input().performTextClearance()
        for (key in text) input().performTextInput(key.toString())
    }

    /** Texts that turn refused only after some of their keys were a number the store keeps. */
    private val refusedLate = listOf("1e9", "100001", "5.5.5", "1,000", "12345678901234567")

    @Test
    fun sad_a_refused_text_typed_key_by_key_leaves_the_value_stored_before_the_edit_began() {
        showStore()

        for (text in refusedLate) {
            storedWeight = 30.0
            compose.waitForIdle()

            typeKeyByKey(text)

            compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
            assertEquals(text, 30.0, storedWeight)
            // Done: the input shows what is stored again, and the next text starts afresh.
            input().performImeAction()
            input().assertTextEquals("30")
        }
    }

    @Test
    fun sad_a_refused_text_typed_key_by_key_leaves_nothing_stored_when_nothing_was() {
        showStore()

        for (text in refusedLate) {
            typeKeyByKey(text)

            assertEquals(text, null, storedWeight)
            input().performImeAction()
        }
        // The first keys of each text were sent as numbers, and taken back.
        assertTrue(sent.any { it.second == 1.0 })
    }

    @Test
    fun happy_a_valid_text_typed_after_a_refused_one_is_stored() {
        showStore()
        storedWeight = 30.0
        compose.waitForIdle()
        typeKeyByKey("5.5.5")
        assertEquals(30.0, storedWeight)

        // The last two keys taken back: "5.5" is a number again.
        input().performTextReplacement("5.5")

        assertEquals(5.5, storedWeight)
        compose.onNodeWithText("Enter a number from 0 to 100000.").assertDoesNotExist()
    }

    @Test
    fun sad_leaving_an_input_with_a_refused_text_puts_back_the_value_stored_before_the_edit() {
        lateinit var focus: FocusManager
        showStore { content ->
            focus = LocalFocusManager.current
            content()
        }
        storedWeight = 30.0
        compose.waitForIdle()
        typeKeyByKey("1e")
        val written = sent.size

        compose.runOnIdle { focus.clearFocus() }

        assertEquals(written + 1, sent.size)
        assertEquals("weight" to 30.0, sent.last())
        assertEquals(30.0, storedWeight)
        // Leaving does not change the text: on a rotation the focus goes before the state is saved.
        input().assertTextEquals("1e")
    }

    @Test
    fun sad_the_screen_stopping_with_a_refused_text_puts_back_the_value_stored_before_the_edit() {
        val owner =
            object : LifecycleOwner {
                val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
                override val lifecycle: Lifecycle get() = registry
            }
        showStore { content -> CompositionLocalProvider(LocalLifecycleOwner provides owner) { content() } }
        storedWeight = 30.0
        compose.waitForIdle()
        typeKeyByKey("1e")
        val written = sent.size

        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }

        assertEquals(written + 1, sent.size)
        assertEquals("weight" to 30.0, sent.last())
        assertEquals(30.0, storedWeight)
    }

    @Test
    fun sad_an_input_whose_value_was_not_saved_says_so_under_the_field_and_no_other_does() {
        val unsaved = UnsavedValue(sample.id, WEDNESDAY, "goblet-squat", "weight")
        show(state().copy(unsaved = setOf(unsaved, unsaved.copy(itemId = "walk-10", date = MONDAY))))
        scrollToSquat()

        compose.onNodeWithText("Could not be saved.").assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("Could not be saved.").fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w411dp-h640dp")
    fun edge_a_store_emission_keeps_the_list_where_it_is_and_the_text_being_typed() {
        var current by mutableStateOf(state())
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(current, actions) } }
        scrollToSquat()
        input().performClick()
        input().performTextClearance()
        input().performTextInput("31")
        val top = input().fetchSemanticsNode().boundsInRoot.top

        // The store answers with another shown value and a count, and the sample banner above goes
        // (an import of the same plan): the rows above the input change while the user types.
        current =
            PlanUiState.Ready.of(
                sample,
                isSample = false,
                today = WEDNESDAY,
                stored =
                    StoredPlan(
                        counts = { mapOf("goblet-squat" to 1) },
                        history = history(Triple(MONDAY, "goblet-squat/weight", 40.0)),
                    ),
            )
        compose.waitForIdle()

        input().assertTextEquals("31").assertIsFocused()
        assertEquals(top, input().fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithContentDescription("Set 1 of 3, done").assertExists()
    }

    @Test
    fun happy_an_input_without_the_focus_follows_the_store() {
        var current by mutableStateOf(state())
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(current, actions) } }
        scrollToSquat()
        input().assertTextEquals("20")

        current = state(history(Triple(MONDAY, "goblet-squat/weight", 40.0)))
        compose.waitForIdle()

        input().assertTextEquals("40")
    }

    @Test
    fun happy_done_on_the_keyboard_shows_what_is_stored_again_after_a_refused_text_or_a_clear() {
        show(state(history(Triple(MONDAY, "goblet-squat/weight", 27.5))))
        scrollToSquat()

        input().performTextClearance()
        input().performTextInput("abc")
        compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
        input().performImeAction()

        input().assertTextEquals("27.5")
        compose.onNodeWithText("Enter a number from 0 to 100000.").assertDoesNotExist()
        // A cleared input shows the value that would be used again, the earlier one.
        input().performTextClearance()
        input().performImeAction()
        input().assertTextEquals("27.5")
    }

    @Test
    fun edge_what_is_typed_survives_a_scroll_away_and_back() {
        show()
        scrollToSquat()
        input().performTextClearance()
        input().performTextInput("33")

        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(0)
        compose.waitForIdle()
        scrollToSquat()

        input().assertTextEquals("33")
    }

    /**
     * Types [text], then rotates as the managed device does: the focus is cleared while the window
     * still has it, and only then is the state saved (a text reset on losing the focus would be
     * saved in place of what was typed), then restored.
     */
    private fun typeAndRotate(text: String) {
        val tester = StateRestorationTester(compose)
        lateinit var focus: FocusManager
        tester.setContent {
            focus = LocalFocusManager.current
            YawtaTheme(darkTheme = false) { PlanScreen(state(), actions) }
        }
        scrollToSquat()
        input().performTextClearance()
        input().performTextInput(text)
        input().assertIsFocused()

        compose.runOnIdle { focus.clearFocus() }
        tester.emulateSavedInstanceStateRestore()
        scrollToSquat()
    }

    @Test
    fun edge_what_is_typed_survives_a_rotation_even_when_it_is_refused() {
        typeAndRotate("-7")

        input().assertTextEquals("-7")
        compose.onNodeWithText("Enter a number from 0 to 100000.").assertExists()
    }

    @Test
    fun edge_a_typed_number_survives_a_rotation_and_is_not_set_back_to_the_shown_value() {
        typeAndRotate("33")

        input().assertTextEquals("33")
    }

    @Test
    fun edge_each_day_has_its_own_input_text() {
        var current by mutableStateOf(state())
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(current, actions) } }
        scrollToSquat()
        input().performTextClearance()
        input().performTextInput("33")

        current = state().copy(selected = MONDAY)
        compose.waitForIdle()
        scrollToSquat()

        input().assertTextEquals("20")
    }

    /** A plan whose first field has the longest label and unit the plan format allows. */
    private fun longWords(): Plan =
        PlanFixtures.planOf(
            PlanFixtures.parse(
                PlanFixtures
                    .sample()
                    .edit("/blocks/strength-circuit/items/0/track/0/label", str("W".repeat(80)))
                    .edit("/blocks/strength-circuit/items/0/track/0/unit", str("u".repeat(24))),
            ),
        )

    private fun assertFieldsFitAtFontScaleTwo(dark: Boolean) {
        val stored = history(Triple(MONDAY, "goblet-squat/weight", 99999.5))
        compose.setContent {
            FontScale(2f) { YawtaTheme(darkTheme = dark) { PlanScreen(state(stored, longWords()), actions) } }
        }
        scrollToSquat()

        compose.assertNoTextOverflows()
        for (action in listOf("Increase", "Decrease")) {
            val buttons = compose.onAllNodesWithContentDescription(action, substring = true)
            for (index in 0 until buttons.fetchSemanticsNodes().size) {
                buttons[index].assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_nothing_is_clipped_and_targets_stay_48dp_in_the_light_theme() =
        assertFieldsFitAtFontScaleTwo(dark = false)

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_nothing_is_clipped_and_targets_stay_48dp_in_the_dark_theme() =
        assertFieldsFitAtFontScaleTwo(dark = true)

    @Test
    fun raging_a_label_and_a_unit_with_a_direction_override_cannot_reorder_the_app_s_own_words() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE).toString()
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/blocks/strength-circuit/items/0/track/0/label", str(override + "thgiew"))
                        .edit("/blocks/strength-circuit/items/0/track/0/unit", str(override + "sbl")),
                ),
            )
        show(state(history(Triple(MONDAY, "goblet-squat/weight", 25.0)), plan))
        scrollToSquat()

        compose.onNodeWithText("${iso(override + "thgiew")} (${iso(override + "sbl")})").assertExists()
        compose.onNodeWithText("Last time: 25 ${iso(override + "sbl")} on Dec 14, 2026.").assertExists()
    }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)

        // A code point, so no direction control is written into this source, raw or escaped.
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
    }
}
