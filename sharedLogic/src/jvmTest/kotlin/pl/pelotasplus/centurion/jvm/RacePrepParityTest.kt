package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.F_LAPS
import pl.pelotasplus.centurion.race.F_SPD
import pl.pelotasplus.centurion.race.MENU_BET
import pl.pelotasplus.centurion.race.MENU_CHARIOT
import pl.pelotasplus.centurion.race.MENU_PREP
import pl.pelotasplus.centurion.race.MENU_SKUL
import pl.pelotasplus.centurion.race.MSG_GODS
import pl.pelotasplus.centurion.race.MSG_PHYSICIAN
import pl.pelotasplus.centurion.race.MSG_QUIT_PREP
import pl.pelotasplus.centurion.race.RACE_AVAIL
import pl.pelotasplus.centurion.race.RACE_BET
import pl.pelotasplus.centurion.race.RACE_BRIBES
import pl.pelotasplus.centurion.race.RACE_DUST
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.RACE_GODS_DONE
import pl.pelotasplus.centurion.race.RACE_LAST_ROLL_TURN
import pl.pelotasplus.centurion.race.RACE_LEAD
import pl.pelotasplus.centurion.race.RACE_MSG_PTRS
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.RACE_PHYS_DONE
import pl.pelotasplus.centurion.race.RACE_SHEET_PTR
import pl.pelotasplus.centurion.race.RACE_SKILL
import pl.pelotasplus.centurion.race.RACE_SKILL_BASE
import pl.pelotasplus.centurion.race.RACE_TEMPER
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceRenderer
import pl.pelotasplus.centurion.race.TrackTable
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceLat
import pl.pelotasplus.centurion.race.racePrep
import pl.pelotasplus.centurion.race.raceProv
import pl.pelotasplus.centurion.race.raceSpd
import pl.pelotasplus.centurion.race.raceTop
import pl.pelotasplus.centurion.race.raceType
import pl.pelotasplus.centurion.race.raceVel
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.CAREER_RACES
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `ov4:C2DE..C9B5`, `CDCE`, `DA5A`: the live [racePrep], driven by input only, against captures, goldens and listing. */
class RacePrepParityTest {
    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    /**
     * [paw] frames of the pawing loop before the key, or 0 when the key fell in the gallop, at frame [gallop].
     *
     * [gallop] is fitted to the brazier (`DS:8418`), so it is known only mod 5; the RNG agrees that no pawing frame
     * ran. The shots of the gallery put slice61 and slice62 at 36 or 41 and slice59 near 27. `tools/race.py prep`
     * writes slice61/62 as `--paw 0`, which cannot be literal: the last gallop frame reads no key (`ov4:BEA2`), so a
     * pawing frame and its rand(25) always follow it.
     */
    private class Capture(
        val path: String, val chariot: Char, val bet: Int, val skulduggery: List<String>, val paw: Int = 0, val gallop: Int = 0,
    )

    /** The arguments `tools/race.py prep` was proven with, but for the gallop of slice61/62. */
    private val captures = listOf(
        Capture("slice7/race1", 'm', 30, listOf("bribe"), paw = 372),
        Capture("slice7/race2", 'h', 20, listOf("gods"), paw = 68),
        Capture("slice19/race4", 'h', 0, listOf("physician", "physician"), paw = 16),
        Capture("slice19/race5", 'l', 100, listOf(), gallop = 45),
        Capture("slice19/race6", 'm', 0, listOf(), paw = 67),
        Capture("slice19/race7", 'm', 0, listOf(), paw = 67),
        Capture("slice55/second", 'm', 0, listOf(), paw = 14),
        Capture("slice58/lash", 'm', 0, listOf(), paw = 14),
        Capture("slice59/third", 'm', 0, listOf(), gallop = 2),
        Capture("slice60/second", 'm', 0, listOf(), paw = 1310),
        Capture("slice61/legion", 'm', 0, listOf(), gallop = 41),
        Capture("slice62/senator", 'm', 0, listOf(), gallop = 41),
    )

