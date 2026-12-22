package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_DIFFICULTY
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_O_INDEX
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ARENA_P_INDEX
import pl.pelotasplus.centurion.arena.CAT
import pl.pelotasplus.centurion.arena.GLADIATORS
import pl.pelotasplus.centurion.arena.GLADIATOR_SIZE
import pl.pelotasplus.centurion.arena.MAN_BODY
import pl.pelotasplus.centurion.arena.MEN
import pl.pelotasplus.centurion.arena.TRAINING_LABELS
import pl.pelotasplus.centurion.arena.TRAINING_LABEL_SIZE
import pl.pelotasplus.centurion.arena.fighterDead
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterLast
import pl.pelotasplus.centurion.arena.fighterLevel
import pl.pelotasplus.centurion.arena.fighterState
import pl.pelotasplus.centurion.arena.fighterTable
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.fighterY
import pl.pelotasplus.centurion.arena.loadFighters
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.manBody
import pl.pelotasplus.centurion.arena.manGeneration
import pl.pelotasplus.centurion.arena.manLevel
import pl.pelotasplus.centurion.arena.manLost
import pl.pelotasplus.centurion.arena.manName
import pl.pelotasplus.centurion.arena.manPersonality
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.manWon
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterLast
import pl.pelotasplus.centurion.arena.setFighterState
import pl.pelotasplus.centurion.arena.setFighterX
import pl.pelotasplus.centurion.arena.setManLevel
import pl.pelotasplus.centurion.arena.setManLost
import pl.pelotasplus.centurion.arena.setManStatus
import pl.pelotasplus.centurion.arena.setManWon
import pl.pelotasplus.centurion.arena.setUpFighters
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ArenaDataTest {
    private fun ovlDs(ready: LoadResult.Ready) = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))

    private fun capture(re: File, path: String) = DsImage(File(re, "captures/$path").readBytes())

    private fun size(p: Picture) = p.width to p.height

    /** Records every MGLAD block asked for. */
    private class Recorder(private val real: StrategicAssets) : StrategicAssets {
        val asked = mutableListOf<String>()
        override val mapCbm get() = real.mapCbm
        override val newGame get() = real.newGame
        override fun mglad(name: String): ByteArray {
            asked += name.uppercase()
            return real.mglad(name)
        }
    }

    // ------------------------------------------------------------------ MGLAD

    /** Names and sizes from `tools/cndat.py list MGLAD` and `tools/sprites.py list MGLAD *`. */
    @Test
    fun mgladHasItsPictures() {
        val ready = readyOrSkip() ?: return
        val assets = GameAssets.strategic(ready)
        val show = loadShow(GameMachine(ovlDs(ready), GameAssets.boot(ready), strategic = assets))
        assertEquals(320 to 200, size(show.coloseum))
        assertEquals(320 to 74, size(show.arenaBtm))
        assertEquals(4, show.arena.size)
        assertEquals(320 to 126, size(show.arena[0]))
        assertEquals(156 to 62, size(show.arena[3]))
        assertEquals(7, show.show.size)
        assertEquals(
            mapOf("RMAN" to 12, "LMAN" to 12, "RWIMP" to 10, "LWIMP" to 10, "LCAT0" to 5, "LCAT1" to 5, "LCAT2" to 5),
            listOf("RMAN", "LMAN", "RWIMP", "LWIMP", "LCAT0", "LCAT1", "LCAT2").associateWith { assets.mgladSprites(it).size },
        )
    }

    /** `ov3:B103`, `B114`, `B162`, `B173`: the original's order; in DS only the picture cache changes. */
    @Test
    fun loadShowFollowsTheOriginalsOrder() {
        val ready = readyOrSkip() ?: return
        val src = Recorder(GameAssets.strategic(ready))
        val ds = ovlDs(ready)
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = src)
        val before = ds.bytes.copyOf()
        val show = loadShow(m)
        assertEquals(
            listOf("ARENABTM.CBM", "COLOSEUM.CBM", "SHOWHDR.LZW", "SHOWDAT.LZW", "ARENAHDR.LZW", "ARENADAT.LZW"),
            src.asked,
        )
        assertEquals(listOf(0x0274, 0x0275), before.indices.filter { before[it] != ds.bytes[it] })
        // Slot 4 is evicted when the map comes back; the show keeps its own picture.
        m.pictures.ensure(0)
        assertFailsWith<IllegalStateException> { m.pictures.arenaBtm }
        assertEquals(320 to 74, size(show.arenaBtm))
    }

    /** `ov3:B245..B284`: the player's set first, both by the body of the man at `AA51` / `AA50`. */
    @Test
    fun fighterSetsFollowTheBody() {
        val ready = readyOrSkip() ?: return
        val src = Recorder(GameAssets.strategic(ready))
        val m = GameMachine(ovlDs(ready), GameAssets.boot(ready), strategic = src)
        m.ds.w8(ARENA_P_INDEX, 3)
        m.ds.w8(ARENA_O_INDEX, 9)
        fun load(pBody: Int, oBody: Int): Pair<List<String>, List<Int>> {
            m.ds.w8(GLADIATORS + GLADIATOR_SIZE * 3 + MAN_BODY, pBody)
            m.ds.w8(GLADIATORS + GLADIATOR_SIZE * 9 + MAN_BODY, oBody)
            src.asked.clear()
            val f = loadFighters(m)
            return src.asked.toList() to listOf(f.p.size, f.o.size)
        }
        fun files(p: String, o: String) = listOf("${p}HDR.LZW", "${p}DAT.LZW", "${o}HDR.LZW", "${o}DAT.LZW")
        assertEquals(files("RMAN", "LWIMP") to listOf(12, 10), load(0, 1))
        assertEquals(files("RWIMP", "LMAN") to listOf(10, 12), load(1, 0))
        for (cat in 0..2) assertEquals(files("RMAN", "LCAT$cat") to listOf(12, 5), load(0, 2 + cat))
    }

    // ------------------------------------------------------------------ roster

    @Test
    fun rosterNames() {
        val ds = capture(TestData.reDirOrSkip() ?: return, "slice63/up/entry.bin")
        assertEquals(
            listOf(
                "Flavius ", "Marcus ", "Brutus ", "Marius ", "Tillius ", "Cassius ", "Flaminius ", "Spartacus ",
                "Julius ", "Publius ",
            ),
            List(MEN) { ds.cstr(ds.manName(it)) },
        )
        assertEquals(listOf("Black Panther ", "Wild Lioness ", "Snow Leopard "), List(3) { ds.cstr(ds.manName(MEN + it)) })
        assertEquals(listOf(1, 0, 1, 0, 1, 1, 1, 1, 1, 1, 2, 3, 4), List(MEN + 3) { ds.manBody(it) })
        assertEquals(listOf(1, 0, 3, 2, 3, 3, 1, 3, 1, 2, CAT, CAT, CAT), List(MEN + 3) { ds.manPersonality(it) })
        assertEquals(listOf(1, 1, 3, 1, 2, 2, 1, 1, 2, 1, 0, 0, 0), List(MEN + 3) { ds.manGeneration(it) })
        assertEquals(listOf(0, 1, 0, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0), List(MEN + 3) { ds.manWon(it) })
        assertEquals(listOf(0, 0, 0, 3, 0, 0, 0, 1, 0, 1, 0, 0, 0), List(MEN + 3) { ds.manLost(it) })
        assertEquals(List(MEN + 3) { 0 }, List(MEN + 3) { ds.manStatus(it) })
        assertEquals(listOf(0, 1, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0), List(MEN + 3) { ds.manLevel(it) })
    }

    /** `ov3:B5AC..B5FF`: the labels' stack buffer, as `arena-training.bin` holds it; it ends below the race's `CBAA`. */
    @Test
    fun trainingLabelsOnTheStack() {
        val ds = capture(TestData.reDirOrSkip() ?: return, "slice18/panels/arena-training.bin")
        assertEquals(
            listOf("Trainee (10 Talents)", "Slave (20 Talents)", "Veteran (30 Talents)", "Master (40 Talents)"),
            List(4) { ds.cstr(TRAINING_LABELS + TRAINING_LABEL_SIZE * it) },
        )
        assertEquals(0xCB7C, TRAINING_LABELS + TRAINING_LABEL_SIZE * 4)
    }

    // ------------------------------------------------------------------ fighters

    /** The 17 bouts of Appendix A of plan 4d. */
    private val bouts = listOf(
        "slice8/show1", "slice8/show2", "slice14/show4", "slice19/show5", "slice50/show", "slice51/up", "slice51/cat",
        "slice52/wall", "slice53/close", "slice53/crowd", "slice54/lost", "slice63/up", "slice63/gap", "slice64/upset",
        "slice65/nowin", "slice65/move", "slice72/clamp",
    )

    /** `ov3:C288` on the DS before the show, with the bought men in place, against the DS at `ov3:B30D`. */
    @Test
    fun setUpFightersMatchesTheRecordings() {
        val re = TestData.reDirOrSkip() ?: return
        for (bout in bouts) {
            val ds = capture(re, "$bout/entry.bin")
            val setup = capture(re, "$bout/setup.bin")
            for (at in listOf(ARENA_O_INDEX, ARENA_P_INDEX) + (GLADIATORS until GLADIATORS + GLADIATOR_SIZE * (MEN + 3))) {
                ds.w8(at, setup.u8(at))
            }
            setUpFighters(ds)
            assertEquals(emptyList(), (0xAA52..0xAA77).filter { ds.u8(it) != setup.u8(it) }.map { it.toString(16) }, bout)
        }
    }

    /** Every body on both sides (no recording has an opponent of body 0), over garbage; nothing else is written. */
    @Test
    fun setUpFightersReadsTheTablesOfEachBody() {
        val ready = readyOrSkip() ?: return
        fun run(pBody: Int, oBody: Int): DsImage {
            val ds = ovlDs(ready)
            for (at in 0xAA52..0xAA77) ds.w8(at, 0xEE)
            ds.w8(ARENA_P_INDEX, 3)
            ds.w8(ARENA_O_INDEX, 9)
            ds.w8(GLADIATORS + GLADIATOR_SIZE * 3 + MAN_BODY, pBody)
            ds.w8(GLADIATORS + GLADIATOR_SIZE * 9 + MAN_BODY, oBody)
            ds.setManLevel(3, 2)
            ds.setManLevel(9, 1)
            val before = ds.bytes.copyOf()
            setUpFighters(ds)
            val written = (0..5) + listOf(6, 8, 9)
            assertEquals(
                (written.map { ARENA_P + it } + written.map { ARENA_O + it }),
                before.indices.filter { before[it] != ds.bytes[it] },
            )
            return ds
        }
        fun DsImage.fighter(f: Int) =
            listOf(fighterTable(f), fighterX(f), fighterY(f), fighterState(f), fighterLevel(f), fighterDead(f))
        val p = listOf(0x7ED8 to 0x0E, 0x7F18 to 0x0C)
        val o = listOf(0x7F50 to 0x0E, 0x7F90 to 0x0C, 0x7FC8 to 6, 0x7FC8 to 6, 0x7FC8 to 6)
        for (pBody in p.indices) for (oBody in o.indices) {
            val ds = run(pBody, oBody)
            assertEquals(listOf(p[pBody].first, 0xC0, 0xAF, 0, 2, p[pBody].second), ds.fighter(ARENA_P), "P body $pBody")
            assertEquals(listOf(o[oBody].first, 0x7F, 0xAF, 0, 1, o[oBody].second), ds.fighter(ARENA_O), "O body $oBody")
        }
    }

    /** Widths and signs: x is s16 (`ov3:B9FF`, `BA36` `jge`), hp s8 (`BC58` `jg`), the rest u8 (`B8BF`, `B84F`). */
    @Test
    fun accessorWidths() {
        val ds = DsImage()
        ds.setFighterX(ARENA_P, -2)
        ds.setFighterState(ARENA_P, 0xFF)
        ds.setFighterLast(ARENA_P, 0xFE)
        ds.setFighterHp(ARENA_P, -3)
        assertEquals(listOf(0xFE, 0xFF), listOf(ds.u8(0xAA54), ds.u8(0xAA55)))
        assertEquals(listOf(0xFF, 0xFE, 0xFD, 0), listOf(0xAA58, 0xAA59, 0xAA5C, 0xAA5D).map(ds::u8))
        assertEquals(
            listOf(-2, 0xFF, 0xFE, -3),
            listOf(ds.fighterX(ARENA_P), ds.fighterState(ARENA_P), ds.fighterLast(ARENA_P), ds.fighterHp(ARENA_P)),
        )
        ds.setManWon(12, 0x100)
        ds.setManLost(12, 0xFF)
        ds.setManStatus(12, 3)
        assertEquals(listOf(0, 0xFF, 3), (0x7EB9..0x7EBB).map(ds::u8))
        assertEquals(listOf(0, 0xFF, 3), listOf(ds.manWon(12), ds.manLost(12), ds.manStatus(12)))
        assertEquals(0x0490, ARENA_DIFFICULTY)
    }
}
