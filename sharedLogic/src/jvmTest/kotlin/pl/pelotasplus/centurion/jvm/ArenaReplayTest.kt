package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ArenaSim
import pl.pelotasplus.centurion.arena.ShowEnd
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The 17 shows recorded by `tools/arenalog.py`. An `it` record is the DS at the loop head `ov3:B8B9`, a `read` the
 * crowd's timer at `BAE2`, `over` the DS at `B310`, `thumbs` at `B324`, `end` at `B386`. Orders, reads and the vote are
 * the only input.
 */
class ArenaReplayTest {
    /**
     * Appendix A of plan 4d. [heads] and [reads]: those the recorder missed, as `tools/arena.py run` counts them. [down]:
     * the vote, null = none. [prestige]: in `setup.bin` and at the end.
     */
    private class Spec(
        val dir: String, val records: Int, val heads: Int, val reads: Int, val down: Boolean?, val prestige: Pair<Int, Int>,
        val hasOver: Boolean = true,
    )

    /** A bout run to its end, and the log's records after it. */
    private class Ended(val sim: ArenaSim, val heads: Int, val reads: Int, val compared: Int, val thumbs: Record, val end: Record)

    /** Never compared: the clock and marks 0 and 1, the timer's divider, the orders, the mouse. */
    private val hostBytes: Set<Int> = setOf(0x8A, 0xA2) + (0x42..0x4D) + (0xB2..0xB9)

    private class Record(val kind: String, val held: Int, val ax: Int, val chunks: Map<Int, ByteArray>)

    private fun parse(line: String, where: String): Record {
        val texts = TEXT.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
        val numbers = NUMBER.findAll(line).associate { it.groupValues[1] to it.groupValues[2].toInt() }
        val chunks = texts.filterKeys { it.length == 4 }.entries.associate { (at, hex) -> at.toInt(16) to hex.hexToByteArray() }
        val kind = texts.getValue("k")
        if (kind == "read") return Record(kind, -1, numbers.getValue("ax"), chunks)
        assertEquals(CHUNKS, chunks.mapValues { it.value.size }, "$where: chunks")
        return Record(kind, numbers.getValue("a2"), -1, chunks)
    }

    private fun DsImage.diff(r: Record, except: Set<Int> = hostBytes): List<String> = buildList {
        for ((base, bytes) in r.chunks) for (k in bytes.indices) {
            if (bytes[k] != this@diff.bytes[base + k] && base + k !in except) {
                add("DS:%04X port %02X game %02X".format(base + k, u8(base + k), bytes[k].toInt() and 0xFF))
            }
        }
    }

    /** One pass in which `elapsed(1)` reads [read] at `BAE2`; false when the bout is over. */
    private fun ArenaSim.pass(held: Int, read: Int): Boolean {
        if (!beginPass { held }) return false
        endPass()
        for ((at, v) in listOf(NOW to read, NOW + 2 to 0, MARK_1 to 0, MARK_1 + 2 to 0)) ds.w16(at, v)
        return cool()
    }

    private class Step(val sim: ArenaSim, val passes: Int)

