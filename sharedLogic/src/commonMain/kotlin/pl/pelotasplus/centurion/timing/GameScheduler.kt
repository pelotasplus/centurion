package pl.pelotasplus.centurion.timing

import pl.pelotasplus.centurion.input.GameAction

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine

/** Provisional; new code posts [GameAction]s. */
sealed interface GameInput {
    @Deprecated("Use GameInput.Action / GameMachine.post")
    data class Key(val code: Int) : GameInput

    data class Action(val action: GameAction) : GameInput
}

/**
 * Single-threaded cooperative scheduler for one game script. The script only runs inside
 * [start], [tick] and [submit], on the caller's thread.
 *
 * - [tick] (count) runs `count` single ticks, resuming a tick waiter as soon as it expires, so
 *   chained waits inside one call complete deterministically.
 * - Calling [start], [tick] or [submit] from inside the script throws [IllegalStateException].
 * - Input is queued FIFO until awaited and dropped when the script finishes; [submit] after that is ignored.
 * - A script exception finishes the scheduler and is rethrown once from the call that resumed it.
 * - Suspending on anything other than [waitTicks]/[awaitInput] would hang, so it fails the script.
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
    private var inputWaiter: Continuation<GameInput>? = null
    private val inputs = ArrayDeque<GameInput>()

    fun isWaitingForInput(): Boolean = inputWaiter != null

    fun start(block: suspend GameScheduler.() -> Unit) {
        checkNotRunning()
        check(!started) { "Scheduler already started" }
        started = true
        drive {
            block.startCoroutine(this, Continuation(EmptyCoroutineContext) { result ->
                isFinished = true
                tickWaiter = null
                inputWaiter = null
                inputs.clear()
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

    fun submit(event: GameInput) {
        checkNotRunning()
        if (isFinished) return
        val w = inputWaiter
        if (w == null) {
            inputs.addLast(event)
        } else {
            inputWaiter = null
            drive { w.resume(event) }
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

    suspend fun awaitInput(): GameInput {
        checkScriptRunning()
        inputs.removeFirstOrNull()?.let { return it }
        return suspendCoroutine { c -> inputWaiter = c }
    }

    private inline fun drive(resume: () -> Unit) {
        running = true
        try {
            resume()
        } finally {
            running = false
        }
        if (!isFinished && tickWaiter == null && inputWaiter == null) {
            isFinished = true
            inputs.clear()
            failure = IllegalStateException("Script suspended outside the scheduler")
        }
        failure?.let {
            failure = null
            throw it
        }
    }

    private fun checkNotRunning() = check(!running) { "Re-entrant scheduler call from script" }

    private fun checkScriptRunning() =
        check(running && tickWaiter == null && inputWaiter == null) { "Wait called outside the running script" }
}
