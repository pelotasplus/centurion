package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MUSIC_RATE
import pl.pelotasplus.centurion.audio.MusicOutput
import pl.pelotasplus.centurion.audio.MusicSource
import pl.pelotasplus.centurion.audio.TrackMixer
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** An open sound device that takes mono 16-bit little-endian samples at [MUSIC_RATE]. */
interface AudioLine {
    /** Waits for room, but not for good. Returns the bytes taken: fewer than [count] means that the device is lost. */
    fun write(bytes: ByteArray, count: Int): Int
    fun close()
}

/**
 * Plays songs on the desktop's sound device.
 *
 * The callers only leave their wishes under [lock]. The thread `centurion-music` collects them before each block
 * and does the rest: it alone uses the mixer, the songs and the line. So no caller waits for a device or a chip.
 *
 * With nothing to play it closes the line and sleeps. A device that is lost silences the song; the next [start]
 * tries again.
 */
class JavaSoundOutput(private val openLine: () -> AudioLine? = ::openDefaultLine) : MusicOutput {
    /** A change of song; null: silence. */
    private class Cue(val song: MusicSource?)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    // The wishes, under the lock. Only the last cue counts.
    private var news = false
    private var cue: Cue? = null
    private var paused = false
    private var gain = 1f
    private var closed = false

    // The thread's own.
    private var mixer = TrackMixer()
    private var line: AudioLine? = null
    private var quietBlocks = 0
    private val samples = ShortArray(BLOCK)
    private val bytes = ByteArray(2 * BLOCK)

    internal val thread = thread(isDaemon = true, name = "centurion-music") { run() }

    override fun start(song: MusicSource) = tell { cue = Cue(song) }
    override fun stop() = tell { cue = Cue(null) }
    override fun setPaused(on: Boolean) = tell { paused = on }
    override fun setGain(gain: Float) = tell { this.gain = gain }
    override fun close() = tell { closed = true }

    private fun tell(wish: () -> Unit) = lock.withLock {
        wish()
        news = true
        changed.signal()
    }

    private fun run() {
        try {
            while (takeWishes()) {
                when {
                    !mixer.idle -> { quietBlocks = 0; playBlock() }
                    // Behind the fade, silence for longer than the device's buffer: closing the line cuts nothing.
                    line != null -> if (quietBlocks++ < QUIET_BLOCKS) playBlock() else closeLine()
                }
            }
        } finally {
            closeLine()
        }
    }

    /** Sleeps while there is nothing to do. False: closed. */
    private fun takeWishes(): Boolean = lock.withLock {
        while (!news && mixer.idle && line == null) changed.awaitUninterruptibly()
        news = false
        cue?.let { if (it.song != null) mixer.start(it.song) else mixer.stop() }
        cue = null
        mixer.paused = paused
        mixer.gain = gain
        !closed
    }

    private fun playBlock() {
        val open = line ?: openOrNull().also { line = it }
        mixer.render(samples)
        for (i in samples.indices) {
            bytes[2 * i] = samples[i].toByte()
            bytes[2 * i + 1] = (samples[i].toInt() shr 8).toByte()
        }
        if (open == null || !open.takes(bytes)) loseLine()
    }

    /** Java Sound throws several kinds of exceptions for a missing or lost device: any of them means silence. */
    private fun openOrNull(): AudioLine? = try { openLine() } catch (_: Exception) { null }

    private fun AudioLine.takes(bytes: ByteArray) =
        try { write(bytes, bytes.size) == bytes.size } catch (_: Exception) { false }

    /** The song is dropped, or each block would try to open the device again. */
    private fun loseLine() {
        closeLine()
        mixer = TrackMixer() // takeWishes gives it the pause and the gain
    }

    private fun closeLine() {
        try { line?.close() } catch (_: Exception) {}
        line = null
    }

    private companion object {
        /** 10 ms. */
        const val BLOCK = MUSIC_RATE / 100

        /** 1 s: a song that follows soon finds the line still open. */
        const val QUIET_BLOCKS = 100
    }
}

/** The system's default device, in mono or else in stereo; null if there is none. */
internal fun openDefaultLine(): AudioLine? = openDevice(channels = 1) ?: openDevice(channels = 2)

private const val BUFFER_FRAMES = MUSIC_RATE * 80 / 1000

private fun openDevice(channels: Int): AudioLine? {
    val format = AudioFormat(MUSIC_RATE.toFloat(), 16, channels, true, false)
    var line: SourceDataLine? = null
    return try {
        line = AudioSystem.getSourceDataLine(format)
        line.open(format, BUFFER_FRAMES * format.frameSize)
        line.start()
        DeviceLine(line, channels)
    } catch (_: Exception) {
        line?.close()
        null
    }
}

/**
 * Never lets [line] block, as it would do for good when its device is gone: it writes only what there is room for,
 * and gives up when there was none for [patienceMillis].
 */
internal class DeviceLine(
    private val line: SourceDataLine,
    private val channels: Int,
    private val patienceMillis: Long = 500,
) : AudioLine {
    override fun write(bytes: ByteArray, count: Int): Int {
        val data = if (channels == 1) bytes else ByteArray(count * channels) { bytes[it / (2 * channels) * 2 + it % 2] }
        val size = count * channels
        val frameSize = 2 * channels
        var done = 0
        var lastRoom = System.nanoTime()
        while (done < size) {
            val room = minOf(line.available(), size - done) / frameSize * frameSize
            val taken = if (room > 0) line.write(data, done, room) else 0
            if (taken > 0) {
                done += taken
                lastRoom = System.nanoTime()
            } else {
                if (System.nanoTime() - lastRoom > patienceMillis * 1_000_000) break
                Thread.sleep(POLL_MILLIS)
            }
        }
        return done / channels
    }

    /** Without a drain, which can wait for good. */
    override fun close() = line.close()

    private companion object {
        const val POLL_MILLIS = 5L
    }
}