    /**
     * What the port does not keep in DS, or what this test stops short of:
     * - 0042..0043, 0046..0047: low words of the tick clock and of mark 0, wall time.
     * - 008A: sound ISR divider (`017f:0019`).
     * - 008C..0090, 0092: block codec, output far pointer, read index, bytes read (`017f:01E8..02D6`).
     * - 0252 + 8k, slots 0..3: picture cache age (`017f:1413/1420`); the load flag at 0254 + 8k is compared.
     * - 9B4F: height of the last glyph (`017f:8D81`), scratch of the text routine; 6, the dashboard's small font.
     * - A088: plot routine of the line drawer (`017f:97C1`), scratch too; 82DE, the dashboard's lines. The port draws
     *   both ([RaceRenderer.drawStaticRaceScreen]), but its text and lines keep neither.
     * - A3C9, A3CC..A3CD, A3CF: C heap size, rover and end (record A3C4, `017f:A58F..A5B6`).
     * - A6B4..A6B7, A6BB: song cache, segment/used/number of slots 1..2 (`017f:5D73`); slot 0 and the current song 3EEE are compared.
     * - AC9B..C05F: codec read buffer AC60 (400h) and ring B060 (1000h), past the longest text at AC60.
     * - C0B8..C0BC: decoded picture header of cache slot 3 (`RACEEST`).
     * - C0CE: file loader's byte count (`017f:167D`).
     * - C306..C309, C352..C357, C35C..C35D, C35F..C360, C362..C363: far pointers of the race's pictures and track, and the gallery's picture header.
     * - CA3C..CBC3: the stack, as deep as the captures differ (SP = CBC0 at the frame head).
     * - CC0A..FFFF: C heap (A3CA = CC0A).
     *
     * The gaps in these fields are bytes that are equal in all 12 captures, so they are compared.
     *
     * Compared, but only with themselves, as [prepMatchesAll12Captures] takes them from `frame0.bin`: C2BC..C2BD, the
     * `RACE` sheet's heap address (the sprite pointers built on it are tested by their offsets only), and 0680..0683,
     * where the pointer was drawn.
     */
    private val notModelled: Set<Int> = listOf(
        0x42..0x43, 0x46..0x47, 0x8A..0x8A, 0x8C..0x90, 0x92..0x92, 0x9B4F..0x9B4F, 0xA088..0xA089, 0xA3C9..0xA3C9, 0xA3CC..0xA3CD, 0xA3CF..0xA3CF,
        0xA6B4..0xA6B7, 0xA6BB..0xA6BB, 0xAC9B..0xC05F, 0xC0B8..0xC0BC, 0xC0CE..0xC0CE, 0xC306..0xC309, 0xC352..0xC357,
        0xC35C..0xC35D, 0xC35F..0xC360, 0xC362..0xC363, 0xCA3C..0xCBC3, 0xCC0A..0xFFFF,
    ).flatten().toSet() + (0..3).map { 0x252 + 8 * it }

