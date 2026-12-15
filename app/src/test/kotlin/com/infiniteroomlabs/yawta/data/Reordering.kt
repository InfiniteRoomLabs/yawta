package com.infiniteroomlabs.yawta.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * A dispatcher over [Dispatchers.IO] that, once [holdNext] is called, keeps the next task
 * dispatched from that thread and runs it after the one that follows it, or when [release] is
 * called: what a busy pool may do to two writes asked for one after the other.
 */
internal class Reordering : CoroutineDispatcher() {
    private var holdOn: Thread? = null
    private var held: Runnable? = null

    @Synchronized
    fun holdNext() {
        holdOn = Thread.currentThread()
    }

    @Synchronized
    fun release() {
        holdOn = null
        held?.let { Dispatchers.IO.dispatch(EmptyCoroutineContext, it) }
        held = null
    }

    @Synchronized
    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        val first = held
        when {
            first != null -> {
                held = null
                holdOn = null
                Dispatchers.IO.dispatch(context) {
                    block.run()
                    first.run()
                }
            }

            holdOn === Thread.currentThread() -> {
                held = block
            }

            else -> {
                Dispatchers.IO.dispatch(context, block)
            }
        }
    }
}