    /**
     * `arena.py`'s `advance`: from the head [from] to the record [to]. One pass a read comes first, with the decays read;
     * then a missed read, its decay tried both ways; then a missed head, on the same order. The first that matches counts.
     */
    private fun advance(sim: ArenaSim, from: Record, reads: List<Int>, to: Record, where: String): Step {
        class Option(val passes: Int, val decays: List<Boolean>, val exact: Boolean, val off: Int)

        val known = reads.map { it > COOLS_ABOVE }
        val expected = maxOf(1, reads.size)
        val options = (1..maxOf(3, expected + 1)).flatMap { n ->
            // Bit n-1 first, so that they come in the order of Python's tuples.
            (0 until (1 shl n)).map { bits ->
                val decays = List(n) { bits shr (n - 1 - it) and 1 != 0 }
                Option(n, decays, n == expected && decays.take(known.size) == known, abs(n - expected))
            }
        }.sortedWith(compareBy({ !it.exact }, { it.off }, { o -> o.decays.count { it } }, { it.passes })) // stable
        var best: List<String>? = null
        for (o in options) {
            val t = sim.fork()
            var ran = 0
            var going = true
            while (going && ran < o.passes) {
                val decay = o.decays[ran]
                val read = reads.getOrNull(ran)?.takeIf { (it > COOLS_ABOVE) == decay } ?: if (decay) COOLS_ABOVE + 1 else COOLS_ABOVE
                going = t.pass(from.held, read)
                ran++
            }
            if (ran < o.passes || going != (to.kind == "it")) continue
            val diff = t.ds.diff(to)
            if (diff.isEmpty()) return Step(t, o.passes)
            if (best == null || diff.size < best.size) best = diff
        }
        throw AssertionError("$where -> ${to.kind}, reads $reads: ${best?.let { "${it.size} differences ${it.take(12)}" } ?: "no way there"}")
    }

    /** Fails on a missing file. */
    private fun load(dir: File): Pair<DsImage, List<Record>> {
        fun file(name: String) = File(dir, name).also { assertTrue(it.isFile, "missing $it") }
        return DsImage(file("setup.bin").readBytes()) to file("log.jsonl").readLines().mapIndexed { n, l -> parse(l, "$dir line $n") }
    }

    private fun runBout(re: File, spec: Spec): Ended {
        val (ds, log) = load(File(re, "captures/${spec.dir}"))
        val heads = log.indices.filter { log[it].kind != "read" }
        assertEquals(
            List(spec.records) { "it" } + listOfNotNull("over".takeIf { spec.hasOver }, "thumbs", "end"),
            heads.map { log[it].kind }, "${spec.dir}: records",
        )
        var sim = ArenaSim(ds, Rng(ds), PcTimer(ds)) {}
        sim.start()
        assertEquals(emptyList(), sim.ds.diff(log[heads[0]]), "${spec.dir}: start")
        var compared = 1
        var missedHeads = 0
        var missedReads = 0
        for (n in 0 until spec.records) {
            val from = log[heads[n]]
            val to = log[heads[n + 1]]
            val reads = log.subList(heads[n] + 1, heads[n + 1]).map { it.ax }
            val where = "${spec.dir} it $n"
            if (to.kind == "thumbs") {
                // `over` was missed: to the end of the loop; theShowsEndAsRecorded compares it at `thumbs`.
                var ran = 0
                do {
                    assertTrue(ran < reads.size + 3, "$where: no end")
                    val going = sim.pass(from.held, reads.getOrElse(ran) { 0 })
                    ran++
                } while (going)
                missedHeads += ran - 1
            } else {
                val step = advance(sim, from, reads, to, where)
                sim = step.sim
                missedHeads += step.passes - 1
                if (to.kind == "it") missedReads += step.passes - reads.size
                compared++
            }
        }
        return Ended(sim, missedHeads, missedReads, compared, log[heads[heads.size - 2]], log[heads.last()])
    }

    @Test
    fun all17BoutsMatchTheRecordings() {
        val re = TestData.reDirOrSkip() ?: return
        assertEquals(SHOWS.filter { it.hasBout }.map { it.dir }, SPECS.map { it.dir })
        var compared = 0
        for (spec in SPECS) {
            val b = runBout(re, spec)
            assertEquals(spec.heads to spec.reads, b.heads to b.reads, "${spec.dir}: missed heads and reads")
            println("${spec.dir}: ${spec.records} it records, 0 differences; missed ${b.heads} heads, ${b.reads} reads")
            compared += b.compared
        }
        assertEquals(17 to 17_606, SPECS.size to compared) // 17,591 `it` and 15 `over`
        println("${SPECS.size}/17 bouts, $compared records, 0 differences")
    }

