package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.F_LAPS
import pl.pelotasplus.centurion.race.F_SPD
import pl.pelotasplus.centurion.race.GalleryAssets
import pl.pelotasplus.centurion.race.MedicsFrameSnapshot
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.RACE_SHEET_PTR
import pl.pelotasplus.centurion.race.RACE_SKILL_BASE
import pl.pelotasplus.centurion.race.RACE_STACK_GARBAGE
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceEvent
import pl.pelotasplus.centurion.race.RaceRenderer
import pl.pelotasplus.centurion.race.RaceSim
import pl.pelotasplus.centurion.race.TrackFrameResult
import pl.pelotasplus.centurion.race.buildTrackTable
import pl.pelotasplus.centurion.race.runParade
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.u16le
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import java.util.Arrays
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 13 races recorded in DOS (`tools/racelog.py`), replayed by [RaceSim] from `frame0.bin`. A record is a stop at the
 * frame head `ov4:D0C7`, at the loop's end `D14E` or after the results `D174`, where `after.bin` is all of DS.
 *
 * Only the held keys (`DS:00A2`) and the mouse (`DS:00B2`, `B6`, `B8`) of a record go into the simulation.
 */
class RaceReplayTest {
    /**
     * [records] frame records; [missed]: the records after which the recorder missed a frame head, once for each.
     * [skill] is the skill base before and after, [paradeCut] the pose frame of the win parade at which a key ended it,
     * null when it ran out.
     *
     * [medics], the frames of the medics scene, is the port's own count: no record falls inside the scene. The recorder's
     * clock fits 8 * medics + 3 ticks in both races that have one ([theClockAgreesWithTheMissedHeads]). The 8 and the 3
     * are fitted to those two races, so they check only the difference between the counts, 21. The listing waits for at
     * least 7 ticks a frame (`ov4:D87C..D882`, `D929`, `D9D4`).
     *
     * [compared] and [changed] count bytes of the frame and end records: compared, and of those the ones the game had
     * changed since the record before. [afterChanged]: bytes of `after.bin` compared that differ from `frame0.bin`; the
     * rest of it is only shown not to be written by the port.
     *
     * [events], by chariot for wrecks and crashes, were counted without the port: by `tools/race.py run --cover`, and
     * those it has no tag for by a copy of it that has.
     */
    private class Spec(
        val dir: String,
        val difficulty: Int,
        val records: Int,
        val missed: List<Int>,
        val order: List<Int>,
        val place: Int?,
        val skill: Pair<Int, Int>,
        val compared: Int,
        val changed: Int,
        val afterChanged: Int,
        val events: Map<String, Int>,
        val medics: Int = 0,
        val paradeCut: Int? = null,
        val chunks: Map<Int, Int> = CHUNKS,
    ) {
        val won get() = place == 0
    }

    /**
     * Bytes of the records that are not compared:
     * - 0042..0047: the tick clock, and the low word of mark 0, taken from it at the frame head. Host time.
     * - 008A: the timer interrupt's divider. Host time.
     * - 00A2, 00B2..00B3, 00B6..00B9: the input above. The port would be compared with what it was given.
     */
    private val hostBytes: Set<Int> = setOf(0x8A, HELD) + (0x42..0x47) + (0xB2..0xB3) + (0xB6..0xB9)

    /**
     * Bytes of `after.bin` that are not compared either. All are written by code [RaceSim] does not contain,
     * most of it after the last frame, and none is state of the race:
     * - 9B4F: height of the last glyph (`017f:8D81`). The panel and the message box.
     * - A3CC..A3CD: rover of the C heap (record A3C4).
     * - A677: cursor hidden, FFh in three `frame0.bin`; the message box shows it.
     * - A6B4..A6B7: song cache slot 1, freed with song 3 (`ov4:D16B..D16E`).
     * - C07F: the last key.
     * - CA6E..CBBF: the stack (SP = CBC0 at the frame head), as deep as the captures differ. `DS:CBAA` is in it; the
     *   frames prove that one, as [Q_RACE_03_slice19Race5DownStack0x197PassesAnd0x196DivergesAtRecord209] shows.
     * - CC50..CC6F: the text's glyph buffer (heap, pointer `DS:9B52`).
     */
    private val afterRace = listOf(0x9B4F..0x9B4F, 0xA3CC..0xA3CD, 0xA677..0xA677, 0xA6B4..0xA6B7, 0xC07F..0xC07F, 0xCA6E..0xCBBF, 0xCC50..0xCC6F)

    /**
     * Only in the races without a win; the parade writes both itself.
     * - 3EEE: the current song. The race's caller stops it (`ov4:D162`).
     * - 9AFA: the colour, left by the message box.
     */
    private val afterNoWin = listOf(0x3EEE..0x3EEE, 0x9AFA..0x9AFA)

    /**
     * Only in the three wins, from loading the parade's pictures:
     * - 008E..008F: segment of the file loader's far pointer (`017f:01E8`). In the result record too.
     * - AC60..AC9A: the loader's read buffer, its last short block.
     */
    private val loader = 0x8E..0x8F
    private val afterWin = listOf(loader, 0xAC60..0xAC9A)

    /**
     * And in the C heap: the size words, bit 0 = free, of the four blocks freed after the last frame (`ov4:BCF4`,
     * `D151`): RACE (`DS:C2BC`), LAPS (`C306`), MED (`C352`) and the track table (`C308`). A win parade loads GALLERY1's
     * directory into the first, 11Ch bytes with the next block's size word.
     */
    private fun freed(frame0: DsImage, won: Boolean): List<IntRange> = listOf(0xC2BC, 0xC306, 0xC352, 0xC308).map { pointer ->
        val size = frame0.u16(pointer) - 2
        size..(if (won && pointer == 0xC2BC) size + 0x11B else size)
    }

