/*
 * Derived from ymfm, Copyright (c) 2021, Aaron Giles, BSD-3-Clause, see THIRD_PARTY_NOTICES.md
 *
 * BSD 3-Clause License
 *
 * Copyright (c) 2021, Aaron Giles
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its
 *    contributors may be used to endorse or promote products derived from
 *    this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
 * FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
 * DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
 * CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
 * OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package pl.pelotasplus.centurion.audioprep

/** One register write, [tick] driver ticks after the start. */
data class OplWrite(val tick: Int, val reg: Int, val value: Int)

/** Chip samples in [ticks] driver ticks: 16383 timer clocks of 1193182 Hz each, 72 chip clocks of 3579545 Hz a sample. */
fun samplesFor(ticks: Int): Int = (ticks * 16383L * 3579545L / (1193182L * 72L)).toInt()

/**
 * Plays [writes] (in tick order) on a fresh chip. At most one write goes in per sample: a stolen voice
 * is keyed off and on in the same tick, and the chip only sees that with a sample in between.
 * Writes at or after tick [ticks], or still waiting at the end, are not played.
 */
fun renderRaw(writes: List<OplWrite>, ticks: Int): ShortArray {
    val chip = Opl2()
    var written = 0
    return ShortArray(samplesFor(ticks)) { sample ->
        val write = writes.getOrNull(written)
        if (write != null && sample >= samplesFor(write.tick)) {
            chip.write(write.reg, write.value)
            written++
        }
        chip.next().toShort()
    }
}

/** The YM3812 (OPL2) without rhythm mode, timers and CSM. Names follow ymfm. */
class Opl2 {
    private val regs = Registers()
    private val lfo = Lfo(regs)
    private val channels = List(CHANNELS) { FmChannel(regs, it) }

    private var envCounter = 0
    private var modified = true
    private var prepareCount = 0

    fun write(reg: Int, value: Int) {
        require(reg in 0..0xFF && value in 0..0xFF) { "not a register write: $reg, $value" }
        // Timers and IRQ only: no effect on the sound.
        if (reg == REG_MODE) return
        check(reg != REG_RHYTHM || bits(value, 5, 1) == 0) { "rhythm mode is not supported" }

        modified = true
        regs[reg] = value
        if (reg in REG_KEY_ON until REG_KEY_ON + CHANNELS) channels[reg - REG_KEY_ON].keyOn(bits(value, 5, 1) != 0)
    }

    /** One signed 16-bit mono sample; the rate is 3579545 / 72 Hz. */
    fun next(): Int {
        clock()
        return roundtripFp(channels.sumOf { it.output(lfo.am) })
    }

    private fun clock() {
        // Also every 4097 samples without a write, to catch ending notes.
        if (modified || prepareCount++ >= 4096) {
            channels.forEach { it.prepare() }
            modified = false
            prepareCount = 0
        }
        envCounter++
        lfo.clock()
        channels.forEach { it.clock(envCounter, lfo.pm) }
    }
}

private const val CHANNELS = 9

private const val REG_MODE = 0x04
private const val REG_KEY_ON = 0xB0
private const val REG_RHYTHM = 0xBD

private const val EG_MAX = 0x3FF
private const val EG_QUIET = 0x380
private const val EG_ATTACK_FULL = 62

private fun bits(value: Int, start: Int, count: Int): Int = (value ushr start) and ((1 shl count) - 1)

private class Registers {
    private val data = IntArray(0x100)

    operator fun set(reg: Int, value: Int) {
        data[reg] = value
    }

    private fun byte(reg: Int, start: Int, count: Int) = bits(data[reg], start, count)
    private fun flag(reg: Int, bit: Int) = byte(reg, bit, 1) != 0

    // System-wide
    val waveformEnable get() = flag(0x01, 5)
    val noteSelect get() = byte(0x08, 6, 1)
    val lfoAmDepth get() = byte(REG_RHYTHM, 7, 1)
    val lfoPmDepth get() = byte(REG_RHYTHM, 6, 1)

