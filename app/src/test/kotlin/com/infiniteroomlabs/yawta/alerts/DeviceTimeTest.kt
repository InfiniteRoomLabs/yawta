package com.infiniteroomlabs.yawta.alerts

import android.content.Context
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The device's elapsed time, boot count, and vibrator as the timer reads and uses them (spec F-10, section 6). */
@RunWith(AndroidJUnit4::class)
class DeviceTimeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun happy_the_boot_count_is_the_system_s_and_none_when_it_is_missing() {
        assertNull(systemBootCount(context.contentResolver).current())

        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, BOOTS)

        assertEquals(BOOTS, systemBootCount(context.contentResolver).current())
    }

    @Test
    fun happy_the_elapsed_time_is_the_system_s_since_boot() {
        assertEquals(SystemClock.elapsedRealtime(), systemElapsedTime.nowMs())
    }

    @Test
    fun happy_the_end_vibrates_once_for_two_hundred_milliseconds() {
        val vibrator = context.getSystemService(Vibrator::class.java)

        vibrateOnce(context)

        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(200L, shadowOf(vibrator).milliseconds)
    }

    @Test
    fun edge_a_device_without_a_vibrator_is_not_asked_to_vibrate() {
        val vibrator = context.getSystemService(Vibrator::class.java)
        shadowOf(vibrator).setHasVibrator(false)

        vibrateOnce(context)

        assertFalse(shadowOf(vibrator).isVibrating)
    }

    private companion object {
        const val BOOTS = 7
    }
}
