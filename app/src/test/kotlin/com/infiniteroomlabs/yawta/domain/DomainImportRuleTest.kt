package com.infiniteroomlabs.yawta.domain

import com.infiniteroomlabs.yawta.AppContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Spec section 9: `domain` imports neither `android.*` nor `androidx.*`. The
 * rule has two halves. It reads the constant pool of every compiled class, so
 * a fully qualified reference without an import is caught too; and it reads
 * the sources, because the compiler inlines a compile-time constant such as
 * `AlarmManager.RTC_WAKEUP` and the class file then never names its type. A
 * control runs both scans over `ui`, which must name Android types, so an
 * empty scan cannot pass for the wrong reason.
 */
class DomainImportRuleTest {
    @Test
    fun happy_domain_classes_reference_neither_android_nor_androidx() {
        val violations = classViolations(DOMAIN_PATH)

        assertEquals("domain classes must not use android.* or androidx.*", emptyList<String>(), violations)
    }

    @Test
    fun happy_domain_sources_name_neither_android_nor_androidx() {
        val violations = sourceViolations(DOMAIN_PATH)

        assertEquals("domain sources must not name android.* or androidx.*", emptyList<String>(), violations)
    }

    @Test
    fun sad_the_domain_scans_read_classes_and_sources_so_an_empty_scan_cannot_pass() {
        // Spec section 9 callout: from Phase 4 `domain` has code, so a scan that finds no class
        // file or no source (a moved package, a changed output layout) must fail, not pass.
        val classes = compiledClasses(DOMAIN_PATH).map { it.first }
        val sources = domainSources()

        assertTrue("no class read under $DOMAIN_PATH", classes.any { it.endsWith("/plan/PlanParser.class") })
        assertTrue("no class read under $DOMAIN_PATH/schedule", classes.any { "/schedule/" in it })
        assertTrue("no class read under $DOMAIN_PATH/progress", classes.any { it.endsWith("/progress/Tracking.class") })
        assertTrue("no source read under $DOMAIN_PATH/progress", sources.any { it.endsWith("/progress/Tracking.kt") })
        assertTrue("no source read under $DOMAIN_PATH: $sources", sources.any { it.endsWith("/plan/PlanParser.kt") })
    }

    @Test
    fun sad_both_scans_report_the_android_types_the_ui_package_uses() {
        val classes = classViolations(UI_PATH)
        val sources = sourceViolations(UI_PATH)

        assertTrue("class scan missed it: $classes", classes.any { "androidx/activity/ComponentActivity" in it })
        assertTrue("source scan missed it: $sources", sources.any { "androidx.activity.ComponentActivity" in it })
    }

    /** Every Android type named in the constant pools of a package's compiled classes. */
    private fun classViolations(packagePath: String): List<String> =
        compiledClasses(packagePath).flatMap { (name, bytes) ->
            constantPoolStrings(bytes)
                .filter { ANDROID_TYPE.containsMatchIn(it) && it !in COMPILER_INSERTED }
                .map { "$name -> $it" }
        }

    /** Every `android.` or `androidx.` name in a package's Kotlin and Java sources, comments included. */
    private fun sourceViolations(packagePath: String): List<String> =
        sourceFiles(packagePath).flatMap { file ->
            file.readLines().withIndex().flatMap { (index, line) ->
                val at = "${file.invariantSeparatorsPath}:${index + 1}"
                ANDROID_NAME.findAll(line).map { "$at: ${it.value}" }.toList()
            }
        }

    /** The domain's source files, as paths. */
    private fun domainSources(): List<String> = sourceFiles(DOMAIN_PATH).map { it.invariantSeparatorsPath }

    /** The Kotlin and Java sources of a package under `src/main`. */
    private fun sourceFiles(packagePath: String): List<File> {
        // Gradle runs unit tests in the module directory.
        val sources = File("src/main")
        assertTrue("main sources not found at ${sources.absolutePath}", sources.isDirectory)
        return sources
            .walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") }
            .filter { "$packagePath/" in it.relativeTo(sources).invariantSeparatorsPath }
            .toList()
    }

    /** Every class file under a package of the app's main output. */
    private fun compiledClasses(packagePath: String): List<Pair<String, ByteArray>> {
        // Any main class locates the main output; AppContainer is one.
        val codeSource = AppContainer::class.java.protectionDomain?.codeSource
        val location = requireNotNull(codeSource?.location) { "the main classes have no code source" }
        val root = File(location.toURI())
        assertTrue("main classes not found at $root", root.exists())
        return if (root.isDirectory) {
            root
                .resolve(packagePath)
                .walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .map { it.relativeTo(root).invariantSeparatorsPath to it.readBytes() }
                .toList()
        } else {
            ZipFile(root).use { jar ->
                jar
                    .entries()
                    .asSequence()
                    .filter { it.name.startsWith("$packagePath/") && it.name.endsWith(".class") }
                    .map { entry -> entry.name to jar.getInputStream(entry).use { it.readBytes() } }
                    .toList()
            }
        }
    }

    /** The UTF-8 entries of a class file's constant pool (JVMS 4.4). */
    private fun constantPoolStrings(bytes: ByteArray): List<String> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        check(input.readInt() == CLASS_MAGIC) { "not a class file" }
        input.skipBytes(4) // minor and major version
        val count = input.readUnsignedShort()
        val strings = mutableListOf<String>()
        var index = 1
        while (index < count) {
            when (val tag = input.readUnsignedByte()) {
                1 -> {
                    strings += input.readUTF()
                }

                3, 4 -> {
                    input.skipBytes(4)
                }

                5, 6 -> {
                    input.skipBytes(8)
                    index++ // long and double take two slots
                }

                7, 8, 16, 19, 20 -> {
                    input.skipBytes(2)
                }

                15 -> {
                    input.skipBytes(3)
                }

                9, 10, 11, 12, 17, 18 -> {
                    input.skipBytes(4)
                }

                else -> {
                    error("unknown constant pool tag $tag")
                }
            }
            index++
        }
        return strings
    }

    private companion object {
        const val DOMAIN_PATH = "com/infiniteroomlabs/yawta/domain"
        const val UI_PATH = "com/infiniteroomlabs/yawta/ui"
        const val CLASS_MAGIC = 0xCAFEBABE.toInt()

        // An internal class name or a descriptor that names an Android type.
        val ANDROID_TYPE = Regex("""(^|[L\[(;])androidx?/""")

        // A qualified name in source that starts with android. or androidx.
        val ANDROID_NAME = Regex("""(?<![\w.])androidx?\.[A-Za-z_][\w.]*""")

        // The Compose compiler plugin runs on the whole module and marks every
        // class with this class-file-only annotation. The source never names
        // it, and nothing loads it at run time.
        val COMPILER_INSERTED = setOf("Landroidx/compose/runtime/internal/StabilityInferred;")
    }
}
