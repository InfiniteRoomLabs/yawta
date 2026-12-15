package com.infiniteroomlabs.yawta.ui.notes

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Notes screen (spec F-12) on Robolectric, with the sample plan's notes, in native graphics
 * mode so text is laid out with the bundled fonts (see PlanScreenTest).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotesScreenTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan

    private fun show(
        plan: Plan = sample,
        dark: Boolean = false,
        fontScale: Float = 1f,
    ) = compose.setContent {
        FontScale(fontScale) { YawtaTheme(darkTheme = dark) { NotesScreen(plan) } }
    }

    private fun scrollTo(text: String) = compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToNode(hasText(text))

    /** Scrolls to [text], which is in a lazy item of its own, and asserts that it is composed there. */
    private fun shown(text: String) {
        scrollTo(text)
        compose.onNodeWithText(text).assertExists()
    }

    @Test
    fun happy_every_block_type_of_every_section_is_shown_in_order() {
        show()

        compose.onNodeWithText("Rules").assertIsDisplayed()
        compose
            .onNodeWithText("First week: do 2 sets, not 3. Sore muscles for a day or two afterward are normal.")
            .assertIsDisplayed()
        shown("Repeat this same week for 8 weeks. Only the weights change.")
        scrollTo("Leave these out")
        shown("Training through sharp pain.")
        scrollTo("When you miss a session")
        shown("Reasons that count")
        shown("Travel makes the session impossible.")
        shown("Anything else means you go, even if you only do half the session.")
        shown("Short version for those days")
        scrollTo("Timing")
        shown("Backup")
        shown("7:00 AM, before the day gets busy.")
        shown("These times are made up for the sample plan.")
        scrollTo("Later, from week 5")
        compose.onNodeWithText("Add 5 minutes to each walk.").assertIsDisplayed()
    }

    @Test
    fun happy_a_lead_is_bold_and_the_rest_of_the_paragraph_is_not() {
        show()
        scrollTo("When you miss a session")

        val text = "On any day: do the daily mobility block. That still counts."
        val node = compose.onNodeWithText(text).fetchSemanticsNode()
        val annotated = node.config[SemanticsProperties.Text].single()
        val bold = annotated.spanStyles.single { it.item.fontWeight == FontWeight.Bold }

        assertEquals("On any day:", annotated.text.substring(bold.start, bold.end))
    }

    @Test
    @Config(qualifiers = "w411dp-h4000dp")
    fun happy_numbered_lists_count_from_one_in_each_list() {
        show()

        // A screen tall enough for every section: Rules numbers 1 to 3, and the list under
        // "When you miss a session" starts again at 1.
        val counts = (1..3).map { compose.onAllNodesWithText(it.toString()).fetchSemanticsNodes().size }

        assertEquals(listOf(2, 2, 1), counts)
        compose.onNodeWithText("You are sick or injured.").assertIsDisplayed()
    }

    @Test
    fun edge_a_plan_without_notes_says_so() {
        show(PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.minimal())))

        compose.onNodeWithText("This plan has no notes.").assertIsDisplayed()
    }

    @Test
    fun happy_the_notes_render_in_the_dark_theme() {
        show(dark = true)

        compose.onNodeWithText("Rules").assertIsDisplayed()
        compose.onNodeWithText("Breathe out on the hard part of each rep.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_no_text_is_clipped() {
        show(fontScale = 2f)

        // Every block is an item of its own, after the item of its section's title.
        for (index in 0 until sample.notes.sumOf { 1 + it.blocks.size }) {
            compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToIndex(index)
            compose.assertNoTextOverflows()
        }
        scrollTo("Add a side plank to the daily mobility block.")
        compose.onNodeWithText("Add a side plank to the daily mobility block.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_a_two_digit_list_number_stays_on_one_line() {
        // The first section's numbered list with 30 entries, the most a list may hold.
        val entries = JsonArray((1..MAX_ENTRIES).map { buildJsonObject { put("text", "Entry $it") } })
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(PlanFixtures.sample().edit("/notes/0/blocks/0/entries", entries)),
            )
        show(plan, fontScale = 2f)
        // Item 0 is the section's title; the numbered list is the item after it.
        compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToIndex(1)

        val lines =
            (1..MAX_ENTRIES).associateWith { number ->
                compose.onAllNodesWithText(number.toString()).fetchSemanticsNodes().map { lineCountOf(it) }
            }
        assertEquals(emptyMap<Int, List<Int>>(), lines.filterValues { it.isEmpty() || it.any { count -> count != 1 } })
    }

    @Test
    @Config(qualifiers = "w411dp-h800dp")
    fun raging_a_section_of_fifteen_hundred_entries_composes_only_the_blocks_in_view() {
        // The Phase 4 security lane's input: 50 bulleted blocks of 30 entries in one section took
        // 5 seconds to compose at once on the managed device, when the section was the lazy item.
        val entry = buildJsonObject { put("text", "crowded") }
        val block =
            buildJsonObject {
                put("type", "bulleted")
                put("entries", JsonArray(List(MAX_ENTRIES) { entry }))
            }
        val blocks = JsonArray(List(MAX_BLOCKS) { block })
        val section =
            buildJsonObject {
                put("title", "Crowded")
                put("blocks", blocks)
            }
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(PlanFixtures.sample().edit("/notes", JsonArray(listOf(section)))),
            )
        show(plan)

        compose.onNodeWithText("Crowded").assertIsDisplayed()
        val composed = compose.onAllNodesWithText("crowded").fetchSemanticsNodes().size
        assertTrue(
            "$composed of ${MAX_BLOCKS * MAX_ENTRIES} entries were composed",
            composed in 1 until MAX_ENTRIES * 4,
        )
    }

    /** How many lines the text of [node] is laid out on. */
    private fun lineCountOf(node: SemanticsNode): Int {
        val results = mutableListOf<TextLayoutResult>()
        val laidOut = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
        check(laidOut) { "no text layout for node ${node.id}" }
        return results.single().lineCount
    }

    private companion object {
        const val MAX_ENTRIES = 30
        const val MAX_BLOCKS = 50
    }
}
