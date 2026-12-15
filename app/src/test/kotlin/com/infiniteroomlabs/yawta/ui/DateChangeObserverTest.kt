package com.infiniteroomlabs.yawta.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The day rollover receiver (spec F-16): registered at run time and not exported while its
 * lifecycle is started, it calls back for the four date and time broadcasts and for nothing else.
 */
@RunWith(AndroidJUnit4::class)
class DateChangeObserverTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    private var calls = 0

    private val owner =
        object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }

    private fun observe() = owner.registry.addObserver(DateChangeObserver(application) { calls++ })

    private fun ours() =
        shadowOf(application).registeredReceivers.filter {
            it.intentFilter.hasAction(Intent.ACTION_TIME_TICK)
        }

    private fun send(action: String) {
        application.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun happy_while_started_each_date_and_time_broadcast_reads_the_clock_again() {
        observe()
        owner.registry.currentState = Lifecycle.State.STARTED
        assertEquals("becoming visible reads the clock", 1, calls)

        DateChangeObserver.ACTIONS.forEach(::send)

        assertEquals(1 + 4, calls)
    }

    @Test
    fun happy_the_receiver_is_registered_at_run_time_and_not_exported() {
        observe()
        owner.registry.currentState = Lifecycle.State.RESUMED

        val registered = ours().single()

        assertTrue("not exported", registered.flags and Context.RECEIVER_NOT_EXPORTED != 0)
        assertEquals("not exported", 0, registered.flags and Context.RECEIVER_EXPORTED)
        assertEquals(
            DateChangeObserver.ACTIONS,
            (0 until registered.intentFilter.countActions())
                .map {
                    registered.intentFilter.getAction(it)
                }.toSet(),
        )
    }

    @Test
    fun sad_the_intent_filter_lets_no_other_broadcast_reach_the_receiver() {
        // What this proves is the filter: the receiver itself calls back for whatever reaches it.
        observe()
        owner.registry.currentState = Lifecycle.State.STARTED

        send(Intent.ACTION_BATTERY_LOW)
        send(Intent.ACTION_LOCALE_CHANGED)

        assertEquals(1, calls)
    }

    @Test
    fun edge_once_stopped_the_receiver_is_gone_and_a_broadcast_reads_nothing() {
        observe()
        owner.registry.currentState = Lifecycle.State.STARTED
        owner.registry.currentState = Lifecycle.State.CREATED

        send(Intent.ACTION_TIME_CHANGED)

        assertEquals(emptyList<Any>(), ours())
        assertEquals(1, calls)
    }

    @Test
    fun edge_started_again_it_reads_the_clock_and_listens_again() {
        observe()
        owner.registry.currentState = Lifecycle.State.STARTED
        owner.registry.currentState = Lifecycle.State.CREATED

        owner.registry.currentState = Lifecycle.State.STARTED
        send(Intent.ACTION_TIMEZONE_CHANGED)

        assertEquals(3, calls)
        assertEquals(1, ours().size)
    }
}