    // Per channel
    fun blockFreq(ch: Int) = (byte(REG_KEY_ON + ch, 0, 5) shl 8) or byte(0xA0 + ch, 0, 8)
    fun feedback(ch: Int) = byte(0xC0 + ch, 1, 3)
    fun isAdditive(ch: Int) = flag(0xC0 + ch, 0)

    // Per operator
    fun lfoAmEnable(op: Int) = flag(0x20 + op, 7)
    fun lfoPmEnable(op: Int) = flag(0x20 + op, 6)
    fun egSustain(op: Int) = flag(0x20 + op, 5)
    fun ksr(op: Int) = byte(0x20 + op, 4, 1)
    fun multiple(op: Int) = byte(0x20 + op, 0, 4)

    /** The chip has the two bits the other way round. */
    fun ksl(op: Int) = byte(0x40 + op, 7, 1) or (byte(0x40 + op, 6, 1) shl 1)
    fun totalLevel(op: Int) = byte(0x40 + op, 0, 6)
    fun attackRate(op: Int) = byte(0x60 + op, 4, 4)
    fun decayRate(op: Int) = byte(0x60 + op, 0, 4)
    fun sustainLevel(op: Int) = byte(0x80 + op, 4, 4)
    fun releaseRate(op: Int) = byte(0x80 + op, 0, 4)
    fun waveform(op: Int) = if (waveformEnable) byte(0xE0 + op, 0, 2) else 0
}

/** Tremolo and vibrato, shared by all voices. */
private class Lfo(private val regs: Registers) {
    private var amCounter = 0
    private var pmCounter = 0

    var am = 0
        private set
    var pm = 0
        private set

    fun clock() {
        // A triangle of 210 * 64 steps, about 3.7 Hz.
        val triangle = if (amCounter < 105 * 64) amCounter else 210 * 64 + 63 - amCounter
        am = triangle shr (9 - 2 * regs.lfoAmDepth)
        amCounter = (amCounter + 1) % (210 * 64)

        // Eight chunks of 1024 steps, about 6.1 Hz.
        pm = PM_SCALE[bits(pmCounter, 10, 3)] shr (regs.lfoPmDepth xor 1)
        pmCounter++
    }
}

private class FmChannel(private val regs: Registers, private val index: Int) {
    private val modulator = FmOperator(regs, index, MODULATOR_OFFSETS[index])
    private val carrier = FmOperator(regs, index, MODULATOR_OFFSETS[index] + 3)

    // The modulator's output: just computed, one sample ago, two samples ago.
    private var feedbackIn = 0
    private var feedback1 = 0
    private var feedback0 = 0

    private var active = true

    fun keyOn(on: Boolean) {
        modulator.keyOnLive = on
        carrier.keyOnLive = on
    }

    fun prepare() {
        val modulatorActive = modulator.prepare()
        val carrierActive = carrier.prepare()
        active = modulatorActive || carrierActive
    }

    fun clock(envCounter: Int, lfoPm: Int) {
        feedback0 = feedback1
        feedback1 = feedbackIn
        modulator.clock(envCounter, lfoPm)
        carrier.clock(envCounter, lfoPm)
    }

    fun output(lfoAm: Int): Int {
        if (!active) return 0

        val feedback = regs.feedback(index)
        val selfModulation = if (feedback == 0) 0 else (feedback0 + feedback1) shr (10 - feedback)
        feedbackIn = modulator.computeVolume(selfModulation, lfoAm)

        // The carrier hears the modulator one sample late: feedback1, not feedbackIn.
        val delayed = feedback1 shr 1
        return if (regs.isAdditive(index)) {
            (delayed + (carrier.computeVolume(0, lfoAm) shr 1)).coerceIn(-32768, 32767)
        } else {
            carrier.computeVolume(delayed, lfoAm) shr 1
        }
    }
}

private enum class EnvelopeState { ATTACK, DECAY, SUSTAIN, RELEASE }

private class FmOperator(private val regs: Registers, private val channel: Int, private val offset: Int) {
    /** What the register says; [prepare] acts on it. */
    var keyOnLive = false

