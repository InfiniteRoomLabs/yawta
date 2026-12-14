package com.infiniteroomlabs.yawta.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The text clipping check the font scale tests rely on: it must fail on clipped text, not only pass. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposeTestingTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private fun reportsClipping(): Boolean = runCatching { compose.assertNoTextOverflows() }.isFailure

    @Test
    fun happy_text_that_fits_passes() {
        compose.setContent { Box(Modifier.width(300.dp)) { Text("Fits") } }

        compose.assertNoTextOverflows()
    }

    @Test
    fun sad_a_line_wider_than_its_box_is_reported() {
        compose.setContent {
            Box(Modifier.width(40.dp)) { Text("A line far too long for its box", softWrap = false) }
        }

        assertTrue(reportsClipping())
    }

    @Test
    fun sad_lines_cut_by_a_line_limit_are_reported() {
        compose.setContent {
            Box(Modifier.width(60.dp)) { Text("Several words that wrap onto many lines", maxLines = 1) }
        }

        assertTrue(reportsClipping())
    }

    @Test
    fun sad_text_taller_than_its_box_is_reported() {
        compose.setContent {
            Box(Modifier.width(60.dp).height(10.dp)) { Text("Several words that wrap onto many lines") }
        }

        assertTrue(reportsClipping())
    }
}