    /**
     * Compared, but equal from the start: the far and heap pointers above and `C354..C363` of the gallery, taken from
     * `frame0.bin`, and the medics' clip rect, which they set and set back (`ov4:D7B0`, `DA0D`).
     */
    private val untouched = listOf(0xC1E4..0xC1EB, 0xC2BC..0xC2BD, 0xC306..0xC309, 0xC352..0xC363)

    // ------------------------------------------------------------------ the log

    private class Record(val kind: String, val t: Long, val chunks: Map<Int, ByteArray>) {
        fun u16(at: Int) = chunks.getValue(0x40).u16le(at - 0x40)
        fun word(at: Int) = chunks.entries.single { (base, b) -> at in base until base + b.size }.let { (base, b) -> b.u16le(at - base) }
        val held get() = chunks.getValue(0x40)[HELD - 0x40].toInt() and 0xFF
    }

    private class Recording(val frame0: ByteArray, val after: ByteArray, val log: List<Record>)

    private fun parse(line: String, where: String): Record {
        val texts = TEXT.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
        val numbers = NUMBER.findAll(line).associate { it.groupValues[1] to it.groupValues[2].toLong() }
        val chunks = texts.filterKeys { it.length == 4 }.entries.associate { (at, hex) -> at.toInt(16) to hex.hexToByteArray() }
        val r = Record(texts.getValue("k"), numbers.getValue("t"), chunks)
        assertTrue(0x40 in chunks, "$where: no chunk 0040")
        assertEquals(r.held.toLong(), numbers["a2"], "$where: a2")
        return r
    }

    /** Fails on anything missing: a file, a record, a chunk or a part of one. */
    private fun load(re: File, spec: Spec): Recording {
        val dir = File(re, "captures/${spec.dir}")
        assertTrue(dir.isDirectory, "missing $dir")
        fun file(name: String) = File(dir, name).also { assertTrue(it.isFile, "missing $it") }
        val log = file("log.jsonl").readLines().mapIndexed { n, line -> parse(line, "${spec.dir} record $n") }
        assertEquals(List(spec.records) { "frame" } + "end" + "result", log.map { it.kind }, "${spec.dir}: records")
        log.forEachIndexed { n, r ->
            val expected = if (r.kind == "frame") spec.chunks else spec.chunks + PROVINCES
            assertEquals(expected, r.chunks.mapValues { it.value.size }, "${spec.dir} record $n: chunks")
        }
        val (frame0, after) = listOf("frame0.bin", "after.bin").map { file(it).readBytes() }
        assertEquals(listOf(0x10000, 0x10000), listOf(frame0.size, after.size), spec.dir)
        return Recording(frame0, after, log)
    }

    // ------------------------------------------------------------------ the replay

    /** The frame that starts at log record [record] ends unlike the next record, whose `DS:C322` is [frames]. */
    private class Divergence(val record: Int, val frames: Int, val bytes: List<String>)

    private class Run(val m: GameMachine, val sim: RaceSim) {
        val events = mutableMapOf<String, Int>()
        var steps = 0
        var compared = 0
        var changed = 0
        var medics = 0
        var divergence: Divergence? = null
        var painter: Painter? = null
        val ds get() = m.ds

        init {
            sim.onEvent = { e, i -> events.merge(if (e in BY_CHARIOT) "$e $i" else "$e", 1, Int::plus) }
        }
    }

    private fun run(ds: ByteArray): Run {
        val m = GameMachine(DsImage(ds.copyOf()), SyntheticBoot.assets())
        return Run(m, RaceSim(m.ds, m.rng, m.mouse, m.keyboard))
    }

    private fun DsImage.diff(r: Record, except: Set<Int>): List<String> = buildList {
        for ((base, bytes) in r.chunks) for (k in bytes.indices) {
            if (bytes[k] != this@diff.bytes[base + k] && base + k !in except) {
                add("DS:%04X port %02X game %02X".format(base + k, u8(base + k), bytes[k].toInt() and 0xFF))
            }
        }
    }

    private fun MouseDriver.feed(r: Record) {
        hostMove(r.u16(MouseDriver.POS_X), r.u16(MouseDriver.POS_Y))
        for (b in 0..2) hostButton(b, r.u16(MouseDriver.BUTTONS) shr b and 1 != 0)
    }

    /** One pass of the loop `ov4:D0C7..D144`; with the medics in it when the player's race ends with them. */
    private fun Run.frame() {
        val drawn = sim.stepFrame()
        steps++
        val seq = drawn.medicsSeq
        if (seq == null) {
            painter?.track(drawn)
        } else {
            painter?.beforeMedics(drawn)
            val state = sim.medicsInit(seq)
            while (!state.done) {
                val snap = sim.stepMedicsFrame(state)
                painter?.medics(snap)
                medics++
            }
            sim.medicsEnd()
            painter?.afterMedics()
        }
        painter?.panel()
        sim.updatePanelStackWord()
    }

