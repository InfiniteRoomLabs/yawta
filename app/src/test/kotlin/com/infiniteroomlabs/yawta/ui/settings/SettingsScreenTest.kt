package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The Settings screen's plan section (spec F-13), in both themes and at font scale 2.0. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan
    private val today = LocalDate.of(2026, 12, 16)
    private val imported: Plan =
        PlanFixtures.planOf(
            PlanFixtures.parse(
                PlanFixtures
                    .sample()
                    .edit("/id", str("my-plan"))
                    .edit("/name", str("My Plan")),
            ),
        )

    private val calls = mutableListOf<String>()

    private fun actions() =
        ImportActions(
            onPick = { calls += "pick" },
            onRestoreSample = { calls += "restore" },
        )

    private fun show(
        plan: Plan,
        isSample: Boolean,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent {
            wrap { SettingsScreen(PlanUiState.Ready.of(plan, isSample, today), actions()) }
        }
    }

    @Test
    fun happy_the_sample_plan_is_described_and_restoring_it_is_not_offered() {
        show(sample, isSample = true)

        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Plan").assertIsDisplayed()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        compose.onNodeWithText("sample-week").assertIsDisplayed()
        compose.onNodeWithText(sample.itemCount.toString()).assertIsDisplayed()
        compose.onNodeWithText("Bundled sample plan").assertIsDisplayed()
        compose.onNodeWithText("Import plan").assertIsEnabled()
        compose.onNodeWithText("Restore sample plan").assertIsNotEnabled()
    }

    @Test
    fun happy_an_imported_plan_is_described_and_restoring_the_sample_asks_first() {
        show(imported, isSample = false)

        compose.onNodeWithText("My Plan").assertIsDisplayed()
        compose.onNodeWithText("my-plan").assertIsDisplayed()
        compose.onNodeWithText("Imported plan").assertIsDisplayed()
        compose.onNodeWithText("Restore sample plan").assertIsEnabled().performClick()

        compose.onNodeWithText("Restore the sample plan?").assertIsDisplayed()
        assertEquals("nothing happens before the user answers", emptyList<String>(), calls)
        compose.onNodeWithText("Restore").performClick()
        assertEquals(listOf("restore"), calls)
        compose.onNodeWithText("Restore the sample plan?").assertDoesNotExist()
    }

    @Test
    fun sad_declining_the_restore_confirmation_changes_nothing() {
        show(imported, isSample = false)
        compose.onNodeWithText("Restore sample plan").performClick()

        compose.onNodeWithText("Cancel").performClick()

        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Restore the sample plan?").assertDoesNotExist()
    }

    @Test
    fun happy_import_plan_asks_for_the_document_picker() {
        show(sample, isSample = true)

        compose.onNodeWithText("Import plan").performClick()

        assertEquals(listOf("pick"), calls)
    }

    @Test
    fun happy_the_screen_says_nothing_false_about_the_groups_that_arrive_later() {
        show(sample, isSample = true)

        compose
            .onNodeWithText("Reminders, timers, and About arrive in a later version of the app.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun edge_the_buttons_are_at_least_48_dp_high() {
        show(sample, isSample = true)

        compose.onNodeWithText("Import plan").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Restore sample plan").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun edge_in_the_dark_theme_everything_is_shown() {
        show(imported, isSample = false) { YawtaTheme(darkTheme = true, content = it) }

        compose.onNodeWithText("My Plan").assertIsDisplayed()
        compose.onNodeWithText("Import plan").assertIsDisplayed()
        compose.onNodeWithText("Restore sample plan").assertIsDisplayed()
        compose.assertNoTextOverflows()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_in_the_dark_theme_nothing_is_clipped() {
        show(imported, isSample = false) {
            FontScale(2.0f) { YawtaTheme(darkTheme = true, content = it) }
        }

        compose.onNodeWithText("Import plan").assertIsDisplayed()
        compose.onNodeWithText("Restore sample plan").performScrollTo().assertIsDisplayed()
        compose.assertNoTextOverflows()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_a_plan_name_of_the_longest_length_at_font_scale_two_is_not_clipped() {
        val long = imported.copy(name = "N".repeat(MAX_NAME))
        show(long, isSample = false) { FontScale(2.0f) { YawtaTheme(darkTheme = false, content = it) } }

        compose.assertNoTextOverflows()
    }

    private companion object {
        const val MAX_NAME = 80
    }
}
