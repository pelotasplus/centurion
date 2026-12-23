package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.snapshot
import pl.pelotasplus.centurion.naval.NAVAL_BEAR
import pl.pelotasplus.centurion.naval.NAVAL_DIST
import pl.pelotasplus.centurion.naval.NAVAL_FLAGSHIP_MENU
import pl.pelotasplus.centurion.naval.NAVAL_TIDES_PROMPT
import pl.pelotasplus.centurion.naval.NavalRenderer
import pl.pelotasplus.centurion.naval.SHARK_X
import pl.pelotasplus.centurion.naval.WATER_CYCLE_PHASE1
import pl.pelotasplus.centurion.naval.WATER_CYCLE_PHASE2
import pl.pelotasplus.centurion.naval.WATER_DAC_INDICES
import pl.pelotasplus.centurion.naval.navalGrappleReq
import pl.pelotasplus.centurion.naval.navalHeading
import pl.pelotasplus.centurion.naval.navalHull
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.naval.navalOar
import pl.pelotasplus.centurion.naval.navalPot
import pl.pelotasplus.centurion.naval.navalShipX
import pl.pelotasplus.centurion.naval.navalShipY
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.ARMY_SLOTS
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_BATTLES
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_WON
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.INVASION_ODDS
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NAVIES
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SEA_WEIGHTS
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.locationAt
import pl.pelotasplus.centurion.strategic.neighbours
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * End-to-end strategic map -> Overlay 5 sea duel -> strategic map return flows.
 *
 * Input contract: every flow drives the live [GameMachine] strictly through `post(GameAction)` + `tick()`.
 * Test setup writes initial DS state inside `mapLoop`'s `before` block only; once a flow starts, nothing
 * mutates DS or invokes `NavalSim` directly.
 */
class NavalEndToEndTest {

    private companion object {
        const val SEA_ADRIATICUM = 31
        const val SEA_TYRRHENUM = 32
        const val SEA_NOSTRUM_WEST = 33
        const val SARDINIA = 22
        const val RETREAT_LINE = "You retreat to safety with your remaining ships."
        const val NOWHERE_TEXT = "Your fleet has\nnowhere to retreat\nand is destroyed!"
        const val NO_MOUSE_FOOTER = "Hit any key to continue"
    }

    private fun DsImage.dword(at: Int): Long =
        u16(at).toLong() or (u16(at + 2).toLong() shl 16)

    private fun GameMachine.tickUntil(
        limit: Int = 10_000,
        message: String = "condition timed out",
        cond: () -> Boolean,
    ) {
        var n = 0
        while (!cond()) {
            assertTrue(
                n++ < limit,
                "$message (after $limit ticks; context=$context, cursor=${cursor.visible}, " +
                    "clipY2=${ds.u16(CLIP_RECT + 6)}, msg='${ds.cstr(MESSAGE)}')",
            )
            tick()
        }
    }

    /** Reads the 11 VGA DAC RGB triples cycled by `ov5:C1BB` (`DS:9762..9776`). */
    private fun GameMachine.waterDacSnapshot(): List<Pair<Int, Triple<Int, Int, Int>>> =
        List(11) { i ->
            val idx = ds.u16(WATER_DAC_INDICES + 2 * i)
            idx to display.dac.get(idx)
        }

    /** Clicks a pixel inside [loc] off its anchor and asserts the pointer moved off-anchor before the duel. */
    private fun GameMachine.clickOffAnchor(loc: Int) {
        val off = offAnchor(loc)
        assertNotEquals(anchor(ds, loc), off, "offAnchor($loc) differs from anchor($loc)")
        click(off.first, off.second)
        assertNotEquals(anchor(ds, loc), pointer(), "pointer off loc $loc anchor before duel")
    }

    /** Sends a single ASCII key press and advances 1 tick (for sea duel prompts/intro/boxes). */
    private fun GameMachine.sendChar(ch: Char) {
        post(GameAction.Char(ch.code))
        tick()
    }

    /** Steers Rome strictly via `GameAction.Direction` presses/releases (read-only DS observation). */
    private class Pilot(private val m: GameMachine) {
        private var heldTurn = 0
        private var heldOar = 0

        fun update(targetHeading: Int, targetOar: Int) {
            val curH = m.ds.navalHeading(1)
            val diff = (targetHeading - curH) and 0x0F
            val wantTurn = when {
                diff == 0 -> 0
                diff <= 8 -> 1 // starboard (+1)
                else -> 2 // port (-1)
            }
            val curOar = m.ds.navalOar(1)
            val wantOar = when {
                curOar < targetOar -> 8 // oars up (+1)
                curOar > targetOar -> 4 // oars down (-1)
                else -> 0
            }
            if (wantTurn != heldTurn) {
                if (heldTurn != 0) m.post(GameAction.Direction(heldTurn, pressed = false))
                if (wantTurn != 0) m.post(GameAction.Direction(wantTurn, pressed = true))
                heldTurn = wantTurn
            }
            if (wantOar != heldOar) {
                if (heldOar != 0) m.post(GameAction.Direction(heldOar, pressed = false))
                if (wantOar != 0) m.post(GameAction.Direction(wantOar, pressed = true))
                heldOar = wantOar
            }
        }

        fun releaseAll() {
            if (heldTurn != 0) {
                m.post(GameAction.Direction(heldTurn, pressed = false))
                heldTurn = 0
            }
            if (heldOar != 0) {
                m.post(GameAction.Direction(heldOar, pressed = false))
                heldOar = 0
            }
        }
    }

    private data class CombatOutcomeTrace(
        val combatTicks: Int,
        val firedPot: Boolean,
        val sawBoardingBox: Boolean,
        val sawSinking: Boolean,
        val resultMessage: String,
    )

