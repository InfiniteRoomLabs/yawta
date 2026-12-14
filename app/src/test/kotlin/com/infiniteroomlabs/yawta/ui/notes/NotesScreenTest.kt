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

    @Test
    fun happy_every_block_type_of_every_section_is_shown_in_order() {
        show()

        compose.onNodeWithText("Rules").assertIsDisplayed()
        compose
            .onNodeWithText("First week: do 2 sets, not 3. Sore muscles for a day or two afterward are normal.")
            .assertIsDisplayed()
        compose.onNodeWithText("Repeat this same week for 8 weeks. Only the weights change.").assertExists()
        scrollTo("Leave these out")
        compose.onNodeWithText("Training through sharp pain.").assertExists()
        scrollTo("When you miss a session")
        compose.onNodeWithText("Reasons that count").assertExists()
        compose.onNodeWithText("Travel makes the session impossible.").assertExists()
        compose.onNodeWithText("Anything else means you go, even if you only do half the session.").assertExists()
        compose.onNodeWithText("Short version for those days").assertExists()
        scrollTo("Timing")
        compose.onNodeWithText("Backup").assertExists()
        compose.onNodeWithText("7:00 AM, before the day gets busy.").assertExists()
        compose.onNodeWithText("These times are made up for the sample plan.").assertExists()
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

        for (index in sample.notes.indices) {
            compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToIndex(index)
            compose.assertNoTextOverflows()
        }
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
        compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToIndex(0)

        val lines =
            (1..MAX_ENTRIES).associateWith { number ->
                compose.onAllNodesWithText(number.toString()).fetchSemanticsNodes().map { lineCountOf(it) }
            }
        assertEquals(emptyMap<Int, List<Int>>(), lines.filterValues { it.isEmpty() || it.any { count -> count != 1 } })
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
    }
}
