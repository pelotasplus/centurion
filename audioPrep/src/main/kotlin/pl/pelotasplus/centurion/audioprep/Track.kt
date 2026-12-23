package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.audio.MUSIC_RATE
import pl.pelotasplus.centurion.audio.Pcm
import pl.pelotasplus.centurion.audio.TICK_SECONDS
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** [peak] is before clamping, so it shows by how much a track is too loud; [clipped] counts the clamped samples. */
class FinishedTrack(val pcm: Pcm, val peak: Int, val clipped: Int)

/** The chip's rate is 3579545 / 72 Hz. */
private const val CHIP_CLOCK = 3_579_545L
private const val CHIP_DIVIDER = 72L
private const val CHIP_RATE = CHIP_CLOCK.toDouble() / CHIP_DIVIDER

private const val HIGH_PASS_HERTZ = 20.0

/** The same for every song, so that their relative loudness stays. */
private const val GAIN = 3.0

/** 20 ms. */
private const val JOINT = 960

/** After the end mark of a song that ends: 0.5 s. */
private const val TAIL_TICKS = 37

/** Turns the chip's output for [streamTicks] ticks into a track at [MUSIC_RATE]. With [StrictMath], so the same on every machine. */
fun finishTrack(raw: ShortArray, length: SongLength): FinishedTrack {
    val loopStart = if (length.loops) framesIn(1 + length.loopTicks) else null
    val frames = framesIn(if (length.loops) 1 + 2 * length.loopTicks else length.ticks + TAIL_TICKS)

    val track = resample(highPass(raw), frames)
    for (i in track.indices) track[i] *= GAIN
    if (loopStart != null) blendJoint(track, loopStart)

    var peak = 0
    var clipped = 0
    val samples = ShortArray(frames) { i ->
        val value = track[i].roundToInt()
        val clamped = value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        peak = maxOf(peak, abs(value))
        if (clamped != value) clipped++
        clamped.toShort()
    }
    return FinishedTrack(Pcm(samples, loopStart), peak, clipped)
}

private fun framesIn(ticks: Int): Int = (ticks * TICK_SECONDS * MUSIC_RATE).roundToInt()

/** One pole. The chip's output has an offset, which a real card does not pass on. */
private fun highPass(raw: ShortArray): DoubleArray {
    val a = StrictMath.exp(-2 * PI * HIGH_PASS_HERTZ / CHIP_RATE)
    var input = 0.0
    var output = 0.0
    return DoubleArray(raw.size) { i ->
        output = raw[i] - input + a * output
        input = raw[i].toDouble()
        output
    }
}

/**
 * The end of the file is played before [loopStart]: its last 20 ms turn into the 20 ms before the loop.
 * The notes are the same there, but the chip's vibrato and phases are not.
 */
private fun blendJoint(track: DoubleArray, loopStart: Int) {
    val from = track.size - JOINT
    require(loopStart in JOINT..from) { "the loop is too short" }
    for (i in 0 until JOINT) {
        val w = (i + 1) / JOINT.toDouble()
        track[from + i] = track[from + i] * (1 - w) + track[loopStart - JOINT + i] * w
    }
}

/** From the chip's rate to [MUSIC_RATE]; silence around [input]. */
private fun resample(input: DoubleArray, frames: Int): DoubleArray = DoubleArray(frames) { frame ->
    // The position in the input, as a whole number of 1/scale samples: exact in long tracks too.
    val scale = CHIP_DIVIDER * MUSIC_RATE
    val position = frame * CHIP_CLOCK
    val first = (position / scale).toInt() - Kernel.REACH + 1
    val phase = (position % scale).toDouble() / scale * Kernel.PHASES
    val row = floor(phase).toInt()
    val between = phase - row

    val weights = Kernel.rows[row]
    val nextWeights = Kernel.rows[row + 1]
    var sum = 0.0
    for (tap in maxOf(0, -first) until minOf(Kernel.TAPS, input.size - first)) {
        sum += input[first + tap] * (weights[tap] + (nextWeights[tap] - weights[tap]) * between)
    }
    sum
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

    private fun sinc(x: Double) = if (x == 0.0) 1.0 else StrictMath.sin(PI * x) / (PI * x)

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
