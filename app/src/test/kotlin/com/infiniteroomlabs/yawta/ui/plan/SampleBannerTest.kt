package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The sample plan banner on the Plan screen (spec F-14). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SampleBannerTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val today = LocalDate.of(2026, 12, 16)

    private fun show(
        isSample: Boolean,
        darkTheme: Boolean = false,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            FontScale(fontScale) {
                YawtaTheme(darkTheme = darkTheme) {
                    PlanScreen(PlanUiState.Ready.of(PlanFixtures.samplePlan, isSample, today), onSelectDay = {})
                }
            }
        }
    }

    @Test
    fun happy_while_the_sample_is_active_the_banner_says_where_to_import_a_plan() {
        show(isSample = true)

        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(BANNER))
        compose.onNodeWithText(BANNER).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_an_imported_plan_has_no_banner() {
        show(isSample = false)

        // A tall screen composes every item of the list, so a missing banner is really missing.
        compose.onNodeWithText("Today's plan").assertIsDisplayed()
        compose.onNodeWithText(BANNER).assertDoesNotExist()
    }

    @Test
    fun edge_in_the_dark_theme_the_banner_is_shown() {
        show(isSample = true, darkTheme = true)

        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(BANNER))
        compose.onNodeWithText(BANNER).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_the_banner_is_not_clipped() {
        show(isSample = true, fontScale = 2f)

        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(BANNER))
        compose.onNodeWithText(BANNER).assertIsDisplayed()
        compose.assertNoTextOverflows()
    }

    private companion object {
        const val BANNER = "Sample plan. Import your own in Settings."
    }
}