    /**
     * Fights a live sea duel from active combat (`CLIP_RECT + 6 == SEA_CLIP_Y2`) through boarding/sinking
     * and the final result box back to [InputContext.StrategicMap], posting only `GameAction` inputs.
     */
    private fun GameMachine.fightLiveToMapReturn(limit: Int = 12_000): CombatOutcomeTrace {
        val pilot = Pilot(this)
        var combatTicks = 0
        var firedPot = false
        var sawBoardingBox = false
        var sawSinking = false
        var resultMessage = ""
        var ticks = 0
        while (context == InputContext.SeaDuel) {
            assertTrue(
                ticks++ < limit,
                "live sea duel timed out after $limit ticks (hull=${ds.navalHull(1)}/${ds.navalHull(0)}, " +
                    "dist=${ds.u16(NAVAL_DIST)}, clipY2=${ds.u16(CLIP_RECT + 6)}, msg='${ds.cstr(MESSAGE)}')",
            )
            val msg = ds.cstr(MESSAGE)
            val clipY2 = ds.u16(CLIP_RECT + 6)
            when {
                // Final result box (prepareResultMessage widens clip to 0xC7 and calls messageBox).
                clipY2 == NavalRenderer.FULL_CLIP_Y2 &&
                    !cursor.visible &&
                    (msg.contains("met the ") || msg.contains("retreat", ignoreCase = true)) -> {
                    pilot.releaseAll()
                    if (resultMessage.isEmpty()) {
                        resultMessage = msg
                        assertBox(msg)
                    }
                    if (inputIdle) {
                        post(GameAction.Char(' '.code))
                    }
                }
                // Boarding result box (clip stays 0xB9, Font 0 selected, cursor hidden).
                !sawBoardingBox && !cursor.visible && msg.contains("board", ignoreCase = true) -> {
                    pilot.releaseAll()
                    sawBoardingBox = true
                    assertBox(msg)
                    post(GameAction.Char(' '.code))
                }
                // Boarding animation in progress (ov5:B388 plays song 16; pilot caps oars at 3 = song 15).
                // Stop posting Space/Confirm so keys do not queue into BIOS buffer and auto-dismiss the boarding box.
                !sawBoardingBox && ds.u8(GameMachine.CURRENT_SONG_DS) == 16 -> {
                    pilot.releaseAll()
                }
                // Post-combat wreck turn / sinking phase (either hull 0).
                ds.navalHull(0) == 0 || ds.navalHull(1) == 0 -> {
                    pilot.releaseAll()
                    if (ds.s16(SHARK_X) != 0 || ds.s16(SHARK_X + 2) != 0) {
                        sawSinking = true
                    }
                }
                // Active combat pass loop: only post when inputIdle so GameMachine's host queue never builds a backlog.
                else -> {
                    combatTicks++
                    if (ds.navalPot(1) != 0) firedPot = true
                    if (inputIdle) {
                        val dist = ds.u16(NAVAL_DIST)
                        when {
                            dist < 60 && ds.navalGrappleReq(1) == 0 -> post(GameAction.Confirm) // grapple & board
                            dist in 60..130 && ds.navalPot(1) == 0 -> post(GameAction.Char(' '.code)) // fire pot
                            else -> pilot.update(targetHeading = ds.u8(NAVAL_BEAR), targetOar = 3)
                        }
                    }
                }
            }
            tick()
        }
        pilot.releaseAll()
        tickUntil(200, "return to StrategicMap with cursor visible") {
            context == InputContext.StrategicMap && cursor.visible
        }
        return CombatOutcomeTrace(
            combatTicks = combatTicks,
            firedPot = firedPot,
            sawBoardingBox = sawBoardingBox,
            sawSinking = sawSinking,
            resultMessage = resultMessage,
        )
    }

    /** Starts a `0.CSV` strategic map with custom setup before entering MAIN's loop. */
    private fun csvMapLoop(
        noMouse: Boolean = false,
        setup: (GameMachine) -> Unit = {},
    ): MapRun? = mapLoop(noMouse = noMouse, hooks = GameHooks()) { run ->
        run.loadSave("0.CSV")
        setup(run.m)
        redrawMap(run.m, NONE)
    }

