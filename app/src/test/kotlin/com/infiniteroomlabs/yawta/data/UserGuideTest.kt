package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `docs/user-guide.md` is a promise to the user, so what it can be held to is held here (Phase 10): the
 * plan it shows is one the app accepts, the files it names are there, its limits are the code's, the
 * permissions it lists are the manifest's, and the stores it describes are the stores the code has.
 */
class UserGuideTest {
    private val guide = File("../docs/user-guide.md")
    private val text = guide.readText()

    @Test
    fun happy_the_plan_the_guide_shows_is_one_the_app_accepts() {
        val json = Regex("```json\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(1)
        assertTrue("the guide shows a plan in a json block", json != null)

        val result = PlanParser.parse(checkNotNull(json).encodeToByteArray())

        assertTrue("the plan in the guide: $result", result is PlanParseResult.Valid)
    }

    @Test
    fun corner_the_plan_in_the_guide_is_not_the_sample_and_keeps_the_ids_it_says() {
        val json = Regex("```json\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL).find(text)!!.groupValues[1]
        val plan = (PlanParser.parse(json.encodeToByteArray()) as PlanParseResult.Valid).plan

        assertEquals("my-plan", plan.id)
        assertEquals("My Plan", plan.name)
        assertTrue("the guide says a plan's id may have 40 characters at most", "at most 40 characters" in text)
    }

    @Test
    fun happy_every_relative_link_and_every_file_the_guide_names_is_there() {
        for (match in Regex("\\]\\(([^)#]+)(#[^)]*)?\\)").findAll(text)) {
            val target = match.groupValues[1]
            if (target.startsWith("http")) continue
            assertTrue("$target is linked from the guide and missing", File(guide.parentFile, target).exists())
        }
        for (name in listOf("reference/plan.schema.json", "reference/sample.plan.json")) {
            assertTrue("$name is named in the guide", name in text)
        }
    }

    @Test
    fun happy_the_permissions_the_guide_lists_are_the_ones_the_manifest_requests() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val requested =
            Regex("<uses-permission[^>]*?android:name=\"([^\"]+)\"")
                .findAll(manifest)
                .map {
                    it.groupValues[1]
                }.toSet()

        assertEquals(
            setOf(
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.USE_EXACT_ALARM",
                "android.permission.SCHEDULE_EXACT_ALARM",
                "android.permission.VIBRATE",
                "android.permission.RECEIVE_BOOT_COMPLETED",
            ),
            requested,
        )
        assertTrue(!requested.any { it.endsWith("INTERNET") })
        for (word in listOf("notifications", "exact alarms", "vibration", "restarted", "no network permission")) {
            assertTrue("the guide speaks of '$word'", word in text)
        }
    }

    @Test
    fun happy_the_four_files_the_guide_names_are_the_stores_the_code_has() {
        val container = File("src/main/kotlin/com/infiniteroomlabs/yawta/AppContainer.kt").readText()
        val plans = File("src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt").readText()
        for (name in listOf("datastore/progress.json", "datastore/settings.json", "datastore/timer.json")) {
            assertTrue("$name is in the guide", "files/$name" in text)
            assertTrue("$name is a store of the code", container.contains("\"$name\""))
        }
        assertTrue("files/plan/active.json" in text)
        assertTrue(plans.contains("\"plan\"") && plans.contains("\"active.json\""))
    }

    @Test
    fun edge_what_the_guide_says_is_backed_up_is_what_the_rules_keep() {
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        for (kept in listOf("plan/active.json", "datastore/progress.json", "datastore/settings.json")) {
            assertTrue("$kept is kept by the rules", "path=\"$kept\"" in rules)
        }
        assertTrue("the timer is not in the rules' include list", "path=\"datastore/timer.json\"" !in rules)
        assertTrue("The timer is never copied" in text)
    }

    @Test
    fun edge_the_guide_is_ascii_and_every_line_is_a_paragraph() {
        assertTrue("only ASCII", text.all { it.code < 128 })
        // Not hard-wrapped: no prose line ends where a sentence goes on on the next one.
        for ((number, line) in text.lines().withIndex()) {
            if (line.length in 1..79 && !line.startsWith(" ") && !line.startsWith("|") && !line.startsWith("#") &&
                !line.startsWith("-") && !line.startsWith("```") && !line.startsWith("{") && !line.startsWith("}") &&
                !line.matches(Regex("^\\d+\\. .*")) && !line.startsWith("]") && !line.startsWith("[")
            ) {
                val next = text.lines().getOrNull(number + 1).orEmpty()
                assertTrue(
                    "line ${number + 1} looks hard-wrapped",
                    next.isEmpty() || line.endsWith(":") || line.endsWith("."),
                )
            }
        }
    }
}
