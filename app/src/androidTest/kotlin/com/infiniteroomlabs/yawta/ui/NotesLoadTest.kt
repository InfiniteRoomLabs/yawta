package com.infiniteroomlabs.yawta.ui

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.ui.notes.NOTES_LIST_TAG
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File

/**
 * The Notes screen with the most a valid plan may hold, measured on the device (Phase 4 security
 * advisory 9): twelve sections of fifty bulleted blocks of thirty entries each, about 18000 texts
 * in a plan that fits the size limit. Hostile input is measured where it runs: the desktop JVM
 * says nothing about how long a phone takes to compose it. The plan is written to the app's files
 * as an earlier import would have left it; the app is started with its launcher intent.
 */
@RunWith(AndroidJUnit4::class)
class NotesLoadTest {
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val activeFile get() = File(context.filesDir, "plan/active.json")

    @Before
    fun startWithTheCrowdedPlan() {
        val text = crowdedPlan()
        assertTrue("the plan fits the size limit (${text.length})", text.length <= PlanRules.MAX_BYTES)
        assertTrue(PlanParser.parse(text.encodeToByteArray()) is PlanParseResult.Valid)
        activeFile.parentFile?.mkdirs()
        activeFile.writeText(text)
    }

    @After
    fun leaveTheSample() {
        activeFile.delete()
    }

    @Test
    fun raging_every_section_of_the_most_crowded_notes_appears_within_seconds() {
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        // The start comes first: the plan is read and parsed on every start, and until it shows
        // Settings, and with it "Restore sample plan", cannot be reached (QA, Phase 5).
        val started = SystemClock.elapsedRealtime()
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(PLAN_NAME).fetchSemanticsNodes().isNotEmpty() }
        val toPlan = SystemClock.elapsedRealtime() - started
        Log.i("NotesLoad", "launch to the plan's name: $toPlan milliseconds")
        assertTrue("launch to the plan's name took $toPlan ms (bound $START_LIMIT_MS)", toPlan < START_LIMIT_MS)
        val opening = measure { compose.onNode(hasText("Notes") and hasClickAction()).performClick() }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText("Section 1").fetchSemanticsNodes().isNotEmpty() }
        val timings = mutableListOf("open=$opening")
        for (section in 2..SECTIONS) {
            timings += "section$section=${measure { scrollToSection(section) }}"
        }
        Log.i("NotesLoad", timings.joinToString(" ") + " (milliseconds)")
        val slowest = timings.maxOf { it.substringAfter('=').toLong() }
        assertTrue("the slowest step took $slowest ms: $timings", slowest < LIMIT_MS)
    }

    /** Jumps to the title of section [number], as a fling to a far place in the list would end. */
    private fun scrollToSection(number: Int) {
        compose.onNodeWithTag(NOTES_LIST_TAG).performScrollToIndex((number - 1) * (1 + BLOCKS))
        compose.waitUntil(
            TIMEOUT_MS,
        ) { compose.onAllNodesWithText("Section $number").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun measure(step: () -> Unit): Long {
        val start = SystemClock.elapsedRealtime()
        step()
        compose.waitForIdle()
        return SystemClock.elapsedRealtime() - start
    }

    /** The small test plan with [SECTIONS] note sections of [BLOCKS] bulleted blocks of [ENTRIES] entries. */
    private fun crowdedPlan(): String {
        val small =
            instrumentation.context.assets
                .open("e2e/small.plan.json")
                .use { Json.parseToJsonElement(it.readBytes().decodeToString()) } as JsonObject
        val entry = buildJsonObject { put("text", "x") }
        val block =
            buildJsonObject {
                put("type", "bulleted")
                put("entries", JsonArray(List(ENTRIES) { entry }))
            }
        val sections =
            buildJsonArray {
                repeat(SECTIONS) { index ->
                    add(
                        buildJsonObject {
                            put("title", "Section ${index + 1}")
                            put("blocks", JsonArray(List(BLOCKS) { block }))
                        },
                    )
                }
            }
        return JsonObject(small + ("notes" to sections) + ("name" to JsonPrimitive(PLAN_NAME))).toString()
    }

    private companion object {
        const val PLAN_NAME = "Crowded Notes Plan"
        const val SECTIONS = 12
        const val BLOCKS = 50
        const val ENTRIES = 30
        const val TIMEOUT_MS = 120_000L

        // A section that takes seconds is the finding; this only bounds a hung run.
        const val LIMIT_MS = 5_000L

        // Generous: QA measured 10 to 14.5 seconds for the first start in a process on the
        // emulator with the largest plans, a debuggable build; a release build is carried to
        // Phase 10 (docs/progress.md). This catches a start that takes minutes, as in Phase 4.
        const val START_LIMIT_MS = 30_000L
    }
}
