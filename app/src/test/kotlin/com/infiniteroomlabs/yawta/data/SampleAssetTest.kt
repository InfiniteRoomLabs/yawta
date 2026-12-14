package com.infiniteroomlabs.yawta.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Spec section 5: the bundled sample plan is byte for byte `docs/reference/sample.plan.json`. */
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
}
