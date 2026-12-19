package pl.pelotasplus.centurion.timing

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine

/**
 * Single-threaded cooperative scheduler for one game script. The script only runs inside
 * [start] and [tick], on the caller's thread. Input reaches the script through `GameMachine`, not here.
 *
 * - [tick] (count) runs `count` single ticks, resuming a tick waiter as soon as it expires, so
 *   chained waits inside one call complete deterministically.
 * - Calling [start] or [tick] from inside the script throws [IllegalStateException].
 * - A script exception finishes the scheduler and is rethrown once from the call that resumed it.
 * - Suspending on anything other than [waitTicks] would hang, so it fails the script.
 */
class GameScheduler {
    var currentTick: Long = 0
        private set
    var isFinished: Boolean = false
        private set

    private var started = false
    private var running = false
    private var failure: Throwable? = null
    private var tickWaiter: Continuation<Unit>? = null
    private var wakeAt = 0L

    fun start(block: suspend GameScheduler.() -> Unit) {
        checkNotRunning()
        check(!started) { "Scheduler already started" }
        started = true
        drive {
            block.startCoroutine(this, Continuation(EmptyCoroutineContext) { result ->
                isFinished = true
                tickWaiter = null
                failure = result.exceptionOrNull()
            })
        }
    }

    fun tick(count: Int = 1) {
        checkNotRunning()
        require(count >= 0) { "Negative tick count $count" }
        repeat(count) {
            currentTick++
            val w = tickWaiter
            if (w != null && currentTick >= wakeAt) {
                tickWaiter = null
                drive { w.resume(Unit) }
            }
        }
    }

    suspend fun waitTicks(n: Int) {
        checkScriptRunning()
        if (n <= 0) return
        suspendCoroutine { c ->
            wakeAt = currentTick + n
            tickWaiter = c
        }
    }

    private inline fun drive(resume: () -> Unit) {
        running = true
        try {
            resume()
        } finally {
            running = false
        }
        if (!isFinished && tickWaiter == null) {
            isFinished = true
            failure = IllegalStateException("Script suspended outside the scheduler")
        }
        failure?.let {
            failure = null
            throw it
        }
    }

    private fun checkNotRunning() = check(!running) { "Re-entrant scheduler call from script" }

    private fun checkScriptRunning() =
        check(running && tickWaiter == null) { "Wait called outside the running script" }
}
