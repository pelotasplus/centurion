package pl.pelotasplus.centurion.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** Mono sound at [MUSIC_RATE], one frame after the other. */
interface MusicSource {
    /** Nothing is left: [next] is not to be called. */
    val ended: Boolean

    fun next(): Short
}

/** The chip's rate is 3579545 / 72 Hz. */
private const val CHIP_CLOCK = 3_579_545L
private const val CHIP_DIVIDER = 72L
private const val CHIP_RATE = CHIP_CLOCK.toDouble() / CHIP_DIVIDER

private const val HIGH_PASS_HERTZ = 20.0

/** The same for every song, so that their relative loudness stays. The loudest one just fits. */
private const val GAIN = 3.0

/** After the end mark of a song that ends: 0.5 s. */
private const val TAIL_TICKS = 37

/** The game's [song], played as it is heard: the AdLib driver [blob] on its chip. A song that loops never ends. */
class LiveSong(blob: ByteArray, song: ByteArray) : MusicSource {
    private val chip = SongChip(blob, song)
    private val sound = ChipSound(chip::next)
    private var frame = 0L

    override val ended: Boolean
        get() = chip.endTick?.let { frame >= framesIn(it + TAIL_TICKS) } ?: false

    override fun next(): Short {
        frame++
        return sound.next()
    }
}

internal fun framesIn(ticks: Long): Long = (ticks * TICK_SECONDS * MUSIC_RATE).roundToLong()

/** Chip samples in [ticks] driver ticks: 16383 timer clocks of 1193182 Hz each. */
internal fun samplesFor(ticks: Long): Long = ticks * 16383L * CHIP_CLOCK / (1193182L * CHIP_DIVIDER)

/** The driver with a song on a fresh chip, at the chip's rate. */
internal class SongChip(blob: ByteArray, song: ByteArray) {
    private class Write(val reg: Int, val value: Int)

    private val chip = Opl2()
    private val writes = ArrayDeque<Write>()
    private val driver = AdLibDriver(blob) { reg, value -> writes += Write(reg, value) }
    private var tick = 0L
    private var nextTickAt = samplesFor(1)
    private var sample = 0L

    /** The tick that read the end mark. */
    var endTick: Long? = null
        private set

    init {
        driver.play(song)
    }

    fun next(): Int {
        if (sample++ == nextTickAt) {
            driver.tick()
            tick++
            nextTickAt = samplesFor(tick + 1)
            if (endTick == null && !driver.playing) endTick = tick
        }
        // One write a sample: a stolen voice is keyed off and on in the same tick, and the chip only sees that
        // with a sample in between.
        writes.removeFirstOrNull()?.let { chip.write(it.reg, it.value) }
        return chip.next()
    }
}

/** From the chip's samples, which [chip] gives one by one, to [MUSIC_RATE]; silence before the first. */
internal class ChipSound(private val chip: () -> Int) {
    // One pole. The chip's output has an offset, which a real card does not pass on.
    private val decay = exp(-2 * PI * HIGH_PASS_HERTZ / CHIP_RATE)
    private var input = 0.0
    private var output = 0.0

    /** The last [Kernel.TAPS] samples behind the high-pass, in a ring. */
    private val ring = DoubleArray(Kernel.TAPS)
    private var taken = 0L
    private var frame = 0L

    fun next(): Short = (resample() * GAIN).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    private fun resample(): Double {
        // The position in the input, as a whole number of 1/scale samples: exact in long songs too.
        val scale = CHIP_DIVIDER * MUSIC_RATE
        val position = frame++ * CHIP_CLOCK
        val end = position / scale + Kernel.REACH + 1
        while (taken < end) take()
        val phase = (position % scale).toDouble() / scale * Kernel.PHASES
        val row = floor(phase).toInt()
        val between = phase - row

        val weights = Kernel.rows[row]
        val nextWeights = Kernel.rows[row + 1]
        val first = (end % Kernel.TAPS).toInt() // the oldest one in the ring
        var sum = 0.0
        for (tap in 0 until Kernel.TAPS) {
            sum += ring[(first + tap) % Kernel.TAPS] * (weights[tap] + (nextWeights[tap] - weights[tap]) * between)
        }
        return sum
    }

    private fun take() {
        val raw = chip().toDouble()
        output = raw - input + decay * output
        input = raw
        ring[(taken++ % Kernel.TAPS).toInt()] = output
    }
}

/** A windowed sinc: [rows] holds its weights for each of [PHASES] positions between two input samples, and for the next one. */
private object Kernel {
    /** Input samples on each side. */
    const val REACH = 32
    const val TAPS = 2 * REACH

    /** Taking a line between two rows is off by about a millionth. */
    const val PHASES = 1024
    private const val BETA = 8.0
    private const val CUT_OFF = 0.96 * MUSIC_RATE / CHIP_RATE

    val rows = Array(PHASES + 1) { phase ->
        val weights = DoubleArray(TAPS) { tap ->
            val distance = tap - REACH + 1 - phase.toDouble() / PHASES
            window(distance / REACH) * sinc(CUT_OFF * distance)
        }
        val sum = weights.sum()
        DoubleArray(TAPS) { weights[it] / sum }
    }

    private fun sinc(x: Double) = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)

    /** Kaiser. */
    private fun window(x: Double) = bessel(BETA * sqrt(maxOf(0.0, 1 - x * x))) / bessel(BETA)

    /** I0, by its power series. */
    private fun bessel(x: Double): Double {
        var term = 1.0
        var sum = 1.0
        var k = 1
        while (term > sum * 1e-17) {
            term *= (x / (2 * k)) * (x / (2 * k))
            sum += term
            k++
        }
        return sum
    }
}