    /**
     * From record to record up to the end record, or the first that differs. How many frames lie between two records is
     * [Spec.missed]'s word, not the log's: `DS:C322` is compared like the rest.
     */
    private fun race(
        spec: Spec, rec: Recording, downStackWord: Int? = null, prepare: Run.() -> Unit = {}, beforeFrames: Run.(Int, Int) -> Unit = { _, _ -> },
    ): Run {
        val run = run(rec.frame0).apply(prepare)
        val ds = run.ds
        downStackWord?.let { run.sim.downStackWord = it }
        assertEquals(emptyList(), ds.diff(rec.log[0], hostBytes), "${spec.dir}: frame0.bin is not record 0")
        for (n in 0 until spec.records) {
            val input = rec.log[n]
            val next = rec.log[n + 1]
            ds.w8(HELD, input.held)
            run.m.mouse.feed(input)
            val frames = 1 + spec.missed.count { it == n }
            run.beforeFrames(n, frames)
            repeat(frames) {
                assertEquals(0, ds.u16(RACE_OVER), "${spec.dir}: over before record ${n + 1}")
                run.frame()
            }
            val bytes = ds.diff(next, hostBytes)
            if (bytes.isNotEmpty()) {
                run.divergence = Divergence(n, next.word(RACE_FRAMES), bytes)
                return run
            }
            assertEquals(next.kind == "end", ds.u16(RACE_OVER) != 0, "${spec.dir}: over at record ${n + 1}")
            for ((base, now) in next.chunks) for (k in now.indices) {
                if (base + k in hostBytes) continue
                run.compared++
                if (input.chunks[base]?.let { it[k] != now[k] } == true) run.changed++
            }
        }
        return run
    }

    /**
     * The win parade by the port's own [runParade]; blank pictures, as nothing here looks at the screen. Its last frame
     * is the one in which a key is waiting, so the key goes in on that frame's last tick.
     */
    private fun parade(m: GameMachine, cut: Int?) {
        val blank = Picture(1, 1, 0, 0, -1, 0, ByteArray(1), usesPaletteTable = false)
        var done = false
        m.context = InputContext.StrategicMap
        m.start { runParade(m, GalleryAssets(blank, blank, List(25) { blank }), mode = 0); done = true }
        val ticks = 7 * (PARADE_GALLOP + (cut ?: PARADE_POSES))
        repeat(ticks - 1) { m.tick() }
        assertTrue(!done, "the parade is over early")
        if (cut != null) m.post(GameAction.Char(' '.code))
        m.tick()
        assertTrue(done, "the parade goes on")
    }

    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    private fun recordings(): Sequence<Pair<Spec, Recording>>? {
        val re = TestData.reDirOrSkip() ?: return null
        return SPECS.asSequence().map { it to load(re, it) }
    }

    private fun recording(dir: String): Pair<Spec, Recording>? {
        val re = TestData.reDirOrSkip() ?: return null
        val spec = SPECS.single { it.dir == dir }
        return spec to load(re, spec)
    }

    private fun assertSame(run: Run, spec: Spec) = assertNull(
        run.divergence?.let { "${spec.dir} frame from record ${it.record} (to DS:C322 = ${it.frames}), ${it.bytes.size}: ${it.bytes.take(12)}" },
    )

    /** The results and, after a win, the parade: `ov4:D171`. */
    private fun Run.finish(spec: Spec, cut: Int? = spec.paradeCut) {
        val out = sim.applyResults(sim.sortOrder())
        assertEquals(spec.order, out.order.toList(), "${spec.dir}: order")
        assertEquals(spec.place, if (out.playerFailed) null else out.playerPlace, "${spec.dir}: place")
        assertEquals(spec.won, out.wonParade, "${spec.dir}: win parade")
        if (out.wonParade) parade(m, cut)
    }

    private fun Run.afterDifferences(spec: Spec, rec: Recording): List<String> = ds.differences(DsImage(rec.after), afterAddresses(spec, rec))

    private fun afterAddresses(spec: Spec, rec: Recording): List<Int> {
        val skipped = hostBytes + (afterRace + (if (spec.won) afterWin else afterNoWin) + freed(DsImage(rec.frame0), spec.won)).flatten()
        return (0..0xFFFF).filter { it !in skipped }
    }

    @Test
    fun all13RacesReplayWithoutADifference() {
        val recordings = recordings() ?: return
        val got = mutableListOf<String>()
        val pinned = mutableListOf<String>()
        val total = IntArray(4)
        for ((spec, rec) in recordings) {
            val run = race(spec, rec)
            assertSame(run, spec)
            val ds = run.ds
            val before = DsImage(rec.frame0)
            assertEquals(spec.records + spec.missed.size, run.steps, "${spec.dir}: frames")
            assertEquals(spec.medics, run.medics, "${spec.dir}: medics")
            assertEquals(spec.events, run.events, "${spec.dir}: events")
            assertEquals(spec.difficulty, before.u8(LEVELS + 1), "${spec.dir}: difficulty")

            run.finish(spec)
            assertEquals(emptyList(), ds.diff(rec.log.last(), if (spec.won) hostBytes + loader else hostBytes), "${spec.dir}: result record")
            assertEquals(emptyList(), run.afterDifferences(spec, rec), "${spec.dir}: after.bin")
            assertEquals(spec.skill, before.s8(RACE_SKILL_BASE) to ds.s8(RACE_SKILL_BASE), "${spec.dir}: skill")
            for (at in untouched.flatten()) assertEquals(rec.frame0[at], rec.after[at], "${spec.dir}: DS:%04X".format(at))

            val afterChanged = afterAddresses(spec, rec).count { rec.after[it] != rec.frame0[it] }
            got += "${spec.dir} ${run.compared} ${run.changed} $afterChanged"
            pinned += "${spec.dir} ${spec.compared} ${spec.changed} ${spec.afterChanged}"
            listOf(spec.records, spec.missed.size, run.compared, run.changed).forEachIndexed { k, n -> total[k] += n }
        }
        assertEquals(pinned.joinToString("\n"), got.joinToString("\n"))
        assertEquals(TOTALS, total.toList())
    }

