package com.infiniteroomlabs.yawta.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Spec section 6 ("Backup") and section 7: what cloud backup and device transfer keep and leave out,
 * read from the two rule files the manifest names. The platform has no wildcard in a path
 * (developer.android.com, "Back up user data with Auto Backup"), so what is kept is an include list
 * and every other file the app makes is left out; these tests ask of each file the app can have on
 * disk whether the rules would carry it. The real backup and restore on an emulator is
 * `mise run mt:backup`.
 */
class BackupRulesTest {
    /** What one rule section says: its includes and excludes, each as `domain:path`. */
    private data class Rules(
        val includes: List<String>,
        val excludes: List<String>,
    ) {
        /** Whether a file under `files/` is carried: named by an include (or under one) and by no exclude. */
        fun carries(path: String): Boolean = includes.any { covers(it, path) } && excludes.none { covers(it, path) }

        private fun covers(
            rule: String,
            path: String,
        ): Boolean {
            val (domain, rulePath) = rule.split(':', limit = 2)
            return domain == "file" && (path == rulePath || path.startsWith("$rulePath/"))
        }
    }

    private fun parse(
        name: String,
        section: String?,
    ): Rules {
        val file = File("src/main/res/xml/$name")
        assertTrue("missing ${file.absolutePath}", file.isFile)
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val root = factory.newDocumentBuilder().parse(file).documentElement
        val scope =
            if (section == null) {
                root
            } else {
                val found = root.getElementsByTagName(section)
                assertEquals("$name must have exactly one <$section>", 1, found.length)
                found.item(0) as Element
            }

        fun rules(tag: String): List<String> {
            val nodes = scope.getElementsByTagName(tag)
            return (0 until nodes.length).map {
                val element = nodes.item(it) as Element
                "${element.getAttribute("domain")}:${element.getAttribute("path")}"
            }
        }
        return Rules(rules("include"), rules("exclude"))
    }

    private val sections =
        mapOf(
            "cloud backup" to parse("data_extraction_rules.xml", "cloud-backup"),
            "device transfer" to parse("data_extraction_rules.xml", "device-transfer"),
            "Android 11 and earlier" to parse("backup_rules.xml", null),
        )

    @Test
    fun happy_the_plan_the_progress_and_the_settings_are_carried() {
        for ((name, rules) in sections) {
            for (path in listOf("plan/active.json", "datastore/progress.json", "datastore/settings.json")) {
                assertTrue("$name must carry $path", rules.carries(path))
            }
        }
    }

    @Test
    fun happy_the_timer_the_set_aside_plan_and_the_reset_notice_are_left_out() {
        for ((name, rules) in sections) {
            for (path in listOf("plan/active.json.bad", "datastore/timer.json", "datastore/reset")) {
                assertFalse("$name must leave out $path", rules.carries(path))
            }
        }
    }

    @Test
    fun edge_the_temporary_files_of_an_interrupted_write_are_left_out() {
        // A path takes no wildcard, so these are left out by the include list, not by a pattern: a
        // rule that names a whole directory would carry every one of them. The plan store's name is
        // active-<unique>.json.tmp; DataStore writes <file>.tmp beside the file it replaces.
        val temporary =
            listOf(
                "plan/active-8392017465.json.tmp",
                "plan/active-0.json.tmp",
                "datastore/progress.json.tmp",
                "datastore/settings.json.tmp",
                "datastore/timer.json.tmp",
            )
        for ((name, rules) in sections) {
            for (path in temporary) {
                assertFalse("$name must leave out $path", rules.carries(path))
            }
        }
    }

    @Test
    fun edge_a_file_no_rule_names_is_left_out() {
        // The list is closed: a store a later phase adds is carried only once a rule names it.
        for ((name, rules) in sections) {
            for (path in listOf("datastore", "plan", "datastore/other.json", "notes.txt", "plan/active.json2")) {
                assertFalse("$name must leave out $path", rules.carries(path))
            }
        }
    }

    @Test
    fun corner_no_rule_uses_a_wildcard_a_parent_directory_or_another_domain() {
        for ((name, rules) in sections) {
            for (rule in rules.includes + rules.excludes) {
                val (domain, path) = rule.split(':', limit = 2)
                assertEquals("$name: $rule must be in the file domain", "file", domain)
                assertTrue("$name: $rule must name a path", path.isNotEmpty())
                assertTrue("$name: $rule must not hold a wildcard", path.none { it in "*?[]{}" })
                assertFalse("$name: $rule must not leave the files directory", path.contains(".."))
                assertFalse("$name: $rule must be relative", path.startsWith("/"))
            }
        }
    }

    @Test
    fun happy_the_three_sections_say_the_same() {
        val cloud = sections.getValue("cloud backup")
        assertEquals(cloud, sections.getValue("device transfer"))
        assertEquals(cloud, sections.getValue("Android 11 and earlier"))
    }

    @Test
    fun happy_no_section_holds_the_backup_back_on_a_phone_without_a_screen_lock() {
        // K-20: backup is on. disableIfNoEncryptionCapabilities would leave a phone without a screen lock
        // with no cloud copy on Android 12 and later only (the Android 11 file cannot say it), which
        // narrows that decision (spec section 6, Phase 10 review gate).
        val root =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(File("src/main/res/xml/data_extraction_rules.xml"))
                .documentElement
        val cloud = root.getElementsByTagName("cloud-backup").item(0) as Element
        val transfer = root.getElementsByTagName("device-transfer").item(0) as Element
        assertEquals("", cloud.getAttribute("disableIfNoEncryptionCapabilities"))
        assertEquals("", transfer.getAttribute("disableIfNoEncryptionCapabilities"))
    }

    @Test
    fun happy_the_manifest_names_both_rule_files() {
        val manifest = File("src/main/AndroidManifest.xml")
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val application =
            factory
                .newDocumentBuilder()
                .parse(
                    manifest,
                ).getElementsByTagName("application")
                .item(0) as Element
        val android = "http://schemas.android.com/apk/res/android"
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
        assertEquals("true", application.getAttributeNS(android, "allowBackup"))
    }

    @Test
    fun corner_the_names_in_the_rules_are_the_names_the_code_writes() {
        // The stores' names are private constants; a rename there must show here, or a store would
        // fall out of the backup with every test green.
        val container = File("src/main/kotlin/com/infiniteroomlabs/yawta/AppContainer.kt").readText()
        val plans = File("src/main/kotlin/com/infiniteroomlabs/yawta/data/PlanStore.kt").readText()
        for (name in listOf(
            "datastore/progress.json",
            "datastore/settings.json",
            "datastore/timer.json",
            "datastore/reset",
        )) {
            assertTrue("AppContainer no longer names $name", container.contains("\"$name\""))
        }
        for (name in listOf("plan", "active.json", "active.json.bad", "active-", ".json.tmp")) {
            assertTrue("PlanStore no longer names $name", plans.contains("= \"$name\""))
        }
    }
}