    /** Nothing that is compared here is skipped but [hostBytes]. */
    @Test
    fun theShowsEndAsRecorded() {
        val re = TestData.reDirOrSkip() ?: return
        var votes = 0
        for (spec in SPECS) {
            val b = runBout(re, spec)
            val ds = b.sim.ds
            val end = ShowEnd(b.sim)
            assertEquals(spec.prestige.first, GameState(ds).prestige, "${spec.dir}: prestige before")
            assertEquals(spec.down != null, end.settle(), "${spec.dir}: a vote follows")
            if (spec.down != null) {
                end.walk()
                end.vote(spec.down)
                end.reward()
                votes++
            }
            end.bury()
            assertEquals(emptyList(), ds.diff(b.thumbs), "${spec.dir}: thumbs")
            end.release()
            assertEquals(emptyList(), ds.diff(b.end), "${spec.dir}: end")
            ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF) // B327, the caller's
            val after = File(re, "captures/${spec.dir}/after.bin").also { assertTrue(it.isFile, "missing $it") }.readBytes()
            val ranges = CHUNKS + (GameMachine.CURRENT_SONG_DS to 1)
            val recorded = Record("after", -1, -1, ranges.mapValues { (at, n) -> after.copyOfRange(at, at + n) })
            assertEquals(emptyList(), ds.diff(recorded), "${spec.dir}: after.bin")
            assertEquals(spec.prestige.second, GameState(ds).prestige, "${spec.dir}: prestige")
        }
        assertEquals(17 to 11, SPECS.size to votes)
        println("${SPECS.size}/17 endings, $votes votes, 0 differences")
    }

    private companion object {
        val TEXT = Regex("\"(\\w+)\": \"([^\"]*)\"")
        val NUMBER = Regex("\"(\\w+)\": (\\d+)(?=[,}])")

        /** `DS:0042` and mark 1, `DS:004A` (host bytes). */
        const val NOW = 0x42
        const val MARK_1 = 0x4A

        /** `ov3:BAE2`. */
        const val COOLS_ABOVE = 0xD8

        /** Address and length of what a record holds: AA5E..AA69 is in AA50, 800D in 7E3E. */
        val CHUNKS = mapOf(
            0x40 to 144, 0x488 to 16, 0xED0 to 16, 0x1548 to 8, 0x5940 to 64, 0x6340 to 16, 0x7E3E to 466, 0xAA50 to 40,
            0xC080 to 144, 0xC2B0 to 16,
        )

        val SPECS = listOf(
            Spec("slice8/show1", 613, 6, 14, down = false, prestige = 256 to 256),
            Spec("slice8/show2", 109, 0, 0, down = null, prestige = 256 to 256),
            Spec("slice14/show4", 4918, 50, 56, down = true, prestige = 256 to 256),
            Spec("slice19/show5", 180, 1, 1, down = false, prestige = 256 to 251),
            Spec("slice50/show", 1028, 16, 15, down = true, prestige = 256 to 251),
            Spec("slice51/up", 333, 3, 5, down = false, prestige = 256 to 256),
            Spec("slice51/cat", 109, 0, 1, down = null, prestige = 256 to 256),
            Spec("slice52/wall", 942, 6, 12, down = null, prestige = 256 to 256),
            Spec("slice53/close", 443, 2, 3, down = null, prestige = 256 to 256),
            Spec("slice53/crowd", 1539, 40, 37, down = null, prestige = 256 to 256, hasOver = false),
            Spec("slice54/lost", 2441, 7, 35, down = false, prestige = 256 to 251, hasOver = false),
            Spec("slice63/up", 1871, 13, 21, down = false, prestige = 100 to 108),
            Spec("slice63/gap", 753, 3, 6, down = true, prestige = 100 to 109),
            Spec("slice64/upset", 366, 1, 3, down = false, prestige = 100 to 112),
            Spec("slice65/nowin", 316, 2, 6, down = null, prestige = 100 to 103),
            Spec("slice65/move", 436, 2, 0, down = false, prestige = 100 to 105),
            Spec("slice72/clamp", 1194, 13, 5, down = false, prestige = 256 to 251),
        )
    }
}
