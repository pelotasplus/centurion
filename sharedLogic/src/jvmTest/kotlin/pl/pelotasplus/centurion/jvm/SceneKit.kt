package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.coroutines.Continuation
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resumeWithException
import kotlin.test.assertTrue

internal class SceneMusic : MusicSink {
    val events = mutableListOf<String>()
    override fun play(song: Int) { events += "play($song)" }
    override fun stop() { events += "stop" }
}

/** One scene on its own machine; [ticks] counts from its start. */
internal open class LiveScene(val m: GameMachine, val music: SceneMusic) {
    var ticks = 0
        private set
    var done = false
        private set
    var failure: Throwable? = null
        private set

    fun start(block: suspend GameScheduler.() -> Unit) {
        m.start {
            try {
                block()
                done = true
            } catch (e: Throwable) {
                failure = e
                throw e
            }
        }
    }

    fun tickTo(n: Int) {
        while (ticks < n) { m.tick(); ticks++ }
    }

    /** [a] is applied on tick [n], before the scene runs in it. */
    fun postAt(n: Int, a: GameAction) { tickTo(n - 1); m.post(a); tickTo(n) }

    fun finish(limit: Int = 5000): Int {
        while (!done) { assertTrue(ticks < limit, "still running after $limit ticks"); m.tick(); ticks++ }
        return ticks
    }

    /** Resumes the suspended scene with a cancellation, as a cancelled job does. */
    fun cancel() {
        val field = GameScheduler::class.java.getDeclaredField("tickWaiter").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val waiter = field.get(m.scheduler) as Continuation<Unit>
        field.set(m.scheduler, null)
        waiter.resumeWithException(CancellationException("cancelled"))
    }
}