    private var keyState = false
    private var phase = 0
    private var envState = EnvelopeState.RELEASE
    private var envAttenuation = EG_MAX

    // Taken from the registers by prepare().
    private var waveform = WAVEFORMS[0]
    private var blockFreq = 0
    private var multiple = 1
    private var lfoAmEnable = false
    private var lfoPmEnable = false
    private var totalLevel = 0
    private var egSustain = 0
    private val egRate = IntArray(EnvelopeState.entries.size)

    /** Takes over the registers and the key; false once the voice is quiet after its release. */
    fun prepare(): Boolean {
        cacheOperatorData()
        clockKeyState()
        return envState != EnvelopeState.RELEASE || envAttenuation < EG_QUIET
    }

    private fun cacheOperatorData() {
        waveform = WAVEFORMS[regs.waveform(offset)]
        blockFreq = regs.blockFreq(channel)
        lfoAmEnable = regs.lfoAmEnable(offset)
        lfoPmEnable = regs.lfoPmEnable(offset)
        val block = bits(blockFreq, 10, 3)

        // An x.1 value (0 means 0.5); the bit table gives 0..10, 10, 12, 12, 15, 15.
        val mult = regs.multiple(offset)
        multiple = (((mult and 0xE) or bits(0xC2AA, mult, 1)) * 2).coerceAtLeast(1)

        totalLevel = regs.totalLevel(offset) shl 3
        val ksl = regs.ksl(offset)
        if (ksl != 0) totalLevel += keyScaleAttenuation(block, bits(blockFreq, 6, 4)) shl ksl

        // 15 means 31.
        val sustain = regs.sustainLevel(offset)
        egSustain = (sustain or ((sustain + 1) and 0x10)) shl 5

        val keyCode = (block shl 1) or bits(blockFreq, 9 - regs.noteSelect, 1)
        val ksr = keyCode shr (2 * (regs.ksr(offset) xor 1))
        val release = effectiveRate(regs.releaseRate(offset), ksr)
        egRate[EnvelopeState.ATTACK.ordinal] = effectiveRate(regs.attackRate(offset), ksr)
        egRate[EnvelopeState.DECAY.ordinal] = effectiveRate(regs.decayRate(offset), ksr)
        egRate[EnvelopeState.SUSTAIN.ordinal] = if (regs.egSustain(offset)) 0 else release
        egRate[EnvelopeState.RELEASE.ordinal] = release
    }

    private fun clockKeyState() {
        if (keyState == keyOnLive) return
        keyState = keyOnLive
        if (keyState) startAttack() else envState = EnvelopeState.RELEASE
    }

    private fun startAttack() {
        if (envState == EnvelopeState.ATTACK) return
        envState = EnvelopeState.ATTACK
        phase = 0
        if (egRate[EnvelopeState.ATTACK.ordinal] >= EG_ATTACK_FULL) envAttenuation = 0
    }

    fun clock(envCounter: Int, lfoPm: Int) {
        clockEnvelope(envCounter)
        phase += phaseStep(if (lfoPmEnable) lfoPm else 0)
    }

    private fun clockEnvelope(envCounter: Int) {
        if (envState == EnvelopeState.ATTACK && envAttenuation == 0) envState = EnvelopeState.DECAY
        // Right after the line above: a sustain level of 0 skips the decay.
        if (envState == EnvelopeState.DECAY && envAttenuation >= egSustain) envState = EnvelopeState.SUSTAIN

        // The shift makes the counter a 5.11 fixed point number; only whole steps count.
        val rate = egRate[envState.ordinal]
        val rateShift = rate shr 2
        val counter = envCounter shl rateShift
        if (bits(counter, 0, 11) != 0) return
        val increment = attenuationIncrement(rate, bits(counter, rateShift.coerceAtLeast(11), 3))

        if (envState == EnvelopeState.ATTACK) {
            // The fastest rates act at key on only.
            if (rate < EG_ATTACK_FULL) envAttenuation += (envAttenuation.inv() * increment) shr 4
        } else {
            envAttenuation = (envAttenuation + increment).coerceAtMost(EG_MAX)
        }
    }