    /** No range of [afterRace] and the lists beside it is longer than the captures need. */
    @Test
    fun everyExclusionOfAfterBinIsNeededAtBothEnds() {
        val recordings = recordings() ?: return
        val unused = (afterRace + afterNoWin + afterWin).flatMap { listOf(it.first, it.last) }.toMutableSet()
        for ((spec, rec) in recordings) {
            val run = race(spec, rec)
            run.finish(spec)
            unused.removeAll { run.ds.bytes[it] != rec.after[it] }
            for (at in freed(DsImage(rec.frame0), spec.won).flatMap { listOf(it.first, it.last) }) {
                assertTrue(run.ds.bytes[at] != rec.after[at], "${spec.dir}: DS:%04X is equal".format(at))
            }
        }
        assertEquals(emptyList(), unused.map { "%04X".format(it) })
    }

    /**
     * `DS:C322` aside, one frame fewer or more never gives the next record: [Spec.missed] cannot hide an error. The
     * right number, tried the same way, always does, so it is the count that makes the difference.
     */
    @Test
    fun aWrongNumberOfFramesNeverMatches() {
        val recordings = recordings() ?: return
        val except = hostBytes + (RACE_FRAMES..RACE_FRAMES + 1)
        var right = 0
        var wrong = 0
        for ((spec, rec) in recordings) {
            val run = race(spec, rec) { n, frames ->
                fun after(count: Int): List<String> {
                    val other = run(ds.bytes)
                    other.m.mouse.feed(rec.log[n])
                    repeat(count) { other.frame() }
                    return other.ds.diff(rec.log[n + 1], except)
                }
                assertEquals(emptyList(), after(frames), "${spec.dir} record ${n + 1} after the right $frames frames")
                right++
                for (count in listOf(frames - 1, frames + 1)) {
                    assertTrue(after(count).isNotEmpty(), "${spec.dir} record ${n + 1} matches after $count frames, not $frames")
                    wrong++
                }
            }
            assertSame(run, spec)
        }
        assertEquals(TOTALS[0] to 2 * TOTALS[0], right to wrong)
    }

    /**
     * The recorder's clock gives the same missed heads, 7 ticks a frame. It also fits [Spec.medics] with 8 a frame and 3
     * over: measured, not from the listing, and a check of the difference between the two counts only.
     */
    @Test
    fun theClockAgreesWithTheMissedHeads() {
        val recordings = recordings() ?: return
        val slow = mutableListOf<String>()
        val medics = mutableListOf<String>()
        for ((spec, rec) in recordings) {
            for (n in 0 until spec.records) {
                val ticks = rec.log[n + 1].t - rec.log[n].t
                if (ticks / 7 != 1L + spec.missed.count { it == n }) slow += "${spec.dir} $n: $ticks"
                // The scene is in the last frame.
                if (spec.medics > 0 && n == spec.records - 1) {
                    assertEquals(8L * spec.medics + 3, ticks, "${spec.dir}: ticks of the medics scene")
                    medics += spec.dir
                }
            }
        }
        // The two medics scenes, and one frame of the lash race that took 14 ticks.
        assertEquals(listOf("slice7/race1 175: 763", "slice19/race5 232: 595", "slice58/lash 0: 14"), slow)
        assertEquals(listOf("slice7/race1", "slice19/race5"), medics)
    }

    /** The third contact of a rect lands on the next one's: `DS:C34C` in race4. */
    @Test
    fun Q_RACE_01_contactSpillInSlice19Race4() {
        val (spec, rec) = recording("slice19/race4") ?: return
        val seen = mutableMapOf<Int, Int>()
        assertSame(race(spec, rec) { n, _ -> if (n == 500 || n == 879) seen[n] = ds.u8(0xC34C) }, spec)
        assertEquals(mapOf(500 to 0x22, 879 to 0x12), seen)
    }

    /** A lash on horses 0x12 writes its damage past the array: `DS:C3FA`. */
    @Test
    fun Q_RACE_02_horseLashSpillInSlice58() {
        val (spec, rec) = recording("slice58/lash") ?: return
        val run = race(spec, rec)
        assertSame(run, spec)
        val changed = (0xC3E8..0xC42F).filter { rec.after[it] != rec.frame0[it] }
        assertEquals(listOf(0xC3FA), changed)
        assertEquals(listOf(0, 40, 40), listOf(rec.frame0[0xC3FA].toInt(), rec.after[0xC3FA].toInt(), run.ds.u8(0xC3FA)))
    }

    @Test
    fun Q_RACE_03_slice19Race5DownStack0x197PassesAnd0x196DivergesAtRecord209() {
        val (spec, rec) = recording("slice19/race5") ?: return
        assertSame(race(spec, rec, downStackWord = 0x197), spec)
        val d = assertNotNull(race(spec, rec, downStackWord = 0x196).divergence)
        assertEquals(209 to 214, d.record to d.frames)
    }

