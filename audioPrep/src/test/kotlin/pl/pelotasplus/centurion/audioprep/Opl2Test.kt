package pl.pelotasplus.centurion.audioprep

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The streams are synthetic; the hashes come from ymfm's own YM3812 on the same writes. */
class Opl2Test {
    @Test
    fun aSingleTone() = assertRender(
        "opl-tone", ticks = 73, samples = 49831,
        sha256 = "f43eaba0b39f9969ada83ef69f0e508ba21478a62ebe829f630ad5db1d4b1225",
    )

    @Test
    fun nineVoicesWithEveryFeature() = assertRender(
        "opl-nine", ticks = 160, samples = 109219,
        sha256 = "862eb53fcfdd570dae4db15fbc4917f3266bdaaab92b12ea89741530d1514096",
    )

    @Test
    fun fourThousandRandomWrites() = assertRender(
        "opl-noise", ticks = 540, samples = 368617,
        sha256 = "bb3d28032d9f9422845d587defe1c9a289d9d9b4f14cc6d4c1e24bf9922a4355",
    )

    @Test
    fun silenceWithoutWrites() {
        val chip = Opl2()
        assertTrue((1..1000).all { chip.next() == 0 })
    }

    @Test
    fun rhythmModeIsRefused() {
        assertFailsWith<IllegalStateException> { Opl2().write(0xBD, 0x20) }
    }

    private fun assertRender(stream: String, ticks: Int, samples: Int, sha256: String) {
        val rendered = renderRaw(readStream(stream), ticks)
        assertEquals(samples, rendered.size)
        assertEquals(sha256, sha256(rendered))
    }

    /** One write per line: `tick reg value`. */
    private fun readStream(name: String): List<OplWrite> =
        checkNotNull(javaClass.getResource("/$name.txt")) { "no stream $name" }
            .readText().trim().lines()
            .map { line ->
                val (tick, reg, value) = line.split(" ").map(String::toInt)
                OplWrite(tick, reg, value)
            }

    /** Over the samples as little-endian 16-bit. */
    private fun sha256(samples: ShortArray): String {
        val bytes = ByteArray(samples.size * 2) { i -> (samples[i / 2].toInt() shr (8 * (i % 2))).toByte() }
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