    private fun phaseStep(lfoPm: Int): Int {
        val vibrato = (lfoPm * bits(blockFreq, 7, 3)) shr 1
        val fnum = ((bits(blockFreq, 0, 10) shl 2) + vibrato) and 0xFFF
        val step = (fnum shl bits(blockFreq, 10, 3)) shr 2
        return (step * multiple) shr 1
    }

    /** The signed 14-bit output, with the phase (10 bits a period) moved by [modulation]. */
    fun computeVolume(modulation: Int, lfoAm: Int): Int {
        if (envAttenuation > EG_QUIET) return 0
        val sin = waveform[bits((phase ushr 10) + modulation, 0, 10)]
        val envelope = (envAttenuation + totalLevel + if (lfoAmEnable) lfoAm else 0).coerceAtMost(EG_MAX)
        val volume = attenuationToVolume((sin and SIGN_BIT.inv()) + (envelope shl 2))
        return if (sin and SIGN_BIT != 0) -volume else volume
    }
}

/** [rate] 0 stays 0 whatever the key scale rate [ksr]. */
private fun effectiveRate(rate: Int, ksr: Int): Int = if (rate == 0) 0 else (rate * 4 + ksr).coerceAtMost(63)

/** 6 dB an octave, in steps of 0.75 dB. */
private fun keyScaleAttenuation(block: Int, fnum4Msb: Int): Int =
    (KEY_SCALE_ATTENUATION[fnum4Msb] - 8 * (7 - block)).coerceAtLeast(0)

/** Eight increments a rate, one in each hex digit, the lowest digit first. */
private fun attenuationIncrement(rate: Int, index: Int): Int = (INCREMENTS[rate] shr (4 * index)).toInt() and 0xF

/** 5.8 logarithmic attenuation to 13-bit linear volume. */
private fun attenuationToVolume(attenuation: Int): Int =
    ((POWER[attenuation and 0xFF] or 0x400) shl 2) shr (attenuation shr 8)

/** The YM3014 converter takes a 10.3 floating point value; this drops the bits lost on the way. */
private fun roundtripFp(value: Int): Int {
    if (value > 32767) return 32767
    if (value < -32768) return -32768
    val magnitude = value xor (value shr 31)
    val exponent = (7 - (magnitude shl 17).countLeadingZeroBits()).coerceAtLeast(1)
    return value and ((1 shl (exponent - 1)) - 1).inv()
}

/** Register offset of each channel's first operator; the second one is 3 further. */
private val MODULATOR_OFFSETS = intArrayOf(0, 1, 2, 8, 9, 10, 16, 17, 18)

private val PM_SCALE = intArrayOf(8, 4, 0, -4, -8, -4, 0, 4)

private val KEY_SCALE_ATTENUATION = intArrayOf(0, 24, 32, 37, 40, 43, 45, 47, 48, 50, 51, 52, 53, 54, 55, 56)

