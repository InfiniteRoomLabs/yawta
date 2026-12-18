package com.infiniteroomlabs.yawta.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The accessibility pass over every screen (Phase 10, spec F-18, WCAG 2.1 and Android's 48 dp): on each
 * of the four destinations, in both themes and at font scale 1.0 and 2.0 on a 320 dp and a 411 dp
 * wide screen, every control is at least 48 dp by 48 dp, every control has a name a screen reader can
 * say, the screen has a heading, and no text is clipped. The contrast of the colors is [theme.ContrastTest];
 * what a screen reader says in a state (the refusal under a number input) is `NumberInputAccessTest`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h3000dp")
class AccessibilityAuditTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan

    private var fontScale by mutableStateOf(1f)
    private var dark by mutableStateOf(false)

    /** Sets the content once; [fontScale] and [dark] are state the audit changes between its passes. */
    private fun show() {
        val state = PlanUiState.Ready.of(sample, isSample = true, today = LocalDate.of(2026, 12, 16))
        compose.setContent {
            FontScale(fontScale) {
                YawtaTheme(darkTheme = dark) {
                    YawtaApp(state, PlanActions(), log = LogUiState.Ready(sample, sets = 3, records = emptyMap()))
                }
            }
        }
    }

    private fun open(destination: String) {
        compose.onNode(hasText(destination) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private val controls =
        SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) or
            SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)

    private fun interactive(): List<SemanticsNode> = compose.onAllNodes(controls).fetchSemanticsNodes()

    /** What a screen reader says for [node]: its text, its description, or the text typed into it. */
    private fun name(node: SemanticsNode): String =
        listOfNotNull(
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
            node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" "),
            node.config.getOrNull(SemanticsProperties.EditableText)?.text,
        ).joinToString(" ").trim()

    private fun audit(destination: String) {
        open(destination)
        compose.waitForIdle()
        val where = "$destination at font scale $fontScale in the ${if (dark) "dark" else "light"} theme"
        val density = compose.density.density

        val nodes = interactive()
        assertTrue("$where: there are controls to audit", nodes.isNotEmpty())
        for (node in nodes) {
            val widthDp = node.size.width / density
            val heightDp = node.size.height / density
            val label = name(node).ifEmpty { "(no name)" }
            assertTrue(
                "$where: '$label' is ${widthDp}x$heightDp dp, needs 48x48",
                widthDp >= MIN_DP && heightDp >= MIN_DP,
            )
            assertTrue(
                "$where: a control has no name a screen reader can say (${node.config})",
                name(node).isNotEmpty(),
            )
        }
        assertTrue(
            "$where: the screen has a heading",
            compose
                .onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
                ).fetchSemanticsNodes()
                .isNotEmpty(),
        )
        compose.assertNoTextOverflows()
    }

    /** Every destination in each combination of [scales] and [themes]. */
    private fun auditAll(
        scales: List<Float>,
        themes: List<Boolean>,
    ) {
        show()
        for (scale in scales) {
            for (isDark in themes) {
                fontScale = scale
                dark = isDark
                compose.waitForIdle()
                for (destination in DESTINATIONS) audit(destination)
            }
        }
    }

    @Test
    fun edge_every_screen_passes_at_font_scale_two_on_a_320_dp_screen_in_both_themes() =
        auditAll(listOf(2f), listOf(false, true))

    @Test
    fun happy_every_screen_passes_at_the_default_size_on_a_320_dp_screen_in_both_themes() =
        auditAll(listOf(1f), listOf(false, true))

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_every_screen_passes_on_a_411_dp_screen_at_both_sizes_in_both_themes() =
        auditAll(listOf(1f, 2f), listOf(false, true))

    @Test
    fun happy_each_destination_opens_from_its_name() {
        show()
        for (destination in DESTINATIONS) {
            open(destination)
            compose.onNode(hasText(destination) and hasClickAction()).assertExists()
        }
    }

    private companion object {
        val DESTINATIONS = listOf("Plan", "Notes", "Log", "Settings")
        const val MIN_DP = 47.9f
    }
}
