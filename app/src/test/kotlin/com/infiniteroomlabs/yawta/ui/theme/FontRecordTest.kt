package com.infiniteroomlabs.yawta.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Spec section 8: the bundled fonts ship with their license files, and each font file is the one
 * the record names (`assets/licenses/fonts/SOURCES.txt`: upstream path, commit, SHA-256).
 */
class FontRecordTest {
    // Gradle runs unit tests in the module directory.
    private val main = File("src/main")
    private val licenses = File(main, "assets/licenses/fonts")
    private val rows =
        File(licenses, "SOURCES.txt")
            .readLines()
            .map { line -> line.split(" | ").map { it.trim() } }
            .filter { it.size >= LICENSE_FIELDS && it.last().matches(SHA256) }

    @Test
    fun happy_every_bundled_font_file_is_recorded_with_its_digest() {
        val fonts = File(main, "res/font").listFiles().orEmpty().filter { it.extension == "ttf" }
        val recorded = rows.filter { it.size == FONT_FIELDS }.associate { it.first() to it.last() }

        assertTrue("no font file found", fonts.isNotEmpty())
        assertEquals(fonts.map { it.name }.sorted(), recorded.keys.sorted())
        for (font in fonts) {
            assertEquals(font.name, recorded.getValue(font.name), sha256(font))
        }
    }

    @Test
    fun happy_each_family_ships_its_license_text_as_recorded() {
        val licenseRows = rows.filter { it.size == LICENSE_FIELDS }

        assertEquals(2, licenseRows.size)
        for (row in licenseRows) {
            val text = File(licenses, row.first())
            assertTrue("${row.first()} missing", text.isFile)
            assertEquals(row.first(), row.last(), sha256(text))
            assertTrue("${row.first()} is not the OFL 1.1", "SIL Open Font License, Version 1.1" in text.readText())
        }
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val FONT_FIELDS = 5
        const val LICENSE_FIELDS = 4
        val SHA256 = Regex("[0-9a-f]{64}")
    }
}