/** A quarter of a sine as 4.8 logarithmic attenuation, as on the die. */
private val SIN = intArrayOf(
    0x859, 0x6c3, 0x607, 0x58b, 0x52e, 0x4e4, 0x4a6, 0x471, 0x443, 0x41a, 0x3f5, 0x3d3, 0x3b5, 0x398, 0x37e, 0x365,
    0x34e, 0x339, 0x324, 0x311, 0x2ff, 0x2ed, 0x2dc, 0x2cd, 0x2bd, 0x2af, 0x2a0, 0x293, 0x286, 0x279, 0x26d, 0x261,
    0x256, 0x24b, 0x240, 0x236, 0x22c, 0x222, 0x218, 0x20f, 0x206, 0x1fd, 0x1f5, 0x1ec, 0x1e4, 0x1dc, 0x1d4, 0x1cd,
    0x1c5, 0x1be, 0x1b7, 0x1b0, 0x1a9, 0x1a2, 0x19b, 0x195, 0x18f, 0x188, 0x182, 0x17c, 0x177, 0x171, 0x16b, 0x166,
    0x160, 0x15b, 0x155, 0x150, 0x14b, 0x146, 0x141, 0x13c, 0x137, 0x133, 0x12e, 0x129, 0x125, 0x121, 0x11c, 0x118,
    0x114, 0x10f, 0x10b, 0x107, 0x103, 0x0ff, 0x0fb, 0x0f8, 0x0f4, 0x0f0, 0x0ec, 0x0e9, 0x0e5, 0x0e2, 0x0de, 0x0db,
    0x0d7, 0x0d4, 0x0d1, 0x0cd, 0x0ca, 0x0c7, 0x0c4, 0x0c1, 0x0be, 0x0bb, 0x0b8, 0x0b5, 0x0b2, 0x0af, 0x0ac, 0x0a9,
    0x0a7, 0x0a4, 0x0a1, 0x09f, 0x09c, 0x099, 0x097, 0x094, 0x092, 0x08f, 0x08d, 0x08a, 0x088, 0x086, 0x083, 0x081,
    0x07f, 0x07d, 0x07a, 0x078, 0x076, 0x074, 0x072, 0x070, 0x06e, 0x06c, 0x06a, 0x068, 0x066, 0x064, 0x062, 0x060,
    0x05e, 0x05c, 0x05b, 0x059, 0x057, 0x055, 0x053, 0x052, 0x050, 0x04e, 0x04d, 0x04b, 0x04a, 0x048, 0x046, 0x045,
    0x043, 0x042, 0x040, 0x03f, 0x03e, 0x03c, 0x03b, 0x039, 0x038, 0x037, 0x035, 0x034, 0x033, 0x031, 0x030, 0x02f,
    0x02e, 0x02d, 0x02b, 0x02a, 0x029, 0x028, 0x027, 0x026, 0x025, 0x024, 0x023, 0x022, 0x021, 0x020, 0x01f, 0x01e,
    0x01d, 0x01c, 0x01b, 0x01a, 0x019, 0x018, 0x017, 0x017, 0x016, 0x015, 0x014, 0x014, 0x013, 0x012, 0x011, 0x011,
    0x010, 0x00f, 0x00f, 0x00e, 0x00d, 0x00d, 0x00c, 0x00c, 0x00b, 0x00a, 0x00a, 0x009, 0x009, 0x008, 0x008, 0x007,
    0x007, 0x007, 0x006, 0x006, 0x005, 0x005, 0x005, 0x004, 0x004, 0x004, 0x003, 0x003, 0x003, 0x002, 0x002, 0x002,
    0x002, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x000, 0x000, 0x000, 0x000, 0x000, 0x000, 0x000, 0x000,
)

