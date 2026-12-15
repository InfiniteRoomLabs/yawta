package com.infiniteroomlabs.yawta.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/**
 * The scopes the stores of one test run in. DataStore allows one active store for a file, and a
 * store lives as long as its scope, so a test ends the scopes ([end]) to stand in for process
 * death before it makes a second store over the same file, and the rule ends whatever is left
 * when the test is over.
 */
class StoreScopes : ExternalResource() {
    private val made = mutableListOf<CoroutineScope>()

    /** The scopes made and not yet ended, oldest first. */
    val all: List<CoroutineScope> get() = made.toList()

    /** A scope of its own on [dispatcher], as the app container makes the one its stores share. */
    fun newScope(dispatcher: CoroutineDispatcher = Dispatchers.IO): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatcher).also { made += it }

    /** Ends every scope made so far, as process death ends them, and waits until it is done. */
    fun end() =
        runBlocking {
            made.forEach { it.coroutineContext.job.cancelAndJoin() }
            made.clear()
        }

    override fun after() = end()
}
