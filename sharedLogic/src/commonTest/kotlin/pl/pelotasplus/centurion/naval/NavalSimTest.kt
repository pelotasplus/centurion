package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.strategic.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavalSimTest {

    private fun testDs(): DsImage = SyntheticBoot.ds().also { ds ->
        MainStartup.apply(ds, BootOptions(biosTicks = 4))
        ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)

        // DS:56FE..5701 acc init
        ds.w16(NAVAL_ACC_INIT, 0)
        ds.w16(NAVAL_ACC_INIT + 2, 0)

        // DS:8EDE crew, DS:8EE2 hull
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(SHIP_MEN + i, v) }
        listOf(30, 45, 60).forEachIndexed { i, v -> ds.w8(NAVAL_BASE_HULL + i, v) }

        // DS:93A6..93E5 AI steering tables
        listOf(0, -1, -1, -1, -1, -1, -1, -1, 0, 1, 1, 1, 1, 1, 1, 1).forEachIndexed { i, v ->
            ds.w8(NAVAL_TURN_BY_REL + i, v)
        }
        listOf(1, 5, 1, 2, 0, 2, 1, 5, 1, 5, 1, 2, 0, 2, 1, 5).forEachIndexed { i, v ->
            ds.w8(NAVAL_FINE_X + i, v)
        }
        listOf(0, 2, 1, 5, 1, 5, 1, 2, 0, 2, 1, 5, 1, 5, 1, 2).forEachIndexed { i, v ->
            ds.w8(NAVAL_FINE_Y + i, v)
        }
        listOf(-1, 1, 1, 1, 1, -1, -1, -1, 1, 1, 1, 1, -1, -1, -1, -1).forEachIndexed { i, v ->
            ds.w8(NAVAL_FINE_TURN + i, v)
        }

        // DS:93F6 step, DS:93FE period
        listOf(0, 1, 1, 2, 3, 4, 4).forEachIndexed { i, v -> ds.w8(NAVAL_STEP + i, v) }
        listOf(21, 21, 17, 17, 12, 12, 8).forEachIndexed { i, v -> ds.w8(NAVAL_PERIOD + i, v) }

        // DS:95D2 board bits: [0]=1 enemy, [1]=2 Rome
        ds.w8(NAVAL_BOARD_BITS, 1)
        ds.w8(NAVAL_BOARD_BITS + 1, 2)

        // DS:95D4..96C3 hook tables (populate deterministic non-trivial values)
        for (h in 0 until 16) {
            ds.w8(NAVAL_HOOK_FRAME_1 + h, h and 7)
            ds.w8(NAVAL_HOOK_FRAME_2 + h, (h + 4) and 7)
        }
        for (idx in 0 until 48) {
            ds.w8(NAVAL_HOOK_X_1 + idx, 5)
            ds.w8(NAVAL_HOOK_Y_1 + idx, 0)
            ds.w8(NAVAL_HOOK_X_2 + idx, -5)
            ds.w8(NAVAL_HOOK_Y_2 + idx, 0)
        }
        for (f in 0 until 8) {
            ds.w8(NAVAL_HOOK_TIP_X + f, 3)
            ds.w8(NAVAL_HOOK_TIP_Y + f, 2)
        }

        // DS:9704 songs by oar
        listOf(0, 13, 14, 15, 16).forEachIndexed { i, v -> ds.w8(NAVAL_SONGS + i, v) }

        // DS:971A starts
        ds.w16(NAVAL_START_POS, 280)
        ds.w16(NAVAL_START_POS + 2, 160)
        ds.w16(NAVAL_START_POS + 4, 40)
        ds.w16(NAVAL_START_POS + 6, 40)

        // DS:9818 speeds, DS:9828 turn cooldown, DS:982C oar cooldown
        listOf(0, 2, 3, 5, 6, 0, 2, 3, 4, 5, 0, 1, 2, 3, 4).forEachIndexed { i, v ->
            ds.w8(NAVAL_SPEED_TABLE + i, v)
        }
        listOf(72, 108, 144).forEachIndexed { i, v ->
            ds.w8(NAVAL_TURN_COOLDOWN + i, v)
            ds.w8(NAVAL_OAR_COOLDOWN + i, v)
        }

        // DS:987A sin, DS:989A cos
        listOf(0, 98, 181, 237, 256, 237, 181, 98, 0, -98, -181, -237, -256, -237, -181, -98)
            .forEachIndexed { i, v -> ds.w16(NAVAL_SIN + 2 * i, v) }
        listOf(-256, -237, -181, -98, 0, 98, 181, 237, 256, 237, 181, 98, 0, -98, -181, -237)
            .forEachIndexed { i, v -> ds.w16(NAVAL_COS + 2 * i, v) }

        // DS:98C0..98CF pot dmg and arrow odds
        listOf(8, 6, 4, 2).forEachIndexed { i, v -> ds.w8(NAVAL_POT_DMG_ENEMY + i, v) }
        listOf(4, 6, 8, 10).forEachIndexed { i, v -> ds.w8(NAVAL_POT_DMG_ROME + i, v) }
        listOf(55, 50, 45, 40).forEachIndexed { i, v -> ds.w8(NAVAL_ARROW_ODDS_ENEMY + i, v) }
        listOf(45, 50, 55, 60).forEachIndexed { i, v -> ds.w8(NAVAL_ARROW_ODDS_ROME + i, v) }

        // DS:98D0 pot lead divisor
        listOf(-4, -8, -16, -32, 0, 32, 16, 8, 4, 8, 16, 32, 0, -32, -16, -8)
            .forEachIndexed { i, v -> ds.w8(NAVAL_POT_LEAD_DIV + i, v) }

        // DS:98E2/98F2 circle bases
        for (h in 0 until 16) ds.w8(NAVAL_CIRCLE_BASE_H + h, 5 * h)
        for (k in 0 until 3) ds.w8(NAVAL_CIRCLE_BASE_KIND + k, 80 * k)

        // DS:98F6..9925 arrow circles
        listOf(0, 7, 8, 13, 13, 13, 13, 7, 0, -7, -8, -13, -13, -13, -13, -7)
            .forEachIndexed { i, v -> ds.w8(NAVAL_ARROW_CIRCLE_X + i, v) }
        listOf(-13, -13, -13, -7, 0, 7, 8, 13, 13, 13, 13, 7, 0, -7, -8, -13)
            .forEachIndexed { i, v -> ds.w8(NAVAL_ARROW_CIRCLE_Y + i, v) }
        listOf(5, 7, 7, 7, 5, 7, 7, 7, 5, 7, 7, 7, 5, 7, 7, 7)
            .forEachIndexed { i, v -> ds.w8(NAVAL_ARROW_CIRCLE_R + i, v) }

        // DS:9926 edge bits [8, 4], DS:9928 neg [4, 8], DS:992A pos [12, 0]
        ds.w8(NAVAL_EDGE_BITS, 8)
        ds.w8(NAVAL_EDGE_BITS + 1, 4)
        ds.w8(NAVAL_EDGE_OUTWARD_NEG, 4)
        ds.w8(NAVAL_EDGE_OUTWARD_NEG + 1, 8)
        ds.w8(NAVAL_EDGE_OUTWARD_POS, 12)
        ds.w8(NAVAL_EDGE_OUTWARD_POS + 1, 0)

        // DS:99BC..99D7 fleet roll / ram power tables
        listOf(5, 8, 12, 4, 6, 10, 3, 5, 8, 2, 3, 5).forEachIndexed { i, v ->
            ds.w8(NAVAL_ROLL_WITH_FLAGSHIP + i, v)
        }
        listOf(2, 4, 6, 2, 3, 5, 1, 2, 4, 1, 1, 2).forEachIndexed { i, v ->
            ds.w8(NAVAL_ROLL_NO_FLAGSHIP + i, v)
        }
        listOf(8, 6, 4, 2).forEachIndexed { i, v -> ds.w8(NAVAL_FLAGSHIP_EXTRA_ROLLS + i, v) }
    }

    private fun testCollide(circleRadius: Int = 10, bowDx: Int = 12, bowDy: Int = 0): CollideTable {
        val raw = ByteArray(CollideTable.EXPECTED_SIZE)
        for (i in 0 until CollideTable.CIRCLE_TABLE_SIZE) {
            raw[CollideTable.CIRCLE_R_OFFSET + i] = circleRadius.toByte()
        }
        for (i in 0 until CollideTable.BOW_TABLE_SIZE) {
            raw[CollideTable.BOW_DX_OFFSET + i] = bowDx.toByte()
            raw[CollideTable.BOW_DY_OFFSET + i] = bowDy.toByte()
        }
        return CollideTable(raw)
    }

    private fun testHullBounds(): List<List<HullBounds>> =
        List(3) { List(16) { HullBounds(width = 40, height = 20, hotspotX = 20, hotspotY = 10) } }

    private fun testArrowBounds(): List<HullBounds> =
        List(16) { HullBounds(width = 20, height = 20, hotspotX = 10, hotspotY = 10) }

    private fun makeSim(
        ds: DsImage = testDs(),
        collide: CollideTable = testCollide(),
        hullBounds: List<List<HullBounds>> = testHullBounds(),
        arrowBounds: List<HullBounds> = testArrowBounds(),
        player: Int = 0,
        ai: Int = 3,
        onPlaySong: (Int) -> Unit = {},
        onStopSong: () -> Unit = {},
    ): NavalSim = NavalSim(
        ds = ds,
        rng = Rng(ds),
        timer = PcTimer(ds),
        collide = collide,
        hullBounds = hullBounds,
        arrowBounds = arrowBounds,
        player = player,
        ai = ai,
        onPlaySong = onPlaySong,
        onStopSong = onStopSong,
    )

    private fun readU32(ds: DsImage, addr: Int): Long =
        ds.u16(addr).toLong() or (ds.u16(addr + 2).toLong() shl 16)

    private fun writeU32(ds: DsImage, addr: Int, v: Long) {
        ds.w16(addr, (v and 0xFFFFL).toInt())
        ds.w16(addr + 2, ((v ushr 16) and 0xFFFFL).toInt())
    }

    private fun advanceTicks(timer: PcTimer, ticks: Int) {
        repeat(ticks) { timer.tick() }
    }

    // --------------------------------------------------------- Q-NAVAL-04 vectors

    @Test
    fun Q_NAVAL_04_ramOar0UnderflowHealsHullAndDrawsHighCrew() {
        val ds = testDs()
        val sim = makeSim(ds)
        // Seed (25, 4653) -> first draw rand(16) == 5, second draw rand(253) == 167
        sim.rng.seed(25, 4653)

        // Rammer = 0 (enemy Galleon, power = DS:99C2[2] = 8), oar = 0, victim = 1 (Rome)
        ds.w16(NAVAL_RAMMER, 0)
        ds.setNavalKind(0, 2)
        ds.setNavalKind(1, 1)
        ds.setNavalHeading(0, 4) // angle = |4 - 0| = 4 (neither parallel nor head-on)
        ds.setNavalHeading(1, 0)
        ds.setNavalOar(0, 0)
        ds.setNavalHull(1, 45)
        ds.setNavalCrew(1, 200)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalShipX(1, 105)
        ds.setNavalShipY(1, 100)
        sim.shipRect(0)
        sim.shipRect(1)

        val bits = sim.ram()

        // dmg = (5 + 8*0 - 8) & 0xFF = 253 -> victim hull = (45 - 253) & 0xFF = 48 (healed!)
        assertEquals(1, bits) // DS:95D2[0] = 1
        assertEquals(48, ds.navalHull(1))
        assertEquals(33, ds.navalCrew(1)) // 200 - rand(253)=167 = 33
    }

    @Test
    fun Q_NAVAL_04_ramParallelUsesUnsignedShr() {
        val ds = testDs()
        val sim = makeSim(ds)
        // Seed (25, 4653) -> rand(16) == 5, then rand(126) == 83
        sim.rng.seed(25, 4653)

        ds.w16(NAVAL_RAMMER, 0)
        ds.setNavalKind(0, 2)
        ds.setNavalKind(1, 1)
        ds.setNavalHeading(0, 5)
        ds.setNavalHeading(1, 4) // angle = 1 -> parallel (<= 2) -> dmg = 253 ushr 1 = 126
        ds.setNavalOar(0, 0)
        ds.setNavalHull(1, 150)
        ds.setNavalCrew(1, 200)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalShipX(1, 105)
        ds.setNavalShipY(1, 100)
        sim.shipRect(0)
        sim.shipRect(1)

        val bits = sim.ram()

        assertEquals(1, bits)
        assertEquals(24, ds.navalHull(1)) // 150 - 126 = 24 (signed sar would give -2 -> hull 152!)
        assertEquals(117, ds.navalCrew(1)) // 200 - rand(126)=83 = 117

        // Also test head-on ram (angle in 6..10): damages BOTH ships, draws 3 RNG calls, returns bits = 3
        val dsHeadOn = testDs()
        val simHeadOn = makeSim(dsHeadOn)
        simHeadOn.rng.seed(0x2222, 0x3333)
        val expectedRng = Rng(testDs()).apply { seed(0x2222, 0x3333) }
        val r16 = expectedRng.next(16)
        // Rammer = 1 (Rome, diff 0, kind 2 -> power = DS:99BC[2] = 12), oar = 2 -> dmg = r16 + 24 - 8
        val expectedDmg = (r16 + 12 * 2 - 8) and 0xFF
        val vLoss = expectedRng.next(expectedDmg)
        val rLoss = expectedRng.next(expectedDmg)

        dsHeadOn.w8(NAVAL_DIFFICULTY, 0)
        dsHeadOn.w16(NAVAL_RAMMER, 1)
        dsHeadOn.setNavalKind(1, 2)
        dsHeadOn.setNavalKind(0, 1)
        dsHeadOn.setNavalHeading(1, 12)
        dsHeadOn.setNavalHeading(0, 4) // angle = |12 - 4| = 8 (in 6..10)
        dsHeadOn.setNavalOar(1, 2)
        dsHeadOn.setNavalHull(0, 60)
        dsHeadOn.setNavalHull(1, 60)
        dsHeadOn.setNavalCrew(0, 100)
        dsHeadOn.setNavalCrew(1, 100)
        dsHeadOn.setNavalShipX(0, 100)
        dsHeadOn.setNavalShipY(0, 100)
        dsHeadOn.setNavalShipX(1, 105)
        dsHeadOn.setNavalShipY(1, 100)
        simHeadOn.shipRect(0)
        simHeadOn.shipRect(1)

        val headOnBits = simHeadOn.ram()
        assertEquals(3, headOnBits) // 2 | 1
        assertEquals((60 - expectedDmg) and 0xFF, dsHeadOn.navalHull(0))
        assertEquals((60 - expectedDmg) and 0xFF, dsHeadOn.navalHull(1))
        assertEquals(maxOf(0, 100 - vLoss), dsHeadOn.navalCrew(0))
        assertEquals(maxOf(0, 100 - rLoss), dsHeadOn.navalCrew(1))
        assertEquals(expectedRng.state(), simHeadOn.rng.state())
    }

    @Test
    fun Q_NAVAL_04_signedHullClampAtC71B() {
        val ds = testDs()
        val sim = makeSim(ds)

        // 17 - 20 = 253 (s8 = -3) -> hull=0, crew=0
        // 200 - 10 = 190 (s8 = -66) -> hull=0, crew=0
        ds.setNavalHull(0, (17 - 20) and 0xFF)
        ds.setNavalCrew(0, 50)
        ds.setNavalHull(1, (200 - 10) and 0xFF)
        ds.setNavalCrew(1, 80)
        ds.w8(NAVAL_HUDMSG, 4)

        sim.clampHulls()

        assertEquals(0, ds.navalHull(0))
        assertEquals(0, ds.navalCrew(0))
        assertEquals(0, ds.navalHull(1))
        assertEquals(0, ds.navalCrew(1))
        assertEquals(3, ds.u8(NAVAL_HUDMSG))

        // Positive s8 hull (48) stays unchanged along with crew
        ds.setNavalHull(0, 48)
        ds.setNavalCrew(0, 77)
        ds.setNavalHull(1, 48)
        ds.setNavalCrew(1, 99)
        sim.clampHulls()
        assertEquals(48, ds.navalHull(0))
        assertEquals(77, ds.navalCrew(0))
        assertEquals(48, ds.navalHull(1))
        assertEquals(99, ds.navalCrew(1))
    }

    // --------------------------------------------------------- Q-NAVAL-08 vectors

    @Test
    fun Q_NAVAL_08_onlyLowercaseRRetreatsAndPlusGrapples() {
        val ds = testDs()
        val sim = makeSim(ds)
        sim.timer.markAll()
        advanceTicks(sim.timer, 0x91) // firePot cooldown elapsed (> 0x90)
        ds.w16(NAVAL_DIST, 120)

        // Uppercase 'R' (0x52) is ignored
        assertEquals(0, sim.readPlayerInput(held = 0, key = 'R'.code))
        assertEquals(0, ds.navalGrappleReq(1))
        assertEquals(0, ds.navalPot(1))

        // Lowercase 'r' (0x72) returns 4
        assertEquals(4, sim.readPlayerInput(held = 0, key = 'r'.code))

        // '+' (0x2B) sets DS:C3AB = 20 and does NOT fire pot
        assertEquals(0, sim.readPlayerInput(held = 0, key = '+'.code))
        assertEquals(20, ds.navalGrappleReq(1))
        assertEquals(0, ds.navalPot(1))

        // Reset grapple, verify Enter (0x0D) also sets DS:C3AB = 20
        ds.setNavalGrappleReq(1, 0)
        assertEquals(0, sim.readPlayerInput(held = 0, key = 0x0D))
        assertEquals(20, ds.navalGrappleReq(1))
        assertEquals(0, ds.navalPot(1))

        // Space (0x20) fires pot(1) and does not touch grapple
        ds.setNavalGrappleReq(1, 0)
        assertEquals(0, sim.readPlayerInput(held = 0, key = 0x20))
        assertEquals(0xFF, ds.navalPot(1))
        assertEquals(0, ds.navalGrappleReq(1))

        // Insert (0x10) also fires pot(1)
        ds.setNavalPot(1, 0)
        advanceTicks(sim.timer, 0x91)
        assertEquals(0, sim.readPlayerInput(held = 0, key = 0x10))
        assertEquals(0xFF, ds.navalPot(1))
    }

    @Test
    fun Q_NAVAL_08_opposingDirectionPrecedence() {
        val ds = testDs()
        val sim = makeSim(ds)

        // A2 = 0x0C (Up + Down) -> Down overwrites Up -> poar[1] = -1
        sim.readPlayerInput(held = 0x0C, key = 0)
        assertEquals(-1, ds.navalPoar(1))

        // A2 = 0x03 (Left + Right) -> Right overwrites Left -> pturn[1] = +1
        sim.readPlayerInput(held = 0x03, key = 0)
        assertEquals(1, ds.navalPturn(1))

        // A2 = 0 preserves pending poar[1] and pturn[1]
        sim.readPlayerInput(held = 0, key = 0)
        assertEquals(-1, ds.navalPoar(1))
        assertEquals(1, ds.navalPturn(1))
    }

    @Test
    fun Q_NAVAL_08_enemyGrappleDeadWithZeroC3AA() {
        val ds = testDs()
        val sim = makeSim(ds)
        // better = true (Rome rate*crew > enemy rate*crew) and dist < 0x55
        ds.setNavalRate(0, 50)
        ds.setNavalCrew(0, 50)
        ds.setNavalRate(1, 80)
        ds.setNavalCrew(1, 200)
        ds.w16(NAVAL_DIST, 30)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalShipX(1, 105)
        ds.setNavalShipY(1, 100)
        ds.setNavalHeading(0, 6)
        ds.w8(NAVAL_BEAR8, 4)
        ds.setNavalGrappleReq(0, 0)
        sim.shipRect(0)
        sim.shipRect(1)

        sim.aiThink()

        assertEquals(0, ds.navalGrappleReq(0))
        assertEquals(0, sim.grapple(0))
    }

    @Test
    fun Q_NAVAL_08_coastingOarsDoesNotSpamSong() {
        val ds = testDs()
        val played = mutableListOf<Int>()
        var stopped = 0
        val sim = makeSim(ds, onPlaySong = { played += it }, onStopSong = { stopped++ })
        ds.setNavalKind(1, 0) // Trireme: oar cooldown = 72
        ds.setNavalOar(1, 1) // Cruising: speed = 2, song = 13
        ds.setNavalPoar(1, 0)
        sim.timer.markAll()
        advanceTicks(sim.timer, 73) // elapsed(12) > 72

        // Over 10 ticks with poar[1] == 0: mark(12) is skipped, DS:3EEE dedups song to 1 call
        repeat(10) {
            sim.applyOars(1)
            sim.timer.tick()
        }
        assertEquals(listOf(13), played)
        assertEquals(13, ds.u8(GameMachine.CURRENT_SONG_DS))
        assertEquals(0, stopped)
        assertTrue(sim.timer.elapsed(12) >= 83) // mark(12) was never called while poar[1] == 0

        // Stopping oar (1 -> 0) waits until oarFrame == 6, then commits and stops song
        ds.setNavalPoar(1, -1)
        ds.setNavalOarFrame(1, 3)
        sim.applyOars(1)
        assertEquals(1, ds.navalOar(1)) // undone while oarFrame != 6
        assertEquals(-1, ds.navalPoar(1)) // kept pending
        assertEquals(0, stopped)

        ds.setNavalOarFrame(1, 6)
        sim.applyOars(1)
        assertEquals(0, ds.navalOar(1))
        assertEquals(0, ds.navalPoar(1))
        assertEquals(0, ds.navalSpeed(1))
        assertEquals(1, stopped)
        assertEquals(0xFF, ds.u8(GameMachine.CURRENT_SONG_DS))
    }

    // --------------------------------------------------------- Geometry vectors

    @Test
    fun geometryIsqrtBearingSameSignAndDist() {
        val ds = testDs()
        val sim = makeSim(ds)

        // isqrt: e == err stop (62160 -> 249, whereas buggy e >= err -> 139)
        assertEquals(249, sim.isqrt(62160L))
        // x+1 refinement (7 -> 3) and x-1 refinement with low-word error (140624 -> 139)
        assertEquals(3, sim.isqrt(7L))
        assertEquals(139, sim.isqrt(140624L))
        assertEquals(0, sim.isqrt(0L))

        // dist: 3-4-5 triangle and large > 65535 sum of squares (240^2 + 120^2 = 72000 -> 268)
        assertEquals(5, sim.dist(10, 20, 13, 24))
        assertEquals(0, sim.dist(50, 50, 50, 50))
        assertEquals(268, sim.dist(40, 40, 280, 160))

        // bearing: 0=N, 4=E, 8=S, 12=W (and >100 shift path)
        assertEquals(0, sim.bearing(100, 100, 100, 50, 50))
        assertEquals(4, sim.bearing(100, 100, 150, 100, 50))
        assertEquals(8, sim.bearing(100, 100, 100, 150, 50))
        assertEquals(12, sim.bearing(100, 100, 50, 100, 50))
        assertEquals(13, sim.bearing(280, 160, 40, 40, 268)) // dist > 100 uses dist ushr 2

        // sameSign (017f:054A)
        assertTrue(sim.sameSign(0, 1))
        assertFalse(sim.sameSign(0, -1))
        assertTrue(sim.sameSign(-5, -1))
        assertFalse(sim.sameSign(0x7FFF, -0x8000))
    }

    // --------------------------------------------------------- Turn, Move, Edge, Rammer

    @Test
    fun turnMoveEdgeAndPickRammerMechanics() {
        val ds = testDs()
        val sim = makeSim(ds)
        sim.timer.markAll()

        // applyTurn: speed == 0 clears pturn without turning or marking slot
        ds.setNavalKind(1, 0) // turn cd 72
        ds.setNavalHeading(1, 15)
        ds.setNavalSpeed(1, 0)
        ds.setNavalPturn(1, 1)
        advanceTicks(sim.timer, 73)
        sim.applyTurn(1)
        assertEquals(15, ds.navalHeading(1))
        assertEquals(0, ds.navalPturn(1))
        assertEquals(73, sim.timer.elapsed(11)) // not marked

        // speed > 0 wraps heading mod 16 and marks slot 11
        ds.setNavalSpeed(1, 2)
        ds.setNavalPturn(1, 1)
        sim.applyTurn(1)
        assertEquals(0, ds.navalHeading(1))
        assertEquals(0, ds.navalPturn(1))
        assertEquals(0, sim.timer.elapsed(11))

        // moveShip: negative fractional acc quirk (sin(15) = -98, step = 1 -> v = -98 -> low = 158 -> acc = -158)
        ds.setNavalHeading(1, 15)
        ds.setNavalSpeed(1, 1) // step = 1, period = 21
        ds.setNavalOarFrame(1, 6)
        ds.setNavalShipX(1, 100)
        ds.setNavalShipY(1, 100)
        ds.setNavalAccX(1, 0)
        ds.setNavalAccY(1, 0)
        sim.timer.markAll()
        advanceTicks(sim.timer, 22) // > 21
        sim.moveShip(1)
        assertEquals(0, ds.navalOarFrame(1)) // wrapped 6 -> 7 -> 0
        assertEquals(100, ds.navalShipX(1))
        assertEquals(-158, ds.navalAccX(1)) // exact ov5:B86C..B87E negative low-byte quirk
        assertEquals(0, sim.timer.elapsed(10))

        // checkEdges: opposite X edges with both ships facing outward returns 12 (4 | 8)
        ds.setNavalShipX(1, 310) // corr p = 304 - 310 = -6 (right edge, outward heading 4)
        ds.setNavalShipY(1, 100)
        ds.setNavalHeading(1, 4) // E -> outward
        ds.setNavalShipX(0, 10) // corr a = 15 - 10 = +5 (left edge, outward heading 12)
        ds.setNavalShipY(0, 100)
        ds.setNavalHeading(0, 12) // W -> outward
        ds.setNavalAccX(0, 0)
        ds.setNavalAccX(1, 0)
        ds.w16(NAVAL_PXACC, 0)
        ds.w16(NAVAL_PXACC + 4, 0)
        ds.w16(NAVAL_AXACC, 0)
        ds.w16(NAVAL_AXACC + 4, 0)

        val edgeBits = sim.checkEdges()
        assertEquals(12, edgeBits) // 4 (Rome) | 8 (enemy)
        assertEquals(304, ds.navalShipX(1))
        assertEquals(15, ds.navalShipX(0))
        assertEquals((-6 shl 8) and 0xFFFF, ds.u16(NAVAL_ACC_X)) // enemy acc shifted by p<<8
        assertEquals((5 shl 8) and 0xFFFF, ds.u16(NAVAL_ACC_X + 4)) // Rome acc shifted by a<<8
        val projShift = ((-6 shl 8) + (5 shl 8)) and 0xFFFF
        assertEquals(projShift, ds.u16(NAVAL_PXACC))
        assertEquals(projShift, ds.u16(NAVAL_PXACC + 4))
        assertEquals(projShift, ds.u16(NAVAL_AXACC))
        assertEquals(projShift, ds.u16(NAVAL_AXACC + 4))

        // pickRammer: current rammer 1 bow misses 0, while 0 bow hits 1 -> switches RAMMER to 0
        ds.w16(NAVAL_RAMMER, 1)
        ds.setNavalKind(0, 0)
        ds.setNavalKind(1, 0)
        ds.setNavalHeading(0, 4)
        ds.setNavalHeading(1, 4)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalShipX(1, 114) // bowDx=+12: ship0 bow at 112 hits ship1 (at 114, r=10); ship1 bow at 126 misses ship0
        ds.setNavalShipY(1, 100)
        sim.shipRect(0)
        sim.shipRect(1)
        sim.pickRammer()
        assertEquals(0, ds.u16(NAVAL_RAMMER))
    }

    // --------------------------------------------------------- Projectiles, Burn, Grapple

    @Test
    fun projectilesBurningAndGrappleMechanics() {
        val ds = testDs()
        val arrowBounds = List(16) { HullBounds(width = 20, height = 20, hotspotX = 10, hotspotY = 10) }
        val sim = makeSim(ds, arrowBounds = arrowBounds)
        sim.timer.markAll()

        // launchArrow is deterministic when DIST < 0x5A and CREW != 0 (ZERO RNG draws!)
        ds.setNavalArrow(1, 0)
        ds.setNavalPot(1, 0)
        ds.w16(NAVAL_DIST, 0x59)
        ds.setNavalCrew(1, 50)
        ds.w8(NAVAL_BEAR, 12)
        ds.setNavalShipX(1, 120)
        ds.setNavalShipY(1, 100)
        val rngBefore = sim.rng.state()
        sim.launchArrow(1)
        assertEquals(rngBefore, sim.rng.state()) // NO rand(8)!
        assertEquals(0xFF, ds.navalArrow(1))
        assertEquals(12, ds.u8(NAVAL_AHEAD + 1))
        assertEquals(0x59 - 10, ds.u16(NAVAL_ARANGE + 2))

        // Does NOT launch when DIST >= 0x5A
        ds.setNavalArrow(0, 0)
        ds.w16(NAVAL_DIST, 0x5A)
        ds.setNavalCrew(0, 50)
        sim.launchArrow(0)
        assertEquals(0, ds.navalArrow(0))

        // stepArrows hits enemy when ARANGE reaches <= 0 and draws exactly 10 RNG calls
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalCrew(0, 50)
        ds.setNavalKind(0, 0)
        ds.setNavalHeading(0, 4)
        sim.shipRect(0)
        ds.w16(NAVAL_AX + 4, 114) // heading 12 moves -6 -> 108; arrow circle (-13, 0, r=5) at (95, 100) hits ship0 (100,100,r=10)
        ds.w16(NAVAL_AY + 4, 100)
        ds.w16(NAVAL_ARANGE + 2, 6)
        ds.w8(NAVAL_DIFFICULTY, 0) // enemy arrow odds = 55
        sim.rng.seed(0x1234, 0x5678)
        val expectedRng = Rng(testDs()).apply { seed(0x1234, 0x5678) }
        var expectedKills = 0
        repeat(10) { if (expectedRng.next(100) < 55) expectedKills++ }

        advanceTicks(sim.timer, 9) // elapsed(9) > 8
        sim.stepArrows(1)
        assertEquals(50 - expectedKills, ds.navalCrew(0))
        assertEquals(expectedRng.state(), sim.rng.state())

        // stepPot miss -> splash POT=1, POTF=0x33..0x39 -> ends on >0x39
        ds.setNavalPot(1, 0xFF)
        ds.w8(NAVAL_PHEAD + 1, 0) // N
        ds.w16(NAVAL_PX + 4, 200)
        ds.w16(NAVAL_PY + 4, 100)
        ds.w16(NAVAL_PRANGE + 2, 5)
        ds.w8(NAVAL_POT_FRAME + 1, 0)
        sim.timer.mark(9)
        advanceTicks(sim.timer, 7) // elapsed(9) > 6
        sim.stepPot(1)
        assertEquals(1, ds.navalPot(1))
        assertEquals(0x33, ds.u8(NAVAL_POT_FRAME + 1))

        // 7 splash ticks advance 0x33 -> 0x3A (> 0x39 clears POT = 0)
        for (expectedFrame in 0x34..0x39) {
            advanceTicks(sim.timer, 7)
            sim.stepPot(1)
            assertEquals(1, ds.navalPot(1))
            assertEquals(expectedFrame, ds.u8(NAVAL_POT_FRAME + 1))
        }
        advanceTicks(sim.timer, 7)
        sim.stepPot(1)
        assertEquals(0, ds.navalPot(1))
        assertEquals(0x3A, ds.u8(NAVAL_POT_FRAME + 1))

        // stepBurning decrements hull ONLY when (b & 0xF) == 0, cycles BURNF 0..2
        ds.setNavalHull(0, 30)
        ds.setNavalBurning(0, 17)
        ds.w8(NAVAL_BURN_FRAME, 0)
        sim.stepBurning(0) // 17 -> 16 (16 & 0xF == 0 -> hull 30 -> 29, burnf -> 1)
        assertEquals(16, ds.navalBurning(0))
        assertEquals(29, ds.navalHull(0))
        assertEquals(1, ds.u8(NAVAL_BURN_FRAME))

        sim.stepBurning(0) // 16 -> 15 (15 & 0xF != 0 -> hull stays 29, burnf -> 2)
        assertEquals(15, ds.navalBurning(0))
        assertEquals(29, ds.navalHull(0))
        assertEquals(2, ds.u8(NAVAL_BURN_FRAME))

        sim.stepBurning(0) // 15 -> 14 -> burnf wraps 2 -> 0
        assertEquals(14, ds.navalBurning(0))
        assertEquals(29, ds.navalHull(0))
        assertEquals(0, ds.u8(NAVAL_BURN_FRAME))

        // grapple(1) hits enemy via hook tip and invokes onDrawHook callback
        ds.setNavalShipX(1, 95)
        ds.setNavalShipY(1, 98)
        ds.setNavalHeading(1, 5)
        ds.w8(NAVAL_BEAR, 4) // rel = (5 - 4) & 15 = 1 (in 1..7) -> hook dx=5, dy=0 -> tx=100, ty=98, tip=(103,100) hits ship0 (100,100,r=10)
        ds.setNavalGrappleReq(1, 5)
        var drawnHook: Triple<Int, Int, Int>? = null
        val gBits = sim.grapple(1) { spr, x, y -> drawnHook = Triple(spr, x, y) }
        assertEquals(2, gBits) // DS:95D2[1] = 2
        assertEquals(4, ds.navalGrappleReq(1))
        assertEquals(Triple(0x3A + 5, 100, 98), drawnHook)

        // grapple(1) with target dead ahead (rel == 0) cancels GRAPPLE_REQ to 0
        ds.setNavalHeading(1, 4)
        ds.w8(NAVAL_BEAR, 4)
        ds.setNavalGrappleReq(1, 10)
        assertEquals(0, sim.grapple(1))
        assertEquals(0, ds.navalGrappleReq(1))

        // stepPot direct hit applies DS:98C0/98C4[diff] hull damage, rand(2*dmg) crew loss, and BURN = rand(50)+10
        ds.w8(NAVAL_DIFFICULTY, 2) // Rome target pot dmg = DS:98C4[2] = 8
        ds.setNavalHull(1, 40)
        ds.setNavalCrew(1, 100)
        ds.setNavalBurning(1, 0)
        ds.setNavalShipX(1, 100)
        ds.setNavalShipY(1, 100)
        sim.shipRect(1)
        ds.setNavalPot(0, 0xFF)
        ds.w8(NAVAL_PHEAD, 4) // E (+1 per step)
        ds.w16(NAVAL_PX, 92)
        ds.w16(NAVAL_PY, 100)
        ds.w16(NAVAL_PXACC, 0)
        ds.w16(NAVAL_PYACC, 0)
        ds.w16(NAVAL_PRANGE, 5)
        sim.rng.seed(0x0404, 0x0505)
        val potRng = Rng(testDs()).apply { seed(0x0404, 0x0505) }
        val potCrewLoss = potRng.next(16) // 2 * 8
        val potBurn = potRng.next(0x32) + 10
        sim.timer.mark(1)
        advanceTicks(sim.timer, 7)
        sim.stepPot(0)
        assertEquals(0, ds.navalPot(0))
        assertEquals(32, ds.navalHull(1))
        assertEquals(100 - potCrewLoss, ds.navalCrew(1))
        assertEquals(potBurn, ds.navalBurning(1))
        assertEquals(potRng.state(), sim.rng.state())
    }

    @Test
    fun arrowBoundsRequiredAndRectPreCheckRejectsCircleHit() {
        val ds = testDs()

        // NavalSim enforces arrowBounds.size == 16
        assertFailsWith<IllegalArgumentException> {
            makeSim(ds, arrowBounds = List(15) { HullBounds(10, 10, 5, 5) })
        }
        assertFailsWith<IllegalArgumentException> {
            makeSim(ds, arrowBounds = List(17) { HullBounds(10, 10, 5, 5) })
        }

        // NavalAssets enforces BOMBS has at least 48 sprites (32..47 for arrow bounds)
        val dummyPic = Picture(
            width = 10, height = 21, hotX = 4, hotY = 20,
            key = 0, tableIndex = 0, pixels = ByteArray(0), usesPaletteTable = true,
        )
        assertFailsWith<IllegalArgumentException> {
            NavalAssets(
                galleys = ByteArray(NavalAssets.GALLEYS_SIZE),
                oars = emptyList(),
                hulls = emptyList(),
                bombs = List(47) { dummyPic },
                smoke = emptyList(),
                flag = emptyList(),
                collide = testCollide(),
                sink = emptyList(),
                shark = emptyList(),
            )
        }
        val okAssets = NavalAssets(
            galleys = ByteArray(NavalAssets.GALLEYS_SIZE),
            oars = emptyList(),
            hulls = emptyList(),
            bombs = List(48) { dummyPic },
            smoke = emptyList(),
            flag = emptyList(),
            collide = testCollide(),
            sink = emptyList(),
            shark = emptyList(),
        )
        assertEquals(16, okAssets.arrowBounds.size)
        assertEquals(HullBounds(10, 21, 4, 20), okAssets.arrowBounds[0])

        // Real MNAVAL/BOMBS[32] (heading 0): width=10, height=21, hotX=4, hotY=20 -> rect [ax-4..ax+6, ay-20..ay+1],
        // whereas arrow circle DS:98F6/9906/9916[0] = (0, -13, r=5) extends left to ax-5 (outside the rect).
        val narrowHull = List(3) { List(16) { HullBounds(width = 10, height = 20, hotspotX = 5, hotspotY = 10) } }
        val realBomb32Bounds = List(16) { HullBounds(width = 10, height = 21, hotspotX = 4, hotspotY = 20) }
        val widerArrowBounds = List(16) { HullBounds(width = 11, height = 21, hotspotX = 5, hotspotY = 20) }

        val simReject = makeSim(ds, hullBounds = narrowHull, arrowBounds = realBomb32Bounds)
        val simAccept = makeSim(ds, hullBounds = narrowHull, arrowBounds = widerArrowBounds)

        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalKind(0, 0)
        ds.setNavalHeading(0, 4)
        ds.setNavalCrew(0, 50)
        simReject.shipRect(0) // ship0 rect: [95..105, 90..110], ship0 circle: (100, 100, r=10)

        // Arrow heading 0 at (110, 113):
        //   rect  = [106..116, 93..114] -> misses ship rect [95..105, 90..110] (106 > 105)
        //   circle = (110, 100, r=5)    -> overlaps ship circle (100, 100, r=10): 10^2 = 100 <= 15^2 = 225
        ds.w8(NAVAL_AHEAD + 1, 0)
        ds.w16(NAVAL_AX + 4, 110)
        ds.w16(NAVAL_AY + 4, 113)
        assertFalse(simReject.hitArrow(0), "ov5:D11B rect pre-check must reject despite overlapping circles")
        assertTrue(simAccept.hitArrow(0), "same geometry with rect touching x=105 passes circle test")

        // Verify via stepArrows(1): moving 6px N from (110, 119) lands at (110, 113), consuming 0 RNG on rect reject
        ds.setNavalArrow(1, 0xFF)
        ds.w16(NAVAL_AX + 4, 110)
        ds.w16(NAVAL_AY + 4, 119)
        ds.w16(NAVAL_AXACC + 4, 0)
        ds.w16(NAVAL_AYACC + 4, 0)
        ds.w16(NAVAL_ARANGE + 2, 6)
        simReject.rng.seed(0x1234, 0x5678)
        simReject.timer.markAll()
        advanceTicks(simReject.timer, 9)
        val rngBefore = simReject.rng.state()
        simReject.stepArrows(1)
        assertEquals(rngBefore, simReject.rng.state(), "rect pre-check reject must not consume 10 arrow RNG draws")
        assertEquals(50, ds.navalCrew(0))
    }

    // --------------------------------------------------------- Fleet rolls

    @Test
    fun fleetRollRemainderCarryCasualties16BitWrapAndCareerCarry() {
        val ds = testDs()
        val gs = GameState(ds)
        val sim = makeSim(ds, player = 0, ai = 3)

        // Player fleet 0: 2 Tri + 3 Quin + 5 Gal = 10 ships; legion 1: 750 inf + 250 cav (MEN_PL = 1000); menPerShip = 100
        gs.setShips(0, 0, 2)
        gs.setShips(0, 1, 3)
        gs.setShips(0, 2, 5)
        gs.setFleetLegion(0, 1)
        gs.setMenPerShip(0, 100)
        gs.setInfantry(1, 750)
        gs.setCavalry(1, 250)

        // Enemy fleet 3: 5 Quin (kind 1); army 2: 714 inf + 286 cav + 250 ele (MEN_AI = 1000); menPerShip = 150
        gs.setShips(3, 0, 0)
        gs.setShips(3, 1, 5)
        gs.setShips(3, 2, 0)
        gs.setFleetLegion(3, 2)
        gs.setMenPerShip(3, 150)
        gs.setArmyInfantry(2, 714)
        gs.setArmyCavalry(2, 286)
        gs.setArmyElephants(2, 250)

        ds.setNavalKind(0, 1)
        ds.setNavalKind(1, 1)
        ds.setNavalHull(0, 40) // extra thresh = 40 / 4 = 10
        ds.setNavalHull(1, 40) // extra thresh = 40 / 4 = 10
        ds.w8(NAVAL_DIFFICULTY, 1) // Rome with-flagship [4, 6, 10], extra = 6; Enemy with-flagship [3, 5, 8], extra = 4

        // Seed 3 remainder words DS:C3BE..C3C3 = [9, 9, 8] and sentinel at DS:C3C4 (NAVAL_ARANGE)
        ds.setNavalLossRem(0, 9)
        ds.setNavalLossRem(1, 9)
        ds.setNavalLossRem(2, 8)
        ds.w16(NAVAL_ARANGE, 0xCAFE)

        // Pre-seed all 4 career counters so every one carries into its high 16-bit word in this single round
        writeU32(ds, CAREER_SHIPS_LOST, 0x0001_FFFEL)
        writeU32(ds, CAREER_ROMAN_LOST, 0x0002_FF00L)
        writeU32(ds, CAREER_SHIPS_SUNK, 0x0003_FFFFL)
        writeU32(ds, CAREER_ENEMY_LOST, 0x0004_FF00L)

        // Hand-derived single round from ov5:DA50..DF79 for seed (8, 4668) (29 draws -> end state (21203, 15841)):
        //   Rome legion (<=5): [6, 80] -> 0
        //   Rome ships [4, 6, 10]: Tri [33,74]->0, Quin [72,71,13]->0, Gal [67,11,6,4,44]->2; extra (<=10): [38..32]->0 => LOST_AI = 2
        //   Enemy army (<=5): [86, 23] -> 0; Enemy Quin (<=5): [27,75,87,55,25]->0; extra (<=10): [5,60,93,43]->1 => LOST_PL = 1
        sim.rng.seed(8, 4668)
        val done = sim.fleetRoll()

        assertFalse(done)
        assertEquals(21203 to 15841, sim.rng.state())
        assertEquals(2, ds.u16(LOST_AI))
        assertEquals(1, ds.u16(LOST_PL))
        assertEquals(1000, ds.u16(MEN_PL))
        assertEquals(1000, ds.u16(MEN_AI))

        // Remainder carry across all 3 words DS:C3BE..C3C3 (without carry: 2/10=0, 3/10=0, 5/10=0 -> 0 losses):
        //   t=0: (2*1+9)=11 -> q=1, r=1 (Tri 2->1)
        //   t=1: (3*1+9)=12 -> q=1, r=2 (Quin 3->2)
        //   t=2: (5*1+8)=13 -> q=1, r=3 (Gal 5->4)
        assertEquals(1, gs.ships(0, 0))
        assertEquals(2, gs.ships(0, 1))
        assertEquals(4, gs.ships(0, 2))
        assertEquals(7, ds.u16(SHIPS_PL))
        assertEquals(1, ds.navalLossRem(0))
        assertEquals(2, ds.navalLossRem(1))
        assertEquals(3, ds.navalLossRem(2))
        assertEquals(0xCAFE, ds.u16(NAVAL_ARANGE)) // DS:C3C4 untouched

        // Roman legion casualties (ov5:DDF4..DE3C): total=3, men=300
        //   lostCav = ((300 * 250) & 0xFFFF) / 1000 ushr 2 = (75000 & 0xFFFF = 9464) / 1000 ushr 2 = 9 ushr 2 = 2 (32-bit -> 18)
        //   rest = 300 - 2 = 298
        assertEquals(248, gs.cavalry(1))
        assertEquals(452, gs.infantry(1))

        // Enemy ship & army casualties (ov5:DE51..DF60): lost=2, Quin 5->3, men=300
        //   lostEle = ((250 * 300) & 0xFFFF) / 1000 ushr 3 = 9464 / 1000 ushr 3 = 9 ushr 3 = 1 (32-bit -> 9, ushr 2 -> 2)
        //   men = 300 - 1 = 299
        //   lostCav = ((299 * 286) & 0xFFFF) / 1000 ushr 2 = (85514 & 0xFFFF = 19978) / 1000 ushr 2 = 19 ushr 2 = 4
        //             (32-bit -> 21, ushr 3 -> 2, without subtracting lostEle -> 5)
        //   men = 299 - 4 = 295
        assertEquals(3, gs.ships(3, 1))
        assertEquals(3, ds.u16(SHIPS_AI))
        assertEquals(249, gs.armyElephants(2))
        assertEquals(282, gs.armyCavalry(2))
        assertEquals(419, gs.armyInfantry(2))

        // Unconditional 32-bit carry on all 4 career counters
        assertEquals(0x0002_0001L, readU32(ds, CAREER_SHIPS_LOST)) // 0x0001_FFFE + 3
        assertEquals(0x0003_002CL, readU32(ds, CAREER_ROMAN_LOST)) // 0x0002_FF00 + 300
        assertEquals(0x0004_0001L, readU32(ds, CAREER_SHIPS_SUNK)) // 0x0003_FFFF + 2
        assertEquals(0x0005_002CL, readU32(ds, CAREER_ENEMY_LOST)) // 0x0004_FF00 + 300
    }

    @Test
    fun stepPassSeparatesLogicFromRedrawSideEffects() {
        val ds = testDs()
        val gs = GameState(ds)
        gs.setShips(0, 0, 3)
        gs.setShips(3, 0, 4)
        val sim = makeSim(ds, player = 0, ai = 3)
        ds.setNavalKind(0, 0)
        ds.setNavalKind(1, 0)
        resetRound(ds)
        ds.setNavalHull(0, 30)
        ds.setNavalHull(1, 30)
        ds.setNavalCrew(0, 50)
        ds.setNavalCrew(1, 50)
        ds.setNavalBurning(1, 17)
        sim.timer.markAll()
        advanceTicks(sim.timer, 3) // elapsed(0) == 3 > 2

        // runRedraw = false: burning is NOT stepped, timer slot 0 is NOT marked
        val rNoRedraw = sim.stepPass(held = 0, key = 0, edge = 0, runRedraw = false)
        assertFalse(rNoRedraw.redrew)
        assertEquals(17, ds.navalBurning(1))
        assertEquals(3, sim.timer.elapsed0())

        // runRedraw = true: steps burning (17 -> 16, hull 30 -> 29), marks slot 0, updates ship counts
        val rRedraw = sim.stepPass(held = 0, key = 0, edge = 0, runRedraw = true)
        assertTrue(rRedraw.redrew)
        assertEquals(16, ds.navalBurning(1))
        assertEquals(29, ds.navalHull(1))
        assertEquals(0, sim.timer.elapsed0())
        assertEquals(3, ds.u16(SHIPS_PL))
        assertEquals(4, ds.u16(SHIPS_AI))

        // In-combat fleet roll (ov5:B2F4..B323): triggers when elapsed(8) > ROLLT, marks slot 8, resets ROLLT to (rand(9)+2)*72
        ds.w16(NAVAL_ROLLT, 10)
        sim.timer.mark(8)
        advanceTicks(sim.timer, 11)
        sim.stepCombatFleetRoll()
        assertEquals(0, sim.timer.elapsed(8))
        val newRollt = ds.u16(NAVAL_ROLLT)
        assertTrue(newRollt in 144..720 && newRollt % 72 == 0, "ROLLT=$newRollt should be (2..10)*72")
    }

    @Test
    fun fleetRollSeparatesWithFlagshipAndNoFlagshipTables() {
        // Same seed (388, 22524), diff=0, Rome=[1,1,1] (no legion), Enemy=2 Gal (kind 2, no army):
        //   17 draws -> end state (2579, 48129):
        //     Rome ships: [8, 0, 10]   vs WITH [5, 8, 12] -> 2 hits (0<=8, 10<=12) vs NO [2, 4, 6] -> 1 hit (0<=4)
        //     Rome extra (8): [78, 2, 73, 96, 42, 88, 18, 80] -> 0 hits for both hull=1 (1/4=0) and hull=0 (0/4=0)
        //     Enemy ships: [26, 6]     vs WITH 8 -> 1 hit (6<=8) vs NO 4 -> 0 hits
        //     Enemy extra (4): [38, 19, 15, 71] -> 0 hits for both hull=1 (1/4=0) and hull=0 (0/4=0)
        fun setup(hull: Int): Pair<DsImage, NavalSim> {
            val ds = testDs()
            val gs = GameState(ds)
            val sim = makeSim(ds, player = 0, ai = 3)
            gs.setShips(0, 0, 1)
            gs.setShips(0, 1, 1)
            gs.setShips(0, 2, 1)
            gs.setFleetLegion(0, NONE)
            gs.setShips(3, 0, 0)
            gs.setShips(3, 1, 0)
            gs.setShips(3, 2, 2)
            gs.setFleetLegion(3, NONE)
            ds.setNavalKind(0, 2)
            ds.setNavalKind(1, 1)
            ds.setNavalHull(0, hull)
            ds.setNavalHull(1, hull)
            ds.w8(NAVAL_DIFFICULTY, 0) // extra Rome rolls = 8
            ds.setNavalLossRem(0, 0)
            ds.setNavalLossRem(1, 0)
            ds.setNavalLossRem(2, 0)
            sim.rng.seed(388, 22524)
            return ds to sim
        }

        // Run A: hull=1 (with-flagship tables DS:99BC / DS:99C2, extra thresh = 1/4 = 0)
        val (dsWith, simWith) = setup(hull = 1)
        val doneWith = simWith.fleetRoll()
        assertTrue(doneWith, "enemy loses both galleons -> SHIPS_AI == 0 -> returns true")
        assertEquals(2579 to 48129, simWith.rng.state())
        assertEquals(2, dsWith.u16(LOST_AI))
        assertEquals(1, dsWith.u16(LOST_PL))
        assertEquals(3, dsWith.u16(SHIPS_PL))
        assertEquals(0, dsWith.u16(SHIPS_AI))
        assertEquals(0, GameState(dsWith).ships(3, 2))
        assertEquals(1, dsWith.navalLossRem(0))
        assertEquals(1, dsWith.navalLossRem(1))
        assertEquals(1, dsWith.navalLossRem(2))

        // Run B: hull=0 (no-flagship tables DS:99C8 / DS:99CE, same extra thresh = 0/4 = 0)
        val (dsNo, simNo) = setup(hull = 0)
        val doneNo = simNo.fleetRoll()
        assertFalse(doneNo, "enemy loses only 1 galleon -> SHIPS_AI == 1 -> returns false")
        assertEquals(2579 to 48129, simNo.rng.state())
        assertEquals(1, dsNo.u16(LOST_AI))
        assertEquals(0, dsNo.u16(LOST_PL))
        assertEquals(3, dsNo.u16(SHIPS_PL))
        assertEquals(1, dsNo.u16(SHIPS_AI))
        assertEquals(1, GameState(dsNo).ships(3, 2))
        assertEquals(0, dsNo.navalLossRem(0))
        assertEquals(0, dsNo.navalLossRem(1))
        assertEquals(0, dsNo.navalLossRem(2))
    }

    @Test
    fun fleetRollNegativeSignedHullExtraRolls() {
        // Same seed (336, 1015), diff=3, Rome=1 Tri (with-flagship p=2, extra=2), Enemy=2 Tri (kind 0, with-flagship p=3, extra=4):
        //   9 draws -> end state (41575, 28534):
        //     Rome ship: [93] (>2 -> 0); Rome extra: [0, 80]
        //     Enemy ships: [87, 66] (>3 -> 0); Enemy extra: [0, 94, 83, 80]
        fun setup(hullByte: Int): Pair<DsImage, NavalSim> {
            val ds = testDs()
            val gs = GameState(ds)
            val sim = makeSim(ds, player = 0, ai = 3)
            gs.setShips(0, 0, 1)
            gs.setShips(0, 1, 0)
            gs.setShips(0, 2, 0)
            gs.setFleetLegion(0, NONE)
            gs.setShips(3, 0, 2)
            gs.setShips(3, 1, 0)
            gs.setShips(3, 2, 0)
            gs.setFleetLegion(3, NONE)
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalHull(0, hullByte)
            ds.setNavalHull(1, hullByte)
            ds.w8(NAVAL_DIFFICULTY, 3) // extra Rome rolls = 2
            ds.setNavalLossRem(0, 0)
            ds.setNavalLossRem(1, 0)
            ds.setNavalLossRem(2, 0)
            sim.rng.seed(336, 1015)
            return ds to sim
        }

        // Case A: hull = 0xFC (s8 = -4) -> x86 cbw; idiv 4 -> -1; even draw 0 fails signed (0 <= -1) -> 0 hits both sides
        //   (unsigned 252/4=63, clamped 0, or unsigned cmp against 0xFFFF would all score hits)
        val (dsNeg4, simNeg4) = setup(0xFC)
        val doneNeg4 = simNeg4.fleetRoll()
        assertFalse(doneNeg4)
        assertEquals(41575 to 28534, simNeg4.rng.state())
        assertEquals(0, dsNeg4.u16(LOST_AI))
        assertEquals(0, dsNeg4.u16(LOST_PL))
        assertEquals(1, dsNeg4.u16(SHIPS_PL))
        assertEquals(2, dsNeg4.u16(SHIPS_AI))

        // Case B: hull = 0xFD (s8 = -3) -> x86 cbw; idiv 4 truncates toward zero to 0 -> draw 0 hits (0 <= 0) on both sides
        //   (arithmetic shr 2 or floorDiv(-3, 4) == -1 would miss)
        val (dsNeg3, simNeg3) = setup(0xFD)
        val doneNeg3 = simNeg3.fleetRoll()
        assertTrue(doneNeg3)
        assertEquals(41575 to 28534, simNeg3.rng.state())
        assertEquals(1, dsNeg3.u16(LOST_AI))
        assertEquals(1, dsNeg3.u16(LOST_PL))
        assertEquals(0, dsNeg3.u16(SHIPS_PL))
        assertEquals(1, dsNeg3.u16(SHIPS_AI))
    }
}