/** 10-bit mantissas without their leading bit, as on the die but in reverse order. */
private val POWER = intArrayOf(
    0x3fa, 0x3f5, 0x3ef, 0x3ea, 0x3e4, 0x3df, 0x3da, 0x3d4, 0x3cf, 0x3c9, 0x3c4, 0x3bf, 0x3b9, 0x3b4, 0x3ae, 0x3a9,
    0x3a4, 0x39f, 0x399, 0x394, 0x38f, 0x38a, 0x384, 0x37f, 0x37a, 0x375, 0x370, 0x36a, 0x365, 0x360, 0x35b, 0x356,
    0x351, 0x34c, 0x347, 0x342, 0x33d, 0x338, 0x333, 0x32e, 0x329, 0x324, 0x31f, 0x31a, 0x315, 0x310, 0x30b, 0x306,
    0x302, 0x2fd, 0x2f8, 0x2f3, 0x2ee, 0x2e9, 0x2e5, 0x2e0, 0x2db, 0x2d6, 0x2d2, 0x2cd, 0x2c8, 0x2c4, 0x2bf, 0x2ba,
    0x2b5, 0x2b1, 0x2ac, 0x2a8, 0x2a3, 0x29e, 0x29a, 0x295, 0x291, 0x28c, 0x288, 0x283, 0x27f, 0x27a, 0x276, 0x271,
    0x26d, 0x268, 0x264, 0x25f, 0x25b, 0x257, 0x252, 0x24e, 0x249, 0x245, 0x241, 0x23c, 0x238, 0x234, 0x230, 0x22b,
    0x227, 0x223, 0x21e, 0x21a, 0x216, 0x212, 0x20e, 0x209, 0x205, 0x201, 0x1fd, 0x1f9, 0x1f5, 0x1f0, 0x1ec, 0x1e8,
    0x1e4, 0x1e0, 0x1dc, 0x1d8, 0x1d4, 0x1d0, 0x1cc, 0x1c8, 0x1c4, 0x1c0, 0x1bc, 0x1b8, 0x1b4, 0x1b0, 0x1ac, 0x1a8,
    0x1a4, 0x1a0, 0x19c, 0x199, 0x195, 0x191, 0x18d, 0x189, 0x185, 0x181, 0x17e, 0x17a, 0x176, 0x172, 0x16f, 0x16b,
    0x167, 0x163, 0x160, 0x15c, 0x158, 0x154, 0x151, 0x14d, 0x149, 0x146, 0x142, 0x13e, 0x13b, 0x137, 0x134, 0x130,
    0x12c, 0x129, 0x125, 0x122, 0x11e, 0x11b, 0x117, 0x114, 0x110, 0x10c, 0x109, 0x106, 0x102, 0x0ff, 0x0fb, 0x0f8,
    0x0f4, 0x0f1, 0x0ed, 0x0ea, 0x0e7, 0x0e3, 0x0e0, 0x0dc, 0x0d9, 0x0d6, 0x0d2, 0x0cf, 0x0cc, 0x0c8, 0x0c5, 0x0c2,
    0x0be, 0x0bb, 0x0b8, 0x0b5, 0x0b1, 0x0ae, 0x0ab, 0x0a8, 0x0a4, 0x0a1, 0x09e, 0x09b, 0x098, 0x094, 0x091, 0x08e,
    0x08b, 0x088, 0x085, 0x082, 0x07e, 0x07b, 0x078, 0x075, 0x072, 0x06f, 0x06c, 0x069, 0x066, 0x063, 0x060, 0x05d,
    0x05a, 0x057, 0x054, 0x051, 0x04e, 0x04b, 0x048, 0x045, 0x042, 0x03f, 0x03c, 0x039, 0x036, 0x033, 0x030, 0x02d,
    0x02a, 0x028, 0x025, 0x022, 0x01f, 0x01c, 0x019, 0x016, 0x014, 0x011, 0x00e, 0x00b, 0x008, 0x006, 0x003, 0x000,
)

/** By 6-bit rate, see [attenuationIncrement]. */
private val INCREMENTS = longArrayOf(
    0x00000000, 0x00000000, 0x10101010, 0x10101010,
    0x10101010, 0x10101010, 0x11101110, 0x11101110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x10101010, 0x10111010, 0x11101110, 0x11111110,
    0x11111111, 0x21112111, 0x21212121, 0x22212221,
    0x22222222, 0x42224222, 0x42424242, 0x44424442,
    0x44444444, 0x84448444, 0x84848484, 0x88848884,
    0x88888888, 0x88888888, 0x88888888, 0x88888888,
)

private const val SIGN_BIT = 0x8000

/** Sine, half sine, absolute sine, pulse sine: attenuation with [SIGN_BIT] for the negative half. */
private val WAVEFORMS: List<IntArray> = run {
    fun absSin(i: Int) = SIN[(if (bits(i, 8, 1) != 0) i.inv() else i) and 0xFF]
    val zero = absSin(0)
    listOf(
        IntArray(1024) { absSin(it) or (bits(it, 9, 1) shl 15) },
        IntArray(1024) { if (bits(it, 9, 1) != 0) zero else absSin(it) },
        IntArray(1024) { absSin(it) },
        IntArray(1024) { if (bits(it, 8, 1) != 0) zero else absSin(it) },
    )
}