    private fun machine(ready: LoadResult.Ready, ds: DsImage) =
        GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready)).also {
            it.context = InputContext.StrategicMap
            it.mouse.hostMove(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
        }

    @Test
    fun prepMatchesAll12Captures() {
        val re = TestData.reDirOrSkip() ?: return
        val ready = ready() ?: return
        val files = captures.map { c -> listOf("entry.bin", "frame0.bin").map { File(re, "captures/${c.path}/$it") } }
        files.flatten().forEach { assertTrue(it.isFile, "missing $it") }
        var compared = 0
        for ((c, f) in captures.zip(files)) {
            val ds = DsImage(f[0].readBytes())
            val frame0 = DsImage(f[1].readBytes())
            ds.w16(RACE_SHEET_PTR, frame0.u16(RACE_SHEET_PTR))
            val m = machine(ready, ds)
            var track: TrackTable? = null
            m.start {
                // ov4:D08A..D094, the caller before the prep.
                ds.w8(RACE_LEAD, 0xFF)
                for (k in 0 until 10) {
                    ds.w16(RACE_DUST + 6 * k, m.rng.next(0x4D) * 4 + 5)
                    ds.w16(RACE_DUST + 6 * k + 2, m.rng.next(0x6D) + 0x2D)
                    ds.w16(RACE_DUST + 6 * k + 4, m.rng.next(0xFFFF))
                }
                val a = RaceAssets.load(m)
                track = racePrep(m, a, a.gallery) { RaceRenderer.drawStaticRaceScreen(m.gfx, a) }
                // ov4:D09E..D0C5, the caller up to the first frame.
                ds.w16(LAST_RACE, GameState(ds).turn)
                for (at in listOf(F_SPD, F_CDMG, F_HORSE, F_LAPS, RACE_OVER)) ds.w16(at, 0)
                m.playSong(3)
            }
            m.char(c.chariot); m.char('x')
            if (c.bet != 0) { m.char('b'); repeat(c.bet / 10) { m.char('+') }; m.char('d') }
            for (s in c.skulduggery) {
                m.char('s'); m.char(when (s) { "bribe" -> 'b'; "gods" -> 'i'; else -> 'h' }); m.char('x'); m.char('d')
            }
            fun tapTick(ch: Char) { m.post(GameAction.Char(ch.code)); m.tick() }
            // Where the player's mouse last was: its drawn position stays in DS:0680.
            m.moveTo(frame0.s16(0x680), frame0.s16(0x682))
            tapTick('r')
            if (c.bet == 0) tapTick('y')
            assertEquals(2, ds.u8(GameMachine.CURRENT_SONG_DS), "${c.path}: gallery")
            val frames = if (c.paw == 0) c.gallop else 45 + c.paw
            repeat(7 * frames - 1) { m.tick() }
            assertNull(track, c.path)
            tapTick(' ')
            assertNotNull(track, c.path)
            assertEquals(emptyList(), ds.differences(frame0, (0..0xFFFF).filter { it !in notModelled }), c.path)
            compared++
        }
        assertEquals(12, compared)
    }

    /** The live preparation from a new game's map; [track] is its result once [done]. */
    private inner class Prep(val m: GameMachine) {
        val ds get() = m.ds
        val s = GameState(m.ds)
        var done = false
        var again = false
        var track: TrackTable? = null
        lateinit var rng: Pair<Int, Int>

        fun item(menu: Int, i: Int) = m.click(ds.u16(menu) + 60, ds.u16(menu + 2) + 28 + 10 * i)
        fun buy(c: Char = 'l') { m.char(c); m.assertBox(ds.cstr(EMPTY_TEXT)); m.char('x') }
        fun finish() {
            var n = 0
            while (!done) { assertTrue(n++ < 100, "gallery does not end"); m.char(' ') }
        }

        /** The [n]th (from 1) `rand([of])` from now. */
        fun roll(of: Int, n: Int = 1): Int {
            val r = Rng(DsImage()).apply { seed(m.rng.state().first, m.rng.state().second) }
            repeat(n - 1) { r.next(1) }
            return r.next(of)
        }
        fun message(i: Int) = ds.ptrStr(RACE_MSG_PTRS, i)
    }

    private fun prep(treasury: Int, noMouse: Boolean = false): Prep? {
        var p: Prep? = null
        mapHandoff(noMouse) { run ->
            val q = Prep(run.m).also { p = it }
            q.s.treasury = treasury
            q.ds.w8(RACE_LEAD, 0xFF)
            q.m.cursor.push(false)
            q.rng = q.m.rng.state()
            val a = RaceAssets.load(q.m)
            q.track = racePrep(q.m, a, a.gallery) {}
            q.done = true
            while (!q.again) nextTick()
            racePrep(q.m, a, a.gallery) {}
        }
        p?.m?.moveTo(300, 20) // off the boxes
        return p
    }

    @Test
    fun raceNowPaysTheBetAndCountsTheRace() {
        val p = prep(200) ?: return
        val races = p.ds.u16(CAREER_RACES)
        val games = p.ds.u16(GAMES_HELD)
        p.item(MENU_CHARIOT, 2)
        assertEquals(180, p.s.treasury)
        p.m.assertBox(p.ds.cstr(EMPTY_TEXT))
        p.m.char('x')
        p.item(MENU_PREP, 2)
        repeat(3) { p.item(MENU_BET, 0) }
        p.item(MENU_BET, 1)
        assertEquals(listOf(20, 160, 180), listOf(p.ds.u16(RACE_BET), p.ds.u16(RACE_AVAIL), p.s.treasury))
        p.item(MENU_BET, 3)
        p.item(MENU_PREP, 0)
        assertEquals(160, p.s.treasury)
        p.finish()
        assertNotNull(p.track)
        assertEquals(listOf(races + 1, games + 1), listOf(p.ds.u16(CAREER_RACES), p.ds.u16(GAMES_HELD)))
        // ov4:C2C6 + 18i: TYPE 2 of T_HORSE/T_C, TOP 64h/6Eh, SPD = VEL = TOP / 3.
        assertEquals(listOf(2, 0x64, 0x21, 0x21, 20, 20), with(p.ds) { listOf(raceType(3), raceTop(3), raceSpd(3), raceVel(3), raceCdmg(3), raceHorse(3)) })
        assertEquals(listOf(0x6E, 0x24, 0x24), with(p.ds) { listOf(raceTop(0), raceSpd(0), raceVel(0)) })
        assertEquals(listOf(0, 0x46, 0x8C, 0xD2), (0..3).map { p.ds.raceLat(it) }.sorted())
    }

    @Test
    fun opponentsAreRolledOncePerTurnFromTheStream() {
        val p = prep(200) ?: return
        val r = Rng(DsImage()).apply { seed(p.rng.first, p.rng.second) }
        val rolled = List(4) { listOf(r.next(27), r.next(3), r.next(4).let { t -> if (t == 3) 1 else t }, r.next(11) + p.ds.u8(RACE_SKILL_BASE) - 5) }
        assertEquals(r.state(), p.m.rng.state(), "16 draws")
        rolled.forEachIndexed { i, (prov, type, temper, skill) ->
            val home = if (i == 3) 0 else prov
            assertEquals(listOf(home, type, temper, skill), listOf(p.ds.raceProv(i), p.ds.raceType(i), p.ds.u8(RACE_TEMPER + i), p.ds.u8(RACE_SKILL + i)), "$i")
        }
        assertEquals(p.s.turn, p.ds.u16(RACE_LAST_ROLL_TURN))
        p.m.char('e'); p.m.char('y')
        assertTrue(p.done)
        val before = p.m.rng.state()
        p.again = true
        p.buy('m')
        assertEquals(Rng(DsImage()).apply { seed(before.first, before.second); next(4) }.state(), p.m.rng.state(), "lanes only")
    }

    @Test
    fun chariotPriceIsComparedUnsignedAndTooPoorBuysNothing() {
        for ((money, key, left) in listOf(Triple(4, 'l', null), Triple(9, 'm', null), Triple(19, 'h', null), Triple(5, 'l', 0), Triple(20, 'h', 0), Triple(0x8000, 'h', 0x7FEC), Triple(0xFFFF, 'l', 0xFFFA))) {
            val p = prep(money) ?: return
            p.m.char(key)
            if (left == null) {
                p.m.assertBox("You don't have enough Talents")
                p.m.char('x')
                assertEquals(money, p.s.treasury)
                p.m.char('e')
                p.m.assertYesNoBox(p.message(MSG_QUIT_PREP))
            } else {
                assertEquals(left, p.s.treasury, "$money $key")
                p.m.assertBox(p.ds.cstr(EMPTY_TEXT))
            }
        }
    }

    @Test
    fun exitFromTheChariotMenuAsksFirst() {
        for (key in listOf<GameMachine.() -> Unit>({ char('e') }, { esc() })) {
            val p = prep(100) ?: return
            val race = p.ds.u16(LAST_RACE)
            p.m.key()
            p.m.assertYesNoBox("Are You Sure\nYou Don't Want To Race?")
            p.m.char('n')
            assertFalse(p.done)
            p.m.key()
            p.m.char('y')
            assertTrue(p.done)
            assertNull(p.track)
            assertEquals(listOf(100, race, 0), listOf(p.s.treasury, p.ds.u16(LAST_RACE), p.ds.u16(RACE_GALLERY_LOADED)))
        }
    }

    @Test
    fun Q_RACE_04_skulduggeryCostCheckedBeforeOnceAndPrepareExitNoRefund() {
        val p = prep(105) ?: return
        val race = p.ds.u16(LAST_RACE)
        val races = p.ds.u16(CAREER_RACES)
        p.buy()
        p.m.char('s'); p.m.char('h'); p.m.char('x')
        assertEquals(70, p.s.treasury)
        p.m.char('h')
        p.m.assertBox("You can only do that once")
        p.m.char('x')
        p.m.char('i'); p.m.char('x')
        assertEquals(20, p.s.treasury)
        for (c in "hi") { // both done, and 20 is below both prices
            p.m.char(c)
            p.m.assertBox("You don't have enough Talents")
            p.m.char('x')
        }
        p.m.char('d')
        assertEquals(20, p.s.treasury)
        p.m.esc()
        p.m.assertYesNoBox("Are You Sure\nYou Don't Want To Race?")
        p.m.char('n')
        assertFalse(p.done)
        p.m.char('e'); p.m.char('y')
        assertTrue(p.done)
        assertNull(p.track)
        assertEquals(listOf(20, race, races), listOf(p.s.treasury, p.ds.u16(LAST_RACE), p.ds.u16(CAREER_RACES)))
        assertEquals(0, p.ds.u16(RACE_GALLERY_LOADED))
    }

    @Test
    fun bribesRollBeforeTheBoxAndStopAtThree() {
        val p = prep(65) ?: return
        p.buy()
        p.m.char('s')
        for ((i, who) in listOf("Red", "Green", "Blue").withIndex()) {
            val less = p.roll(10)
            p.item(MENU_SKUL, 0)
            assertEquals(0x6E - less, p.ds.raceTop(i), who)
            p.m.assertBox("$who driver has been paid\n10 talents to let you win.")
            p.m.char('x')
        }
        val rng = p.m.rng.state()
        p.m.char('b')
        p.m.assertBox("All Opponents Bribed")
        p.m.char('x')
        assertEquals(listOf(3, 30), listOf(p.ds.u8(RACE_BRIBES), p.s.treasury))
        assertEquals(rng, p.m.rng.state())
        p.m.char('h'); p.m.char('x')
        assertEquals(0, p.s.treasury)
        p.m.char('b')
        p.m.assertBox("You don't have enough Talents") // the price first
        p.m.char('x'); p.m.esc()
        assertEquals(listOf(0, 0), listOf(p.s.treasury, p.ds.u16(RACE_AVAIL)))
    }

    @Test
    fun physicianAndGodsRollAfterTheBox() {
        val p = prep(200) ?: return
        p.buy() // light: 40 horse
        p.m.char('s')
        val top = 0x64 + p.roll(10)
        p.item(MENU_SKUL, 1)
        p.m.assertBox(p.message(MSG_PHYSICIAN))
        assertEquals(0x64, p.ds.raceTop(3))
        p.m.char('x')
        assertEquals(top, p.ds.raceTop(3))
        val horse = 40 + 10 + p.roll(10)
        p.item(MENU_SKUL, 2)
        p.m.assertBox(p.message(MSG_GODS))
        assertEquals(40, p.ds.raceHorse(3))
        p.m.char('x')
        assertEquals(horse, p.ds.raceHorse(3))
        p.item(MENU_SKUL, 3)
        assertEquals(listOf(115, 115, 0xFFFF, 0xFFFF), listOf(p.s.treasury, p.ds.u16(RACE_AVAIL), p.ds.u16(RACE_PHYS_DONE), p.ds.u16(RACE_GODS_DONE)))
    }

    @Test
    fun aStandingBetIsNotMoneyForSkulduggery() {
        val p = prep(125) ?: return
        p.buy() // 120
        p.m.char('b'); p.m.char('l'); p.m.char('d')
        assertEquals(listOf(100, 120, 20), listOf(p.ds.u16(RACE_BET), p.s.treasury, p.ds.u16(RACE_AVAIL)))
        p.m.char('s')
        assertEquals(20, p.s.treasury) // the panel's money meanwhile
        p.m.char('h')
        p.m.assertBox("You don't have enough Talents")
        p.m.char('x')
        repeat(2) { p.m.char('b'); p.m.char('x') }
        p.m.char('b')
        p.m.assertBox("You don't have enough Talents")
        p.m.char('x'); p.m.char('d')
        assertEquals(listOf(100, 100, 0), listOf(p.ds.u16(RACE_BET), p.s.treasury, p.ds.u16(RACE_AVAIL)))
        p.m.char('r')
        assertEquals(0, p.s.treasury)
        p.finish()
        assertNotNull(p.track)
    }

    @Test
    fun bettingLimitCapsAt100AndRaceAnywaySkippedWhenBetOrBroke() {
        // treasury after a light chariot, limit
        for ((money, limit) in listOf(200 to 100, 100 to 100, 99 to 99, 34 to 34, 0x9000 to 100, 0xFFFA to 100)) {
            val p = prep(money + 5) ?: return
            p.buy()
            p.m.char('b')
            p.m.char('-')
            assertEquals(0, p.ds.u16(RACE_BET))
            p.m.char('l')
            assertEquals(limit, p.ds.u16(RACE_BET), "$money")
            p.m.char('+')
            assertEquals(limit, p.ds.u16(RACE_BET), "$money")
            p.m.char('-')
            assertEquals(limit - 10, p.ds.u16(RACE_BET), "$money")
            assertEquals(money - limit + 10, p.ds.u16(RACE_AVAIL), "$money")
            assertEquals(money, p.s.treasury)
            p.m.esc()
            p.m.char('r')
            assertEquals(money - limit + 10, p.s.treasury)
            p.finish()
            assertNotNull(p.track)
        }
        val broke = prep(5) ?: return
        broke.buy()
        broke.m.char('r')
        broke.finish()
        assertNotNull(broke.track)

        val asked = prep(6) ?: return
        asked.buy()
        asked.m.char('r')
        asked.m.assertYesNoBox("You Have Not Bet\nRace Anyway?")
        asked.m.char('n')
        assertFalse(asked.done)
        asked.m.char('r'); asked.m.char('y')
        asked.finish()
        assertEquals(1, asked.s.treasury)
        assertNotNull(asked.track)
    }

    /** Each menu waits through a held button, unmatched keys and nothing at all; a stuck loop would hang `tick()`. */
    @Test
    fun everyWaitYields() {
        for (noMouse in listOf(false, true)) {
            val p = prep(500, noMouse) ?: return
            fun idle(what: String) {
                val before = listOf(p.s.treasury, p.ds.u16(RACE_BET), p.ds.u8(RACE_BRIBES))
                for (c in "qz7") p.m.char(c)
                if (!noMouse) {
                    p.m.post(GameAction.PointerMove(300, 20))
                    p.m.post(GameAction.PointerButton(1, true))
                    repeat(30) { p.m.tick() }
                    p.m.post(GameAction.PointerButton(1, false))
                }
                repeat(30) { p.m.tick() }
                assertEquals(before, listOf(p.s.treasury, p.ds.u16(RACE_BET), p.ds.u8(RACE_BRIBES)), what)
                assertFalse(p.done, what)
            }
            idle("chariots")
            p.buy()
            idle("prepare")
            p.m.char('b'); idle("bet"); p.m.char('l'); p.m.esc()
            p.m.char('s'); idle("skulduggery"); p.m.char('b'); p.m.char('x'); p.m.esc()
            assertEquals(listOf(100, 1, 485), listOf(p.ds.u16(RACE_BET), p.ds.u8(RACE_BRIBES), p.s.treasury))
            p.m.esc()
            idle("yes/no")
            p.m.char('n')
            p.m.char('r')
            p.finish()
            assertNotNull(p.track)
        }
    }

    @Test
    fun screensMatchTheGoldens() {
        val cards = capture("slice17/panels/race-cards.bin") ?: return
        val anyway = capture("slice16/panels/race-anyway.bin") ?: return
        val ready = ready() ?: return
        fun start(ds: DsImage, treasury: Int) = machine(ready, ds).also { m ->
            GameState(ds).treasury = treasury
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.start {
                m.cursor.push(false) // the dump has it shown
                val a = RaceAssets.load(m)
                racePrep(m, a, a.gallery) {}
            }
            m.moveTo(ds.s16(0x680), ds.s16(0x682))
        }
        val m = start(cards, GameState(cards).treasury)
        m.checkGolden("race-cards")
        m.char('m')
        m.checkGolden("race-card-player")

        val type = anyway.raceType(3)
        val n = start(anyway, GameState(anyway).treasury + listOf(5, 10, 20)[type])
        n.char("lmh"[type]); n.char('x'); n.char('r')
        n.checkGolden("race-anyway")
    }

    /** The machine of a capture's `entry.bin`, in the preparation. */
    private fun shown(ready: LoadResult.Ready, entry: DsImage) = machine(ready, entry).also { m ->
        m.display.dac.loadCmap(m.assets.cmap)
        m.cursor.setSprite(m.assets.init[0], 0)
        m.start {
            entry.w8(RACE_LEAD, 0xFF)
            m.cursor.push(false)
            val a = RaceAssets.load(m)
            racePrep(m, a, a.gallery) {}
        }
    }

    /** All 64,000 pixels of the prepare, skulduggery and bet screens, their boxes included, against the DOS shots. */
    @Test
    fun betAndSkulduggeryScreensMatchTheShots() {
        val race1 = capture("slice7/race1/entry.bin") ?: return
        val race4 = capture("slice19/race4/entry.bin") ?: return
        val race5 = capture("slice19/race5/entry.bin") ?: return
        val ready = ready() ?: return
        var shots = 0
        fun GameMachine.check(shot: String, x: Int = 155, y: Int = 92) {
            moveTo(x, y)
            assertEquals(emptyList(), differencesFrom(assertNotNull(scaledShot(shot))), shot)
            shots++
        }
        with(shown(ready, race4)) {
            char('h'); char('x')
            check("slice19/screens/09-prep-menu.png")
            char('s')
            check("slice19/screens/10-skulduggery.png")
            char('h')
            check("slice19/screens/11-physician.png")
            char('x'); char('h')
            check("slice19/screens/12-physician-again.png")
            char('x'); char('d')
            check("slice19/screens/13-prepare-again.png")
        }
        with(shown(ready, race5)) {
            char('l'); char('x'); char('b')
            check("slice19/screens/23-emperor-bet.png")
            char('+')
            check("slice19/screens/24-emperor-bet10.png", 48, 103)
            repeat(9) { char('+') }
            char('d')
            check("slice19/screens/25-emperor-prepare.png", 29, 140) // the talents less the bet
        }
        with(shown(ready, race1)) {
            char('m'); char('x'); char('b'); repeat(3) { char('+') }
            check("slice7/screens/13-bet-30.png", 48, 103)
            char('d'); char('s')
            check("slice7/screens/14-skulduggery.png", 48, 103)
            char('b')
            check("slice7/screens/15-bribe.png")
            char('x')
            check("slice7/screens/16-after-bribe.png")
        }
        assertEquals(12, shots)
    }

    /** `ov4:C951` (`di`): without a mouse the bet menu opens again on the item just used. */
    @Test
    fun betMenuStaysOnItsItem() {
        val p = prep(200, noMouse = true) ?: return
        p.buy()
        p.m.char('b')
        repeat(3) { p.m.char('+') }
        p.m.char('-')
        assertEquals(20, p.ds.u16(RACE_BET))
        p.m.char(' ')
        assertEquals(10, p.ds.u16(RACE_BET))
    }

    /** `ov4:C6E0..C6FB`: the race view of the back buffer, edges included, and nothing around it. */
    @Test
    fun theBackViewIsFilledForTheRace() {
        val p = prep(5) ?: return
        p.buy()
        p.m.char('r')
        p.finish()
        assertNotNull(p.track)
        val rows = List(200) { y -> List(320) { x -> p.m.display.back.get(x, y) } }
        val ground = List(320) { 0x11 }
        assertEquals((0x3D..0xAA).toList(), (0..199).filter { rows[it] == ground })
        assertEquals(p.m.display.screen, p.m.display.target)
    }
}
