package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.battle.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.battle.GEN
import pl.pelotasplus.centurion.battle.STATE_GONE
import pl.pelotasplus.centurion.battle.STATE_ORDERS
import pl.pelotasplus.centurion.battle.STATE_RELEASED
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.inVoiceRange
import pl.pelotasplus.centurion.battle.landBattle
import pl.pelotasplus.centurion.battle.nearestUnit
import pl.pelotasplus.centurion.battle.screenToBattleCell
import pl.pelotasplus.centurion.battle.unitCentre
import pl.pelotasplus.centurion.battle.unitFacing
import pl.pelotasplus.centurion.battle.unitFrame
import pl.pelotasplus.centurion.battle.unitOrder
import pl.pelotasplus.centurion.battle.unitSide
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitTurning
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitX
import pl.pelotasplus.centurion.battle.unitY
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.snapshot
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLES_WON
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NEIGHBOURS
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.addCapped
import pl.pelotasplus.centurion.strategic.strategic
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * End-to-end land battle flows from the strategic map, Parley, End Turn revolts, foreign armies,
 * live command bar (mouse drag, hotkeys, and no-mouse keyboard steering), `Q-LAND-04`, and determinism.
 */
class BattleEndToEndTest {

    private fun DsImage.dword(at: Int): Long =
        u16(at).toLong() or (u16(at + 2).toLong() shl 16)

    private fun GameMachine.tickUntil(limit: Int = 30_000, message: String = "condition timed out", cond: () -> Boolean) {
        var n = 0
        while (!cond()) {
            assertTrue(n++ < limit, "$message (after $limit ticks; context=$context, msg='${ds.cstr(MESSAGE)}')")
            tick()
        }
    }