    /** `ov4:DAD5` in another race: `[bp-12h]` before each chariot's compare with AX, its distance. */
    @Test
    fun Q_RACE_03_slice7ProbeCbaaMatches1200HitsOver302Frames() {
        val re = TestData.reDirOrSkip() ?: return
        val file = File(re, "captures/slice7/probe/cbaa.jsonl")
        assertTrue(file.isFile, "missing $file")
        val hits = file.readLines().map { line -> NUMBER.findAll(line).associate { it.groupValues[1] to it.groupValues[2].toInt() } }
        fun Map<String, Int>.of(name: String) = getValue(name)
        assertEquals(List(1200) { it }, hits.map { it.of("hit") })
        assertEquals(setOf(RACE_STACK_GARBAGE), hits.map { it.of("bp") - 0x12 }.toSet())
        assertEquals(setOf(0x0FE2), hits.map { it.of("ss") }.toSet())
        val frames = hits.groupBy { it.of("frame") }
        assertEquals((0..301).toList(), frames.keys.toList())
        assertEquals(listOf(0, 0xDC, 0xDC, 0xDC), frames.getValue(0).map { it.of("cbaa") })
        assertEquals(mapOf(0 to 1, 0xDC to 3, 0xCBB6 to 4, 0xCBBA to 12, 0xD499 to 1180), hits.groupingBy { it.of("cbaa") }.eachCount())
        // Above any distance the compare can see: (127 + 1) * 368 + 367.
        assertEquals(52150, hits.filter { it.of("frame") > 0 }.minOf { it.of("cbaa") })
        for (f in frames.values) for ((a, b) in f.zipWithNext()) assertEquals(maxOf(a.of("cbaa"), a.of("ax")), b.of("cbaa"), "hit ${b["hit"]}")

        // The three words are the ones the port leaves, by what the panel redraws.
        val words = listOf(F_LAPS, F_CDMG, null).map { flag ->
            run(ByteArray(0x10000)).run { flag?.let { ds.w16(it, 0xFFFF) }; sim.updatePanelStackWord(); ds.u16(RACE_STACK_GARBAGE) }
        }
        assertEquals(listOf(0xCBB6, 0xCBBA, 0xD499), words)
    }

    /**
     * How long the win parades were. The recorder did not log them; `after.bin` has the brazier's byte, stepped mod 5 in
     * every frame, and the RNG, called on the first 34 pose frames only. For race3 both ask for 18 pose frames, as
     * `tools/proofs.py` gives it. The other two match the listing's full 76 (`ov4:C207..C20B`), but also 36, 41, .. 71.
     */
    @Test
    fun theWinParadesHaveTheirRecordedLength() {
        val recordings = recordings() ?: return
        var wins = 0
        for ((spec, rec) in recordings) {
            if (!spec.won) continue
            wins++
            val end = race(spec, rec).ds.bytes.copyOf()
            val fits = (1..PARADE_POSES).filter { poses ->
                val run = run(end)
                run.finish(spec, cut = poses.takeIf { it < PARADE_POSES })
                run.afterDifferences(spec, rec).isEmpty()
            }
            assertEquals(if (spec.paradeCut != null) listOf(18) else (36..76 step 5).toList(), fits, spec.dir)
        }
        assertEquals(3, wins)
    }

    // ------------------------------------------------------------------ the live race

    /** The keyboard handler's last bit, flags and press counter: the recorder wrote `DS:00A2` itself, the port gets keys. */
    private val keyboard = 0xA3..0xA5

    /** The panel's flags: cleared at the frame head, but here the frame is looked at before its wait and panel. */
    private val panelFlags = listOf(F_SPD, F_HORSE, F_LAPS, F_CDMG).flatMap { listOf(it, it + 1) }

    /** What the player does to go from [from]'s input to [to]'s: at most one key and two buttons, and the pointer. */
    private fun GameMachine.play(from: Record?, to: Record): Int {
        val events = buildList {
            val held = from?.held ?: 0
            if (held != to.held) {
                if (held != 0) add(GameAction.Direction(held, false))
                if (to.held != 0) add(GameAction.Direction(to.held, true))
            }
            for (b in 0..1) {
                val down = to.u16(MouseDriver.BUTTONS) shr b and 1 != 0
                if (down != ((from?.u16(MouseDriver.BUTTONS) ?: 0) shr b and 1 != 0)) add(GameAction.PointerButton(b + 1, down))
            }
        }
        post(GameAction.PointerMove(to.u16(MouseDriver.POS_X), to.u16(MouseDriver.POS_Y)))
        events.forEach(::post)
        return events.size
    }

