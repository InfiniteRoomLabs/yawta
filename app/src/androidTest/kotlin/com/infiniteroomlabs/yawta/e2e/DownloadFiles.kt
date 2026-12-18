package com.infiniteroomlabs.yawta.e2e

import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException

/**
 * Files the end-to-end tests of the system picker and of the Files app put where those apps list
 * them: the device's Downloads folder, through MediaStore, so the system indexes them at once (a
 * file pushed with adb is listed in Downloads but not in the picker's Recent). The instrumentation
 * runs in the app's process, so the app owns what it creates and may delete it without any
 * permission; a test removes every file it created, and its name is unique to the run, so a file an
 * earlier run could not remove (another owner after a reinstall) is never what a test finds. A file
 * is pending until it is written, and the row of a failed write is deleted; a run killed in the
 * middle of a test can still leave its `yawta-e2e-*.json` in Downloads (TESTING.md).
 */
object DownloadFiles {
    /** A file a test created: the name the picker and the Files app list, and its MediaStore row. */
    class Created(
        val name: String,
        val uri: Uri,
    )

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    /** Writes [bytes] to a new JSON file in Downloads named `yawta-e2e-<label>-<time>.json`. */
    fun create(
        label: String,
        bytes: ByteArray,
    ): Created {
        val name = "yawta-e2e-$label-${System.currentTimeMillis()}.json"
        val resolver = instrumentation.targetContext.contentResolver
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                // Pending until it is written: no other app lists a half-written file, and one a failed
                // write leaves is removed below.
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        val uri =
            checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)) { "no row for $name" }
        try {
            checkNotNull(resolver.openOutputStream(uri)) { "cannot write $name" }.use { it.write(bytes) }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            check(resolver.update(uri, done, null, null) == 1) { "cannot publish $name" }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        } catch (e: IllegalStateException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return Created(name, uri)
    }

    /** Deletes a file the test created (the row and the file); a file already gone is no error. */
    fun remove(file: Created) {
        instrumentation.targetContext.contentResolver.delete(file.uri, null, null)
    }

    /** The bytes of a file in the test APK's assets (`e2e/...`). */
    fun testApkAsset(path: String): ByteArray =
        instrumentation.context.assets
            .open(path)
            .use { it.readBytes() }

    /** The bytes of a file in the app's own assets (the bundled sample plan). */
    fun appAsset(path: String): ByteArray =
        instrumentation.targetContext.assets
            .open(path)
            .use { it.readBytes() }
}
