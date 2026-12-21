package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.PcTimer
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

    private fun makeSim(
        ds: DsImage = testDs(),
        collide: CollideTable = testCollide(),
        hullBounds: List<List<HullBounds>> = testHullBounds(),
        player: Int = 0,
        ai: Int = 3,
        onPlaySong: (Int) -> Unit = {},
        onStopSong: () -> Unit = {},
        arrowBounds: List<HullBounds>? = null,
    ): NavalSim = NavalSim(
        ds = ds,
        rng = Rng(ds),
        timer = PcTimer(ds),
        collide = collide,
        hullBounds = hullBounds,
        player = player,
        ai = ai,
        onPlaySong = onPlaySong,
        onStopSong = onStopSong,
        arrowBounds = arrowBounds,
    )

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

        // hitArrow rect pre-check (ov5:D11B): narrow arrowBounds rejects even when arrow circle overlaps ship circle
        val tinyArrowBounds = List(16) { HullBounds(width = 1, height = 1, hotspotX = 0, hotspotY = 0) }
        val simRectCheck = makeSim(ds, arrowBounds = tinyArrowBounds)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 100)
        ds.setNavalKind(0, 0)
        ds.setNavalHeading(0, 4)
        simRectCheck.shipRect(0) // rect: [80..120, 90..110]
        ds.w8(NAVAL_AHEAD + 1, 12) // arrow circle offset (-13, 0, r=5)
        ds.w16(NAVAL_AX + 4, 125) // rect [125..126] misses [80..120], even though circle at 112 (r=5) hits ship0 (100, r=10)
        ds.w16(NAVAL_AY + 4, 100)
        assertFalse(simRectCheck.hitArrow(0))
        assertTrue(makeSim(ds, arrowBounds = null).hitArrow(0))
    }

    // --------------------------------------------------------- Fleet rolls

    @Test
    fun fleetRollCarriesRemaindersAcrossThreeWordsAndUpdatesCareerCounters() {
        val ds = testDs()
        val gs = GameState(ds)
        val sim = makeSim(ds, player = 0, ai = 3)

        // Player fleet 0: 2 Tri, 2 Quin, 2 Gal (total 6); legion 1 with 1000 inf + 200 cav; menPerShip = 20
        gs.setShips(0, 0, 2)
        gs.setShips(0, 1, 2)
        gs.setShips(0, 2, 2)
        gs.setFleetLegion(0, 1)
        gs.setMenPerShip(0, 20)
        gs.setInfantry(1, 1000)
        gs.setCavalry(1, 200)

        // Enemy fleet 3: 5 Quin (kind 1), army 2 with 600 inf + 300 cav + 20 ele; menPerShip = 25
        gs.setShips(3, 0, 0)
        gs.setShips(3, 1, 5)
        gs.setShips(3, 2, 0)
        gs.setFleetLegion(3, 2)
        gs.setMenPerShip(3, 25)
        gs.setArmyCavalry(2, 300)
        gs.setArmyInfantry(2, 600)
        gs.setArmyElephants(2, 20)

        ds.setNavalKind(0, 1)
        ds.setNavalKind(1, 1)
        ds.setNavalHull(0, 40)
        ds.setNavalHull(1, 40)
        ds.w8(NAVAL_DIFFICULTY, 1) // Rome extra rolls = 6

        // Seed sentinel right after the 3 remainder words (DS:C3C4) to confirm only 3 words are touched
        ds.setNavalLossRem(0, 0)
        ds.setNavalLossRem(1, 0)
        ds.setNavalLossRem(2, 0)
        ds.w16(NAVAL_ARANGE, 0xCAFE)

        // Pre-seed career low words near 0xFFFF to test 32-bit carry into high word!
        ds.w16(CAREER_SHIPS_LOST, 0xFFFF)
        ds.w16(CAREER_SHIPS_LOST + 2, 0)
        ds.w16(CAREER_SHIPS_SUNK, 0xFFFF)
        ds.w16(CAREER_SHIPS_SUNK + 2, 0)
        ds.w16(CAREER_ROMAN_LOST, 0xFFFF)
        ds.w16(CAREER_ROMAN_LOST + 2, 0)
        ds.w16(CAREER_ENEMY_LOST, 0xFFFF)
        ds.w16(CAREER_ENEMY_LOST + 2, 0)

        // Run rolls until both sides take at least 1 ship loss (and check remainder carry on a sub-threshold roll)
        sim.rng.seed(0x0001, 0x0002)
        // First, pre-verify remainder carry: set remainders = [4, 4, 4] and run one roll;
        // with total=6 ships, even 1 lost ship gives (2*1 + 4)/6 = 1 loss per kind!
        ds.setNavalLossRem(0, 4)
        ds.setNavalLossRem(1, 4)
        ds.setNavalLossRem(2, 4)

        var anyDone = false
        var rounds = 0
        while (!anyDone && rounds < 40) {
            anyDone = sim.fleetRoll()
            rounds++
        }

        assertTrue(anyDone, "fleetRoll should eventually empty one fleet")
        assertEquals(0xCAFE, ds.u16(NAVAL_ARANGE)) // must never touch beyond 3 remainder words C3BE..C3C3

        val shipsLost = ds.u16(CAREER_SHIPS_LOST) + (ds.u16(CAREER_SHIPS_LOST + 2) shl 16)
        val shipsSunk = ds.u16(CAREER_SHIPS_SUNK) + (ds.u16(CAREER_SHIPS_SUNK + 2) shl 16)
        val romanLost = ds.u16(CAREER_ROMAN_LOST) + (ds.u16(CAREER_ROMAN_LOST + 2) shl 16)
        val enemyLost = ds.u16(CAREER_ENEMY_LOST) + (ds.u16(CAREER_ENEMY_LOST + 2) shl 16)

        assertTrue(shipsLost > 0xFFFF || shipsSunk > 0xFFFF, "at least one fleet took ship losses with 32-bit carry")
        if (shipsLost > 0xFFFF) {
            assertTrue(romanLost > 0xFFFF, "Roman ship losses with legion aboard should update CAREER_ROMAN_LOST")
        }
        if (shipsSunk > 0xFFFF) {
            assertTrue(enemyLost > 0xFFFF, "Enemy ship losses with army aboard should update CAREER_ENEMY_LOST")
        }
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
    fun fleetRollExactRngDrawCountAndNoFlagshipTable() {
        val ds = testDs()
        val gs = GameState(ds)
        val sim = makeSim(ds, player = 0, ai = 3)
        // Player: 1 Tri, 2 Quin, 0 Gal (3 ships), legion 0 with 501 men (2 draws: s=0, s=500)
        gs.setShips(0, 0, 1)
        gs.setShips(0, 1, 2)
        gs.setShips(0, 2, 0)
        gs.setFleetLegion(0, 0)
        gs.setInfantry(0, 501)
        gs.setCavalry(0, 0)
        // Enemy: 2 Gal (kind 2), no army (0 draws)
        gs.setShips(3, 0, 0)
        gs.setShips(3, 1, 0)
        gs.setShips(3, 2, 2)
        gs.setFleetLegion(3, NONE)
        ds.setNavalKind(0, 2)
        ds.setNavalKind(1, 1)
        ds.setNavalHull(0, 0) // no flagship -> uses 99CE table, extra rolls thresh = 0/4 = 0
        ds.setNavalHull(1, 0) // no flagship -> uses 99C8 table, extra rolls thresh = 0/4 = 0
        ds.w8(NAVAL_DIFFICULTY, 3) // extra Rome rolls = DS:99D4[3] = 2

        sim.rng.seed(0x1111, 0x2222)
        val expectedRng = Rng(testDs()).apply { seed(0x1111, 0x2222) }
        // Exact draw count: 2 (legion) + 3 (player ships) + 2 (extra Rome) + 0 (no enemy army) + 2 (enemy ships) + 4 (extra enemy) = 13
        repeat(13) { expectedRng.next(100) }

        val done = sim.fleetRoll()
        assertFalse(done)
        assertEquals(expectedRng.state(), sim.rng.state())
    }
}