    /** Runs the full Path B (0.CSV, Fleet I at 33 -> weak 1-trireme navy 3 at 32 -> live victory -> map return). */
    private fun runLiveVictoryVsNavy3(): Pair<MapRun, CombatOutcomeTrace>? {
        val r = csvMapLoop { m ->
            val st = GameState(m.ds)
            st.setFleetLoc(3, SEA_TYRRHENUM)
            st.setFleetHome(3, 1) // Carthago
            st.setFleetStatus(3, 0)
            st.setFleetLegion(3, NONE)
            st.setShips(3, 0, 1) // 1 Trireme (weakened in setup only)
            st.setShips(3, 1, 0)
            st.setShips(3, 2, 0)
        } ?: return null
        val m = r.m

        m.clickAnchor(SEA_NOSTRUM_WEST)
        assertEquals(31, m.ds.u16(0x1B52), "Fleet I move box shown")
        m.clickOffAnchor(SEA_TYRRHENUM)
        m.tickUntil(100, "enter SeaDuel at flagship menu") {
            m.context == InputContext.SeaDuel && m.cursor.visible
        }
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Path B pointer off sea 32 anchor in SeaDuel")
        assertEquals(3, m.ds.u8(NAVAL_FLAGSHIP_MENU + 0x0E), "3-item flagship menu")

        // Pick Galleon ('g'), wait in intro, dismiss with Space (Q-NAVAL-10 button already released).
        m.char('g')
        m.tickUntil(50, "enter sea intro") {
            m.context == InputContext.SeaDuel && !m.cursor.visible && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        m.sendChar(' ')
        m.tickUntil(50, "enter sea combat") {
            m.context == InputContext.SeaDuel && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2
        }
        assertEquals(2, m.ds.navalKind(1), "Roman flagship is Galleon")
        assertEquals(0, m.ds.navalKind(0), "Enemy flagship is Trireme")

        val trace = m.fightLiveToMapReturn()
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
        return r to trace
    }

    /** The duel of [runLiveVictoryVsNavy3], for [SongTourTest]. */
    internal fun wonDuel(): MapRun? = runLiveVictoryVsNavy3()?.first

    /**
     * 1. `0.CSV` map -> Fleet I (sea 33) attacks Carthaginian navy 3 (sea 32):
     *    - Path A: Retreat `'r'` + `Q-NAVAL-07` water palette persistence check across duel & map return.
     *    - Path B: Live combat victory vs weakened 1-trireme navy 3 -> Fleet I occupies sea 32, navy 3 sunk.
     */
    @Test
    fun romanFleetMoveVsForeignNavyVictoryAndRetreat() {
        // ---- Path A: Retreat ('r') + Q-NAVAL-07 water DAC persistence ----
        val rA = csvMapLoop { m ->
            val st = GameState(m.ds)
            st.setFleetLoc(3, SEA_TYRRHENUM)
            st.setFleetHome(3, 1) // Carthago
            st.setFleetStatus(3, 0)
        } ?: return
        val mA = rA.m
        val stA = GameState(mA.ds)
        assertEquals(listOf(4, 3, 4, SEA_NOSTRUM_WEST), listOf(stA.ships(0, 0), stA.ships(0, 1), stA.ships(0, 2), stA.fleetLoc(0)))
        val battlesBeforeA = mA.ds.u16(CAREER_FLEET_BATTLES) // 0.CSV starts with DS:C0FC == 2, DS:C0FE == 0
        assertEquals(2, battlesBeforeA, "0.CSV precondition: DS:C0FC == 2")
        assertEquals(0, mA.ds.u16(CAREER_FLEET_WON), "0.CSV precondition: DS:C0FE == 0")
        val waterDacBefore = mA.waterDacSnapshot()

        // Click sea 33 (Fleet I) -> click off-anchor in sea 32 (Carthaginian navy 3) -> SeaDuel flagship menu.
        mA.clickAnchor(SEA_NOSTRUM_WEST)
        assertEquals(31, mA.ds.u16(0x1B52), "Fleet I move box opened")
        mA.clickOffAnchor(SEA_TYRRHENUM)
        mA.tickUntil(100, "Path A enter SeaDuel flagship menu") {
            mA.context == InputContext.SeaDuel && mA.cursor.visible
        }
        assertNotEquals(anchor(mA.ds, SEA_TYRRHENUM), mA.pointer(), "Path A pointer off sea 32 anchor in SeaDuel")
        assertEquals(3, mA.ds.u8(NAVAL_FLAGSHIP_MENU + 0x0E), "flagship menu has 3 ship kinds")

        // Pick Galleon ('g') -> sea intro; let water DAC cycle at least once (>= 5 PIT ticks, Q-NAVAL-07).
        mA.char('g')
        mA.tickUntil(50, "Path A enter sea intro") {
            !mA.cursor.visible && mA.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        mA.tickUntil(20, "Path A intro water DAC cycles (ov5:C1BB)") {
            mA.ds.u8(WATER_CYCLE_PHASE1) >= 1 && mA.ds.u8(WATER_CYCLE_PHASE2) >= 1
        }
        val waterDacCycled = mA.waterDacSnapshot()
        assertNotEquals(waterDacBefore, waterDacCycled, "Q-NAVAL-07: sea intro cycled the 11 water DAC entries")

        // Dismiss intro with Space -> active sea combat; sail 10 ticks -> press 'r' to retreat.
        mA.sendChar(' ')
        mA.tickUntil(50, "Path A enter combat") { mA.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2 }
        assertEquals(2, mA.ds.navalKind(1), "Roman flagship is Galleon")
        repeat(10) { mA.tick() }
        assertEquals(waterDacCycled, mA.waterDacSnapshot(), "Q-NAVAL-07: cycled water DAC persists during sea combat")

        mA.sendChar('r')
        mA.tickUntil(100, "Path A retreat message box") {
            mA.ds.cstr(MESSAGE).contains(RETREAT_LINE) && mA.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        mA.assertBox(mA.ds.cstr(MESSAGE))
        // Still on the duel's sea screen after combat ended: water DAC remains cycled (dead ov5:C18C never called).
        assertEquals(waterDacCycled, mA.waterDacSnapshot(), "Q-NAVAL-07: water DAC still cycled after duel sea screen")

        // Dismiss result box -> return to StrategicMap via moveFleet's redrawMap(32).
        mA.sendChar(' ')
        mA.tickUntil(200, "Path A return to StrategicMap") {
            mA.context == InputContext.StrategicMap && mA.cursor.visible
        }

        assertEquals(SEA_NOSTRUM_WEST, stA.fleetLoc(0), "Fleet I stays on sea 33 after retreat")
        assertEquals(1, stA.fleetStatus(0), "Fleet I status == 1 (Moved)")
        assertEquals(listOf(4, 3, 4), listOf(stA.ships(0, 0), stA.ships(0, 1), stA.ships(0, 2)), "Fleet I ships returned")
        assertTrue(stA.fleetActive(3), "Carthaginian navy 3 survives retreat")
        assertEquals(anchor(mA.ds, SEA_TYRRHENUM), mA.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
        assertEquals(battlesBeforeA + 1, mA.ds.u16(CAREER_FLEET_BATTLES), "DS:C0FC incremented by 1")
        assertEquals(0, mA.ds.u16(CAREER_FLEET_WON))
        assertEquals(1, rA.songs.last(), "map song 1 restored by redrawMap")
        assertTrue(mA.cursor.visible, "cursor visible back on StrategicMap")

        // Q-NAVAL-07 (listing verification of map return palette behaviour):
        // 1. ov5:C18C (sea intro water DAC restore) is dead code with zero callers; ov5:C17C..C18B exits via
        //    67B6/6837/19A0 leaving the 11 cycled DAC entries (DS:9762..9776: 140..135, 132, 103, 133, 191, 134) intact.
        // 2. On return from seaDuel, moveFleet calls redrawMap (017f:2C61 -> 017f:494A), which NEVER calls
        //    017f:9772 (int 10h AX=1012h CMAP install — called only once at boot ov1:B21C / ovl0_code:013c) or
        //    017f:01B6 (VGA DAC port 3C8h/3C9h write). Thus the strategic map leaves those 11 palette entries
        //    permanently modified in the DAC until exit. Visually, the map itself is unaffected because
        //    MMAP/MAP.CBM (palette table 10), MINIT/INIT (tables 0, 11), and CENT/MMENU (table 26) do not
        //    reference any of those 11 indices (only raw 64,000-byte NAVL/GALLEYS.LZW [103, 132..140; no palette
        //    table], table 15 MNAVAL/FLAG [all 11], table 8 MNEGO/LOVE2 [103, 191], and table 25
        //    BATL/WATER.CBM [139] use them).
        assertEquals(
            waterDacCycled,
            mA.waterDacSnapshot(),
            "Q-NAVAL-07: cycled intro water colours remain in the VGA DAC after returning to StrategicMap (017f:494A never restores CMAP)",
        )
        assertNotEquals(waterDacBefore, mA.waterDacSnapshot(), "Q-NAVAL-07: map return did not restore pre-duel CMAP water RGBs")
        val waterIndices = waterDacCycled.map { it.first }.toSet()
        assertEquals(11, waterIndices.size, "11 distinct water DAC indices in DS:9762..9776")
        assertTrue(
            mA.display.screen.pixels.none { (it.toInt() and 0xFF) in waterIndices },
            "Q-NAVAL-07: redrawn strategic map uses none of the 11 modified water DAC indices",
        )

        // ---- Path B: Live combat victory ----
        val (rB, trace) = runLiveVictoryVsNavy3() ?: return
        val mB = rB.m
        val stB = GameState(mB.ds)

        assertTrue(trace.combatTicks >= 50, "live combat ran >= 50 ticks (got ${trace.combatTicks})")
        assertTrue(trace.firedPot, "live combat fired at least one fire-pot")
        assertTrue(trace.sawBoardingBox, "live combat reached boarding box")
        assertTrue(trace.sawSinking, "live combat ran sinking & sharks animation before result box")
        assertTrue(
            trace.resultMessage.contains("met the Carthaginian") && trace.resultMessage.contains("Mare Tyrrhenum"),
            "victory result box names Carthaginian navy and Mare Tyrrhenum, got: '${trace.resultMessage}'",
        )
        assertEquals(InputContext.StrategicMap, mB.context)
        assertEquals(SEA_TYRRHENUM, stB.fleetLoc(0), "Fleet I moved to sea 32 after victory")
        assertEquals(1, stB.fleetStatus(0), "Fleet I status == 1")
        assertEquals(NONE, stB.fleetStatus(3), "Carthaginian navy 3 destroyed (+08 == 0xFF)")
        assertEquals(3, mB.ds.u16(CAREER_FLEET_BATTLES), "DS:C0FC incremented 2 -> 3")
        assertEquals(1, mB.ds.u16(CAREER_FLEET_WON), "DS:C0FE == 1")
        assertTrue(mB.ds.dword(CAREER_SHIPS_SUNK) >= 1L, "career enemy ships sunk incremented")
        assertEquals(1, rB.songs.last(), "map song 1 restored")
        assertTrue(mB.cursor.visible, "cursor visible on StrategicMap")
        assertEquals(anchor(mB.ds, SEA_TYRRHENUM), mB.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
    }

    /** 2. Fleet I moves onto navy 3 -> presses Esc at flagship menu -> returns 0 to StrategicMap with ships untouched. */
    @Test
    fun romanFleetMoveRefusedAtFlagshipMenu() {
        val r = csvMapLoop { m ->
            val st = GameState(m.ds)
            st.setFleetLoc(3, SEA_TYRRHENUM)
            st.setFleetHome(3, 1)
            st.setFleetStatus(3, 0)
        } ?: return
        val m = r.m
        val st = GameState(m.ds)
        val enemyShipsBefore = List(3) { st.ships(3, it) }
        val battlesBefore = m.ds.u16(CAREER_FLEET_BATTLES) // 0.CSV starts at 2

        m.clickAnchor(SEA_NOSTRUM_WEST)
        assertEquals(31, m.ds.u16(0x1B52), "Fleet I move box shown")
        m.clickOffAnchor(SEA_TYRRHENUM)
        m.tickUntil(100, "enter SeaDuel at flagship menu") {
            m.context == InputContext.SeaDuel && m.cursor.visible
        }
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "refusal pointer off sea 32 anchor in SeaDuel")
        assertEquals(3, m.ds.u8(NAVAL_FLAGSHIP_MENU + 0x0E), "flagship menu active")

        m.esc()
        m.tickUntil(100, "Esc returns immediately to StrategicMap") {
            m.context == InputContext.StrategicMap && m.cursor.visible
        }

        assertEquals(NONE, m.ds.navalKind(1), "ov5:BDA0 wrote DS:C37B = 0xFF on refusal")
        assertEquals(listOf(4, 3, 4), listOf(st.ships(0, 0), st.ships(0, 1), st.ships(0, 2)), "Fleet I ships untouched")
        assertEquals(enemyShipsBefore, List(3) { st.ships(3, it) }, "navy 3 ships untouched")
        assertTrue(st.fleetActive(3), "navy 3 still active")
        assertEquals(SEA_NOSTRUM_WEST, st.fleetLoc(0), "Fleet I stays on sea 33")
        assertEquals(1, st.fleetStatus(0), "Q-MOVE-01: Fleet I spent its move (status == 1)")
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: pointer warped to sea 32")
        assertEquals(battlesBefore, m.ds.u16(CAREER_FLEET_BATTLES), "refusal does not increment DS:C0FC")
        assertEquals(0, m.ds.u16(CAREER_FLEET_WON))
        assertEquals(1, r.songs.last(), "map song 1 restored")
        assertTrue(m.cursor.visible)
    }

    /** 3. Active foreign army 0 on sea 32 -> Fleet I moves onto sea 32 -> 4BAC box -> 531F slot 6 -> live victory clears army 0. */
    @Test
    fun romanFleetMoveVsCrossingArmy() {
        val r = csvMapLoop { m ->
            val st = GameState(m.ds)
            for (a in 0 until ARMY_SLOTS) st.clearArmy(a)
            // Keep foreign navies away from sea 32 so only army 0 triggers meetArmiesAtSea.
            for (k in NAVIES) if (st.fleetLoc(k) == SEA_TYRRHENUM) st.setFleetStatus(k, NONE)
            st.setArmyLoc(0, SEA_TYRRHENUM)
            st.setArmyNation(0, 1) // Carthago
            st.setArmyInfantry(0, 200) // guaranteed >= 1 ship in 531F regardless of rand(3) kind
            st.setArmyCavalry(0, 0)
            st.setArmyElephants(0, 0)
            st.setArmyDiscipline(0, 40)
            st.setArmyCourage(0, 40)
            st.setArmyActive(0, 0xFFFF)
        } ?: return
        val m = r.m
        val st = GameState(m.ds)

        m.clickAnchor(SEA_NOSTRUM_WEST)
        assertEquals(31, m.ds.u16(0x1B52), "Fleet I move box shown")
        m.clickOffAnchor(SEA_TYRRHENUM)

        // 4BAC army encounter box on StrategicMap before 531F / seaDuel.
        m.tickUntil(100, "4BAC army encounter box at sea 32") {
            m.context == InputContext.StrategicMap && !m.cursor.visible &&
                m.ds.cstr(MESSAGE).contains("Carthago") && m.ds.cstr(MESSAGE).contains("Mare Tyrrhenum")
        }
        m.assertBox(m.ds.cstr(MESSAGE))
        m.click(160, 100)

        // 531F built slot-6 Marauding Fleet and entered SeaDuel.
        m.tickUntil(100, "enter SeaDuel vs slot-6 Marauding Fleet") {
            m.context == InputContext.SeaDuel && m.cursor.visible
        }
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "crossing army pointer off sea 32 anchor in SeaDuel")
        val marauderShips = (0 until 3).sumOf { st.ships(GameState.MARAUDERS, it) }
        assertTrue(st.fleetActive(GameState.MARAUDERS), "531F activated Marauding Fleet slot 6")
        assertEquals(0, st.fleetLegion(GameState.MARAUDERS), "slot 6 carries army 0")
        assertTrue(marauderShips > 0, "531F populated > 0 ships (got $marauderShips)")

        m.char('g')
        m.tickUntil(50, "enter intro vs Marauding Fleet") {
            !m.cursor.visible && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        m.sendChar(' ')
        m.tickUntil(50, "enter combat vs Marauding Fleet") {
            m.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2
        }

        val trace = m.fightLiveToMapReturn()
        assertTrue(trace.combatTicks >= 50, "combat ran >= 50 ticks vs Marauding Fleet (got ${trace.combatTicks})")
        assertTrue(trace.sawSinking, "Marauding Fleet duel ran sinking & sharks")
        assertTrue(
            trace.resultMessage.contains("Marauding Fleet") && trace.resultMessage.contains("Mare Tyrrhenum"),
            "result box names Marauding Fleet and Mare Tyrrhenum, got: '${trace.resultMessage}'",
        )
        assertFalse(st.armyActive(0), "slot-6 defeat cleared foreign army 0")
        assertEquals(NONE, st.fleetStatus(GameState.MARAUDERS), "Marauding Fleet slot 6 destroyed")
        assertEquals(SEA_TYRRHENUM, st.fleetLoc(0), "Fleet I moved to sea 32 after clearing army 0")
        assertEquals(1, st.fleetStatus(0))
        assertEquals(1, m.ds.u16(CAREER_FLEET_WON))
        assertEquals(1, r.songs.last(), "map song 1 restored")
        assertTrue(m.cursor.visible)
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
    }

    /**
     * 4. End Turn army crossing into sea 32 (`DS:3D55[32] == 1`; sole `weight <= 1` sea neighbour is sea 31):
     *    - Subcase A: sea 31 clear -> retreat `'r'` -> outcome 4 -> `EndTurn.retreat` moves Fleet I AND riding legion to sea 31.
     *    - Subcase B: foreign navy 3 placed on sea 31 -> retreat `'r'` -> outcome 4 -> `"Your fleet has\nnowhere to retreat\nand is destroyed!"`
     *      box appears -> Fleet I `+08 == 0xFF` and riding legion disbanded.
     */
    @Test
    fun endTurnSeaCrossingRetreatAndNowhereToRetreat() {
        fun setupCrossing(blockSea31: Boolean): MapRun? = mapLoop(hooks = GameHooks()) { run ->
            val ds = run.m.ds
            val st = GameState(ds)
            // Verify sea 32 topology assumption from OVL0 tables (weight 1; only sea 31 has weight <= 1).
            assertEquals(1, ds.u8(SEA_WEIGHTS + SEA_TYRRHENUM), "DS:3D55[32] == 1")
            val legalSeaNeighbours = neighbours(ds, SEA_TYRRHENUM).filter { n ->
                n != NONE && n >= GameState.PROVINCE_COUNT && ds.u8(SEA_WEIGHTS + n) <= 1
            }
            assertEquals(listOf(SEA_ADRIATICUM), legalSeaNeighbours, "sea 31 is the sole weight <= 1 sea neighbour of sea 32")

            st.turn = 5 // foreignArmies runs from turn >= 5
            ds.w8(INVASION_ODDS, 0)
            for (a in 0 until ARMY_SLOTS) st.clearArmy(a)
            for (k in NAVIES) st.setFleetStatus(k, NONE)

            // Station Roman Fleet I (with Legion 0 embarked) on sea 32.
            st.setFleetLoc(0, SEA_TYRRHENUM)
            st.setFleetHome(0, 0)
            st.setFleetStatus(0, 0)
            st.setFleetLegion(0, 0)
            st.setShips(0, 0, 4)
            st.setShips(0, 1, 3)
            st.setShips(0, 2, 4)
            st.setLegionLoc(0, SEA_TYRRHENUM)
            st.setLegionFleet(0, 0)
            st.setLegionStatus(0, 0)

            // Place Carthaginian army 0 on Sardinia (loc 22, weight 2): sole lower-weight neighbour is sea 32 (weight 1).
            st.setArmyWanders(0, 0)
            st.setArmyLoc(0, SARDINIA)
            st.setArmyNation(0, 1) // Carthago
            st.setArmyInfantry(0, 200)
            st.setArmyCavalry(0, 0)
            st.setArmyElephants(0, 0)
            st.setArmyDiscipline(0, 50)
            st.setArmyCourage(0, 50)
            st.setArmyActive(0, 0xFFFF)

            if (blockSea31) {
                st.setFleetLoc(3, SEA_ADRIATICUM)
                st.setFleetHome(3, 1)
                st.setFleetStatus(3, 0)
                st.setShips(3, 1, 10)
            }
            redrawMap(run.m, NONE)
        }

        fun GameMachine.driveEndTurnCrossingRetreat() {
            char('E')
            tickUntil(100, "EndTurn army-at-sea 4BAC box") {
                context == InputContext.StrategicMap && !cursor.visible &&
                    ds.cstr(MESSAGE).contains("Carthago") && ds.cstr(MESSAGE).contains("Mare Tyrrhenum")
            }
            assertBox(ds.cstr(MESSAGE))
            click(160, 100)

            tickUntil(100, "EndTurn enters SeaDuel flagship menu") {
                context == InputContext.SeaDuel && cursor.visible
            }
            char('g')
            tickUntil(50, "EndTurn enters sea intro") {
                !cursor.visible && ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
            }
            sendChar(' ')
            tickUntil(50, "EndTurn enters sea combat") {
                ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2
            }
            repeat(5) { tick() }

            // Retreat ('r') -> outcome 4 -> retreat box -> dismiss.
            sendChar('r')
            tickUntil(100, "EndTurn retreat result box") {
                ds.cstr(MESSAGE).contains(RETREAT_LINE) && ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
            }
            assertBox(ds.cstr(MESSAGE))
            sendChar(' ')
        }

        // ---- Subcase A: sea 31 clear -> retreat moves Fleet I AND riding Legion 0 to sea 31 ----
        val rA = setupCrossing(blockSea31 = false) ?: return
        val mA = rA.m
        val stA = GameState(mA.ds)
        mA.driveEndTurnCrossingRetreat()

        // EndTurn finishes directly back to StrategicMap with cursor visible (no nowhere-to-retreat box).
        mA.tickUntil(200, "Subcase A return directly to StrategicMap") {
            mA.context == InputContext.StrategicMap && mA.cursor.visible
        }

        assertTrue(stA.fleetActive(0), "Fleet I survived retreat")
        assertEquals(SEA_ADRIATICUM, stA.fleetLoc(0), "EndTurn.retreat moved Fleet I to sea 31")
        assertTrue(stA.legionActive(0), "riding Legion 0 survived retreat")
        assertEquals(SEA_ADRIATICUM, stA.legionLoc(0), "EndTurn.retreat moved riding Legion 0 to sea 31")
        assertTrue(stA.armyActive(0), "crossing army 0 stays active")
        assertEquals(SEA_TYRRHENUM, stA.armyLoc(0), "crossing army 0 occupies sea 32")
        assertEquals(6, stA.turn, "EndTurn advanced turn 5 -> 6")
        assertEquals(1, rA.songs.last(), "map song 1 restored")

        // ---- Subcase B: foreign navy 3 blocks sea 31 -> nowhere to retreat -> Fleet I & Legion 0 destroyed ----
        val rB = setupCrossing(blockSea31 = true) ?: return
        val mB = rB.m
        val stB = GameState(mB.ds)
        mB.driveEndTurnCrossingRetreat()

        // Prove the exact "Your fleet has\nnowhere to retreat\nand is destroyed!" box appears on StrategicMap!
        mB.tickUntil(100, "nowhere-to-retreat box after seaDuel returns 4") {
            mB.context == InputContext.StrategicMap && !mB.cursor.visible
        }
        mB.assertBox(NOWHERE_TEXT)
        mB.click(160, 100)

        mB.tickUntil(200, "Subcase B return to StrategicMap after dismissing nowhere-to-retreat box") {
            mB.context == InputContext.StrategicMap && mB.cursor.visible
        }

        assertEquals(NONE, stB.fleetStatus(0), "Fleet I destroyed (+08 == 0xFF) when nowhere to retreat")
        assertFalse(stB.fleetActive(0), "Fleet I inactive")
        assertFalse(stB.legionActive(0), "riding Legion 0 disbanded when fleet has nowhere to retreat")
        assertTrue(stB.armyActive(0), "crossing army 0 remains active at sea 32")
        assertEquals(SEA_TYRRHENUM, stB.armyLoc(0))
        assertEquals(6, stB.turn, "EndTurn advanced turn 5 -> 6")
        assertEquals(1, rB.songs.last(), "map song 1 restored")
    }

    /**
     * 5. Steers Roman ship outward across map edge -> proves Tides Yes/No box (`DS:935A`) appears ->
     *    answers `'y'` -> proves ships reset to `(40,40)` (enemy) / `(280,160)` (Rome) and combat resumes ->
     *    steers outward again -> answers `'n'` -> proves outcome 4 retreat box and return to StrategicMap.
     */
    @Test
    fun liveTidesPromptYesReengagesAndNoRetreats() {
        val r = csvMapLoop { m ->
            val st = GameState(m.ds)
            // Fast Roman Triremes (single ship kind -> auto-picks Trireme, max speed 6) vs slow Enemy Galleons (max speed 4).
            st.setShips(0, 0, 5)
            st.setShips(0, 1, 0)
            st.setShips(0, 2, 0)
            st.setFleetLoc(3, SEA_TYRRHENUM)
            st.setFleetHome(3, 1)
            st.setFleetStatus(3, 0)
            st.setShips(3, 0, 0)
            st.setShips(3, 1, 0)
            st.setShips(3, 2, 5)
        } ?: return
        val m = r.m
        val st = GameState(m.ds)
        val pilot = Pilot(m)

        m.clickAnchor(SEA_NOSTRUM_WEST)
        m.clickOffAnchor(SEA_TYRRHENUM)
        // Single-kind Roman fleet skips flagship menu -> enters SeaDuel intro directly (Q-NAVAL-10 button already released).
        m.tickUntil(100, "enter SeaDuel intro") {
            m.context == InputContext.SeaDuel && !m.cursor.visible && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Tides flow pointer off sea 32 anchor in SeaDuel")
        m.sendChar(' ')
        m.tickUntil(50, "enter SeaDuel combat") { m.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2 }

        fun sailEastUntilTides(label: String) {
            var ticks = 0
            while (!m.cursor.visible) {
                assertTrue(
                    ticks++ < 3000,
                    "$label timed out: rome=(${m.ds.navalShipX(1)},${m.ds.navalShipY(1)},h=${m.ds.navalHeading(1)},o=${m.ds.navalOar(1)}) " +
                        "enemy=(${m.ds.navalShipX(0)},${m.ds.navalShipY(0)},h=${m.ds.navalHeading(0)})",
                )
                pilot.update(targetHeading = 4, targetOar = 4) // East at ramming speed
                m.tick()
            }
            pilot.releaseAll()
            // Flush Direction releases while Tides Yes/No prompt waits.
            repeat(3) { m.tick() }
            assertEquals(InputContext.SeaDuel, m.context, "$label still in SeaDuel")
            assertTrue(m.cursor.visible, "$label cursor visible at Tides Yes/No")
            m.assertYesNoBox(m.ds.cstr(NAVAL_TIDES_PROMPT))
        }

        // First edge crossing -> Tides prompt -> answer 'y' -> round resets and combat resumes.
        sailEastUntilTides("first tides prompt")
        m.sendChar('y')
        m.tickUntil(50, "tides Yes resumes combat") { !m.cursor.visible }
        assertEquals(280, m.ds.navalShipX(1), "Rome X reset to 280 after Tides Yes")
        assertEquals(160, m.ds.navalShipY(1), "Rome Y reset to 160 after Tides Yes")
        assertEquals(40, m.ds.navalShipX(0), "Enemy X reset to 40 after Tides Yes")
        assertEquals(40, m.ds.navalShipY(0), "Enemy Y reset to 40 after Tides Yes")
        assertEquals(12, m.ds.navalHeading(1), "Rome heading reset to 12")
        assertEquals(4, m.ds.navalHeading(0), "Enemy heading reset to 4")

        // Second edge crossing -> Tides prompt -> answer 'n' -> outcome 4 retreat box -> StrategicMap.
        sailEastUntilTides("second tides prompt")
        m.sendChar('n')
        m.tickUntil(100, "tides No retreat box") {
            m.ds.cstr(MESSAGE).contains(RETREAT_LINE) && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        m.assertBox(m.ds.cstr(MESSAGE))
        m.sendChar(' ')
        m.tickUntil(200, "tides No returns to StrategicMap") {
            m.context == InputContext.StrategicMap && m.cursor.visible
        }

        assertEquals(SEA_NOSTRUM_WEST, st.fleetLoc(0), "Fleet I stays on sea 33 after Tides No")
        assertEquals(1, st.fleetStatus(0))
        assertEquals(0, m.ds.u16(CAREER_FLEET_WON))
        assertEquals(1, r.songs.last(), "map song 1 restored")
        assertTrue(m.cursor.visible)
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
    }

    /**
     * 6. `noMouse = true` (`DS:00BA == 0`): steers on the strategic map with keypad arrows + Space into sea duel,
     *    navigates the flagship menu via arrows + Enter (`5901`), skips intro with Space, steers & fires pot via
     *    `Direction`/`Char(' ')`, retreats with `'r'`, dismisses result box with Space -> full completion without mouse.
     */
    @Test
    fun noMouseSeaDuelEndToEnd() {
        val r = csvMapLoop(noMouse = true) { m ->
            val st = GameState(m.ds)
            st.setFleetLoc(3, SEA_TYRRHENUM)
            st.setFleetHome(3, 1)
            st.setFleetStatus(3, 0)
        } ?: return
        val m = r.m
        val st = GameState(m.ds)
        assertEquals(0, m.ds.u16(MouseDriver.PRESENT), "DS:00BA == 0 (no mouse driver)")
        assertEquals(NO_MOUSE_FOOTER, m.ds.cstr(m.ds.u16(FOOTER)), "no-mouse footer active")

        // Steer virtual pointer via keypad arrows to Fleet I (sea 33), Space to pick, steer to sea 32, Space to attack.
        m.steer(SEA_NOSTRUM_WEST)
        m.key(GameAction.Char(' '.code))
        assertEquals(31, m.ds.u16(0x1B52), "Fleet I move box opened without mouse")
        m.steer(SEA_TYRRHENUM)
        if (m.pointer() == anchor(m.ds, SEA_TYRRHENUM)) {
            val (px, py) = m.pointer()
            val dir = listOf(1 to (8 to 0), 2 to (-8 to 0), 4 to (0 to 8), 8 to (0 to -8))
                .first { (_, d) -> m.locationAt(px + d.first, py + d.second) == SEA_TYRRHENUM }.first
            m.hold(dir, repeat = true) { m.pointer() != anchor(m.ds, SEA_TYRRHENUM) }
        }
        assertEquals(SEA_TYRRHENUM, m.locationAt(m.pointer().first, m.pointer().second), "no-mouse pointer inside sea 32")
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "no-mouse pointer off sea 32 anchor before duel")
        m.key(GameAction.Char(' '.code))
        m.tickUntil(100, "enter SeaDuel flagship menu (no-mouse)") { m.context == InputContext.SeaDuel }
        assertEquals(3, m.ds.u8(NAVAL_FLAGSHIP_MENU + 0x0E))
        assertFalse(m.cursor.visible, "software pointer hidden in no-mouse 5901 menu")

        // Let 5901's 10-tick mark0 gate elapse after steer(32)'s virtual pointer ticks, then Down -> Down -> Up -> Down -> Enter (Galleon = 2).
        repeat(10) { m.tick() }
        m.tap(4)
        m.tap(4)
        m.tap(8)
        m.tap(4)
        m.key(GameAction.Confirm)
        m.tickUntil(50, "enter sea intro (no-mouse)") {
            m.context == InputContext.SeaDuel && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }

        // Skip intro with Space -> enter combat.
        m.sendChar(' ')
        m.tickUntil(50, "enter sea combat (no-mouse)") { m.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2 }
        assertEquals(2, m.ds.navalKind(1), "5901 Down+Down+Enter selected Galleon (kind 2)")

        // Steer via Direction (oar up + turn port) and fire a fire-pot once cooldown (> 0x90) expires.
        val initHeading = m.ds.navalHeading(1)
        val initOar = m.ds.navalOar(1)
        m.post(GameAction.Direction(8, pressed = true)) // oar up
        m.post(GameAction.Direction(2, pressed = true)) // turn port
        m.tickUntil(200, "no-mouse steering changes oar and heading") {
            m.ds.navalOar(1) > initOar && m.ds.navalHeading(1) != initHeading
        }
        m.post(GameAction.Direction(8, pressed = false))
        m.post(GameAction.Direction(2, pressed = false))

        // Wait past 0x90 (144) fire-pot cooldown and fire via Space.
        repeat(150) { m.tick() }
        m.sendChar(' ')
        assertEquals(0xFF, m.ds.navalPot(1), "Space fired fire-pot in no-mouse combat")

        // Retreat with 'r' -> verify no-mouse footer on retreat box -> dismiss with Space -> back to StrategicMap.
        m.sendChar('r')
        m.tickUntil(100, "no-mouse retreat box") {
            m.ds.cstr(MESSAGE).contains(RETREAT_LINE) && m.ds.u16(CLIP_RECT + 6) == NavalRenderer.FULL_CLIP_Y2
        }
        assertEquals(NO_MOUSE_FOOTER, m.ds.cstr(m.ds.u16(FOOTER)))
        m.assertBox(m.ds.cstr(MESSAGE))
        m.sendChar(' ')
        m.tickUntil(200, "no-mouse return to StrategicMap") {
            m.context == InputContext.StrategicMap && m.cursor.visible
        }

        assertEquals(0, m.ds.u16(MouseDriver.PRESENT), "DS:00BA still 0")
        assertEquals(SEA_NOSTRUM_WEST, st.fleetLoc(0), "Fleet I stays at sea 33 after retreat")
        assertEquals(1, st.fleetStatus(0))
        assertEquals(3, m.ds.u16(CAREER_FLEET_BATTLES), "DS:C0FC incremented 2 -> 3")
        assertEquals(0, m.ds.u16(CAREER_FLEET_WON))
        assertEquals(1, r.songs.last(), "map song 1 restored")
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: virtual pointer warped to sea 32")
    }

    /**
     * 7. `Q-NAVAL-05`: `Q-FLEET-03` 0-man foreign army creates a 0-ship slot-6 Marauding Fleet ->
     *    `GameHooks.seaDuel` cleanly returns `2` without wrap, menu, intro, or crash, clearing the army
     *    and moving Fleet I onto sea 32.
     */
    @Test
    fun Q_NAVAL_05_zeroShipMaraudersFromMap() {
        val r = csvMapLoop { m ->
            val st = GameState(m.ds)
            for (a in 0 until ARMY_SLOTS) st.clearArmy(a)
            for (k in NAVIES) if (st.fleetLoc(k) == SEA_TYRRHENUM) st.setFleetStatus(k, NONE)
            st.setArmyLoc(0, SEA_TYRRHENUM)
            st.setArmyNation(0, 1) // Carthago
            st.setArmyInfantry(0, 0)
            st.setArmyCavalry(0, 0)
            st.setArmyElephants(0, 0)
            st.setArmyActive(0, 0xFFFF)
        } ?: return
        val m = r.m
        val st = GameState(m.ds)
        val battlesBefore = m.ds.u16(CAREER_FLEET_BATTLES) // 0.CSV starts at 2

        m.clickAnchor(SEA_NOSTRUM_WEST)
        assertEquals(31, m.ds.u16(0x1B52), "Fleet I move box shown")
        m.clickOffAnchor(SEA_TYRRHENUM)

        m.tickUntil(100, "4BAC box for 0-man crossing army") {
            m.context == InputContext.StrategicMap && !m.cursor.visible &&
                m.ds.cstr(MESSAGE).contains("Carthago") && m.ds.cstr(MESSAGE).contains("Mare Tyrrhenum")
        }
        m.assertBox(m.ds.cstr(MESSAGE))
        val eventsBefore = r.events.size
        assertNotEquals(anchor(m.ds, SEA_TYRRHENUM), 160 to 100, "dismiss click off sea 32 anchor")
        m.click(160, 100)

        // Short-circuit returns 2 immediately without entering intro/combat or showing a duel result box.
        m.tickUntil(100, "zero-ship marauders return straight to StrategicMap") {
            m.context == InputContext.StrategicMap && m.cursor.visible
        }

        assertEquals(listOf(0, 0, 0), List(3) { st.ships(GameState.MARAUDERS, it) }, "no 0 -> 0xFFFF ship wrap on slot 6")
        assertEquals(0, st.menPerShip(GameState.MARAUDERS), "Q-FLEET-03: menPerShip == 0")
        assertEquals(NONE, st.fleetStatus(GameState.MARAUDERS), "slot 6 marked destroyed")
        assertFalse(st.armyActive(0), "0-man army 0 cleared on outcome 2")
        assertEquals(listOf(4, 3, 4), List(3) { st.ships(0, it) }, "Fleet I ships untouched (no wrap)")
        assertEquals(SEA_TYRRHENUM, st.fleetLoc(0), "Fleet I moved to sea 32")
        assertEquals(1, st.fleetStatus(0))
        assertEquals(battlesBefore, m.ds.u16(CAREER_FLEET_BATTLES), "Q-NAVAL-05: DS:C0FC unchanged on zero-ship short-circuit")
        assertEquals(1, m.ds.u16(CAREER_FLEET_WON), "Q-NAVAL-05: DS:C0FE incremented on outcome 2")
        assertEquals(emptyList(), r.events.drop(eventsBefore), "no naval songs, no stop: song 1 plays on (Q-MAP-03)")
        assertEquals(anchor(m.ds, SEA_TYRRHENUM), m.pointer(), "Q-MOVE-01: pointer warped to clicked sea 32")
    }

    /** 8. Identical scripted fleet-move live sea duels produce bit-exact DS snapshots, framebuffers, DAC, and songs. */
    @Test
    fun deterministicSeaDuel() {
        val (a, traceA) = runLiveVictoryVsNavy3() ?: return
        val (b, traceB) = runLiveVictoryVsNavy3() ?: return

        assertTrue(traceA.combatTicks > 0, "first duel ran live combat")
        assertEquals(traceA, traceB, "combat trace deterministic")
        assertEquals(a.m.snapshot(), b.m.snapshot(), "DS snapshot deterministic")
        assertContentEquals(a.m.display.screen.pixels, b.m.display.screen.pixels, "framebuffer pixels deterministic")
        assertEquals(a.m.waterDacSnapshot(), b.m.waterDacSnapshot(), "VGA DAC water palette deterministic")
        assertEquals(a.songs, b.songs, "song sequence deterministic")
    }
}
