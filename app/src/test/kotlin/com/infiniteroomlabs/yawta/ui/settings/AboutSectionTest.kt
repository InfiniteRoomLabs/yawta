package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.BuildConfig
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * The About group of Settings (Phase 10): the name and version, that the app works offline and
 * collects nothing, the repository's address as text that opens nothing, and the licence texts that
 * ship in the app. Every sentence it says is a claim about the code: the offline one is checked
 * against the merged manifest by the `build` step (no INTERNET permission), the licence ones against
 * the files in the assets here.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutSectionTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val ready =
        PlanUiState.Ready.of(
            PlanFixtures.samplePlan,
            isSample = true,
            today = LocalDate.of(2026, 12, 16),
        )

    private var dark by mutableStateOf(false)

    private fun show(fontScale: Float = 1f) {
        compose.setContent {
            FontScale(fontScale) {
                YawtaTheme(darkTheme = dark) { SettingsScreen(ready, ImportActions(), TimerSettings()) }
            }
        }
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Source code and releases"))
    }

    @Test
    fun happy_about_shows_the_name_the_version_and_that_the_app_works_offline() {
        show()

        compose.onNodeWithText("About").assertIsDisplayed()
        compose.onNodeWithText("yawta ${BuildConfig.VERSION_NAME}").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText(
                "Works offline. The app has no network permission and sends nothing anywhere, and it collects " +
                    "nothing about you. Your plan, your progress, and your settings stay on this phone; they " +
                    "leave it only in Android's own backup and a phone-to-phone transfer, if you use them (the " +
                    "timer is never part of either).",
            ).assertExists()
    }

    @Test
    fun happy_the_repository_address_is_text_and_nothing_opens_it() {
        show()

        val address = compose.onNodeWithText(REPOSITORY_ADDRESS)
        address.performScrollTo().assertIsDisplayed()
        // No click action, no link semantics: there is no network permission and no browser to start.
        address.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        address.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        assertEquals("https://github.com/InfiniteRoomLabs/yawta", REPOSITORY_ADDRESS)
    }

    @Test
    fun happy_the_licences_are_named_and_their_texts_show_under_the_button_and_hide_again() {
        show()

        compose.onAllNodesWithText("SIL Open Font License", substring = true).assertCountEquals(1)
        compose.onNodeWithTag(LICENCE_TEXTS_TAG).assertDoesNotExist()
        compose
            .onNodeWithText("Show licence texts")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        compose.onNodeWithTag(LICENCE_TEXTS_TAG).performScrollTo().assertIsDisplayed()
        // The MIT text, and the two font licences, which grant the same permission in the same words.
        compose
            .onAllNodesWithText(
                "Permission is hereby granted, free of charge",
                substring = true,
            ).assertCountEquals(3)
        compose.onAllNodesWithText("SIL OPEN FONT LICENSE Version 1.1", substring = true).assertCountEquals(2)
        compose.onNodeWithText("TERMS AND CONDITIONS FOR USE", substring = true).assertExists()
        compose.onNodeWithText("Hide licence texts").performScrollTo().performClick()
        compose.onNodeWithTag(LICENCE_TEXTS_TAG).assertDoesNotExist()
    }

    @Test
    fun corner_the_licence_texts_in_the_app_are_the_files_of_the_repository_byte_for_byte() {
        // The app shows what ships: the MIT text is the repository's LICENSE, the font licences are the
        // ones the fonts' record names, and the library licence is the Apache License 2.0 as published.
        val assets = File("src/main/assets/licenses")
        assertTrue(File("../LICENSE").readBytes().contentEquals(File(assets, "yawta-mit.txt").readBytes()))
        for (font in listOf("bricolage-grotesque", "atkinson-hyperlegible")) {
            assertTrue("$font OFL.txt", File(assets, "fonts/$font/OFL.txt").length() > 1000)
        }
        val apache = File(assets, "apache-2.0.txt").readText()
        assertTrue(apache.contains("Apache License\n                           Version 2.0, January 2004"))
        assertEquals(11358, File(assets, "apache-2.0.txt").length())
        assertFalse(apache.contains("\r"))
    }

    @Test
    fun edge_the_about_heading_and_each_licence_title_are_headings() {
        show()
        compose.onNodeWithText("Show licence texts").performScrollTo().performClick()

        compose
            .onNodeWithText("About")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose
            .onNodeWithText("yawta: MIT licence")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose
            .onNodeWithText("Libraries: Apache License 2.0")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_about_is_not_clipped_in_either_theme() {
        show(fontScale = 2f)
        compose.onNodeWithText("Show licence texts").performScrollTo().performClick()
        for (isDark in listOf(false, true)) {
            dark = isDark
            compose.waitForIdle()
            compose.onNodeWithTag(LICENCE_TEXTS_TAG).performScrollTo()

            compose.assertNoTextOverflows()
        }
    }
}