    /**
     * The 12 races that have their `entry.bin`, played through [GameHooks.race] with input only: the preparation, the
     * recorded input, the medics, the result box and the parade. Every record and `after.bin` as
     * [all13RacesReplayWithoutADifference] compares them, and the ticks and the last picture besides.
     *
     * The recorded input is keys only, and of those only up, down and up+right (`DS:00A2` 8, 4 and 9): no recording
     * presses a button, moves the mouse or steers with left or right alone. `ChariotRaceTest` covers those.
     */
    @Test
    fun liveRacesMatchTheRecordings() {
        val re = TestData.reDirOrSkip() ?: return
        val ready = ready() ?: return
        var records = 0
        var pictures = 0
        for (c in PREP_CAPTURES) {
            val (spec, rec) = recording(c.path) ?: return
            val frame0 = DsImage(rec.frame0)
            val ds = DsImage(File(re, "captures/${c.path}/entry.bin").readBytes())
            ds.w16(RACE_SHEET_PTR, frame0.u16(RACE_SHEET_PTR))
            val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
            // What the preparation leaves out of DS is left out here too; `frame0.bin` gives it to the other replays.
            val skipped = PREP_NOT_MODELLED + keyboard
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], ds.u16(0x684)) // the capture's
            m.context = InputContext.StrategicMap
            m.mouse.hostMove(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
            var done = false
            val cursorDepth = ds.u8(SoftwareCursor.DEPTH)
            m.start { with(GameHooks()) { race(m) }; done = true }
            m.playPrep(c, frame0)
            m.post(GameAction.Char(' '.code))
            m.tick()

            var wait = 18
            var before: Record? = null
            for (n in 0 until spec.records) {
                val input = rec.log[n]
                assertTrue(m.play(before, input) <= wait, "${spec.dir} record $n: too many keys for one frame")
                before = input
                repeat(1 + spec.missed.count { it == n }) {
                    assertEquals(0, ds.u16(RACE_OVER), "${spec.dir}: over before record ${n + 1}")
                    repeat(wait) { m.tick() }
                    wait = 7
                }
                val next = rec.log[n + 1]
                // The medics' first frame is on already.
                if (spec.medics > 0 && next.kind == "end") break
                assertEquals(emptyList(), ds.diff(next, hostBytes + skipped + panelFlags), "${spec.dir} record ${n + 1}")
                assertTrue(m.relativePointer, "${spec.dir} record ${n + 1}")
                records++
            }
            assertEquals(0xFFFF, ds.u16(RACE_OVER), "${spec.dir}: over")

            // The result box is up after the last frame's wait, or the medics' last one's: not a tick sooner.
            val last = 7 * maxOf(1, spec.medics)
            val skill = ds.s8(RACE_SKILL_BASE)
            repeat(last - 1) { m.tick() }
            assertEquals(cursorDepth, ds.u8(SoftwareCursor.DEPTH), "${spec.dir}: no box yet")
            assertEquals(spec.skill.first, skill, spec.dir)
            m.tick()
            assertEquals(cursorDepth + 1, ds.u8(SoftwareCursor.DEPTH), "${spec.dir}: the box is up")
            assertEquals(spec.skill.second, ds.s8(RACE_SKILL_BASE), "${spec.dir}: results")
            assertEquals(false, m.relativePointer, spec.dir)
            m.post(GameAction.PointerMove(155, 92))
            m.tick()
            for (shot in shots.getValue(spec.dir).filter { it.step == null }) {
                assertEquals(emptyList(), m.differencesFrom(assertNotNull(scaledShot("${shot.name}.png"))), shot.name)
                pictures++
            }

            m.post(GameAction.Char('x'.code))
            var ticks = 0
            while (!done) { assertTrue(ticks++ < 2000, "${spec.dir} does not end"); m.tick() }
            assertEquals(spec.won, ticks >= 7 * (PARADE_GALLOP + PARADE_POSES), "${spec.dir}: win parade")
            assertEquals(InputContext.StrategicMap, m.context)

            // The record is from D174, just before the gallery is freed (C2D7).
            assertEquals(0xFFFF to 0, DsImage(rec.after).u16(RACE_GALLERY_LOADED) to ds.u16(RACE_GALLERY_LOADED), spec.dir)
            val left = skipped + RACE_GALLERY_LOADED + (RACE_GALLERY_LOADED + 1)
            assertEquals(emptyList(), ds.diff(rec.log.last(), hostBytes + left), "${spec.dir}: result record")
            assertEquals(emptyList(), ds.differences(DsImage(rec.after), afterAddresses(spec, rec) - left), "${spec.dir}: after.bin")
        }
        assertEquals(listOf(13_909, 13), listOf(records, pictures))
    }

    // ------------------------------------------------------------------ the screen

    /** Draws a replayed race on a screen of its own, as the race's caller has to: `ov4:C5C4..C6FB`, then `D0C7..D144`. */
    private class Painter(ready: LoadResult.Ready, val ds: DsImage) {
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val gfx get() = m.gfx

        /** Called with the screen as it was before the frame. */
        var onTrack: (IntArray) -> Unit = {}

        /** Loading the pictures resets the sprite trees, so on a copy. */
        private val assets = RaceAssets.load(GameMachine(DsImage(ds.bytes.copyOf()), m.assets, strategic = m.strategic))
        private val track = buildTrackTable(DsImage(ds.bytes.copyOf()))

        init {
            m.display.dac.loadCmap(m.assets.cmap)
            draws(TEXT_COLOUR..TEXT_COLOUR + 1) { drawStaticRaceScreen(gfx, assets) }
        }

        /**
         * Of all 64 KiB of DS a draw call may change the colour (`DS:9AFA`: `ov4:B1A2`, `B2E8`, `B3FE`, `D408`, `D4A2`,
         * `D4F4`, `DA3B`), and [also]: the text colour (`DS:9B69`) of the static screen, `C66E`.
         */
        private fun draws(also: IntRange = IntRange.EMPTY, draw: RaceRenderer.() -> Unit) {
            val before = ds.bytes.copyOf()
            RaceRenderer.draw()
            var at = Arrays.mismatch(before, ds.bytes)
            while (at >= 0) {
                assertTrue(at in FILL_COLOUR..FILL_COLOUR + 1 || at in also, "drawing changes DS:%04X".format(at))
                before[at] = ds.bytes[at]
                at = Arrays.mismatch(before, ds.bytes)
            }
        }

        private fun screen() = m.display.screen.toArgb(m.display.dac.toPalette())

        fun track(frame: TrackFrameResult) {
            val before = screen()
            draws { drawTrackFrame(gfx, assets, track, frame) }
            onTrack(before)
        }
        fun beforeMedics(frame: TrackFrameResult) = draws { drawTrackBack(gfx, assets, frame) }
        fun medics(snap: MedicsFrameSnapshot) {
            draws { drawMedicsFrame(gfx, assets, snap) }
            draws { presentView(gfx) }
        }
        fun afterMedics() = draws { presentTrack(gfx, track) }
        fun panel() = draws { drawPanel(gfx, assets, drawAll = false) }
    }

    /** A picture of a race: after the view of frame [step], or with the result's box; [late] pixels still show the frame before. */
    private class Shot(val name: String, val step: Int? = null, val late: Int = 0)

    /**
     * The frames were found by their picture, the only one of the race that fits. Two were taken while the original was
     * painting the view.
     */
    private val shots = mapOf(
        "slice7/race1" to listOf(Shot("slice7/screens/20-after-gallery-click", 90, late = 10), Shot("slice7/screens/21-race-ended")),
        "slice7/race2" to listOf(
            Shot("slice7/screens/37-race2-running", 134, late = 5), Shot("slice7/screens/38-race2-frame600", 648), Shot("slice7/screens/39-race2-end"),
        ),
        "slice14/race3" to listOf(Shot("slice14/screens/42-race3-running", 271), Shot("slice14/screens/43-race3-end")),
        "slice19/race4" to listOf(Shot("slice19/screens/16-senator-running")),
        "slice19/race5" to listOf(Shot("slice19/screens/26-emperor-running")),
        "slice19/race6" to listOf(Shot("slice19/screens/31-race6-running", 457), Shot("slice19/screens/32-race6-later")),
        "slice19/race7" to listOf(Shot("slice19/screens/36-race7-running"), Shot("slice19/screens/37-race7-result")),
        "slice55/second" to listOf(Shot("slice55/screens/06-second")),
        "slice58/lash" to listOf(Shot("slice58/screens/03-result")),
        "slice59/third" to listOf(Shot("slice59/screens/04-result")),
        "slice60/second" to listOf(Shot("slice60/screens/03-result")),
        "slice61/legion" to listOf(Shot("slice61/screens/04-result")),
        "slice62/senator" to listOf(Shot("slice62/screens/04-result")),
    )

    /** Every frame of the 13 races is drawn, so [Painter] also checks that drawing leaves their state alone. */
    @Test
    fun drawnRacesMatchTheShots() {
        val ready = ready() ?: return
        var medics = 0
        for ((dir, wanted) in shots) {
            val (spec, rec) = recording(dir) ?: return
            val pictures = wanted.associateWith { assertNotNull(scaledShot("${it.name}.png")) }
            lateinit var painter: Painter
            var seen = 0
            fun check(shot: Shot, before: IntArray?) {
                val picture = pictures.getValue(shot)
                val differs = painter.m.differencesFrom(picture)
                assertEquals(shot.late, differs.size, "${shot.name}: $differs")
                for ((x, y) in differs) assertEquals(assertNotNull(before)[y * 320 + x] and 0xFFFFFF, picture[y * 320 + x], "${shot.name} at $x,$y")
                seen++
            }
            val run = race(spec, rec, prepare = {
                painter = Painter(ready, ds)
                this.painter = painter
                painter.onTrack = { before -> wanted.filter { it.step == steps }.forEach { check(it, before) } }
            })
            medics += run.medics

            val result = run.sim.applyResults(run.sim.sortOrder())
            val m = painter.m
            m.cursor.setSprite(m.assets.init[0], 0)
            m.mouse.hostMove(155, 92)
            m.context = InputContext.StrategicMap
            m.start { messageBox(m, painter.ds.cstr(result.resultMessagePtr)) }
            m.tick()
            wanted.filter { it.step == null }.forEach { check(it, null) }
            assertEquals(wanted.size, seen, dir)
        }
        assertTrue(medics > 0, "no race drew the medics")
    }

    private companion object {
        val TEXT = Regex("\"(\\w+)\": \"([^\"]*)\"")
        val NUMBER = Regex("\"(\\w+)\": (\\d+)")

        val BY_CHARIOT = setOf(RaceEvent.WRECK, RaceEvent.CRASH_BY_DAMAGE, RaceEvent.CRASH_IN_TURN)

        /** `racelog.py`'s RANGES and PROVINCES; race1 was recorded before the first were widened. */
        val CHUNKS = mapOf(
            0x0040 to 0x90, 0x154C to 4, 0x5940 to 0x10, 0x6340 to 0x10, 0x8000 to 0x900, 0x8920 to 0x10, 0x8960 to 0x10,
            0x8A88 to 0x20, 0x8BA0 to 0x20, 0xAA70 to 0x50, 0xC080 to 0x2F0,
        )
        val RACE1_CHUNKS = CHUNKS - 0x8000 - 0xAA70 - 0xC080 +
            mapOf(0x83A0 to 0x50, 0x87D0 to 0x60, 0xAAB0 to 0x18, 0xC080 to 0x90, 0xC2B0 to 0xC0)
        val PROVINCES = 0x526C to 27 * 32

        /** Frames of the win parade: the four gallop past, the player poses (`ov4:C055..C10C`, `C207..C20B` n > 4Bh). */
        const val PARADE_GALLOP = 99
        const val PARADE_POSES = 76

        val SPECS = listOf(
            Spec(
                "slice7/race1", 0, 176, listOf(66), listOf(0, 3, 1, 2), null, 95 to 95,
                compared = 141_312, changed = 4_081, afterChanged = 151,
                mapOf("AI_TURN" to 90, "CRASH_IN_TURN 3" to 1, "LASH_ON_CHARIOT" to 1, "WRECK 3" to 49),
                medics = 95, chunks = RACE1_CHUNKS,
            ),
            Spec(
                "slice7/race2", 0, 1279, listOf(67, 400, 500, 559, 626, 744, 925, 925, 929, 1090, 1099, 1266), listOf(3, 0, 1, 2), 0, 95 to 95,
                compared = 4_346_906, changed = 62_691, afterChanged = 148,
                mapOf("AI_TURN" to 2389, "EMPTY_BUMP" to 1),
            ),
            Spec(
                "slice14/race3", 1, 1245, listOf(0, 771), listOf(3, 0, 1, 2), 0, 95 to 95,
                compared = 4_231_374, changed = 46_179, afterChanged = 183,
                mapOf("AI_TURN" to 824, "AI_TURN_STEERS_IN" to 264, "CRASH_BY_DAMAGE 1" to 17, "CRASH_BY_DAMAGE 2" to 10, "WRECK 1" to 83, "WRECK 2" to 31),
                paradeCut = 18,
            ),
            Spec(
                "slice19/race4", 2, 1200, listOf(56, 227, 296, 337, 525, 690, 969, 1121), listOf(3, 2, 0, 1), 0, 95 to 95,
                compared = 4_078_464, changed = 58_827, afterChanged = 170,
                mapOf("AI_TURN" to 1654, "AI_TURN_STEERS_IN" to 230, "CONTACT_SPILL" to 96, "CRASH_BY_DAMAGE 1" to 17, "EMPTY_BUMP" to 117, "LASH_ON_CHARIOT" to 1, "WRECK 1" to 76),
            ),
            Spec(
                "slice19/race5", 3, 233, listOf(9, 39, 77, 145), listOf(3, 0, 1, 2), null, 95 to 95,
                compared = 792_598, changed = 10_685, afterChanged = 149,
                mapOf("AI_TURN" to 151, "AI_TURN_STEERS_IN" to 30, "CRASH_IN_TURN 3" to 1, "WRECK 3" to 105),
                medics = 74,
            ),
            Spec(
                "slice19/race6", 3, 1242, listOf(235, 529, 579, 672, 782, 809, 897, 1026), listOf(1, 2, 0, 3), 3, 95 to 93,
                compared = 4_221_180, changed = 58_926, afterChanged = 150,
                mapOf("AI_TURN" to 1977, "AI_TURN_STEERS_IN" to 501, "EMPTY_BUMP" to 45, "PLAYER_ALONE" to 1),
            ),
            Spec(
                "slice19/race7", 3, 1194, listOf(588, 684, 1078, 1096), listOf(2, 0, 3, 1), 2, 93 to 93,
                compared = 4_058_076, changed = 49_825, afterChanged = 158,
                mapOf("AI_TURN" to 1300, "AI_TURN_STEERS_IN" to 339, "CRASH_BY_DAMAGE 1" to 2, "PLAYER_ALONE" to 1, "WRECK 1" to 68),
            ),
            Spec(
                "slice55/second", 0, 1505, listOf(125, 418, 653, 748, 769, 933, 982, 990, 1020, 1055, 1068, 1089, 1280), listOf(0, 3, 1, 2), 1, 95 to 95,
                compared = 5_114_854, changed = 68_987, afterChanged = 141,
                mapOf("AI_TURN" to 2795, "EMPTY_BUMP" to 9),
            ),
            Spec(
                "slice58/lash", 0, 1259, listOf(12, 161, 170, 179, 284, 322, 376, 408, 494, 521, 545, 708, 1011, 1028, 1071, 1142), listOf(0, 3, 1, 2), 1, 95 to 95,
                compared = 4_278_946, changed = 63_194, afterChanged = 157,
                mapOf("AI_TURN" to 2162, "EMPTY_BUMP" to 1, "LASH_ON_HORSES" to 8),
            ),
            Spec(
                "slice59/third", 0, 1704, listOf(338, 358, 550, 874, 1151), listOf(0, 1, 3, 2), 2, 95 to 92,
                compared = 5_791_056, changed = 77_224, afterChanged = 147,
                mapOf("AI_TURN" to 3197, "EMPTY_BUMP" to 56, "LASH_ON_CHARIOT" to 1, "PLAYER_ALONE" to 1),
            ),
            Spec(
                "slice60/second", 0, 1448, listOf(0, 196, 209, 569, 574, 682, 946), listOf(0, 3, 2, 1), 1, 95 to 95,
                compared = 4_921_168, changed = 66_366, afterChanged = 153,
                mapOf("AI_TURN" to 2718, "EMPTY_BUMP" to 1),
            ),
            Spec(
                "slice61/legion", 1, 1427, listOf(106, 157, 1352), listOf(0, 2, 3, 1), 2, 80 to 83,
                compared = 4_849_810, changed = 64_373, afterChanged = 163,
                mapOf("AI_TURN" to 2029, "AI_TURN_STEERS_IN" to 692, "CRASH_BY_DAMAGE 1" to 3, "CRASH_IN_TURN 1" to 2, "EMPTY_BUMP" to 13, "LASH_ON_CHARIOT" to 1, "PLAYER_ALONE" to 1, "WRECK 1" to 1),
            ),
            Spec(
                "slice62/senator", 2, 1244, listOf(245, 438), listOf(1, 2, 0, 3), 3, 80 to 84,
                compared = 4_227_976, changed = 58_849, afterChanged = 148,
                mapOf("AI_TURN" to 1982, "AI_TURN_STEERS_IN" to 250, "EMPTY_BUMP" to 22, "LASH_ON_CHARIOT" to 1, "PLAYER_ALONE" to 1),
            ),
        )

        /** Frame records, missed heads, bytes compared, bytes changed. */
        val TOTALS = listOf(15_156, 85, 51_053_720, 690_207)
    }
}