    /** Right-click Italia -> left-click Alpes -> Parley (scouts -> Aggressive -> Go to War) -> LandBattle Choose Formation. */
    private fun GameMachine.startAlpesWarFromMap() {
        val d = MenuDesc(ds, NEGO_MENU)
        // Right-click Italia (p = 0) to pick up Legion I Ital (sole ready legion), then left-click Alpes (p = 11).
        clickAnchor(0, button = 2)
        clickAnchor(11, button = 1)
        // Dismiss scouts continue prompt (inside NEGO_MENU rect).
        click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1)
        repeat(5) { tick() }
        // Aggressive (item 3, 0-based index 2) -> 72-tick leader talk pause.
        click(d.x1 + d.boxX1(2) + 1, d.y1 + d.boxY1(2) + 1)
        repeat(80) { tick() }
        // Go to War (item 1, 0-based index 0) -> GameHooks.landBattle(11, 0, 0xFF).
        click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1)
        tickUntil(200, "enter LandBattle") { context == InputContext.LandBattle }
    }

    /** Picks formation `'b'` (Balanced Army) and tactic `'1'` (Frontal Assault) inside live `landBattle`. */
    internal fun GameMachine.pickBalancedFrontalAssault() {
        char('b')
        repeat(5) { tick() }
        char('1')
        // Wait until deployment & setup are complete and the fanfare begins (cursor hidden).
        tickUntil(600, "the fanfare") { ds.battleUnitCount() > 1 && !cursor.visible }
    }

    /** Finds an editable Roman cohort (non-general, not gone, within commander voice range). */
    private fun findEditableRomanCohort(ds: DsImage): Int {
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            if (ds.unitSide(i) == 0 &&
                ds.unitType(i) != GEN &&
                ds.unitState(i) != STATE_GONE &&
                inVoiceRange(ds, i)
            ) {
                return i
            }
        }
        error("No editable Roman cohort found (count=$count)")
    }

    internal fun runWarFromStrategicMap(): MapRun? {
        val r = mapLoop(hooks = GameHooks()) ?: return null
        val m = r.m
        m.startAlpesWarFromMap()
        m.pickBalancedFrontalAssault()

        m.tickUntil(30_000, "reach victory battle report") {
            m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!")
        }
        assertFalse(m.cursor.visible)
        m.click(160, 100)
        m.tickUntil(200, "return to StrategicMap") { m.context == InputContext.StrategicMap }
        repeat(5) { m.tick() }
        return r
    }

    @Test
    fun warFromStrategicMapToVictoryAndReturn() {
        val baseline = mapLoop(hooks = GameHooks()) ?: return
        val baseSt = GameState(baseline.m.ds)
        val alpesNeighbours = (0 until 8)
            .map { baseline.m.ds.u8(NEIGHBOURS + 8 * 11 + it) }
            .filter { it < GameState.PROVINCE_COUNT }
        assertTrue(alpesNeighbours.isNotEmpty())
        val aweBefore = alpesNeighbours.associateWith { baseSt.awe(it) }

        val r = runWarFromStrategicMap() ?: return
        val m = r.m
        val st = GameState(m.ds)

        assertEquals(1, st.provinceStatus(11), "Alpes occupied")
        assertEquals(11, st.legionLoc(0), "Legion I Ital moved to Alpes")
        assertEquals(80, st.legionCourage(0), "legion courage +5 on win")
        assertEquals(1, m.ds.u16(BATTLES_FOUGHT))
        assertEquals(1, m.ds.u16(BATTLES_WON))
        for ((nb, before) in aweBefore) {
            assertEquals(addCapped(before, 25, 100), st.awe(nb), "neighbour $nb awe +25")
        }
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(1, r.songs.last(), "map song 1 restored")
        assertTrue(m.cursor.visible, "cursor visible back on map")
    }

    @Test
    fun slice5AlpesExactEndToEnd() {
        val dir = TestData.dataDirOrSkip() ?: return
        val entry = capture("slice5/alpes/entry.bin") ?: return
        val after = capture("slice5/alpes/after.bin") ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))

        val ds = DsImage(entry.bytes.copyOf())
        val curHandle = ds.u16(SoftwareCursor.HANDLE)
        ds.w16(SoftwareCursor.VISIBLE, 0)

        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        m.display.dac.loadCmap(m.assets.cmap)
        m.cursor.setSprite(m.assets.init[0], curHandle)

        var outcome: Boolean? = null
        m.start { outcome = landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        m.pickBalancedFrontalAssault()

        m.tickUntil(30_000, "reach slice5 victory report") {
            m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!")
        }
        m.click(160, 100)
        m.tickUntil(200, "finish landBattle") { outcome != null }

        assertEquals(true, outcome)
        val st = GameState(ds)
        assertEquals(4019, st.infantry(0) + st.cavalry(0), "Roman survivors")
        assertEquals(181L, ds.dword(CAREER_ROMAN_LOST) - entry.dword(CAREER_ROMAN_LOST), "Roman casualties")
        assertEquals(538L, ds.dword(CAREER_ENEMY_LOST) - entry.dword(CAREER_ENEMY_LOST), "enemy casualties")
        assertEquals(2462, st.manpower(11), "Alpes remaining manpower")
        assertEquals(0x8D2D to 0xAF9A, m.rng.state(), "final RNG")

        val diffs = mutableListOf<String>()
        fun diffRange(label: String, addr: Int, size: Int) {
            for (k in 0 until size) {
                val a = ds.u8(addr + k)
                val b = after.u8(addr + k)
                if (a != b) diffs += "$label+0x${k.toString(16)}: ours=0x${a.toString(16)} after=0x${b.toString(16)}"
            }
        }
        diffRange("legion0", GameState.LEGIONS, 20)
        diffRange("provinces", GameState.PROVINCES, 864)
        diffRange("enemyRecord", BATTLE_ENEMY, 12)
        diffRange("careerU32", CAREER_ENEMY_LOST, 8)
        diffRange("battlesFoughtWon", BATTLES_FOUGHT, 4)
        diffRange("armies", GameState.ARMIES, 196)
        diffRange("commanders", GameState.COMMANDERS, 144)
        diffRange("rng", 0x00C8, 4)
        assertEquals(emptyList(), diffs, "slice5/alpes after.bin diffs: ${diffs.take(10)}")
    }

    @Test
    fun revoltBattleFromEndTurn() {
        fun setupRevoltMap(): MapRun? = mapLoop(hooks = GameHooks()) { run ->
            val st = GameState(run.m.ds)
            st.turn = 3 // no foreign armies (<5) and no random events (<=4)
            // Keep Italia safe (status 4) and station Legion 0 in a rebellious Roman Alpes (p = 11).
            st.setProvinceStatus(11, 1)
            st.setTributeRate(11, 3)
            st.setUnrest(11, 60)
            run.m.ds.w8(GameState.PROVINCES + 32 * 11 + 0x11, 0) // awe = 0
            st.setLoyalty(11, 0)
            st.setManpower(11, 600)
            st.setLegionLoc(0, 11)
        }

        // Case 1: Revolt defeated (Rome wins and holds Alpes).
        val winRun = setupRevoltMap() ?: return
        val mw = winRun.m
        mw.char('E')
        mw.tickUntil(100, "rebellion messageBox") { mw.ds.cstr(MESSAGE).contains("Alpes") }
        mw.click(160, 100)
        mw.tickUntil(100, "revolt enters LandBattle") { mw.context == InputContext.LandBattle }
        mw.pickBalancedFrontalAssault()
        mw.tickUntil(30_000, "revolt victory report") { mw.ds.cstr(MESSAGE).startsWith("A Glorious Victory!") }
        mw.click(160, 100)
        // Dismiss "revolt fails" / province holds box after returning from battle.
        mw.tickUntil(100, "revolt holds box") {
            mw.context == InputContext.StrategicMap && !mw.cursor.visible && mw.ds.cstr(MESSAGE).contains("Fails!")
        }
        mw.click(160, 100)
        mw.tickUntil(100, "back on StrategicMap after revolt win") {
            mw.context == InputContext.StrategicMap && mw.cursor.visible
        }
        val stW = GameState(mw.ds)
        assertEquals(1, stW.provinceStatus(11), "Alpes held after revolt victory")
        assertEquals(0, stW.revolt(11), "revolt flag cleared")
        assertTrue(stW.legionActive(0), "Legion 0 survives")
        assertEquals(11, stW.legionLoc(0))
        assertEquals(1, mw.ds.u16(BATTLES_FOUGHT))
        assertEquals(1, mw.ds.u16(BATTLES_WON))

        // Case 2: Retreat-induced defeat disbands the legion and loses Alpes.
        val loseRun = setupRevoltMap() ?: return
        val ml = loseRun.m
        ml.char('E')
        ml.tickUntil(100, "rebellion messageBox") { ml.ds.cstr(MESSAGE).contains("Alpes") }
        ml.click(160, 100)
        ml.tickUntil(100, "revolt enters LandBattle") { ml.context == InputContext.LandBattle }
        ml.pickBalancedFrontalAssault()
        repeat(15) { ml.tick() }

        // Space ends the fanfare (Q-AUDIO-06), the next one opens the command bar; trigger Retreat ('r'), dismiss "Run Away!\nRun Away!".
        ml.char(' ')
        repeat(3) { ml.tick() }
        ml.char(' ')
        ml.tickUntil(60, "open command bar for retreat") { ml.cursor.visible }
        ml.char('r')
        ml.tickUntil(60, "retreat confirmation box") { !ml.cursor.visible }
        ml.assertBox("Run Away!\nRun Away!")
        ml.click(160, 100)
        ml.tickUntil(30_000, "revolt defeat report") { ml.ds.cstr(MESSAGE).startsWith("An Ignominious Defeat") }
        ml.click(160, 100)
        // Dismiss "province lost" box in EndTurn.revolt.
        ml.tickUntil(100, "province lost box") {
            ml.context == InputContext.StrategicMap && !ml.cursor.visible && ml.ds.cstr(MESSAGE).contains("Rebellious citizens")
        }
        ml.click(160, 100)
        ml.tickUntil(100, "back on StrategicMap after revolt loss") {
            ml.context == InputContext.StrategicMap && ml.cursor.visible
        }
        val stL = GameState(ml.ds)
        assertEquals(0, stL.provinceStatus(11), "Alpes lost on revolt defeat")
        assertFalse(stL.legionActive(0), "Legion 0 disbanded on revolt defeat")
        assertEquals(1, ml.ds.u16(BATTLES_FOUGHT))
        assertEquals(0, ml.ds.u16(BATTLES_WON))
    }

    @Test
    fun foreignArmyBattleFromMove() {
        val r = mapLoop(hooks = GameHooks()) { run ->
            val st = GameState(run.m.ds)
            // Make Alpes Roman so moving there fights only the foreign army via meetArmies (no Parley).
            st.setProvinceStatus(11, 1)
            st.setArmyLoc(0, 11)
            st.setArmyNation(0, 1) // Carthago
            st.setArmyInfantry(0, 600)
            st.setArmyCavalry(0, 100)
            st.setArmyElephants(0, 0)
            st.setArmyDiscipline(0, 50)
            st.setArmyCourage(0, 50)
            st.setArmyActive(0, 0xFFFF)
        } ?: return
        val m = r.m

        // Right-click Italia -> left-click Alpes -> dismiss armyBox -> landBattle(11, 0, 0).
        m.clickAnchor(0, button = 2)
        m.clickAnchor(11, button = 1)
        m.tickUntil(60, "army encounter box") { m.ds.cstr(MESSAGE).contains("Carthago") }
        m.click(160, 100)
        m.tickUntil(100, "enter LandBattle vs foreign army") { m.context == InputContext.LandBattle }
        m.pickBalancedFrontalAssault()

        m.tickUntil(30_000, "foreign army victory report") {
            m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!")
        }
        m.click(160, 100)
        m.tickUntil(200, "return to StrategicMap") { m.context == InputContext.StrategicMap && m.cursor.visible }

        val st = GameState(m.ds)
        assertFalse(st.armyActive(0), "defeated foreign army cleared")
        assertEquals(11, st.legionLoc(0), "Legion 0 enters Alpes")
        assertEquals(1, m.ds.u16(BATTLES_FOUGHT))
        assertEquals(1, m.ds.u16(BATTLES_WON))
        assertTrue(m.ds.dword(CAREER_ENEMY_LOST) > 0L, "career enemy casualties updated")
        assertEquals(1, r.songs.last())
    }

    @Test
    fun commandBarLiveDragAndHotkeysEndToEnd() {
        val r = mapLoop(hooks = GameHooks()) ?: return
        val m = r.m
        m.startAlpesWarFromMap()
        m.pickBalancedFrontalAssault()
        repeat(15) { m.tick() }

        // Space ends the fanfare (Q-AUDIO-06), the next one opens the command bar.
        m.char(' ')
        repeat(3) { m.tick() }
        m.char(' ')
        m.tickUntil(60, "open command bar") { m.cursor.visible }

        // Press 's' to view all Roman orders, then click to dismiss back to command bar.
        val barPixels = m.display.screen.pixels.copyOf()
        m.char('s')
        assertFalse(barPixels.contentEquals(m.display.screen.pixels), "'s' drew Roman orders overlay")
        m.click(160, 100)
        assertTrue(m.cursor.visible, "still in command bar after dismissing Show All Orders")

        // Select an editable Roman cohort and drag it to a new grid cell.
        val cohort = findEditableRomanCohort(m.ds)
        val (ux, uy) = unitCentre(
            m.ds,
            m.ds.unitType(cohort),
            m.ds.unitFacing(cohort),
            m.ds.unitX(cohort),
            m.ds.unitY(cohort),
        )
        val initialOrder = m.ds.unitOrder(cohort, 0)
        // First click selects the cohort (draws unit panel & orders, waits for second click/drag).
        m.click(ux, uy)
        // Second press on cohort + drag to a distant cell + release commits new order.
        val dragX = (ux + 32).coerceAtMost(310)
        val dragY = (uy - 16).coerceAtLeast(30)
        assertNotEquals(screenToBattleCell(ux, uy), screenToBattleCell(dragX, dragY))
        m.post(GameAction.PointerMove(ux, uy))
        m.post(GameAction.PointerButton(1, true))
        repeat(3) { m.tick() }
        m.post(GameAction.PointerMove(dragX, dragY))
        repeat(3) { m.tick() }
        m.post(GameAction.PointerButton(1, false))
        repeat(5) { m.tick() }

        assertNotEquals(initialOrder, m.ds.unitOrder(cohort, 0), "drag updated cohort order1")
        assertEquals(0x80, m.ds.unitOrder(cohort, 1))
        assertEquals(0x80, m.ds.unitOrder(cohort, 2))
        assertEquals(STATE_ORDERS, m.ds.unitState(cohort))
        assertEquals(0xFFFF, m.ds.unitTurning(cohort))

        // Test 'd' (Done) separately before 'm' (Melee): closes bar and advances battle ticks.
        val frameBeforeDone = m.ds.unitFrame(cohort)
        m.char('d')
        m.tickUntil(30, "Done closes command bar") { !m.cursor.visible }
        repeat(24) { m.tick() }
        assertNotEquals(frameBeforeDone, m.ds.unitFrame(cohort), "battle ticks resumed after Done")

        // Reopen bar with Space, trigger 'm' (Melee), click to dismiss "Release The Legion!" (auto-closes bar).
        m.char(' ')
        m.tickUntil(60, "reopen command bar") { m.cursor.visible }
        m.char('m')
        m.tickUntil(60, "Release The Legion! box") { m.ds.cstr(MESSAGE) == "Release The Legion!" && !m.cursor.visible }
        m.assertBox("Release The Legion!")
        m.click(160, 100)
        m.tickUntil(30, "Melee auto-closes bar") { !m.cursor.visible }
        assertEquals(STATE_RELEASED, m.ds.unitState(cohort), "cohort released by Melee")

        // Run to completion and return to map.
        m.tickUntil(30_000, "victory report after Melee") {
            m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!")
        }
        m.click(160, 100)
        m.tickUntil(200, "return to StrategicMap") { m.context == InputContext.StrategicMap && m.cursor.visible }
        assertEquals(1, m.ds.u16(BATTLES_WON))
    }

    @Test
    fun Q_LAND_04_escapeFormationReturnsDefeatToMap() {
        val r = mapLoop(hooks = GameHooks()) ?: return
        val m = r.m
        val st = GameState(m.ds)
        val initInf = st.infantry(0)
        val initCav = st.cavalry(0)

        m.startAlpesWarFromMap()
        assertEquals(InputContext.LandBattle, m.context)

        // Press Esc at Choose Formation -> defeat with BATTLES_FOUGHT incremented, no writeback.
        m.esc()
        m.tickUntil(200, "Esc returns to StrategicMap") { m.context == InputContext.StrategicMap && m.cursor.visible }

        assertEquals(1, m.ds.u16(BATTLES_FOUGHT))
        assertEquals(0, m.ds.u16(BATTLES_WON))
        assertEquals(0, st.legionLoc(0), "Legion 0 stays at Italia")
        assertEquals(1, st.legionStatus(0), "Legion 0 spent its move")
        assertEquals(initInf, st.infantry(0), "full infantry preserved")
        assertEquals(initCav, st.cavalry(0), "full cavalry preserved")
        assertEquals(0, st.provinceStatus(11), "Alpes unconquered")
    }

    @Test
    fun noMouseBattleEndToEnd() {
        var outcome: Boolean? = null
        val r = mapHandoff(noMouse = true) { run ->
            outcome = landBattle(run.m, province = 11, legion = 0, enemy = 0xFF)
        } ?: return
        val m = r.m
        assertEquals(0, m.ds.u16(MouseDriver.PRESENT), "no-mouse mode active")
        assertEquals(InputContext.LandBattle, m.context)

        // Navigate Choose Formation (5901) via arrows + Enter (Down -> Up -> Confirm = Balanced Army 0).
        m.tap(4)
        m.tap(8)
        m.key(GameAction.Confirm)
        repeat(5) { m.tick() }

        // Navigate Choose Tactic (5901) via arrows + Enter (Down -> Up -> Confirm = Frontal Assault 0).
        m.tap(4)
        m.tap(8)
        m.key(GameAction.Confirm)
        m.tickUntil(600, "the fanfare (no-mouse)") { m.ds.battleUnitCount() > 1 && !m.cursor.visible }
        repeat(15) { m.tick() }

        // Space ends the fanfare (Q-AUDIO-06), the next one opens the command bar; pointer starts at (159, 99).
        m.char(' ')
        repeat(3) { m.tick() }
        m.char(' ')
        m.tickUntil(60, "open command bar (no-mouse)") { m.cursor.visible }
        assertEquals(159 to 99, m.pointer(), "battle pointer starts at (159, 99)")

        // Steer pointer with arrow keys onto an editable Roman cohort cell.
        val cohort = findEditableRomanCohort(m.ds)
        val (ux, uy) = unitCentre(
            m.ds,
            m.ds.unitType(cohort),
            m.ds.unitFacing(cohort),
            m.ds.unitX(cohort),
            m.ds.unitY(cohort),
        )
        m.hold(if (m.ds.s16(MouseDriver.POS_X) < ux) 1 else 2, limit = 120, repeat = true) {
            abs(m.ds.s16(MouseDriver.POS_X) - ux) < 8
        }
        m.hold(if (m.ds.s16(MouseDriver.POS_Y) < uy) 4 else 8, limit = 120, repeat = true) {
            abs(m.ds.s16(MouseDriver.POS_Y) - uy) < 8
        }
        val (gx, gy) = screenToBattleCell(m.ds.s16(MouseDriver.POS_X), m.ds.s16(MouseDriver.POS_Y))
        val picked = nearestUnit(m.ds, gx, gy)
        assertTrue(
            picked > 0 && m.ds.unitSide(picked) == 0 && m.ds.unitType(picked) != GEN && inVoiceRange(m.ds, picked),
            "steered pointer onto editable Roman cohort (got unit $picked at ($gx,$gy))",
        )

        // Select cohort via Space -> enters 9-tick no-mouse keypad editor (editUnitNoMouse).
        val orderBeforeEdit = m.ds.unitOrder(picked, 0)
        m.char(' ')
        repeat(2) { m.tick() }

        // Hold keypad right (bit 1) >= 9 ticks to move target cell.
        m.post(GameAction.Direction(1, true))
        repeat(12) { m.tick() }
        m.post(GameAction.Direction(1, false))
        repeat(2) { m.tick() }
        assertNotEquals(orderBeforeEdit, m.ds.unitOrder(picked, 0), "keypad hold moved target order")
        assertEquals(0x80, m.ds.unitOrder(picked, 1))
        assertEquals(0x80, m.ds.unitOrder(picked, 2))

        // Press Space inside keypad editor to clear all three orders to 0x80.
        m.post(GameAction.Char(' '.code))
        repeat(12) { m.tick() }
        assertEquals(0x80, m.ds.unitOrder(picked, 0), "Space cleared order1")
        assertEquals(0x80, m.ds.unitOrder(picked, 1), "Space cleared order2")
        assertEquals(0x80, m.ds.unitOrder(picked, 2), "Space cleared order3")

        // Commit via Enter (Confirm) -> sets turning=0xFFFF, state=STATE_ORDERS, returns to command bar.
        m.post(GameAction.Confirm)
        repeat(12) { m.tick() }
        assertEquals(0xFFFF, m.ds.unitTurning(picked), "Enter committed turning=0xFFFF")
        assertEquals(STATE_ORDERS, m.ds.unitState(picked), "Enter committed state=1")
        assertTrue(m.cursor.visible, "back in command bar after Enter commit")

        // Trigger 'm' Melee and dismiss "Release The Legion!" with a key (closing bar).
        m.char('m')
        m.tickUntil(60, "Release The Legion! box (no-mouse)") { m.ds.cstr(MESSAGE) == "Release The Legion!" && !m.cursor.visible }
        m.assertBox("Release The Legion!")
        m.key(GameAction.Char(' '.code))
        m.tickUntil(30, "Melee closed bar (no-mouse)") { !m.cursor.visible }
        assertEquals(STATE_RELEASED, m.ds.unitState(picked))

        // Run to victory report, dismiss with a key, and verify completion.
        m.tickUntil(30_000, "victory report (no-mouse)") {
            m.ds.cstr(MESSAGE).startsWith("A Glorious Victory!")
        }
        m.key(GameAction.Char(' '.code))
        m.tickUntil(100, "no-mouse landBattle finished") { outcome != null }
        assertEquals(true, outcome)
        assertEquals(1, m.ds.u16(BATTLES_FOUGHT))
        assertEquals(1, m.ds.u16(BATTLES_WON))
        assertEquals(InputContext.StrategicMap, m.context)
    }

    /** The songs since the last stop. */
    private fun MapRun.battleSongs() = events.takeLastWhile { it != STOP }

    /** Picks formation and tactic; returns the ticks from the tactic key to the first song. */
    private fun MapRun.ticksToFirstSong(): Long {
        m.char('b')
        repeat(5) { m.tick() }
        assertEquals(emptyList(), battleSongs(), "silent during the menus")
        val from = m.ticks
        m.post(GameAction.Char('1'.code))
        m.tickUntil(20, "first battle song") { battleSongs().isNotEmpty() }
        return m.ticks - from
    }

    private fun MapRun.assertFanfare(first: Int, second: Int) {
        assertTrue(m.soundOn)
        ticksToFirstSong()
        assertEquals(listOf(first), battleSongs())
        repeat(431) { m.tick() }
        assertEquals(listOf(first), battleSongs(), "431 ticks")
        m.tick()
        assertEquals(listOf(first, second), battleSongs(), "432 ticks")
    }

    /** A battle in Armenia, which is not a barbarian province, 10 ticks after the map is shown. */
    private fun armeniaBattle(): MapRun? = mapHandoff { run ->
        waitTicks(10)
        landBattle(run.m, province = 20, legion = 0, enemy = 0xFF)
    }

    private fun MapRun.untilBattle() = m.tickUntil(20, "enter LandBattle") { m.context == InputContext.LandBattle }

    /** docs/quirks.md Q-AUDIO-06. */
    @Test
    fun Q_AUDIO_06_theFanfareComesFirst() {
        val r = armeniaBattle() ?: return
        r.untilBattle()
        r.assertFanfare(11, 12)

        val barbarian = mapLoop(hooks = GameHooks()) ?: return
        barbarian.m.startAlpesWarFromMap()
        barbarian.assertFanfare(9, 10)
    }

    @Test
    fun Q_AUDIO_06_noFanfareWithSoundOff() {
        val on = armeniaBattle() ?: return
        on.untilBattle()
        val toFanfare = on.ticksToFirstSong()

        val off = armeniaBattle() ?: return
        off.m.post(GameAction.ToggleSound)
        off.untilBattle()
        assertFalse(off.m.soundOn)
        assertEquals(toFanfare, off.ticksToFirstSong(), "no wait")
        assertEquals(listOf(12), off.battleSongs())

        val barbarian = mapLoop(hooks = GameHooks()) ?: return
        barbarian.m.key(GameAction.ToggleSound)
        barbarian.m.startAlpesWarFromMap()
        assertEquals(toFanfare, barbarian.ticksToFirstSong(), "no wait")
        assertEquals(listOf(10), barbarian.battleSongs())
    }

    @Test
    fun deterministicLandBattle() {
        val a = runWarFromStrategicMap() ?: return
        val b = runWarFromStrategicMap() ?: return
        assertEquals(a.m.snapshot(), b.m.snapshot(), "DS snapshot deterministic")
        assertContentEquals(a.m.display.screen.pixels, b.m.display.screen.pixels, "framebuffer deterministic")
        assertEquals(a.songs, b.songs, "song list deterministic")
    }
}
