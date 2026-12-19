package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.plan.PlanParseResult
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Spec section 5: the bundled sample and the test APK's copy are byte for byte the reference
 * sample, and the test APK's other plans are valid.
 */
class SampleAssetTest {
    @Test
    fun happy_the_bundled_sample_is_byte_identical_to_the_reference_sample() {
        // Gradle runs unit tests in the module directory.
        val asset = File("src/main/assets/sample.plan.json")
        val reference = File("../docs/reference/sample.plan.json")

        assertTrue("asset missing at ${asset.absolutePath}", asset.isFile)
        assertTrue("reference missing at ${reference.absolutePath}", reference.isFile)
        assertArrayEquals(
            "copy docs/reference/sample.plan.json to app/src/main/assets/sample.plan.json",
            reference.readBytes(),
            asset.readBytes(),
        )
    }

    @Test
    fun happy_the_end_to_end_copy_of_the_sample_is_byte_identical_to_the_reference_sample() {
        // The test APK serves this copy as a shared file (E2E-08); it never ships in the app.
        val copy = File("src/androidTest/assets/e2e/sample.plan.json")
        val reference = File("../docs/reference/sample.plan.json")

        assertTrue("copy missing at ${copy.absolutePath}", copy.isFile)
        assertArrayEquals(
            "copy docs/reference/sample.plan.json to app/src/androidTest/assets/e2e/sample.plan.json",
            reference.readBytes(),
            copy.readBytes(),
        )
    }

    @Test
    fun happy_the_end_to_end_plans_the_device_tests_import_are_valid() {
        // E2E-02, E2E-03, E2E-08 to E2E-09, and NumberInputTest write or share these; a plan the parser refuses
        // would make a device test fail for a reason that is not the app's.
        for (name in listOf("small.plan.json", "tracking.plan.json", "numbers.plan.json")) {
            val file = File("src/androidTest/assets/e2e/$name")

            val result = PlanParser.parse(file.readBytes())

            assertTrue("$name: $result", result is PlanParseResult.Valid)
        }
    }
}
