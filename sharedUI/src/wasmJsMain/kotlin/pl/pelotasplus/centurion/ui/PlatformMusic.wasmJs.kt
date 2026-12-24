@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.GameSongs
import pl.pelotasplus.centurion.audio.MUSIC_RATE
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicSchedule
import pl.pelotasplus.centurion.data.LoadResult
import kotlin.math.roundToLong

internal actual fun platformMusic(data: LoadResult): MusicPlayer {
    if (data !is LoadResult.Ready) return MusicPlayer.silent()
    val context = openAudio(MUSIC_RATE) ?: return MusicPlayer.silent()
    return MusicPlayer(GameSongs(data)::song, WebAudioOutput(context))
}

/**
 * Plays songs by Web Audio. A browser keeps the sound back until the player's first click or key: the device's clock
 * stands still until then, and the song starts from its beginning. In a hidden tab the game stands still, and so does
 * the song.
 */
private class WebAudioOutput private constructor(private val context: JsAny, private val schedule: MusicSchedule) : MusicOutput by schedule {
    constructor(context: JsAny) : this(
        context,
        MusicSchedule({ (time(context) * MUSIC_RATE).roundToLong() }) { block, at ->
            val buffer = newBuffer(context, block.size, MUSIC_RATE)
            val samples = samplesOf(buffer)
            for (i in block.indices) put(samples, i, block[i] / 32768f)
            playAt(context, buffer, at.toDouble() / MUSIC_RATE)
        },
    )

    private val end = keepRunning(context, PUMP_MILLIS) { schedule.pump() }

    override fun close() {
        schedule.close()
        call(end)
    }

    private companion object {
        const val PUMP_MILLIS = 40
    }
}

/** Null: this browser has none. */
private fun openAudio(rate: Int): JsAny? = js(
    """{
    try { return new (window.AudioContext || window.webkitAudioContext)({ sampleRate: rate }); } catch (e) { return null; }
}""",
)

private fun time(context: JsAny): Double = js("context.currentTime")

private fun newBuffer(context: JsAny, frames: Int, rate: Int): JsAny = js("context.createBuffer(1, frames, rate)")

private fun samplesOf(buffer: JsAny): JsAny = js("buffer.getChannelData(0)")

private fun put(samples: JsAny, index: Int, value: Float): Unit = js("{ samples[index] = value; }")

private fun playAt(context: JsAny, buffer: JsAny, seconds: Double): Unit = js(
    """{
    const source = context.createBufferSource();
    source.buffer = buffer;
    source.connect(context.destination);
    source.start(seconds);
}""",
)

/** Calls [pump] again and again; the sound runs while the page is seen, once the player has done something. Returns what ends it. */
private fun keepRunning(context: JsAny, millis: Int, pump: () -> Unit): JsAny = js(
    """{
    const timer = setInterval(pump, millis);
    const follow = () => {
        const change = document.hidden ? context.suspend() : context.resume();
        change.catch(() => {});
    };
    const wake = () => { if (context.state !== 'running') follow(); };
    const gestures = ['pointerdown', 'pointerup', 'keydown'];
    for (const name of gestures) window.addEventListener(name, wake, true);
    document.addEventListener('visibilitychange', follow);
    return () => {
        clearInterval(timer);
        for (const name of gestures) window.removeEventListener(name, wake, true);
        document.removeEventListener('visibilitychange', follow);
        context.close().catch(() => {});
    };
}""",
)

private fun call(action: JsAny): Unit = js("{ action(); }")
