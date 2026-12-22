package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.naval.BACK_CLIP_Y2
import pl.pelotasplus.centurion.naval.NAVAL_BEAR
import pl.pelotasplus.centurion.naval.NAVAL_DIST
import pl.pelotasplus.centurion.naval.NAVAL_RESULT_FLAG_ENEMY_FLED
import pl.pelotasplus.centurion.naval.NAVAL_RESULT_FLEET_RETREAT
import pl.pelotasplus.centurion.naval.NAVAL_ROLLT
import pl.pelotasplus.centurion.naval.NAVAL_TIDES_PROMPT
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.naval.NavalRenderer
import pl.pelotasplus.centurion.naval.NavalSim
import pl.pelotasplus.centurion.naval.PassDecision
import pl.pelotasplus.centurion.naval.SHARK_X
import pl.pelotasplus.centurion.naval.WATER_CYCLE_LAST
import pl.pelotasplus.centurion.naval.WATER_CYCLE_PHASE1
import pl.pelotasplus.centurion.naval.WATER_CYCLE_PHASE2
import pl.pelotasplus.centurion.naval.WATER_DAC_INDICES
import pl.pelotasplus.centurion.naval.WATER_DAC_RGB
import pl.pelotasplus.centurion.naval.navalGrappleReq
import pl.pelotasplus.centurion.naval.navalHeading
import pl.pelotasplus.centurion.naval.navalHull
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.naval.navalLossRem
import pl.pelotasplus.centurion.naval.navalOar
import pl.pelotasplus.centurion.naval.navalPot
import pl.pelotasplus.centurion.naval.navalShipX
import pl.pelotasplus.centurion.naval.navalShipY
import pl.pelotasplus.centurion.naval.seaDuel
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_BATTLES
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_WON
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.text.FontLoader
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SeaDuelTest {

    private class RecordingMusicSink(
        private val onPlayCallback: ((Int) -> Unit)? = null,
    ) : MusicSink {
        val events = mutableListOf<String>()

        override fun play(song: Int) {
            events += "play($song)"
            onPlayCallback?.invoke(song)
        }

        override fun stop() {
            events += "stop"
        }
    }

    private data class DuelEnv(
        val m: GameMachine,
        val music: RecordingMusicSink,
        val ready: LoadResult.Ready,
    )

    private fun freshEnv(
        playerShips: Triple<Int, Int, Int> = Triple(2, 0, 0),
        aiShips: Triple<Int, Int, Int> = Triple(2, 0, 0),
        seedLo: Int = 0x1B0F,
        seedHi: Int = 0xE6F9,
        noMouse: Boolean = false,
        onPlayCallback: ((Int) -> Unit)? = null,
        configure: (GameMachine) -> Unit = {},
    ): DuelEnv? {
        val dataDir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also {
            MainStartup.apply(it, BootOptions(biosTicks = 0, noMouse = noMouse))
        }
        ds.w16(0x00C8, seedLo)
        ds.w16(0x00CA, seedHi)
        val gs = GameState(ds)
        // Player fleet 0
        gs.setFleetLoc(0, 33)
        gs.setFleetHome(0, 0)
        gs.setFleetStatus(0, 0)
        gs.setFleetLegion(0, NONE)
        gs.setShips(0, 0, playerShips.first)
        gs.setShips(0, 1, playerShips.second)
        gs.setShips(0, 2, playerShips.third)
        // Enemy fleet 3
        gs.setFleetLoc(3, 33)
        gs.setFleetHome(3, 1)
        gs.setFleetStatus(3, 0)
        gs.setFleetLegion(3, NONE)
        gs.setShips(3, 0, aiShips.first)
        gs.setShips(3, 1, aiShips.second)
        gs.setShips(3, 2, aiShips.third)

        val music = RecordingMusicSink(onPlayCallback)
        val m = GameMachine(ds, GameAssets.boot(ready), music, GameAssets.strategic(ready))
        m.display.dac.loadCmap(m.assets.cmap)
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        m.cursor.setSprite(m.assets.init[0], 0)
        m.cursor.show()
        m.context = InputContext.StrategicMap
        m.playSong(1)
        music.events.clear()
        configure(m)
        return DuelEnv(m, music, ready)
    }

    private fun DsImage.u32(addr: Int): Long =
        u16(addr).toLong() or (u16(addr + 2).toLong() shl 16)

    private fun DsImage.fontDescriptorBytes(): ByteArray =
        bytes.copyOfRange(Gfx.FONT_DS, Gfx.FONT_DS + 10)

    private fun DsImage.fontTemplateBytes(addr: Int): ByteArray =
        bytes.copyOfRange(addr, addr + 10)

    private fun GameMachine.tickUntil(
        limit: Int = 10_000,
        message: String = "condition timed out",
        cond: () -> Boolean,
    ) {
        var n = 0
        while (!cond()) {
            assertTrue(n++ < limit, "$message (after $limit ticks; context=$context, msg='${ds.cstr(MESSAGE)}')")
            tick()
        }
    }

    private fun GameMachine.tapChar(ch: Char) {
        post(GameAction.Char(ch.code))
        tick()
    }

    /** Steers Rome toward [targetHeading] and [targetOar] via `GameAction.Direction` presses/releases. */
    private class Pilot(private val m: GameMachine) {
        private var heldTurn = 0
        private var heldOar = 0

        fun update(targetHeading: Int, targetOar: Int) {
            val curH = m.ds.navalHeading(1)
            val diff = (targetHeading - curH) and 0x0F
            val wantTurn = when {
                diff == 0 -> 0
                diff <= 8 -> 1 // right (+1)
                else -> 2 // left (-1)
            }
            val curOar = m.ds.navalOar(1)
            val wantOar = when {
                curOar < targetOar -> 8 // up (+1)
                curOar > targetOar -> 4 // down (-1)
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

    @Test
    fun bindingsAndGameHooksCoverSeaDuel() {
        val bindings = Bindings.forContext(InputContext.SeaDuel)
        assertTrue(bindings.any { it.keys == "Up / Down (W / S)" && it.action == "increase / decrease oars" })
        assertTrue(bindings.any { it.keys == "Left / Right (A / D)" && it.action == "turn port / starboard" })
        assertTrue(bindings.any { it.keys == "Space, Insert" && it.action == "fire pot" })
        assertTrue(bindings.any { it.keys == "Enter, +" && it.action == "grapple & board" })
        assertTrue(bindings.any { it.keys == "r (lowercase)" && it.action == "retreat" })
        assertTrue(bindings.any { it.keys == "T, Q, G / Y, N / Esc" && it.action == "flagship menu / tides / cancel" })
        assertTrue(bindings.any { it.keys == "click or any key" && it.action == "skip intro / dismiss boxes" })
    }

    @Test
    fun Q_NAVAL_05_zeroShipEntryShortCircuitsWithoutAssetsOrStoppingMusic() {
        val env = freshEnv(
            playerShips = Triple(0, 0, 0),
            aiShips = Triple(2, 0, 0),
        ) ?: return
        val m = env.m
        val gs = GameState(m.ds)
        // Embark legion 0 on empty Roman fleet 0
        gs.setFleetLegion(0, 0)
        gs.setLegionStatus(0, 0)
        val battlesBefore = m.ds.u16(CAREER_FLEET_BATTLES)
        val wonBefore = m.ds.u16(CAREER_FLEET_WON)

        var outcome: Int? = null
        m.start { outcome = with(GameHooks()) { seaDuel(m, 0, 3) } }
        assertEquals(1, outcome, "empty player fleet returns 1 immediately")
        assertEquals(NONE, gs.fleetStatus(0), "empty player fleet marked NONE")
        assertFalse(gs.legionActive(0), "riding Roman legion disbanded")
        assertEquals(battlesBefore, m.ds.u16(CAREER_FLEET_BATTLES), "C0FC unchanged on zero-ship short-circuit")
        assertEquals(wonBefore, m.ds.u16(CAREER_FLEET_WON), "C0FE unchanged on outcome 1")
        assertEquals(emptyList(), env.music.events, "music untouched on zero-ship short-circuit")
        assertEquals(1, m.ds.u8(GameMachine.CURRENT_SONG_DS), "DS:3EEE stays on map song 1 on zero-ship short-circuit")
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)

        // Now test empty AI fleet -> outcome 2, increments CAREER_FLEET_WON, clears riding army
        val envAi = freshEnv(
            playerShips = Triple(2, 0, 0),
            aiShips = Triple(0, 0, 0),
        ) ?: return
        val m2 = envAi.m
        val gs2 = GameState(m2.ds)
        gs2.setFleetLegion(3, 0)
        gs2.setArmyActive(0, 0xFFFF)
        var outcome2: Int? = null
        m2.start { outcome2 = with(GameHooks()) { seaDuel(m2, 0, 3) } }
        assertEquals(2, outcome2, "empty AI fleet returns 2 immediately")
        assertEquals(NONE, gs2.fleetStatus(3))
        assertFalse(gs2.armyActive(0), "riding enemy army cleared")
        assertEquals(0, m2.ds.u16(CAREER_FLEET_BATTLES))
        assertEquals(1, m2.ds.u16(CAREER_FLEET_WON), "C0FE incremented on outcome 2")
        assertEquals(emptyList(), envAi.music.events)
        assertEquals(1, m2.ds.u8(GameMachine.CURRENT_SONG_DS), "DS:3EEE stays on map song 1 on empty-AI short-circuit")

        // Both empty -> outcome 3, C0FE NOT incremented
        val envBoth = freshEnv(
            playerShips = Triple(0, 0, 0),
            aiShips = Triple(0, 0, 0),
        ) ?: return
        val m3 = envBoth.m
        var outcome3: Int? = null
        m3.start { outcome3 = seaDuel(m3, 0, 3) }
        assertEquals(3, outcome3)
        assertEquals(0, m3.ds.u16(CAREER_FLEET_BATTLES))
        assertEquals(0, m3.ds.u16(CAREER_FLEET_WON), "C0FE not incremented on outcome 3")
        assertEquals(emptyList(), envBoth.music.events)
        assertEquals(1, m3.ds.u8(GameMachine.CURRENT_SONG_DS), "DS:3EEE stays on map song 1 on both-empty short-circuit")
    }

    @Test
    fun Q_NAVAL_02_onePassPerPitTick() {
        val env = freshEnv(
            playerShips = Triple(2, 0, 0),
            aiShips = Triple(2, 0, 0),
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
        ) ?: return
        val m = env.m
        val navalAssets = NavalAssets.load(m.strategic)

        m.start { seaDuel(m, 0, 3) }
        // Exit intro immediately on tick 1 so combat starts with markAll() at tick 1.
        m.tapChar(' ')
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(CLIP_RECT + 6), "entered combat")

        // Advance 147 ticks (147 > 0x90 fire-pot cooldown AND 147 % 3 == 0 redraw aligned).
        repeat(146) { m.tick() }
        // Fire pot on pass 147 (now = base + 147, elapsed(13) = 147 > 0x90, elapsed(9) = 147 > 6 -> immediate step + mark9, elapsed0 = 3 -> redraw + mark0).
        m.post(GameAction.Char(' '.code))
        m.tick()
        assertEquals(0xFF, m.ds.navalPot(1), "pot launched on cooldown tick")

        // Snapshot DS & RNG right at the start of our 14-tick measurement window.
        val baseTicks = m.ticks
        val ds1x = DsImage(m.ds.bytes.copyOf())
        val ds2x = DsImage(m.ds.bytes.copyOf())
        val dsHalf = DsImage(m.ds.bytes.copyOf())

        fun makeHeadless(ds: DsImage): Pair<NavalSim, PcTimer> {
            val t = PcTimer(ds)
            val s = NavalSim(
                ds = ds,
                rng = Rng(ds),
                timer = t,
                collide = navalAssets.collide,
                hullBounds = navalAssets.hullBounds,
                arrowBounds = navalAssets.arrowBounds,
                player = 0,
                ai = 3,
                oarBounds = navalAssets.oarBounds,
            )
            return s to t
        }

        val (sim1x, timer1x) = makeHeadless(ds1x)
        val (sim2x, timer2x) = makeHeadless(ds2x)
        val (simHalf, timerHalf) = makeHeadless(dsHalf)

        val redrawTicks = mutableListOf<Int>()
        val potStepTicks = mutableListOf<Int>()
        var lastMark0 = m.ds.u32(0x46)
        var lastMark9 = m.ds.u32(0x46 + 4 * 9)

        for (step in 1..14) {
            m.tick()
            val curMark0 = m.ds.u32(0x46)
            if (curMark0 != lastMark0) {
                redrawTicks += step
                lastMark0 = curMark0
            }
            val curMark9 = m.ds.u32(0x46 + 4 * 9)
            if (curMark9 != lastMark9) {
                potStepTicks += step
                lastMark9 = curMark9
            }

            // Headless 1 pass/tick reference
            timer1x.tick()
            sim1x.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)

            // Wrong rate A: 2 passes/tick
            timer2x.tick()
            sim2x.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)
            sim2x.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)

            // Wrong rate B: 1 pass every 2 ticks
            timerHalf.tick()
            if (step % 2 == 0) {
                simHalf.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)
            }

            // Both wrong rates diverge immediately on tick 1!
            if (step == 1) {
                assertEquals(Rng(ds1x).state(), m.rng.state(), "1 pass/tick matches on tick 1")
                assertNotEquals(Rng(ds2x).state(), m.rng.state(), "2 passes/tick diverges immediately on tick 1")
                assertNotEquals(Rng(dsHalf).state(), m.rng.state(), "1 pass/2 ticks diverges immediately on tick 1")
            }
        }

        assertEquals(14L, m.ticks - baseTicks, "exactly 14 PIT ticks elapsed")
        assertEquals(Rng(ds1x).state(), m.rng.state(), "exact RNG after 14 single-pass aiThink steps")
        assertEquals(listOf(3, 6, 9, 12), redrawTicks, "4 redraws at ticks 3, 6, 9, 12")
        assertEquals(listOf(7, 14), potStepTicks, "2 pot steps at ticks 7 and 14 (elapsed(9) > 6)")
    }

    private fun GameMachine.snapshotDac(): List<Triple<Int, Int, Int>> =
        List(256) { display.dac.get(it) }

    @Test
    fun Q_NAVAL_07_introClickAndKeyExitAndWaterCycle() {
        // Part A: arrow key does NOT exit intro, water DAC cycles at now == 5, Space exits leaving DAC modified.
        val envKey = freshEnv() ?: return
        val mKey = envKey.m
        val dacBefore = mKey.snapshotDac()

        mKey.start { seaDuel(mKey, 0, 3) }
        assertEquals(0, mKey.ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(0, mKey.ds.u8(WATER_CYCLE_PHASE2))

        // Press and release Up arrow (ascii == 0) -> must NOT exit intro
        mKey.post(GameAction.Direction(8, pressed = true))
        mKey.tick() // now == 1
        mKey.post(GameAction.Direction(8, pressed = false))
        mKey.tick() // now == 2
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mKey.ds.u16(CLIP_RECT + 6), "arrow key must not exit intro")

        // Advance to now == 4: pennant cycles, water DAC has NOT cycled yet (4 <= 0 + 4)
        mKey.tick() // now == 3
        mKey.tick() // now == 4
        assertEquals(0, mKey.ds.u8(WATER_CYCLE_PHASE1), "water DAC must not cycle before now == 5")
        assertEquals(0, mKey.ds.u8(WATER_CYCLE_PHASE2))

        // Advance to now == 5: water DAC cycles (5 > 0 + 4)
        mKey.tick() // now == 5
        assertEquals(1, mKey.ds.u8(WATER_CYCLE_PHASE1), "DS:9816 == 1 at now == 5")
        assertEquals(1, mKey.ds.u8(WATER_CYCLE_PHASE2), "DS:9817 == 1 at now == 5")
        assertEquals(5L, mKey.ds.u32(WATER_CYCLE_LAST), "DS:9812 updated to 5")

        // Verify DAC entries match static DS:9778..97B9 shifted by phase 1
        val expectedDacAt5 = mKey.snapshotDac()
        assertNotEquals(dacBefore, expectedDacAt5, "water DAC modified at now == 5")
        val dacIdx0 = mKey.ds.u16(WATER_DAC_INDICES + 2 * 1) // (p1=1 + i=0) % 6 = 1
        val expectedTriple0 = Triple(
            mKey.ds.u16(WATER_DAC_RGB) and 0x3F,
            mKey.ds.u16(WATER_DAC_RGB + 2) and 0x3F,
            mKey.ds.u16(WATER_DAC_RGB + 4) and 0x3F,
        )
        assertEquals(expectedTriple0, mKey.display.dac.get(dacIdx0), "DAC entry matches static DS:9778 RGB")

        // Exit intro with Space (' ') -> enters combat, modified DAC remains intact (dead ov5:C18C never called)
        mKey.tapChar(' ')
        assertEquals(NavalRenderer.SEA_CLIP_Y2, mKey.ds.u16(CLIP_RECT + 6), "Space exited intro into combat")
        assertEquals(expectedDacAt5, mKey.snapshotDac(), "modified DAC intact after key exit (no C18C)")

        // Part B: mouse click exits intro leaving modified DAC intact
        val envClick = freshEnv() ?: return
        val mClick = envClick.m
        mClick.start { seaDuel(mClick, 0, 3) }
        repeat(5) { mClick.tick() }
        assertEquals(1, mClick.ds.u8(WATER_CYCLE_PHASE1))
        val dacAfterCycle = mClick.snapshotDac()

        mClick.post(GameAction.PointerButton(1, pressed = true))
        mClick.tick()
        mClick.post(GameAction.PointerButton(1, pressed = false))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, mClick.ds.u16(CLIP_RECT + 6), "mouse click exited intro into combat")
        assertEquals(dacAfterCycle, mClick.snapshotDac(), "modified DAC intact after click exit (no C18C)")
    }

    @Test
    fun Q_NAVAL_10_heldButtonDoesNotSkipIntroAndFreshClickDoes() {
        // Case A: mouse button held on entry with DS:00B2 == 1 (as after moveFleet's waitInput click).
        val envA = freshEnv() ?: return
        val mA = envA.m
        mA.post(GameAction.PointerButton(1, pressed = true))
        mA.tick()
        mA.mouse.poll()
        assertEquals(1, mA.mouse.buttons)
        assertEquals(1, mA.ds.u16(MouseDriver.BUTTONS))
        val mark0BeforeA = mA.ds.u32(0x46)

        mA.start { seaDuel(mA, 0, 3) }
        assertEquals(InputContext.SeaDuel, mA.context, "entered SeaDuel")
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "held attack click must not skip intro on entry")

        // Still held across multiple ticks -> stays in intro, mark0 not yet started.
        repeat(3) { mA.tick() }
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "still in intro while button remains held")
        assertEquals(mark0BeforeA, mA.ds.u32(0x46), "mark0 not stamped until button released and intro loop starts")

        // Release button: waitRelease polls DS:00B2 == 0 on release tick, exits on following tick and stamps mark0.
        mA.post(GameAction.PointerButton(1, pressed = false))
        mA.tick()
        mA.tick()
        val introStartTickA = mA.ticks
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "releasing held button enters intro without skipping")
        assertEquals(introStartTickA, mA.ds.u32(0x46), "mark0 stamped right as intro loop starts")

        // Extra idle ticks keep playing intro until a fresh click arrives.
        repeat(2) { mA.tick() }
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "intro stays active after release until fresh input")

        // Fresh click after release skips intro into combat.
        mA.post(GameAction.PointerButton(1, pressed = true))
        mA.tick()
        mA.post(GameAction.PointerButton(1, pressed = false))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "fresh click after release skips intro")

        // Case B: host button held on entry while DS:00B2 is stale 0 (must poll before waitRelease), then key skips.
        val envB = freshEnv() ?: return
        val mB = envB.m
        mB.post(GameAction.PointerButton(1, pressed = true))
        mB.tick()
        assertEquals(1, mB.mouse.buttons)
        assertEquals(0, mB.ds.u16(MouseDriver.BUTTONS), "precondition: DS:00B2 stale 0 while host button is down")

        mB.start { seaDuel(mB, 0, 3) }
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "held button with stale DS:00B2=0 must not skip intro")
        repeat(2) { mB.tick() }
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "still waiting for release")

        mB.post(GameAction.PointerButton(1, pressed = false))
        mB.tick()
        mB.tick()
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "still in intro after release")
        assertEquals(mB.ticks, mB.ds.u32(0x46), "mark0 stamped on intro loop entry")

        // Fresh ASCII key skips intro into combat.
        mB.tapChar(' ')
        assertEquals(NavalRenderer.SEA_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "ASCII key after release skips intro")
    }

    @Test
    fun Q_NAVAL_10_noButtonHeldAddsZeroTicks() {
        // Case A: clean entry with no button held adds 0 ticks; mark0 stamped at entryTick, pennant advances at +4.
        val envA = freshEnv() ?: return
        val mA = envA.m
        assertEquals(0, mA.mouse.buttons)
        assertEquals(0, mA.ds.u16(MouseDriver.BUTTONS))
        val entryTickA = mA.ticks

        mA.start { seaDuel(mA, 0, 3) }
        assertEquals(entryTickA, mA.ticks, "0 ticks added when no button held")
        assertEquals(entryTickA, mA.ds.u32(0x46), "mark0 stamped immediately at entry tick")
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mA.ds.u16(CLIP_RECT + 6), "in intro loop")

        repeat(3) { mA.tick() }
        assertEquals(entryTickA, mA.ds.u32(0x46), "pennant has not advanced yet at +3")
        mA.tick()
        assertEquals(entryTickA + 4L, mA.ds.u32(0x46), "pennant advanced at exact +4 (no extra waitRelease tick)")

        // Case B: stale DS:00B2 == 1 while host button is already released adds 0 ticks (poll clears stale state).
        val envB = freshEnv() ?: return
        val mB = envB.m
        mB.post(GameAction.PointerButton(1, pressed = true))
        mB.tick()
        mB.mouse.poll()
        mB.post(GameAction.PointerButton(1, pressed = false))
        mB.tick()
        assertEquals(0, mB.mouse.buttons)
        assertEquals(1, mB.ds.u16(MouseDriver.BUTTONS), "precondition: stale DS:00B2 == 1 while button is released")
        val entryTickB = mB.ticks

        mB.start { seaDuel(mB, 0, 3) }
        assertEquals(entryTickB, mB.ticks, "stale DS:00B2 cleared by poll; 0 ticks added")
        assertEquals(0, mB.ds.u16(MouseDriver.BUTTONS), "DS:00B2 refreshed to 0")
        assertEquals(entryTickB, mB.ds.u32(0x46), "mark0 stamped at entryTickB with 0 extra ticks")
        assertEquals(NavalRenderer.FULL_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "in intro loop")

        mB.tapChar(' ')
        assertEquals(NavalRenderer.SEA_CLIP_Y2, mB.ds.u16(CLIP_RECT + 6), "key exits immediately on entryTickB+1")
    }

    @Test
    fun songSequenceMatchesOv5() {
        // Sequence 1: stop (BD90) -> play(13) (C0FA) -> oar 2/3/4 play(14/15/16) -> no dup while coasting ->
        // oar 0 stop -> tides play(13) -> retreat/end -> stop (C34F)
        val env = freshEnv(
            playerShips = Triple(2, 0, 0),
            aiShips = Triple(2, 0, 0),
        ) ?: return
        val m = env.m
        val music = env.music

        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        assertEquals(listOf("stop", "play(13)"), music.events, "BD90 stop + C0FA play(13)")
        assertEquals(13, m.ds.u8(GameMachine.CURRENT_SONG_DS))

        // Exit intro -> combat starts at oar 1 (song 13 already playing -> no duplicate play(13)!)
        m.tapChar(' ')
        repeat(20) { m.tick() }
        assertEquals(listOf("stop", "play(13)"), music.events, "no duplicate play(13) while coasting at oar 1")

        // Increase oars 1 -> 2 -> 3 -> 4 (each emits play(14), play(15), play(16) once)
        m.post(GameAction.Direction(8, pressed = true))
        m.tickUntil(200, "reach oar 4") { m.ds.navalOar(1) == 4 }
        m.post(GameAction.Direction(8, pressed = false))
        // Coast at oar 4 for 30 ticks -> no duplicate play(16)
        repeat(30) { m.tick() }
        assertEquals(
            listOf("stop", "play(13)", "play(14)", "play(15)", "play(16)"),
            music.events,
            "oar 2/3/4 emit 14/15/16 with zero duplicates while coasting",
        )
        assertEquals(16, m.ds.u8(GameMachine.CURRENT_SONG_DS))

        // Decrease oars 4 -> 3 -> 2 -> 1 -> 0 (emits 15, 14, 13, then stop at oar 0)
        m.post(GameAction.Direction(4, pressed = true))
        m.tickUntil(400, "reach oar 0") { m.ds.navalOar(1) == 0 }
        m.post(GameAction.Direction(4, pressed = false))
        m.tick() // flush Direction release before testing retreat
        assertEquals(0xFF, m.ds.u8(GameMachine.CURRENT_SONG_DS), "DS:3EEE == 0xFF at oar 0")
        assertTrue(music.events.contains("play(15)"))
        assertTrue(music.events.contains("play(14)"))
        assertEquals("stop", music.events.last(), "oar 0 emitted stop")

        // Retreat ('r') -> same-pass applyOars(1) emits stop at oar 0, then B41C plays song 13 -> result box -> C34F stop
        val beforeRetreatCount = music.events.size
        m.tapChar('r')
        m.tickUntil(100, "result box after retreat") {
            m.ds.cstr(MESSAGE).contains("retreat", ignoreCase = true)
        }
        assertEquals(
            listOf("stop", "play(13)"),
            music.events.drop(beforeRetreatCount),
            "same-pass oar-0 stop followed by B41C play(13)",
        )
        m.tapChar(' ')
        m.tickUntil(50, "seaDuel finish") { outcome != null }
        assertEquals(4, outcome)
        assertEquals(
            listOf("stop", "play(13)", "stop"),
            music.events.drop(beforeRetreatCount),
            "C34F stops song exactly once on normal exit (no duplicate stop from finally)",
        )
        assertEquals(0xFF, m.ds.u8(GameMachine.CURRENT_SONG_DS))
    }

    @Test
    fun unmatchedHeldMouseButtonYieldsNextTick() {
        val env = freshEnv() ?: return
        val m = env.m

        m.start { seaDuel(m, 0, 3) }
        // Hold right mouse button (button 2 -> DS:00B2 == 2): must exit intro immediately (ov5:C11D)
        m.post(GameAction.PointerButton(2, pressed = true))
        m.tick()
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(CLIP_RECT + 6), "held right mouse button exited intro immediately")

        // Keep right mouse button held AND post unmatched keys ('x', 'R' uppercase) during combat for 15 ticks
        val startTicks = m.ticks
        for (i in 0 until 15) {
            if (i == 2) m.post(GameAction.Char('x'.code))
            if (i == 5) m.post(GameAction.Char('R'.code)) // uppercase 'R' must NOT retreat (Q-NAVAL-08)
            if (i == 10) m.post(GameAction.Char('z'.code))
            m.tick()
            assertEquals(startTicks + i + 1, m.ticks, "tick $i yielded cleanly without spin")
        }
        assertEquals(InputContext.SeaDuel, m.context, "still in SeaDuel combat (unmatched 'R'/'x' ignored)")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(CLIP_RECT + 6))
        m.post(GameAction.PointerButton(2, pressed = false))
    }

    @Test
    fun refusedAtFlagshipMenuReturns0() {
        val dataDir = TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val bootAssets = GameAssets.boot(ready)
        val strategicAssets = GameAssets.strategic(ready)

        val refusedDirs = listOf(
            "slice45/refused",
            "slice45/refused-interrupted",
            "slice48/top",
            "slice48/low",
            "slice49/keys",
        )
        for (rel in refusedDirs) {
            val dir = File(reDir, "captures/$rel/t037-duel1")
            assertTrue(dir.isDirectory, "Missing refused capture: $dir")
            val argsJson = File(dir, "args.json").readText()
            val player = Regex("\"player_fleet\"\\s*:\\s*(-?\\d+)").find(argsJson)!!.groupValues[1].toInt()
            val ai = Regex("\"ai_fleet\"\\s*:\\s*(-?\\d+)").find(argsJson)!!.groupValues[1].toInt()

            val entryBytes = File(dir, "entry.bin").readBytes()
            val ds = DsImage(entryBytes.copyOf())
            val origCursorDepth = ds.u8(SoftwareCursor.DEPTH)
            val origCursorVisible = ds.u16(SoftwareCursor.VISIBLE) != 0
            val origC37A = ds.navalKind(0)
            val origLossRem = (0..2).map { ds.navalLossRem(it) }
            val origPlayerShips = (0..2).map { GameState(ds).ships(player, it) }
            val origAiShips = (0..2).map { GameState(ds).ships(ai, it) }
            val origBattles = ds.u16(CAREER_FLEET_BATTLES)

            // Match BattleEndToEndTest cursor setup so pop/show uses a valid sprite
            val curHandle = ds.u16(SoftwareCursor.HANDLE)
            val music = RecordingMusicSink()
            val m = GameMachine(ds, bootAssets, music, strategicAssets)
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], curHandle)
            m.context = InputContext.StrategicMap

            var outcome: Int? = null
            m.start { outcome = seaDuel(m, player, ai) }
            m.tick()
            assertEquals(InputContext.SeaDuel, m.context, "$rel: in SeaDuel at flagship menu")
            m.post(GameAction.Cancel) // Esc
            m.tickUntil(50, "$rel: Esc returns from flagship menu") { outcome != null }

            assertEquals(0, outcome, "$rel: refused must return 0")
            assertEquals(NONE, ds.navalKind(1), "$rel: DS:C37B must be 0xFF (ov5:BDA0)")
            assertEquals(origC37A, ds.navalKind(0), "$rel: DS:C37A untouched")
            assertEquals(origLossRem, (0..2).map { ds.navalLossRem(it) }, "$rel: DS:C3BE..C3C3 untouched")
            assertEquals(origPlayerShips, (0..2).map { GameState(ds).ships(player, it) }, "$rel: player ships untouched")
            assertEquals(origAiShips, (0..2).map { GameState(ds).ships(ai, it) }, "$rel: ai ships untouched")
            assertEquals(origBattles, ds.u16(CAREER_FLEET_BATTLES), "$rel: C0FC untouched")
            assertEquals(listOf("stop"), music.events, "$rel: map song stopped at BD90")
            assertEquals(0xFF, ds.u8(GameMachine.CURRENT_SONG_DS), "$rel: DS:3EEE == 0xFF")
            assertEquals(origCursorDepth, ds.u8(SoftwareCursor.DEPTH), "$rel: cursor depth restored")
            assertEquals(origCursorVisible, m.cursor.visible, "$rel: cursor visibility restored")
            assertEquals(InputContext.StrategicMap, m.context, "$rel: context restored")
        }
    }

    @Test
    fun liveEnding_retreatKey() {
        val env = freshEnv(playerShips = Triple(3, 0, 0), aiShips = Triple(3, 0, 0)) ?: return
        val m = env.m
        var outcome: Int? = null
        m.start { outcome = with(GameHooks()) { seaDuel(m, 0, 3) } }
        m.tapChar(' ')
        repeat(5) { m.tick() }
        m.tapChar('r')
        val retreatFragment = m.ds.cstr(NAVAL_RESULT_FLEET_RETREAT)
        m.tickUntil(100, "retreat result box") { m.ds.cstr(MESSAGE).contains(retreatFragment) }
        m.tapChar(' ')
        m.tickUntil(50, "retreat finish") { outcome != null }

        assertEquals(4, outcome, "retreat returns 4")
        assertEquals(3, GameState(m.ds).ships(0, 0), "Rome flagship returned")
        assertEquals(3, GameState(m.ds).ships(3, 0), "Enemy flagship returned")
        assertEquals(1, m.ds.u16(CAREER_FLEET_BATTLES))
        assertEquals(0, m.ds.u16(CAREER_FLEET_WON))
        assertEquals(0L, m.ds.u32(CAREER_SHIPS_LOST))
        assertEquals(0L, m.ds.u32(CAREER_SHIPS_SUNK))
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
    }

    @Test
    fun liveEnding_tidesYesThenNo() {
        // Fast Roman Trireme (max speed 6) vs slow Enemy Galleon (max speed 4): sailing East pulls screen to tides cleanly.
        val env = freshEnv(playerShips = Triple(5, 0, 0), aiShips = Triple(0, 0, 5)) ?: return
        val m = env.m
        val pilot = Pilot(m)
        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        m.tapChar(' ')

        // Sail East (heading 4) at ramming speed (oar 4) to pull screen right until tides prompt #1
        var ticks = 0
        while (!m.cursor.visible) {
            assertTrue(
                ticks++ < 3000,
                "failed to reach first tides prompt: rome=(${m.ds.navalShipX(1)},${m.ds.navalShipY(1)},h=${m.ds.navalHeading(1)},o=${m.ds.navalOar(1)}) enemy=(${m.ds.navalShipX(0)},${m.ds.navalShipY(0)},h=${m.ds.navalHeading(0)})",
            )
            pilot.update(targetHeading = 4, targetOar = 4)
            m.tick()
        }
        pilot.releaseAll()
        assertEquals(13, m.ds.u8(GameMachine.CURRENT_SONG_DS), "tides prompt plays song 13")
        assertTrue(m.ds.cstr(NAVAL_TIDES_PROMPT).isNotEmpty())
        // Answer Yes ('y') -> round resets
        m.tapChar('y')
        m.tickUntil(50, "tides Yes resumes combat") { !m.cursor.visible }
        assertEquals(280, m.ds.navalShipX(1), "Rome X reset to 280 after Tides Yes")
        assertEquals(160, m.ds.navalShipY(1), "Rome Y reset to 160 after Tides Yes")
        assertEquals(40, m.ds.navalShipX(0), "Enemy X reset to 40 after Tides Yes")
        assertEquals(40, m.ds.navalShipY(0), "Enemy Y reset to 40 after Tides Yes")
        assertEquals(12, m.ds.navalHeading(1), "Rome heading reset to 12")
        assertEquals(4, m.ds.navalHeading(0), "Enemy heading reset to 4")

        // Sail East again until tides prompt #2
        ticks = 0
        while (!m.cursor.visible) {
            assertTrue(
                ticks++ < 3000,
                "failed to reach second tides prompt: rome=(${m.ds.navalShipX(1)},${m.ds.navalShipY(1)},h=${m.ds.navalHeading(1)},o=${m.ds.navalOar(1)}) enemy=(${m.ds.navalShipX(0)},${m.ds.navalShipY(0)},h=${m.ds.navalHeading(0)}) hull=(${m.ds.navalHull(1)},${m.ds.navalHull(0)}) msg='${m.ds.cstr(MESSAGE)}'",
            )
            pilot.update(targetHeading = 4, targetOar = 4)
            m.tick()
        }
        pilot.releaseAll()
        // Answer No ('n') -> duel ends without post-duel fleet rolls
        m.tapChar('n')
        val retreatFragment = m.ds.cstr(NAVAL_RESULT_FLEET_RETREAT)
        m.tickUntil(100, "tides No result box") { m.ds.cstr(MESSAGE).contains(retreatFragment) }
        m.tapChar(' ')
        m.tickUntil(50, "tides No finish") { outcome != null }

        assertEquals(4, outcome, "tides No returns 4")
        val gs = GameState(m.ds)
        assertEquals(5L, gs.ships(0, 0).toLong() + m.ds.u32(CAREER_SHIPS_LOST), "Rome ships conserved (flagship returned)")
        assertEquals(5L, gs.ships(3, 2).toLong() + m.ds.u32(CAREER_SHIPS_SUNK), "Enemy ships conserved (flagship returned)")
        // Oar 4 played song 16, then tides prompt played song 13 (B3BA), and exit stopped song (C34F)
        assertTrue(env.music.events.contains("play(16)"), "oar 4 played song 16 before tides")
        val idx16 = env.music.events.indexOf("play(16)")
        assertTrue(
            env.music.events.drop(idx16 + 1).contains("play(13)"),
            "tides prompt played song 13 after oar-4 song 16 (events=${env.music.events})",
        )
        assertEquals("stop", env.music.events.last(), "C34F stopped song on exit")
    }

    @Test
    fun tidesYesRunsPass0AtElapsedZero() {
        val env = freshEnv(playerShips = Triple(5, 0, 0), aiShips = Triple(0, 0, 5)) ?: return
        val m = env.m
        val navalAssets = NavalAssets.load(m.strategic)
        val pilot = Pilot(m)
        m.start { seaDuel(m, 0, 3) }
        m.tapChar(' ')

        // Sail East at ramming speed until the Tides prompt appears
        var ticks = 0
        while (!m.cursor.visible) {
            assertTrue(ticks++ < 3000, "failed to reach Tides prompt")
            pilot.update(targetHeading = 4, targetOar = 4)
            m.tick()
        }
        pilot.releaseAll()
        m.tickUntil(20, "flush Direction releases at Tides prompt") { m.inputIdle && m.ds.u8(HELD) == 0 }
        assertTrue(m.cursor.visible, "still waiting at Tides prompt")

        val tickBeforeYes = m.ticks
        val rngBeforeYes = m.rng.state()
        val distBeforeYes = m.ds.u16(NAVAL_DIST)
        val dsBeforeYes = DsImage(m.ds.bytes.copyOf())

        fun makeOracle(ds: DsImage): Pair<NavalSim, PcTimer> {
            val t = PcTimer(ds)
            val s = NavalSim(
                ds = ds,
                rng = Rng(ds),
                timer = t,
                collide = navalAssets.collide,
                hullBounds = navalAssets.hullBounds,
                arrowBounds = navalAssets.arrowBounds,
                player = 0,
                ai = 3,
                oarBounds = navalAssets.oarBounds,
            )
            return s to t
        }

        // Exact DOS oracle (ov5:B405..B40B -> B248): Pass 0 runs on T_yes at elapsed == 0
        val exactDs = DsImage(dsBeforeYes.bytes.copyOf())
        val (exactSim, exactTimer) = makeOracle(exactDs)
        // Wrong extra-tick oracle: skips Pass 0 on T_yes and starts Pass 0 at T_yes + 1 (elapsed == 1)
        val extraTickDs = DsImage(dsBeforeYes.bytes.copyOf())
        val (extraTickSim, extraTickTimer) = makeOracle(extraTickDs)

        // Answer 'y' on tick T_yes = tickBeforeYes + 1
        m.post(GameAction.Char('y'.code))
        m.tick()
        val tYes = tickBeforeYes + 1
        assertEquals(tYes, m.ticks, "exact T_yes tick")
        assertFalse(m.cursor.visible, "Tides prompt closed on T_yes")

        exactTimer.tick()
        exactSim.applyTidesChoice(reengage = true, edgeBits = 4)
        exactSim.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)

        extraTickTimer.tick()
        extraTickSim.applyTidesChoice(reengage = true, edgeBits = 4)
        // Intentionally NO stepPass on T_yes for extraTickSim!

        // All 16 timer slots stamped with T_yes by markAll() (BEB3), and Pass 0 ran at elapsed == 0 without redrawing.
        for (slot in 0 until 16) {
            assertEquals(tYes, m.ds.u32(0x46 + 4 * slot), "timer slot $slot marked at T_yes")
        }
        assertNotEquals(rngBeforeYes, m.rng.state(), "Pass 0 ran on T_yes and advanced RNG")
        assertEquals(Rng(exactDs).state(), m.rng.state(), "T_yes RNG matches Pass 0 at elapsed 0")
        assertNotEquals(Rng(extraTickDs).state(), m.rng.state(), "T_yes RNG differs from extra-nextTick skip")
        assertNotEquals(distBeforeYes, m.ds.u16(NAVAL_DIST), "Pass 0 recomputed NAVAL_DIST on T_yes")
        assertEquals(exactDs.u16(NAVAL_DIST), m.ds.u16(NAVAL_DIST), "NAVAL_DIST matches Pass 0 on T_yes")
        for (addr in 0xC36E..0xC40F) {
            assertEquals(exactDs.u8(addr), m.ds.u8(addr), "Duel DS:${addr.toString(16).uppercase()} mismatch on T_yes")
        }

        // Advance 6 more ticks (T_yes+1 .. T_yes+6): Pass 0..2 run before first redraw at T_yes+3 (Pass 3), second redraw at T_yes+6 (Pass 6).
        var lastMark0 = m.ds.u32(0x46)
        var passesBeforeFirstRedraw = 1 // Pass 0 already ran on T_yes
        val redrawOffsets = mutableListOf<Int>()
        for (step in 1..6) {
            m.tick()
            exactTimer.tick()
            exactSim.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)
            extraTickTimer.tick()
            extraTickSim.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)

            val curMark0 = m.ds.u32(0x46)
            if (curMark0 != lastMark0) {
                redrawOffsets += step
                lastMark0 = curMark0
            } else if (redrawOffsets.isEmpty()) {
                passesBeforeFirstRedraw++
            }

            assertEquals(Rng(exactDs).state(), m.rng.state(), "RNG matches 1-pass/tick from elapsed 0 at T_yes+$step")
            assertNotEquals(Rng(extraTickDs).state(), m.rng.state(), "RNG diverges from extra-tick bug at T_yes+$step")
            for (addr in 0xC36E..0xC40F) {
                assertEquals(
                    exactDs.u8(addr),
                    m.ds.u8(addr),
                    "Duel DS:${addr.toString(16).uppercase()} mismatch at T_yes+$step",
                )
            }
            for (addr in 0x0042..0x0085) {
                assertEquals(
                    exactDs.u8(addr),
                    m.ds.u8(addr),
                    "Timer DS:${addr.toString(16).uppercase()} mismatch at T_yes+$step",
                )
            }
        }

        assertEquals(tYes + 6, m.ticks, "6 ticks elapsed after T_yes")
        assertEquals(listOf(3, 6), redrawOffsets, "redraws at T_yes+3 (Pass 3) and T_yes+6 (Pass 6)")
        assertEquals(3, passesBeforeFirstRedraw, "3 passes (Pass 0, 1, 2) ran before first redraw at T_yes+3")
        assertEquals(tYes + 6, m.ds.u32(0x46), "mark0 updated to T_yes+6")
    }

    @Test
    fun liveEnding_boarding() {
        val env = freshEnv(
            playerShips = Triple(0, 0, 2),
            aiShips = Triple(0, 0, 1),
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
        ) ?: return
        val m = env.m
        val pilot = Pilot(m)
        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        m.tapChar(' ')

        var sawBoardingSong = false
        var sawBoardingBox = false
        var sawSinkingShark = false
        var initialSharkX: Int? = null
        var ticks = 0
        while (outcome == null) {
            assertTrue(ticks++ < 8000, "boarding duel timed out (msg='${m.ds.cstr(MESSAGE)}')")
            val msg = m.ds.cstr(MESSAGE)
            if (!sawBoardingBox && msg.contains("board", ignoreCase = true)) {
                sawBoardingBox = true
                pilot.releaseAll()
                m.post(GameAction.Char(' '.code))
            } else if (sawBoardingBox && (msg.contains("flag ship", ignoreCase = true) || msg.contains("fleet", ignoreCase = true))) {
                m.post(GameAction.Char(' '.code))
            } else if (!sawBoardingBox) {
                if (m.ds.u8(GameMachine.CURRENT_SONG_DS) == 16 && m.ds.navalOar(1) <= 2) {
                    sawBoardingSong = true
                    pilot.releaseAll()
                } else {
                    pilot.update(targetHeading = m.ds.u8(NAVAL_BEAR), targetOar = 2)
                    if (m.ds.u16(NAVAL_DIST) < 60) {
                        m.post(GameAction.Confirm)
                    }
                }
            }
            if (sawBoardingBox) {
                val sx = m.ds.s16(SHARK_X) + m.ds.s16(SHARK_X + 2)
                if (sx != 0) {
                    if (initialSharkX == null) initialSharkX = sx
                    else if (sx != initialSharkX) sawSinkingShark = true
                }
            }
            m.tick()
        }
        pilot.releaseAll()

        assertTrue(sawBoardingSong, "boarding phase played song 16")
        assertTrue(sawBoardingBox, "boarding result message box was shown")
        assertTrue(sawSinkingShark, "post-boarding sinking & sharks ran")
        assertTrue(outcome in setOf(1, 2, 3), "boarding produced fleet-emptied outcome (got $outcome)")
        // Verify song sequence: boarding played 16 (B388), post-combat B41C played 13, exit C34F stopped
        val boardSongIdx = env.music.events.indexOf("play(16)")
        assertTrue(boardSongIdx >= 0, "boarding emitted play(16)")
        assertEquals(
            listOf("play(13)", "stop"),
            env.music.events.drop(boardSongIdx + 1),
            "after boarding play(16), B41C plays 13 and C34F stops",
        )
        val gs = GameState(m.ds)
        if (outcome == 2) {
            assertEquals(NONE, gs.fleetStatus(3), "enemy fleet destroyed")
            assertEquals(1, m.ds.u16(CAREER_FLEET_WON))
            assertTrue(m.ds.u32(CAREER_SHIPS_SUNK) >= 1L)
        } else if (outcome == 1) {
            assertEquals(NONE, gs.fleetStatus(0), "Roman fleet destroyed")
        }
    }

    @Test
    fun liveEnding_ramSinkingWithWreckTurnAndSharks() {
        // Hold oar 1 then oar 0 with Roman Trireme (hull 30) vs Enemy Quinquereme (oar 1..2 -> period 17 -> moves every 18 ticks = 0 mod 3 redraw tick!):
        // enemy fire-pot weakens Rome and enemy ram on a redraw tick sinks Rome to hull 0 without boarding -> wreck turn -> sinking & sharks.
        val env = freshEnv(
            playerShips = Triple(1, 0, 0), // Single Roman Trireme (hull 30)
            aiShips = Triple(0, 2, 0), // Enemy Quinquereme (moves on 0 mod 3 redraw ticks at oar 1..2!)
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
            configure = { m -> m.ds.w8(0x0491, 3) }, // sea difficulty 3
        ) ?: return
        val m = env.m
        val pilot = Pilot(m)
        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        m.tapChar(' ')

        var sawBoardingBox = false
        var sawWreckTurnStep = false
        var sawSharkAdvance = false
        var romeHeadingAtZeroHull: Int? = null
        var tickAtZeroHull: Long? = null
        var tickAtResultBox: Long? = null
        var sharkInitX: Int? = null
        var prevHull1 = 30
        var ramDrop = 0
        var ticks = 0
        while (outcome == null) {
            assertTrue(
                ticks++ < 8000,
                "ram-sinking duel timed out (hull=${m.ds.navalHull(1)}/${m.ds.navalHull(0)} msg='${m.ds.cstr(MESSAGE)}')",
            )
            val msg = m.ds.cstr(MESSAGE)
            if (msg.contains("board", ignoreCase = true)) {
                sawBoardingBox = true
                m.post(GameAction.Char(' '.code))
            } else if (msg.contains("flag ship", ignoreCase = true) || msg.contains("fleet", ignoreCase = true)) {
                if (tickAtResultBox == null) tickAtResultBox = m.ticks
                pilot.releaseAll()
                m.post(GameAction.Char(' '.code))
            } else if (m.ds.navalHull(1) == 0) {
                pilot.releaseAll()
                if (romeHeadingAtZeroHull == null) {
                    romeHeadingAtZeroHull = m.ds.navalHeading(1)
                    tickAtZeroHull = m.ticks
                    ramDrop = prevHull1
                } else if (m.ds.navalHeading(1) != romeHeadingAtZeroHull) {
                    sawWreckTurnStep = true
                }
                val sx = m.ds.s16(SHARK_X)
                if (sx != 0) {
                    if (sharkInitX == null) sharkInitX = sx
                    else if (sx > sharkInitX) sawSharkAdvance = true
                }
            } else {
                prevHull1 = m.ds.navalHull(1)
                // Approach slowly toward enemy so enemy fires a pot (weakening hull <= 20), then stop at oar 0
                // so enemy Galleon (oar 3, period 17 -> moves every 18 ticks = redraw tick!) rams Rome to hull 0.
                val wantOar = if (m.ds.navalHull(1) > 20 && m.ds.u16(NAVAL_DIST) > 70) 1 else 0
                pilot.update(targetHeading = m.ds.u8(NAVAL_BEAR), targetOar = wantOar)
            }
            m.tick()
        }
        pilot.releaseAll()

        assertFalse(sawBoardingBox, "ram sinking must skip boarding (ticks=$ticks, outcome=$outcome)")
        assertTrue(ramDrop >= 10, "sunk by ram (single-tick hull drop from $ramDrop to 0)")
        assertTrue(sawWreckTurnStep, "wreck turn rotated sunk ship toward heading 4 (start=$romeHeadingAtZeroHull)")
        assertEquals(4, m.ds.navalHeading(1), "wreck turned to heading 4")
        assertTrue(sawSharkAdvance, "sinking sharks advanced SHARK_X")
        val postZeroTicks = requireNotNull(tickAtResultBox) - requireNotNull(tickAtZeroHull)
        // At least 23 sinking frames (Trireme 22 + 1 final) * 14 ticks = 322 ticks plus wreck-turn 14-tick frames
        assertTrue(
            postZeroTicks >= 23L * 14L + 14L,
            "wreck turn + 23 sinking frames must wait 14 ticks each (incl. final frame), got $postZeroTicks ticks",
        )
        assertEquals(1, outcome, "Rome single-ship fleet sunk -> outcome 1")
        assertEquals(NONE, GameState(m.ds).fleetStatus(0), "Roman fleet marked NONE")
        assertEquals(0, m.ds.u16(CAREER_FLEET_WON))
        assertTrue(m.ds.u32(CAREER_SHIPS_LOST) >= 1L)
    }

    @Test
    fun liveEnding_enemyFlight() {
        // Lure slow Enemy Quinquereme South toward Rome, then zoom North (speed 6) to top edge and turn South-East (inward -> bit 0)
        // while enemy continues South into bottom edge (outward -> bit 8), triggering edge == 8 enemy flight without boarding.
        val envFlight = freshEnv(
            playerShips = Triple(2, 0, 0), // Roman Trireme (k=0, fast)
            aiShips = Triple(0, 2, 0), // Enemy Quinquereme (k=1, slower turn)
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
        ) ?: return
        val mf = envFlight.m
        val pilot = Pilot(mf)
        var outcome: Int? = null
        mf.start { outcome = seaDuel(mf, 0, 3) }
        mf.tapChar(' ')

        val fledFragment = mf.ds.cstr(NAVAL_RESULT_FLAG_ENEMY_FLED)
        var sawFlightBox = false
        var sawTides = false
        var phase = 0 // 0: lure enemy South, 1: dash North to top edge, 2: hold top edge facing South-East (inward)
        var ticks = 0
        while (outcome == null) {
            assertTrue(
                ticks++ < 8000,
                "enemy-flight duel timed out (phase=$phase): rome=(${mf.ds.navalShipX(1)},${mf.ds.navalShipY(1)},h=${mf.ds.navalHeading(1)},o=${mf.ds.navalOar(1)}) enemy=(${mf.ds.navalShipX(0)},${mf.ds.navalShipY(0)},h=${mf.ds.navalHeading(0)},o=${mf.ds.navalOar(0)}) msg='${mf.ds.cstr(MESSAGE)}'",
            )
            if (mf.cursor.visible && mf.ds.cstr(MESSAGE).isEmpty()) {
                sawTides = true
                mf.post(GameAction.Char('n'.code))
            } else if (mf.ds.cstr(MESSAGE).contains(fledFragment)) {
                sawFlightBox = true
                pilot.releaseAll()
                mf.post(GameAction.Char(' '.code))
            } else {
                val ry = mf.ds.navalShipY(1)
                val ey = mf.ds.navalShipY(0)
                val eh = mf.ds.navalHeading(0)
                if (phase == 0 && ey >= 95 && eh in 5..10) {
                    phase = 1
                } else if (phase == 1 && ry <= 55) {
                    phase = 2
                }
                when (phase) {
                    0 -> pilot.update(targetHeading = 8, targetOar = 1) // hover South at x~280 to lure enemy South-East
                    1 -> pilot.update(targetHeading = 0, targetOar = 4) // dash straight North at max speed (clear East of enemy)
                    else -> pilot.update(targetHeading = 6, targetOar = 1) // face South-East (inward on top edge -> bit 0)
                }
            }
            mf.tick()
        }
        pilot.releaseAll()

        assertFalse(sawTides, "enemy flight must not show tides prompt")
        assertTrue(sawFlightBox, "enemy flight message shown")
        assertEquals(0, mf.ds.navalHull(0), "applyEnemyFlight zeroed enemy hull")
        assertTrue(outcome in setOf(1, 2, 3), "post-duel fleet rolls emptied a fleet (got $outcome)")
    }

    @Test
    fun liveLoopMatchesHeadlessOver300Passes() {
        val env = freshEnv(
            playerShips = Triple(50, 0, 0),
            aiShips = Triple(50, 0, 0),
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
        ) ?: return
        val m = env.m
        val navalAssets = NavalAssets.load(m.strategic)

        m.start { seaDuel(m, 0, 3) }
        // Skip intro on tick 1 -> enters combat and runs pass 0 at tick 1.
        m.tapChar(' ')
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(CLIP_RECT + 6))

        // Clone exact DS after pass 0 for headless comparison.
        val headlessDs = DsImage(m.ds.bytes.copyOf())
        val headlessTimer = PcTimer(headlessDs)
        val headlessSongs = mutableListOf<String>()
        val headlessSim = NavalSim(
            ds = headlessDs,
            rng = Rng(headlessDs),
            timer = headlessTimer,
            collide = navalAssets.collide,
            hullBounds = navalAssets.hullBounds,
            arrowBounds = navalAssets.arrowBounds,
            player = 0,
            ai = 3,
            onPlaySong = { headlessSongs += "play($it)" },
            onStopSong = { headlessSongs += "stop" },
            oarBounds = navalAssets.oarBounds,
        )
        env.music.events.clear()

        var edge = 0
        var executedPasses = 0
        var lastMark8 = m.ds.u32(0x46 + 4 * 8)
        var fleetRollCount = 0
        var fleetBytesMutated = false
        val initialFleetBytes = m.ds.bytes.copyOfRange(GameState.FLEETS, GameState.FLEETS + 7 * 12)
        var sawOarUp = false
        var sawTurnLeft = false
        var sawTurnRight = false
        var sawPotLaunch = false
        var sawOarDown = false
        var sawGrappleReq = false
        val initialRollT = m.ds.u16(NAVAL_ROLLT)
        var headingBeforeLeft = m.ds.navalHeading(1)
        var headingBeforeRight = m.ds.navalHeading(1)
        var oarBeforeDown = m.ds.navalOar(1)

        // Scripted inputs over 300 passes: turns, oar changes, fire-pot, grapple (safe distance)
        for (p in 1..300) {
            var keyForPass = 0
            when (p) {
                10 -> m.post(GameAction.Direction(8, pressed = true)) // oar up
                25 -> m.post(GameAction.Direction(8, pressed = false))
                40 -> {
                    headingBeforeLeft = m.ds.navalHeading(1)
                    m.post(GameAction.Direction(2, pressed = true)) // turn left
                }
                70 -> m.post(GameAction.Direction(2, pressed = false))
                100 -> {
                    headingBeforeRight = m.ds.navalHeading(1)
                    m.post(GameAction.Direction(1, pressed = true)) // turn right
                }
                130 -> m.post(GameAction.Direction(1, pressed = false))
                150 -> {
                    m.post(GameAction.Char(' '.code)) // fire pot
                    keyForPass = 0x20
                }
                180 -> {
                    oarBeforeDown = m.ds.navalOar(1)
                    m.post(GameAction.Direction(4, pressed = true)) // oar down
                }
                210 -> m.post(GameAction.Direction(4, pressed = false))
                240 -> {
                    m.post(GameAction.Confirm) // grapple attempt
                    keyForPass = 0x0D
                }
            }
            // Derive expected DS:00A2 held bitmask independently from the input script (never read back from live DS!)
            val expectedHeld = when (p) {
                in 10..24 -> 8
                in 40..69 -> 2
                in 100..129 -> 1
                in 180..209 -> 4
                else -> 0
            }

            m.tick()
            assertEquals(expectedHeld, m.ds.u8(HELD), "DS:00A2 held mask mismatch at pass $p")

            if (p in 10..179 && m.ds.navalOar(1) > 1) sawOarUp = true
            if (p in 40..99 && m.ds.navalHeading(1) != headingBeforeLeft) sawTurnLeft = true
            if (p in 100..179 && m.ds.navalHeading(1) != headingBeforeRight) sawTurnRight = true
            if (p >= 150 && m.ds.navalPot(1) != 0) sawPotLaunch = true
            if (p >= 180 && m.ds.navalOar(1) < oarBeforeDown) sawOarDown = true
            if (p == 240 && m.ds.navalGrappleReq(1) != 0) sawGrappleReq = true

            val curMark8 = m.ds.u32(0x46 + 4 * 8)
            if (curMark8 != lastMark8) {
                fleetRollCount++
                lastMark8 = curMark8
                val curFleetBytes = m.ds.bytes.copyOfRange(GameState.FLEETS, GameState.FLEETS + 7 * 12)
                if (!curFleetBytes.contentEquals(initialFleetBytes)) {
                    fleetBytesMutated = true
                }
            }

            headlessTimer.tick()
            val res = headlessSim.stepPass(held = expectedHeld, key = keyForPass, edge = edge, runRedraw = true)
            val decision = headlessSim.classifyPassEnd(res.keyResult, res.edge, res.boardBits)
            executedPasses++

            // Compare duel state, RNG, timers, fleets, career, and song byte on every pass!
            assertEquals(Rng(headlessDs).state(), m.rng.state(), "RNG mismatch at pass $p")
            assertEquals(
                headlessDs.u8(GameMachine.CURRENT_SONG_DS),
                m.ds.u8(GameMachine.CURRENT_SONG_DS),
                "DS:3EEE mismatch at pass $p",
            )
            for (addr in 0xC36E..0xC40F) {
                assertEquals(
                    headlessDs.u8(addr),
                    m.ds.u8(addr),
                    "Duel DS:${addr.toString(16).uppercase()} mismatch at pass $p",
                )
            }
            for (addr in 0x0042..0x0085) {
                assertEquals(
                    headlessDs.u8(addr),
                    m.ds.u8(addr),
                    "Timer DS:${addr.toString(16).uppercase()} mismatch at pass $p",
                )
            }
            for (addr in GameState.FLEETS until (GameState.FLEETS + 7 * 12)) {
                assertEquals(
                    headlessDs.u8(addr),
                    m.ds.u8(addr),
                    "Fleet DS:${addr.toString(16).uppercase()} mismatch at pass $p",
                )
            }
            for (addr in CAREER_SHIPS_SUNK until (CAREER_SHIPS_LOST + 4)) {
                assertEquals(
                    headlessDs.u8(addr),
                    m.ds.u8(addr),
                    "Career ship counter DS:${addr.toString(16).uppercase()} mismatch at pass $p",
                )
            }
            for (addr in CAREER_FLEET_BATTLES until (CAREER_FLEET_WON + 2)) {
                assertEquals(
                    headlessDs.u8(addr),
                    m.ds.u8(addr),
                    "Career fleet counter DS:${addr.toString(16).uppercase()} mismatch at pass $p",
                )
            }

            if (decision !is PassDecision.Continue) break
            edge = decision.edge
        }

        assertTrue(executedPasses >= 250, "expected >= 250 continuous passes, got $executedPasses")
        assertTrue(sawOarUp, "scripted Up arrow increased Roman oars")
        assertTrue(sawTurnLeft, "scripted Left arrow turned Roman ship port")
        assertTrue(sawTurnRight, "scripted Right arrow turned Roman ship starboard")
        assertTrue(sawPotLaunch, "scripted Space launched fire pot")
        assertTrue(sawOarDown, "scripted Down arrow decreased Roman oars")
        assertTrue(sawGrappleReq, "scripted Confirm queued grapple attempt")
        assertTrue(
            fleetRollCount >= 1,
            "at least one in-combat fleetRoll must execute inside the 300-pass window (initRollT=$initialRollT)",
        )
        assertTrue(
            fleetBytesMutated,
            "in-combat fleetRoll must mutate fleet table bytes inside the 300-pass window",
        )
        assertTrue(
            m.ds.u32(CAREER_SHIPS_SUNK) + m.ds.u32(CAREER_SHIPS_LOST) > 0L,
            "in-combat fleetRoll must mutate career ship counters inside the 300-pass window",
        )
        assertEquals(headlessSongs, env.music.events, "song callbacks match headless over $executedPasses passes")
    }

    private fun assertDuelCleanupRestored(
        m: GameMachine,
        music: RecordingMusicSink,
        entryDepth: Int,
        label: String,
    ) {
        assertEquals("stop", music.events.lastOrNull(), "$label: MusicSink stopped")
        assertEquals(0xFF, m.ds.u8(GameMachine.CURRENT_SONG_DS), "$label: DS:3EEE reset to 0xFF")
        assertEquals(entryDepth, m.ds.u8(SoftwareCursor.DEPTH), "$label: cursor depth restored")
        assertTrue(m.cursor.visible, "$label: cursor visibility restored")
        assertEquals(InputContext.StrategicMap, m.context, "$label: context restored")
        assertContentEquals(
            m.ds.fontTemplateBytes(FontLoader.FONT0_DESCRIPTOR_DS),
            m.ds.fontDescriptorBytes(),
            "$label: Font 0 restored",
        )
        assertEquals(NavalRenderer.FULL_CLIP_Y2, m.ds.u16(CLIP_RECT + 6), "$label: CLIP_RECT restored to 0xC7")
        assertEquals(NavalRenderer.FULL_CLIP_Y2, m.ds.u16(BACK_CLIP_Y2), "$label: BACK_CLIP_Y2 restored to 0xC7")
        assertEquals(NavalRenderer.FULL_CLIP_Y2, m.ds.u16(SCREEN_CLIP + 6), "$label: SCREEN_CLIP restored to 0xC7")
        assertTrue(m.display.target === m.display.screen, "$label: target restored to screen")
    }

    @Test
    fun cancellationMidDuelRestoresCursorContextFontAndClip() {
        var triggerCancel = false
        val env = freshEnv(
            onPlayCallback = { song ->
                if (triggerCancel && song == 14) {
                    throw CancellationException("simulated mid-duel cancellation")
                }
            },
        ) ?: return
        val m = env.m
        val entryDepth = m.ds.u8(SoftwareCursor.DEPTH)
        assertTrue(m.cursor.visible)
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(NavalRenderer.FULL_CLIP_Y2, m.ds.u16(CLIP_RECT + 6))
        assertContentEquals(m.ds.fontTemplateBytes(FontLoader.FONT0_DESCRIPTOR_DS), m.ds.fontDescriptorBytes())

        m.start { seaDuel(m, 0, 3) }
        m.tapChar(' ')
        repeat(5) { m.tick() }

        // First confirm we are truly mid-duel with mutated cursor, context, font, clip, and back target!
        assertEquals(InputContext.SeaDuel, m.context, "mid-duel context is SeaDuel")
        assertFalse(m.cursor.visible, "mid-duel cursor is hidden")
        assertEquals(entryDepth + 1, m.ds.u8(SoftwareCursor.DEPTH), "mid-duel cursor depth pushed")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(CLIP_RECT + 6), "mid-duel clip is 0xB9")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(BACK_CLIP_Y2), "mid-duel back clip is 0xB9")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, m.ds.u16(SCREEN_CLIP + 6), "mid-duel screen clip is 0xB9")
        assertContentEquals(m.ds.fontTemplateBytes(FontLoader.FONT1_DESCRIPTOR_DS), m.ds.fontDescriptorBytes())
        assertTrue(m.display.target === m.display.back, "mid-duel target is back buffer")
        assertEquals(13, m.ds.u8(GameMachine.CURRENT_SONG_DS), "mid-duel song is 13 before oar change")

        // Now trigger CancellationException mid-combat (during applyOars(1) oar 1 -> 2 -> playSong(14))
        triggerCancel = true
        m.post(GameAction.Direction(8, pressed = true))
        var caught: CancellationException? = null
        try {
            repeat(150) { m.tick() }
        } catch (e: CancellationException) {
            caught = e
        }
        assertTrue(caught != null, "CancellationException propagated out of seaDuel")

        // Verify ALL cleanup ran: music, DS:3EEE, cursor, context, font, clip, target!
        assertEquals(listOf("stop", "play(13)", "play(14)", "stop"), env.music.events)
        assertDuelCleanupRestored(m, env.music, entryDepth, "combat cancel")
    }

    @Test
    fun cancellationInIntroStopsMusicAndResetsSongByte() {
        val env = freshEnv(
            onPlayCallback = { song ->
                if (song == 13) {
                    throw CancellationException("simulated intro cancellation")
                }
            },
        ) ?: return
        val m = env.m
        val entryDepth = m.ds.u8(SoftwareCursor.DEPTH)

        var caught: CancellationException? = null
        try {
            m.start { seaDuel(m, 0, 3) }
        } catch (e: CancellationException) {
            caught = e
        }
        assertTrue(caught != null, "CancellationException propagated out of intro")
        assertEquals(listOf("stop", "play(13)", "stop"), env.music.events, "BD90 stop -> C0FA play(13) -> finally stop")
        assertDuelCleanupRestored(m, env.music, entryDepth, "intro cancel")
    }

    @Test
    fun cancellationInBoardingStopsMusicAndResetsSongByte() {
        val env = freshEnv(
            playerShips = Triple(0, 0, 2),
            aiShips = Triple(0, 0, 1),
            seedLo = 0x1B0F,
            seedHi = 0xE6F9,
            onPlayCallback = { song ->
                if (song == 16) {
                    throw CancellationException("simulated boarding cancellation")
                }
            },
        ) ?: return
        val m = env.m
        val entryDepth = m.ds.u8(SoftwareCursor.DEPTH)
        val pilot = Pilot(m)

        m.start { seaDuel(m, 0, 3) }
        m.tapChar(' ')

        var caught: CancellationException? = null
        var ticks = 0
        try {
            while (ticks++ < 8000) {
                pilot.update(targetHeading = m.ds.u8(NAVAL_BEAR), targetOar = 2)
                if (m.ds.u16(NAVAL_DIST) < 60) {
                    m.post(GameAction.Confirm)
                }
                m.tick()
            }
        } catch (e: CancellationException) {
            caught = e
        }
        pilot.releaseAll()
        assertTrue(caught != null, "CancellationException propagated out of boarding (ticks=$ticks)")
        assertTrue(env.music.events.contains("play(16)"), "boarding started song 16 before cancel")
        assertDuelCleanupRestored(m, env.music, entryDepth, "boarding cancel")
    }

    @Test
    fun exceptionMidDuelStopsMusicAndResetsSongByte() {
        var triggerFailure = false
        val env = freshEnv(
            onPlayCallback = { song ->
                if (triggerFailure && song == 14) {
                    throw IllegalStateException("simulated music sink failure")
                }
            },
        ) ?: return
        val m = env.m
        val entryDepth = m.ds.u8(SoftwareCursor.DEPTH)

        m.start { seaDuel(m, 0, 3) }
        m.tapChar(' ')
        repeat(5) { m.tick() }

        triggerFailure = true
        m.post(GameAction.Direction(8, pressed = true))
        var caught: IllegalStateException? = null
        try {
            repeat(150) { m.tick() }
        } catch (e: IllegalStateException) {
            caught = e
        }
        assertTrue(caught != null, "IllegalStateException propagated out of seaDuel")
        assertEquals(listOf("stop", "play(13)", "play(14)", "stop"), env.music.events)
        assertDuelCleanupRestored(m, env.music, entryDepth, "combat exception")
    }
}
