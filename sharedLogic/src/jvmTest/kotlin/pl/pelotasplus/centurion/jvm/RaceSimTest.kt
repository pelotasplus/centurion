package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.PcKeyboard
import pl.pelotasplus.centurion.race.DustDrawDot
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.F_LAPS
import pl.pelotasplus.centurion.race.F_SPD
import pl.pelotasplus.centurion.race.HOLD_N
import pl.pelotasplus.centurion.race.HOLD_ORD
import pl.pelotasplus.centurion.race.MED_SEQ0_FRAMES
import pl.pelotasplus.centurion.race.MED_SEQ0_XY
import pl.pelotasplus.centurion.race.MED_SEQ1_FRAMES
import pl.pelotasplus.centurion.race.MED_SEQ1_XY
import pl.pelotasplus.centurion.race.MOUSE_DIR_BITS
import pl.pelotasplus.centurion.race.MOUSE_PREV_X
import pl.pelotasplus.centurion.race.MOUSE_PREV_Y
import pl.pelotasplus.centurion.race.MedicsFrameSnapshot
import pl.pelotasplus.centurion.race.NODE_CHILD
import pl.pelotasplus.centurion.race.NODE_DX
import pl.pelotasplus.centurion.race.NODE_FRAME
import pl.pelotasplus.centurion.race.NODE_FRAMES
import pl.pelotasplus.centurion.race.NODE_NEXT
import pl.pelotasplus.centurion.race.NODE_OFFS
import pl.pelotasplus.centurion.race.NODE_SPRITE
import pl.pelotasplus.centurion.race.NODE_TICK
import pl.pelotasplus.centurion.race.NODE_VISIBLE
import pl.pelotasplus.centurion.race.RACE_AITGT
import pl.pelotasplus.centurion.race.RACE_BET
import pl.pelotasplus.centurion.race.RACE_CONT
import pl.pelotasplus.centurion.race.RACE_DUST
import pl.pelotasplus.centurion.race.RACE_DUST_ACC
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_FULL_RECT
import pl.pelotasplus.centurion.race.RACE_LEAD
import pl.pelotasplus.centurion.race.RACE_MED_PTR
import pl.pelotasplus.centurion.race.RACE_MSG_PTRS
import pl.pelotasplus.centurion.race.RACE_OTHERS
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.RACE_SHEET_PTR
import pl.pelotasplus.centurion.race.RACE_SKILL
import pl.pelotasplus.centurion.race.RACE_SKILL_BASE
import pl.pelotasplus.centurion.race.RACE_STACK_GARBAGE
import pl.pelotasplus.centurion.race.RACE_TEMPER
import pl.pelotasplus.centurion.race.RACE_TREES
import pl.pelotasplus.centurion.race.RACE_VIEW_RECT
import pl.pelotasplus.centurion.race.RACE_VIS
import pl.pelotasplus.centurion.race.RaceOutcome
import pl.pelotasplus.centurion.race.RaceSim
import pl.pelotasplus.centurion.race.T_HIT_C
import pl.pelotasplus.centurion.race.T_HIT_H
import pl.pelotasplus.centurion.race.T_HORSE
import pl.pelotasplus.centurion.race.T_ODDS
import pl.pelotasplus.centurion.race.T_PLACE_S
import pl.pelotasplus.centurion.race.T_RAM
import pl.pelotasplus.centurion.race.T_RECTS
import pl.pelotasplus.centurion.race.T_TURNLOSS
import pl.pelotasplus.centurion.race.TreeDrawSprite
import pl.pelotasplus.centurion.race.raceAcc
import pl.pelotasplus.centurion.race.raceAct
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceFin
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceLap
import pl.pelotasplus.centurion.race.raceLat
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.racePos
import pl.pelotasplus.centurion.race.racePrevPos
import pl.pelotasplus.centurion.race.raceRegen
import pl.pelotasplus.centurion.race.raceSkid
import pl.pelotasplus.centurion.race.raceSpd
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.raceVel
import pl.pelotasplus.centurion.race.raceVy
import pl.pelotasplus.centurion.race.raceWrk
import pl.pelotasplus.centurion.race.setRaceAcc
import pl.pelotasplus.centurion.race.setRaceAct
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.race.setRaceFin
import pl.pelotasplus.centurion.race.setRaceHorse
import pl.pelotasplus.centurion.race.setRaceLap
import pl.pelotasplus.centurion.race.setRaceLat
import pl.pelotasplus.centurion.race.setRaceOrder
import pl.pelotasplus.centurion.race.setRacePos
import pl.pelotasplus.centurion.race.setRacePrevPos
import pl.pelotasplus.centurion.race.setRaceProv
import pl.pelotasplus.centurion.race.setRaceRegen
import pl.pelotasplus.centurion.race.setRaceSkid
import pl.pelotasplus.centurion.race.setRaceSpd
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.race.setRaceTop
import pl.pelotasplus.centurion.race.setRaceType
import pl.pelotasplus.centurion.race.setRaceVel
import pl.pelotasplus.centurion.race.setRaceVy
import pl.pelotasplus.centurion.race.setRaceWrk
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CAREER_BETS
import pl.pelotasplus.centurion.strategic.CAREER_RACES_WON
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [RaceSim] against vectors worked out by hand from `ov4` in the listing and `docs/quirks.md`; no game data needed.
 * Dice: the RNG starts at 0000/0000, so `rand(n)` is `RAW[k] * n >> 16` for the k-th draw.
 */
class RaceSimTest {
    /** `A xor B` of the first draws from 0000/0000, from a separate Python LCG. */
    private val raw = intArrayOf(
        0x61B2, 0xA1F2, 0x8BC4, 0xD5F4, 0xCE0E, 0x3066, 0x1E00, 0xADA8, 0x2F2A, 0xC35A,
        0x9B1C, 0x4B5C, 0xC706, 0x850E, 0x9358, 0x9050, 0xEEA2, 0x7122, 0x2D54, 0x7404,
        0x913E, 0xD896, 0xA290, 0x0E78, 0x411A, 0xF00A, 0xF3EC, 0x7AEC, 0x0636, 0x5D3E,
    )

    /** Heap address of chariot i's tree: horses, body, wreck, thrown driver; four driver poses under the body. */
    private fun node(i: Int, k: Int) = 0xD000 + 0x100 * i + 0x10 * k
    private fun pose(i: Int, k: Int) = node(i, 4 + k)

    private class Race {
        val ds = DsImage()
        val rng = Rng(ds)
        val mouse = MouseDriver(ds)
        val keyboard = PcKeyboard(ds)
        val sim = RaceSim(ds, rng, mouse, keyboard)
        val s = GameState(ds)

        /** The number of draws since 0000/0000. */
        fun draws(): Int {
            val probe = Rng(DsImage())
            repeat(1000) {
                if (probe.state() == rng.state()) return it
                probe.next(1)
            }
            error("RNG off its sequence")
        }

        fun skipDraws(n: Int) = repeat(n) { rng.next(1) }
    }

    private fun DsImage.words(at: Int, vararg v: Int) = v.forEachIndexed { k, x -> w16(at + 2 * k, x) }
    private fun DsImage.bytes(at: Int, vararg v: Int) = v.forEachIndexed { k, x -> w8(at + k, x) }
    private fun DsImage.wordsAt(at: Int, n: Int) = List(n) { u16(at + 2 * it) }
    private fun DsImage.bytesAt(at: Int, n: Int) = List(n) { u8(at + it) }

    /** All four on the start line in their own lanes, apart from each other; tables as in OVL0. */
    private fun race(block: Race.() -> Unit = {}) = Race().apply {
        ds.bytes(T_HORSE, 40, 30, 20)
        ds.bytes(T_RAM, 20, 33, 50)
        ds.bytes(T_ODDS, 1, 2, 3)
        ds.bytes(T_TURNLOSS, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 55, 60, 65, 70, 75, 75, 75, 75, 75, 75)
        ds.words(
            T_RECTS, 42, 0, 45, 31, 42, 31, 45, 46, -4, 31, -1, 46, -4, 0, -1, 31, 0, -2, 41, -1, 0, 47, 41, 48,
        )
        ds.words(T_HIT_H, 0, 0, 41, 31)
        ds.words(T_HIT_C, 0, 31, 41, 46)
        ds.bytes(T_PLACE_S, 8, 4, 0, -2)
        ds.words(RACE_VIEW_RECT, 0, 61, 319, 170)
        ds.words(RACE_FULL_RECT, 0, 0, 319, 199)
        ds.w16(RACE_SHEET_PTR, 0x4AD1)
        for (i in 0..3) {
            ds.w16(RACE_TREES + 2 * i, node(i, 0))
            for (k in 0..7) {
                val at = node(i, k)
                ds.w16(at + NODE_NEXT, if (k == 3 || k == 7) 0 else at + 0x10)
                ds.w16(at + NODE_SPRITE, 0x4AD1 + 14 * 10 * k)
                ds.w16(at + NODE_OFFS, 0xC800)
                ds.bytes(at + NODE_FRAMES, 4, 0, 0, 1)
            }
            ds.w16(node(i, 1) + NODE_CHILD, pose(i, 0))
            for (at in listOf(node(i, 0), node(i, 1), pose(i, 0))) ds.w16(at + NODE_VISIBLE, 0xFFFF)
            ds.setRaceAct(i, 0xFFFF)
            ds.setRaceType(i, 2)
            ds.setRaceTop(i, 100)
            ds.setRaceSpd(i, 40)
            ds.setRaceVel(i, 30)
            ds.setRaceHorse(i, 20)
            ds.setRaceCdmg(i, 20)
            ds.setRaceLap(i, -1)
            ds.setRaceAcc(i, 0x4074)
            ds.setRacePrevPos(i, 0xDC)
            ds.setRacePos(i, 0xDC)
            ds.setRaceFin(i, 0xFFFF)
            ds.setRaceLat(i, 70 * i)
            ds.setRaceVy(i, 100)
        }
        for (k in 0 until 10) ds.words(RACE_DUST + 6 * k, 5, 50, 1)
        ds.w8(RACE_LEAD, 0xFF)
        ds.words(MouseDriver.PRESENT, 0xFFFF, 0, 0, 319, 199)
        ds.words(MOUSE_PREV_X, 160, 100)
        mouse.setPosition(160, 100)
        rng.seed(0, 0)
        block()
    }

    private fun onRace(block: Race.() -> Unit) {
        race(block)
    }

    private fun Race.only(vararg active: Int) = (0..3).forEach { ds.setRaceAct(it, if (it in active) 0xFFFF else 0) }
    private fun Race.place(i: Int, lat: Int, vy: Int) { ds.setRaceLat(i, lat); ds.setRaceVy(i, vy) }

    // ------------------------------------------------------------------ Q-RACE-01

    @Test
    fun Q_RACE_01_contactsIntraTableAndRect5Spill() {
        race {
            only(1, 2)
            place(0, 0, 0)
            for (j in 1..2) place(j, 4, -20)
            for (k in 0 until 12) ds.w8(RACE_CONT + k, 0xEE)
            sim.contacts(0)
            // Rect 0 takes four entries, two of them in rect 1's place; rect 4 sees only horses.
            assertEquals(listOf(0x11, 0x21, 0x12, 0x22, 0, 0, 0, 0, 0x11, 0x12, 0, 0), ds.bytesAt(RACE_CONT, 12))
        }
        race {
            place(0, 0, 0)
            for (j in 1..3) place(j, 0, 17)
            sim.contacts(0)
            assertEquals(listOf(0x11, 0x21, 0x12, 0x22, 0x13, 0x23), ds.bytesAt(RACE_CONT + 10, 6))
            assertEquals(0x12, ds.u8(RACE_LEAD))
            assertEquals(0x2313, ds.u16(RACE_MED_PTR))
        }
    }

    /** The spilled LEAD (12h) is what the same frame's lap test reads: 0 is not above it. */
    @Test
    fun Q_RACE_01_spilledLeadIsSeenByTheLapTest() = onRace {
        for (i in 0..3) { ds.setRacePos(i, 367); ds.setRaceAcc(i, 0) }
        ds.setRaceAcc(0, 27590)
        place(0, 0, 0)
        for (j in 1..3) { place(j, 0, 17); ds.setRaceVel(j, 0) }
        sim.stepTrack()
        assertEquals(0, ds.raceLap(0))
        assertEquals(0x12, ds.u8(RACE_LEAD))
        assertEquals(0, ds.u16(F_LAPS))
    }

    /** `017f:817C`: edges touch (`jge`), coordinates are signed, the last intersection stays at DS:9AE8. */
    @Test
    fun contactsAreInclusiveAndSigned() {
        fun rect0(lat: Int) = race { only(1); place(0, -100, -50); place(1, lat, -50); sim.contacts(0) }.ds.u8(RACE_CONT)
        assertEquals(0x11, rect0(-100 + 45))
        assertEquals(0, rect0(-100 + 46))
        assertEquals(0x11, rect0(-100 + 42 - 41))
        assertEquals(0, rect0(-100 + 42 - 42))
        // Last tested: chariot 1's chariot box (0, 31, 41, 46) against rect 5 (0, 47, 41, 48).
        val r = race { only(1); place(0, 0, 0); place(1, 0, 0); sim.contacts(0) }
        assertEquals(listOf(0, 47, 41, 46), r.ds.wordsAt(0x9AE8, 4))
    }

    // ------------------------------------------------------------------ Q-RACE-02

    @Test
    fun Q_RACE_02_wreckChecksPlayerSpdUnsigned() {
        fun spd(own: Int, player: Int) = race {
            ds.w16(RACE_VIS, 0xFFFF)
            ds.setRaceWrk(0, 5)
            ds.setRaceSpd(0, own)
            ds.setRaceSpd(3, player)
            sim.wreck(0)
            assertEquals(6, ds.raceWrk(0))
        }.let { it.ds.raceSpd(0) to it.draws() }
        // Braking stops at 20, so the register's 20 stays 20; the lash would give 33.
        assertEquals(20 to 1, spd(20, 80))
        assertEquals(85 to 1, spd(90, 80))
        assertEquals(85 to 1, spd(90, 0x80))
        assertEquals(103 to 2, spd(90, 70))
        assertEquals(85 to 1, spd(90, 71))
    }

    @Test
    fun Q_RACE_02_lashOnHorsesMisindexesC3E8AndC344() {
        race {
            ds.w8(RACE_CONT, 0x11)
            ds.w16(RACE_FRAMES, 123)
            sim.lash(0, 0)
            assertEquals(0x14, ds.u8(0xC3FA)) // 0 + 3, raised to 20
            assertEquals(123, ds.u16(0xC346))
            assertEquals(0, ds.raceRegen(1))
            assertEquals(40, ds.raceSpd(1))
            assertEquals(19, ds.raceHorse(1))
            assertEquals(1, draws())
        }
        race {
            ds.w8(RACE_CONT, 0x11)
            ds.w8(0xC3FA, 0xFE)
            skipDraws(2) // the third draw is rand(10) = 5: FEh + 5 = 3
            sim.lash(0, 0)
            assertEquals(0x14, ds.u8(0xC3FA))
        }
        race {
            ds.w8(RACE_CONT, 0x11)
            ds.w8(0xC3FA, 0x80)
            sim.lash(0, 0)
            assertEquals(0x83, ds.u8(0xC3FA)) // the floor is unsigned
        }
        race {
            ds.w8(RACE_CONT, 0x13)
            sim.lash(0, 0)
            assertEquals(0x14, ds.u8(0xC3E8 + 18 * 3))
            assertEquals(0, ds.u16(F_SPD))
            assertEquals(0xFFFF, ds.u16(F_HORSE))
        }
    }

    /** `ov4:B8E9..B8F6`: the first entry, unless it is a chariot and the second is horses. */
    @Test
    fun lashPicksTheContactByItsBits() {
        race {
            ds.bytes(RACE_CONT + 6, 0x21, 0x12)
            sim.lash(0, 3)
            assertEquals(listOf(20, 19), listOf(ds.raceCdmg(1), ds.raceHorse(2)))
        }
        race {
            ds.bytes(RACE_CONT + 6, 0x11, 0x21)
            sim.lash(0, 3)
            assertEquals(listOf(20, 19), listOf(ds.raceCdmg(1), ds.raceHorse(1)))
        }
        race {
            ds.bytes(RACE_CONT + 6, 0x21, 0x22)
            sim.lash(0, 3)
            assertEquals(listOf(19, 20), listOf(ds.raceCdmg(1), ds.raceCdmg(2)))
            assertEquals(0, draws())
        }
        race { sim.lash(0, 3); assertEquals(0, draws()) }
    }

    @Test
    fun Q_RACE_02_bumpOnEmptyRectRamsChariot0() {
        race {
            sim.bump(1, 1) // 38 < 50, 63 > 50
            assertEquals(2, draws())
            assertEquals(19, ds.raceHorse(0))
            assertEquals(20, ds.raceCdmg(0))
        }
        race {
            ds.setRaceType(1, 0)
            sim.bump(1, 1) // 38 and 63 miss a 20 % chance
            assertEquals(2, draws())
            assertEquals(20, ds.raceHorse(0))
        }
        race { only(0); sim.bump(1, 1); assertEquals(0, draws()) }
    }

    /** `ov4:B9F3` `jbe`: a chance equal to the roll misses. Horses first, chariot second: the chariot is hit. */
    @Test
    fun bumpHitsTheChariotByTheNumberOfHits() {
        race {
            ds.bytes(RACE_CONT + 2, 0x12, 0x20)
            ds.w8(T_RAM + 2, 64)
            sim.bump(1, 1)
            assertEquals(listOf(18, 20), listOf(ds.raceCdmg(0), ds.raceHorse(2)))
        }
        race {
            ds.bytes(RACE_CONT + 2, 0x22, 0)
            ds.w8(T_RAM + 2, 38)
            sim.bump(1, 1)
            assertEquals(20, ds.raceCdmg(2))
        }
    }

    // ------------------------------------------------------------------ damage, speed, steering

    @Test
    fun chariotDamageIsSignedAndWrecksAtZero() {
        fun hit(cdmg: Int, n: Int, state: Int = 0) = race {
            ds.setRaceCdmg(3, cdmg); ds.setRaceState(3, state)
            sim.hitChariot(3, n)
            assertEquals(0xFFFF, ds.u16(F_CDMG))
        }.ds.let { it.raceCdmg(3) to it.raceOrder(3) }
        assertEquals(1 to 0, hit(3, 2))
        assertEquals(0 to 0xB, hit(2, 2))
        assertEquals(0 to 0xB, hit(0x80, 1)) // -128 is not above 1
        assertEquals(0 to 0, hit(1, 2, state = 0xB))
        race { sim.hitChariot(1, 1); assertEquals(0, ds.u16(F_CDMG)) }
    }

    @Test
    fun horseDamageIsSignedAndCapsSpeedUnsigned() {
        fun hit(horse: Int, top: Int, spd: Int) = race {
            ds.setRaceHorse(3, horse); ds.setRaceTop(3, top); ds.setRaceSpd(3, spd)
            sim.hitHorses(3, 1)
            assertEquals(0xFFFF, ds.u16(F_HORSE))
        }.ds.let { it.raceHorse(3) to it.raceSpd(3) }
        assertEquals(4 to 100, hit(5, 100, 120))
        assertEquals(0 to 40, hit(1, 100, 40))
        assertEquals(0 to 100, hit(0xFF, 100, 0x90)) // -1 -> 0; 90h is fast, not negative
    }

    @Test
    fun speedStepsAndTheirContactGates() {
        race { assertTrue(sim.faster(3, 13)); assertEquals(53, ds.raceSpd(3)); assertEquals(0xFFFF, ds.u16(F_SPD)) }
        race { ds.setRaceSpd(0, 5); sim.faster(0, 3); assertEquals(20, ds.raceSpd(0)); assertEquals(0, ds.u16(F_SPD)) }
        race { ds.setRaceSpd(0, 250); sim.faster(0, 10); assertEquals(4, ds.raceSpd(0)) } // tested as a word, kept as a byte
        race { ds.w8(RACE_CONT + 8, 0x11); assertFalse(sim.faster(0, 10)); assertEquals(40, ds.raceSpd(0)) }
        race { assertTrue(sim.brake(0)); assertEquals(35, ds.raceSpd(0)) }
        race { ds.setRaceSpd(0, 3); sim.brake(0); assertEquals(20, ds.raceSpd(0)) } // -2 < 20, signed
        race { ds.w8(RACE_CONT + 10, 0x11); assertFalse(sim.brake(0)); assertEquals(40, ds.raceSpd(0)) }
    }

    @Test
    fun steeringStopsAtTheRails() {
        race { ds.setRaceLat(0, 0x117); assertTrue(sim.steerOut(0)); assertEquals(0x118, ds.raceLat(0)) }
        race { ds.setRaceLat(0, 1); assertTrue(sim.steerIn(0)); assertEquals(0, ds.raceLat(0)) }
        for (k in 0..3) race {
            ds.w8(RACE_CONT + 2 * k, 0x11)
            ds.setRaceLat(0, 50)
            assertEquals(k > 1, sim.steerOut(0))
            assertEquals(k < 2, sim.steerIn(0))
        }
    }

    // ------------------------------------------------------------------ Q-RACE-03

    @Test
    fun Q_RACE_03_aiCruiseDependsOnCbaa() {
        fun cruise(cbaa: Int, spd: Int) = race {
            only(0)
            for (i in 0..3) { ds.setRaceLap(i, 0); ds.setRacePrevPos(i, 0x40); ds.setRacePos(i, 0xDC) }
            ds.setRaceTop(0, 0x6E)
            ds.setRaceSpd(0, spd)
            ds.w8(HOLD_ORD, 0xFF)
            ds.w16(RACE_STACK_GARBAGE, cbaa)
            sim.ai()
        }.let { listOf(it.ds.raceOrder(0), it.ds.u8(HOLD_ORD), it.ds.u8(HOLD_N), it.draws()) }
        // POS DCh is past the turn; rand(10) = 3 steers in.
        assertEquals(listOf(9, 9, 0x19, 1), cruise(0, 0x78))
        assertEquals(listOf(1, 0, 0, 0), cruise(0, 0x77))
        assertEquals(listOf(1, 0, 0, 0), cruise(0xFFFF, 0x78))
    }

    /** `ov4:DBF8..DC1E`: out above 6, in above 2, else straight on; each held for 25 frames. */
    @Test
    fun aiCruiseRollThresholds() {
        fun cruise(roll: Int) = race {
            only(0)
            for (i in 0..3) { ds.setRaceLap(i, 0); ds.setRacePrevPos(i, 0x40) }
            ds.setRaceTop(0, 100)
            ds.setRaceSpd(0, 110)
            ds.setRaceOrder(0, 0xEE)
            ds.w8(HOLD_ORD, 0xEE)
            val skip = generateSequence(0) { it + 1 }.first { n ->
                Rng(DsImage()).run { repeat(n) { next(1) }; next(10) } == roll
            }
            skipDraws(skip)
            sim.ai()
            assertEquals(skip + 1, draws())
        }.ds.let { listOf(it.raceOrder(0), it.u8(HOLD_ORD), it.u8(HOLD_N)) }
        for (roll in 0..2) assertEquals(listOf(0, 0, 0x19), cruise(roll), "roll $roll")
        for (roll in 3..6) assertEquals(listOf(9, 9, 0x19), cruise(roll), "roll $roll")
        for (roll in 7..9) assertEquals(listOf(0xA, 0xA, 0x19), cruise(roll), "roll $roll")
    }

    /** `race.py cruise` on the capture itself. */
    @Test
    fun Q_RACE_03_aiCruiseOnSlice14Race3() {
        val re = TestData.reDirOrSkip() ?: return
        val frame0 = File(re, "captures/slice14/race3/frame0.bin").readBytes()
        fun cruise(cbaa: Int, spd: Int): List<Int> {
            val ds = DsImage(frame0.copyOf())
            for (i in 0..3) {
                ds.setRaceAct(i, 0); ds.setRaceLat(i, 0); ds.setRaceVy(i, 0); ds.setRaceLap(i, 0)
                ds.setRacePrevPos(i, 0x40); ds.w8(HOLD_N + i, 0); ds.w8(HOLD_ORD + i, 0xFF)
            }
            ds.setRaceAct(0, 1); ds.setRaceState(0, 0); ds.setRaceTop(0, 0x6E); ds.setRaceSpd(0, spd)
            ds.w16(RACE_STACK_GARBAGE, cbaa)
            RaceSim(ds, Rng(ds), MouseDriver(ds), PcKeyboard(ds)).ai()
            return listOf(ds.raceOrder(0), ds.u8(HOLD_N))
        }
        assertEquals(listOf(9, 0x19), cruise(0, 0x78))
        assertEquals(listOf(1, 0), cruise(0, 0x77))
        assertEquals(listOf(1, 0), cruise(0xFFFF, 0x78))
    }

    /** `cbaa.jsonl`: frame 0 finds 0 and leaves DCh; the panel then leaves one of its three stack words. */
    @Test
    fun Q_RACE_03_leaderDistanceStaysOnTheStackAndThePanelOverwritesIt() {
        race { sim.ai(); assertEquals(0xDC, ds.u16(RACE_STACK_GARBAGE)) }
        fun panel(state: Int, vararg flags: Int) = race {
            ds.setRaceState(3, state)
            ds.w16(RACE_STACK_GARBAGE, 0x1234)
            flags.forEach { ds.w16(it, 0xFFFF) }
            sim.updatePanelStackWord()
            assertEquals(listOf(0, 0, 0, 0), listOf(F_CDMG, F_HORSE, F_SPD, F_LAPS).map(ds::u16))
        }.ds.u16(RACE_STACK_GARBAGE)
        assertEquals(0xD499, panel(0))
        assertEquals(0xD499, panel(0, F_SPD))
        assertEquals(0xCBBA, panel(0, F_HORSE))
        assertEquals(0xCBBA, panel(0, F_CDMG))
        assertEquals(0xCBB6, panel(0, F_HORSE, F_LAPS))
        assertEquals(0xCBB6, panel(5, F_LAPS))
        assertEquals(0x0FE2, panel(5, F_HORSE, F_CDMG))
        race {
            sim.downStackWord = 0x197
            ds.setRaceState(3, 5)
            ds.w16(F_HORSE, 0xFFFF)
            sim.updatePanelStackWord(clearFlags = false)
            assertEquals(0x197, ds.u16(RACE_STACK_GARBAGE))
            assertEquals(0xFFFF, ds.u16(F_HORSE))
        }
    }

    // ------------------------------------------------------------------ the opponents

    @Test
    fun aiHoldsItsOrderUntilTheCountRunsOut() {
        fun hold(n: Int) = race { only(0); ds.w8(HOLD_N, n); ds.w8(HOLD_ORD, 9); sim.ai() }
            .ds.let { listOf(it.raceOrder(0), it.u8(HOLD_ORD), it.u8(HOLD_N)) }
        assertEquals(listOf(9, 9, 1), hold(2))
        assertEquals(listOf(0, 0, 0), hold(1))
    }

    @Test
    fun aiReactsToThePlayerBesideIt() {
        fun beside(playerLat: Int, playerVy: Int) = race {
            only(0, 3)
            ds.w16(RACE_STACK_GARBAGE, 0xFFFF)
            place(0, 100, 100); place(3, playerLat, playerVy)
            sim.ai()
        }.ds.let { listOf(it.raceOrder(0), it.u8(HOLD_ORD), it.u8(HOLD_N)) }
        assertEquals(listOf(0xA, 0xA, 0x19), beside(144, 100)) // outside, at its chariot: push out
        assertEquals(listOf(3, 0, 0x19), beside(144, 60))      // outside, at its horses: lash
        assertEquals(listOf(9, 9, 0x19), beside(56, 100))      // inside
        assertEquals(listOf(2, 0, 0x19), beside(56, 60))
        assertEquals(listOf(0xA, 0xA, 0x19), beside(100, 53))  // ahead: round the outside from an inner lane
    }

    /**
     * Chariots 1 and 2 fill rect 1 outside, so the player there runs on into rect 2 inside (Q-RACE-01) and is on both
     * sides at once: the outside is asked first (`ov4:DBC5`, then `DBCD`), and lashes at rect 0 (`DDE8..DE06`).
     */
    @Test
    fun aiAsksForThePlayerOutsideBeforeInside() = onRace {
        ds.w16(RACE_STACK_GARBAGE, 0xFFFF)
        place(0, 100, 100); place(1, 144, 140); place(2, 144, 140); place(3, 144, 100)
        sim.ai()
        assertEquals(listOf(3, 0, 0x19), listOf(ds.raceOrder(0), ds.u8(HOLD_ORD), ds.u8(HOLD_N)))
        sim.contacts(0) // ai() went on to the other chariots
        assertEquals(listOf(0x13, 0x23, 0x11, 0x12, 0x13, 0x23), ds.bytesAt(RACE_CONT, 6))
    }

    @Test
    fun aiBrakesForTheFallenPlayerOnlyWhenBehind() {
        fun order(cbaa: Int) = race {
            only(0, 3); ds.setRaceState(3, 5); ds.w16(RACE_STACK_GARBAGE, cbaa); sim.ai()
        }.ds.raceOrder(0)
        assertEquals(8, order(0xFFFF))
        assertEquals(1, order(0))
    }

    /** SKILL 80, roll 38: r = -42. rand(42) = 26 on the limit 56, less a share of 42 by temper. */
    @Test
    fun aiTurnSpeedByDifficultyAndTemper() {
        fun turn(difficulty: Int, temper: Int, skill: Int = 80, spd: Int = 100, skip: Int = 0) = race {
            only(0)
            ds.setRacePos(0, 5)
            ds.w8(LEVELS + 1, difficulty)
            ds.w8(RACE_TEMPER, temper)
            ds.w8(RACE_SKILL, skill)
            ds.setRaceSpd(0, spd)
            skipDraws(skip)
            sim.ai()
        }.let { listOf(it.ds.u8(RACE_AITGT), it.ds.raceSpd(0), it.ds.raceOrder(0), it.draws() - skip) }
        assertEquals(listOf(72, 72, 0, 2), turn(0, 0))
        assertEquals(listOf(61, 61, 0, 2), turn(0, 1))
        assertEquals(listOf(51, 51, 0, 2), turn(0, 2))
        assertEquals(listOf(56, 56, 0, 1), turn(0, 0, skill = 38))
        assertEquals(listOf(77, 77, 0, 3), turn(1, 0))
        assertEquals(listOf(72, 72, 0, 3), turn(1, 1))
        assertEquals(listOf(67, 67, 0, 3), turn(1, 2))
        assertEquals(listOf(56, 56, 9, 2), turn(1, 0, skill = 0, skip = 4))
        assertEquals(listOf(56, 56, 0, 2), turn(2, 0))
        assertEquals(listOf(56, 56, 9, 2), turn(2, 0, skip = 5))
        assertEquals(listOf(56, 56, 0, 2), turn(3, 0))
        assertEquals(listOf(56, 56, 9, 2), turn(3, 0, skip = 4))
        assertEquals(20, turn(3, 0, spd = 5)[1])
        assertEquals(56, turn(3, 0, spd = 0x90)[1]) // unsigned
    }

    /** `ov4:DB82`: lanes 16 and 17, against the outer rail, count as 15. */
    @Test
    fun aiTurnLimitStopsAtLane15() {
        fun target(lat: Int) = race {
            only(0)
            ds.setRacePos(0, 5); ds.setRaceLat(0, lat); ds.w8(LEVELS + 1, 3)
            sim.ai()
        }.ds.u8(RACE_AITGT)
        assertEquals(listOf(112, 116, 116, 116), listOf(target(0xEF), target(0xF0), target(0x100), target(0x118)))
    }

    // ------------------------------------------------------------------ Q-RACE-04

    @Test
    fun Q_RACE_04_equalAccTieAlwaysSwapsAndStepsRng() {
        fun sort(fin: IntArray, acc: IntArray) = race {
            for (i in 0..3) { ds.setRaceFin(i, fin[i]); ds.setRaceAcc(i, acc[i]) }
        }.let { it.sim.sortOrder().toList() to it.rng.state() }
        val late = intArrayOf(100, 100, 100, 0xFFFF)
        assertEquals(listOf(1, 0, 2, 3) to (0xF729 to 0x7CED), sort(late, intArrayOf(500, 500, 500, 0)))
        assertEquals(
            listOf(1, 3, 2, 0) to (0xE216 to 0xD270), sort(intArrayOf(100, 100, 100, 100), intArrayOf(500, 500, 500, 500)),
        )
        assertEquals(listOf(1, 2, 0, 3) to (0 to 0), sort(late, intArrayOf(500, 700, 600, 0)))
        // FIN and ACC are unsigned.
        assertEquals(listOf(1, 0, 2, 3), sort(intArrayOf(0x9000, 5, 0xFFFE, 0xFFFF), IntArray(4)).first)
        assertEquals(listOf(1, 0, 2, 3), sort(late, intArrayOf(5, 0x9000, 1, 0)).first)
    }

    private fun Race.result(place: Int): RaceOutcome {
        val order = (0..2).toMutableList().apply { add(place, 3) }.toIntArray()
        ds.setRaceFin(3, 900)
        return sim.applyResults(order)
    }

    @Test
    fun Q_RACE_04_difficultySkillBaseCurveAndSignedClamp() {
        fun base(start: Int, place: Int, difficulty: Int) = race {
            ds.w8(RACE_SKILL_BASE, start); ds.w8(LEVELS + 1, difficulty); result(place)
        }.ds.u8(RACE_SKILL_BASE)
        val expected = listOf(listOf(85, 91, 94, 88), listOf(81, 87, 90, 84), listOf(77, 83, 86, 80), listOf(75, 81, 84, 78))
        assertEquals(expected, (0..3).map { place -> (0..3).map { base(80, place, it) } })
        assertEquals(75, base(76, 3, 0))
        assertEquals(95, base(90, 0, 2))
        assertEquals(75, base(0xFE, 2, 3))
        assertEquals(75, base(0x7E, 1, 3)) // 126 + 4 = 82h, negative
    }

    @Test
    fun resultsByPlaceAtEachDifficulty() {
        for (difficulty in 0..3) for (place in 0..3) race {
            ds.w8(LEVELS + 1, difficulty)
            ds.setRaceType(3, 1) // odds 2
            ds.w16(RACE_BET, 30)
            s.treasury = 100; s.prestige = 50; s.popularity = 60
            ds.words(RACE_MSG_PTRS + 2, 0x847E, 0x8490, 0x84A4, 0x84B3, 0x84CE, 0x84F3)
            val out = result(place)
            val at = "place $place, difficulty $difficulty"
            assertEquals(listOf(190, 100, 100, 100)[place], s.treasury, at)
            assertEquals(listOf(60, 55, 51, 50)[place], s.prestige, at)
            assertEquals(listOf(61, 60, 60, 60)[place], s.popularity, at)
            assertEquals(listOf(1, 2, 3, 3)[place], ds.u8(T_ODDS + 1), at)
            assertEquals(listOf(90, 0, 0, 0)[place], ds.u16(CAREER_BETS), at)
            assertEquals(listOf(1, 0, 0, 0)[place], ds.u16(CAREER_RACES_WON), at)
            assertEquals(listOf(place, false, place == 0), listOf(out.playerPlace, out.playerFailed, out.wonParade), at)
            assertEquals(listOf(0x847E, 0x8490, 0x84A4, 0x84B3)[place], out.resultMessagePtr, at)
            assertEquals(0, draws(), at)
        }
    }

    @Test
    fun failedToFinishOnlyRaisesTheOdds() = onRace {
        ds.w8(RACE_SKILL_BASE, 80)
        ds.words(RACE_MSG_PTRS + 12, 0x84F3)
        s.treasury = 100; s.prestige = 50
        ds.w16(RACE_BET, 30)
        val out = sim.applyResults(intArrayOf(3, 0, 1, 2)) // everyone out: FIN is FFFF, the place does not count
        assertTrue(out.playerFailed)
        assertFalse(out.wonParade)
        assertEquals(0x84F3, out.resultMessagePtr)
        assertEquals(listOf(100, 50, 80, 4), listOf(s.treasury, s.prestige, ds.u8(RACE_SKILL_BASE), ds.u8(T_ODDS + 2)))
    }

    @Test
    fun oddsStayBetween1And5() {
        fun odds(start: Int, place: Int) = race { ds.w8(T_ODDS + 2, start); result(place) }.ds.u8(T_ODDS + 2)
        assertEquals(listOf(1, 1, 0), listOf(odds(2, 0), odds(1, 0), odds(0, 0)))
        assertEquals(listOf(5, 5, 6), listOf(odds(4, 3), odds(5, 3), odds(6, 2)))
        assertEquals(0x90, odds(0x90, 3)) // unsigned
    }

    @Test
    fun Q_RACE_04_firstPlacePayoutSignedImulCwdAndUnrestAndPopularity() {
        fun pay(bet: Int, odds: Int) = race {
            s.treasury = 100
            ds.words(CAREER_BETS, 20000, 0)
            ds.w16(RACE_BET, bet); ds.w8(T_ODDS + 2, odds)
            result(0)
        }.let { it.s.treasury to (it.ds.u16(CAREER_BETS) or (it.ds.u16(CAREER_BETS + 2) shl 16)) }
        assertEquals(180 to 20080, pay(20, 3))
        assertEquals(50100 to 4464, pay(10000, 4))
        race { s.popularity = 100; result(0); assertEquals(100, s.popularity) }
        race { s.popularity = 0xC8; result(0); assertEquals(100, s.popularity) } // cap 100 also pulls down

        fun unrest(start: Int, order0: Int) = race {
            ds.setRaceProv(0, 7)
            s.setUnrest(7, start)
            sim.applyResults(intArrayOf(order0, (1 - order0).coerceAtLeast(0), 2, if (order0 == 3) 1 else 3))
        }.s.unrest(7)
        assertEquals(20, unrest(30, 0))
        assertEquals(1, unrest(11, 0))
        assertEquals(1, unrest(10, 0))
        assertEquals(1, unrest(0xF0, 0)) // -16
        assertEquals(30, unrest(30, 3))
    }

    private fun Race.nearlyOver(playerState: Int = 0) {
        ds.w16(RACE_FRAMES, 199)
        for (i in 0..2) { ds.setRaceLap(i, 3); ds.setRaceState(i, 7) }
        ds.setRaceLap(3, 2); ds.setRaceState(3, playerState)
        ds.w8(RACE_LEAD, 3)
    }

    @Test
    fun Q_RACE_04_playerAloneRunningEndsRaceWithFramesPlus1() {
        race {
            nearlyOver(); sim.stepTrack()
            assertEquals(listOf(200, 0xFFFF, 201), listOf(ds.u16(RACE_FRAMES), ds.u16(RACE_OVER), ds.raceFin(3)))
        }
        race {
            nearlyOver(playerState = 0xB)
            ds.setRaceOrder(3, 0xB) // the fall keeps going until its last frame
            ds.w8(node(3, 1) + NODE_FRAME, 1)
            sim.stepTrack()
            assertEquals(listOf(0, 0xFFFF), listOf(ds.u16(RACE_OVER), ds.raceFin(3)))
        }
        race {
            nearlyOver(playerState = 5)
            ds.w16(node(3, 1) + NODE_VISIBLE, 0) // thrown: no order changes the state any more
            sim.stepTrack()
            assertEquals(listOf(0, 0xFFFF), listOf(ds.u16(RACE_OVER), ds.raceFin(3)))
        }
        race {
            nearlyOver(); ds.setRaceLap(0, 4); sim.stepTrack()
            assertEquals(0, ds.u16(RACE_OVER))
        }
    }

    /**
     * `ov4:B30F..B325`, `B66C`: orders are taken when the body is at frame 0, and then STATE 7 is lost: the race goes
     * on a frame and the finish is written again.
     */
    @Test
    fun finishIsLateByAFrameWhenAnOrderIsTaken() {
        fun finish(bodyFrame: Int) = race {
            ds.setRaceLap(3, 2); ds.w8(RACE_LEAD, 2)
            for (i in 0..3) ds.setRacePos(i, 367)
            ds.setRaceAcc(3, 27590)
            ds.w8(node(3, 1) + NODE_FRAME, bodyFrame)
            sim.stepTrack()
        }
        finish(1).run { assertEquals(listOf(0xFFFF, 1), listOf(ds.u16(RACE_OVER), ds.raceFin(3))) }
        finish(0).run {
            assertEquals(listOf(0, 1), listOf(ds.u16(RACE_OVER), ds.raceFin(3)))
            sim.stepTrack()
            assertEquals(listOf(0xFFFF, 2), listOf(ds.u16(RACE_OVER), ds.raceFin(3)))
        }
    }

    /** `ov4:B30F..B325` leaves out only STATE 7: the player's empty chariot can cross the line, be placed and be paid. */
    @Test
    fun playersWreckCrossingTheLineIsPlacedAndPaid() {
        fun finish(redFinished: Boolean) = race {
            ds.w16(RACE_FRAMES, 899)
            for (i in 0..2) { ds.setRaceLap(i, 2); ds.setRacePos(i, 300); ds.setRaceAcc(i, 300 * 75) }
            if (redFinished) { ds.setRaceLap(0, 3); ds.setRaceState(0, 7); ds.setRaceFin(0, 850) }
            ds.setRaceLap(3, 2); ds.setRacePos(3, 367); ds.setRaceAcc(3, 27590)
            ds.w8(RACE_LEAD, if (redFinished) 3 else 2)
            ds.setRaceState(3, 5); ds.setRaceOrder(3, 5); ds.setRaceWrk(3, 30)
            ds.w16(node(3, 1) + NODE_VISIBLE, 0); ds.w16(node(3, 3) + NODE_VISIBLE, 0xFFFF)
            s.treasury = 100; s.prestige = 50
            ds.w16(RACE_BET, 30)
            assertNull(sim.stepTrack().medicsSeq)
            assertEquals(listOf(7, 900, 0xFFFF, 30), listOf(ds.raceState(3), ds.raceFin(3), ds.u16(RACE_OVER), ds.raceWrk(3)))
        }
        finish(redFinished = false).run {
            val out = sim.applyResults(sim.sortOrder())
            assertEquals(listOf(0, false, true), listOf(out.playerPlace, out.playerFailed, out.wonParade))
            assertEquals(listOf(220, 60, 2), listOf(s.treasury, s.prestige, ds.u8(T_ODDS + 2))) // 3 to 1 on 30
        }
        finish(redFinished = true).run {
            val out = sim.applyResults(sim.sortOrder())
            assertEquals(listOf(1, false, false), listOf(out.playerPlace, out.playerFailed, out.wonParade))
            assertEquals(listOf(100, 55, 3), listOf(s.treasury, s.prestige, ds.u8(T_ODDS + 2)))
        }
    }

    /** `ov4:B30F` tests for lap 3 only: an opponent on lap 4 does not finish again. */
    @Test
    fun opponentPastTheLastLapKeepsItsFinish() = onRace {
        ds.w16(RACE_FRAMES, 899)
        ds.w8(RACE_LEAD, 4)
        ds.setRaceLap(0, 4); ds.setRaceFin(0, 500); ds.setRaceState(0, 1)
        ds.w8(node(0, 1) + NODE_FRAME, 1) // no order is taken, so STATE stays
        sim.stepTrack()
        assertEquals(listOf(500, 1), listOf(ds.raceFin(0), ds.raceState(0)))
    }

    @Test
    fun raceEndsWhenThePlayerIsOut() = onRace {
        only(0, 1)
        sim.stepTrack()
        assertEquals(listOf(0xFFFF, 0xFFFF), listOf(ds.u16(RACE_OVER), ds.raceFin(3)))
    }

    @Test
    fun Q_RACE_04_inputAsymmetriesNoMouseSticky8A9EAndMouseIgnoresState() {
        fun input(
            mouse: Boolean = false, bits: Int = 0, key: Char? = null, held: Int = 0, buttons: Int = 0, state: Int = 0,
            dx: Int = 0,
        ) = race {
            this.mouse.hostPresent = mouse
            ds.w16(MouseDriver.PRESENT, if (mouse) 0xFFFF else 0)
            for (b in 0..1) this.mouse.hostButton(b, buttons and (1 shl b) != 0)
            ds.w8(MOUSE_DIR_BITS, bits)
            this.mouse.hostDelta(dx, 0)
            key?.let { keyboard.press(0x2D, it.code, 0); keyboard.press(0x2D, it.code, 0) }
            ds.w8(HELD, held)
            ds.setRaceState(3, state)
            sim.readPlayerInput()
            assertEquals(0, keyboard.pending())
        }.ds.let { it.u8(MOUSE_DIR_BITS) to it.raceOrder(3) }
        assertEquals(2 to 9, input(bits = 2, key = 'x'))
        assertEquals(0 to 0, input(bits = 2))
        assertEquals(0 to 0, input(mouse = true, bits = 2, key = 'x'))
        assertEquals(4 to 0, input(held = 8, state = 1))
        assertEquals(0 to 1, input(mouse = true, buttons = 3, state = 1))
        assertEquals(0 to 2, input(mouse = true, buttons = 1))
        assertEquals(0 to 3, input(mouse = true, buttons = 2))
        assertEquals(4 to 3, input(held = 0x0B))
        assertEquals(4 to 1, input(held = 8))
        assertEquals(4 to 2, input(held = 0x0A))
        assertEquals(2 to 9, input(held = 3))
        assertEquals(1 to 0xA, input(held = 1))
        assertEquals(8 to 8, input(held = 4))
        assertEquals(0xA to 9, input(held = 6))
        assertEquals(1 to 2, input(mouse = true, held = 1, buttons = 1)) // the button beats steering
        // Up adds to the mouse's bits, and whips only in STATE 0; in any other the move or button stands (D009..D00E).
        assertEquals(5 to 1, input(mouse = true, held = 8, dx = 4))
        assertEquals(5 to 0xA, input(mouse = true, held = 8, dx = 4, state = 1))
        assertEquals(6 to 9, input(mouse = true, held = 8, dx = -4, state = 1))
        assertEquals(4 to 1, input(mouse = true, held = 8, buttons = 1))
        assertEquals(4 to 2, input(mouse = true, held = 8, buttons = 1, state = 1))
    }

    @Test
    fun inputIsIgnoredWhileCrashingButTheKeysAreStillEaten() {
        for (case in 0..2) race {
            repeat(3) { keyboard.press(0x2D, 'x'.code, 0) } // one is read, the rest flushed (CEDF)
            ds.w8(HELD, 2)
            ds.w8(MOUSE_DIR_BITS, 7)
            when (case) { 0 -> ds.setRaceAct(3, 0); 1 -> ds.setRaceState(3, 0xB); else -> ds.setRaceOrder(3, 0xB) }
            sim.readPlayerInput()
            assertEquals(0, keyboard.pending())
            assertEquals(7, ds.u8(MOUSE_DIR_BITS))
            assertEquals(if (case == 2) 0xB else 0, ds.raceOrder(3))
        }
    }

    /** More than 2 pixels, the longer axis; the vertical one wins a tie. */
    @Test
    fun mouseDeltaPicksOneAxis() {
        fun move(dx: Int, dy: Int) = race { mouse.hostDelta(dx, dy); sim.readPlayerInput() }.ds
            .let { listOf(it.u8(MOUSE_DIR_BITS), it.raceOrder(3), it.u16(MOUSE_PREV_X), it.u16(MOUSE_PREV_Y)) }
        assertEquals(listOf(1, 0xA, 163, 100), move(3, 0))
        assertEquals(listOf(0, 0, 162, 100), move(2, 0))
        assertEquals(listOf(2, 9, 157, 102), move(-3, 2))
        assertEquals(listOf(8, 8, 163, 103), move(3, 3))
        assertEquals(listOf(4, 0, 157, 97), move(-3, -3))
    }

    @Test
    fun Q_RACE_06_relativeMouseDeltaAfterCenterRecenterSteersLeft() = onRace {
        ds.w16(MOUSE_PREV_X, 298)
        mouse.hostMove(301, 100)
        sim.readPlayerInput()
        assertEquals(0xA, ds.raceOrder(3)) // this frame's move still counts
        assertEquals(listOf(160, 100), listOf(mouse.x, mouse.y))
        assertEquals(listOf(160, 100), ds.wordsAt(MOUSE_PREV_X, 2))
        mouse.hostDelta(-4, 0)
        sim.readPlayerInput()
        assertEquals(156, ds.u16(MouseDriver.POS_X))
        assertEquals(9, ds.raceOrder(3))
    }

    @Test
    fun mouseRecentersOnlyOutside20To300By20To180() {
        fun x(x: Int, y: Int) = race { mouse.hostMove(x, y); sim.readPlayerInput() }.mouse.x
        assertEquals(listOf(20, 300), listOf(x(20, 20), x(300, 180)))
        assertEquals(listOf(160, 160, 160, 160), listOf(x(19, 100), x(301, 100), x(50, 19), x(50, 181)))
    }

    // ------------------------------------------------------------------ sprite trees

    @Test
    fun Q_RACE_04_spriteTreeStepsWhenTickLeTpf() {
        fun step(tick: Int, tpf: Int, frame: Int = 0, frames: Int = 4) = race {
            ds.bytes(node(0, 3) + NODE_FRAMES, frames, frame, tick, tpf)
            ds.w16(node(0, 3) + NODE_VISIBLE, 1)
            sim.stepSpriteTree(node(0, 3), 0, 0)
        }.ds.let { it.u8(node(0, 3) + NODE_TICK) to it.u8(node(0, 3) + NODE_FRAME) }
        assertEquals(0 to 1, step(0, 2))
        assertEquals(0 to 1, step(0, 1))
        assertEquals(1 to 0, step(0, 0))
        assertEquals(0 to 0, step(0, 2, frame = 3))
        assertEquals(0 to 0x81, step(0, 2, frame = 0x80, frames = 0x90)) // unsigned
        assertEquals(0 to 1, step(0xFF, 0)) // the tick wraps
    }

    /** Drawn before stepping, parent before children; children hang on their parent, siblings do not. */
    @Test
    fun spriteTreeDrawsBeforeSteppingAtNestedOffsets() = onRace {
        ds.bytes(0xC800, 1, 2, -3, 4)
        ds.bytes(node(0, 1) + NODE_DX, 5, -6)
        ds.w8(node(0, 1) + NODE_FRAME, 1)
        ds.w16(pose(0, 2) + NODE_VISIBLE, 1)
        ds.w16(node(0, 3) + NODE_VISIBLE, 1)
        val drawn = sim.stepSpriteTree(node(0, 0), 100, -10)
        assertEquals(
            listOf(
                TreeDrawSprite(0, 101, -8),
                TreeDrawSprite(11, 102, -12),
                TreeDrawSprite(40, 103, -10),
                TreeDrawSprite(60, 103, -10),
                TreeDrawSprite(30, 101, -8),
            ),
            drawn,
        )
        assertEquals(1, ds.u8(node(0, 0) + NODE_FRAME))
        assertEquals(0, ds.u8(node(0, 2) + NODE_FRAME)) // hidden: not stepped
        assertEquals(0, ds.u8(pose(0, 1) + NODE_FRAME))
    }

    // ------------------------------------------------------------------ dust

    /** `ov4:B0E6..B10E`. The first dot alone would not tell rand(4Dh) from rand(4Eh); the second does. */
    @Test
    fun dustInitRollsColumnRowPattern() = onRace {
        sim.dustInit()
        assertEquals(30, draws())
        assertEquals(
            (0 until 30 step 3).flatMap { k ->
                listOf((raw[k] * 0x4D ushr 16) * 4 + 5, (raw[k + 1] * 0x6D ushr 16) + 0x2D, (raw[k + 2].toLong() * 0xFFFF ushr 16).toInt())
            },
            ds.wordsAt(RACE_DUST, 30),
        )
    }

    @Test
    fun dustIsDrawnBeforeItMoves() = onRace {
        ds.setRaceSpd(3, 0xF2) // unsigned
        ds.w16(RACE_DUST_ACC, 15)
        ds.words(RACE_DUST, 9, 0xAA - 15, 7)
        ds.words(RACE_DUST + 6, 13, 0xAA - 16, 8)
        ds.words(RACE_DUST + 12, 17, -16, 0xFFFE)
        val drawn = sim.stepDust(true)
        assertEquals(10, drawn.size)
        assertEquals(listOf(DustDrawDot(9, 155, 7), DustDrawDot(13, 154, 8), DustDrawDot(17, -16, 0xFFFE)), drawn.take(3))
        // 15 + 242 = 257: 16 rows, 1 left over. The first dot passes 170 and starts again.
        assertEquals(1, ds.u16(RACE_DUST_ACC))
        assertEquals(
            listOf((raw[0] * 0x4D ushr 16) * 4 + 5, 0x2D, (raw[1].toLong() * 0xFFFF ushr 16).toInt(), 13, 0xAA, 8, 17, 0, 0xFFFE),
            ds.wordsAt(RACE_DUST, 9),
        )
        assertEquals(2, draws())
        val standing = sim.stepDust(false)
        assertEquals(170, standing[1].y)
        assertEquals(standing, sim.stepDust(false))
        assertEquals(1, ds.u16(RACE_DUST_ACC))
        assertEquals(DustDrawDot(9, 155, 7), drawn[0])
    }

    // ------------------------------------------------------------------ the track

    @Test
    fun lapWrapsAt368AndRaisesTheLeader() {
        fun lap(lap: Int, lead: Int) = race {
            for (i in 0..3) ds.setRacePos(i, 367)
            ds.setRaceAcc(0, 27590)
            ds.setRaceLap(0, lap)
            ds.w8(RACE_LEAD, lead)
        }.let { r -> r.sim.stepTrack().finishLineTriggered to r.ds }
        lap(-1, -1).let { (line, d) ->
            assertFalse(line)
            assertEquals(listOf(20, 0, 367), listOf(d.raceAcc(0), d.racePos(0), d.racePrevPos(0)))
            assertEquals(listOf(0, 0, 0xFFFF), listOf(d.raceLap(0), d.s8(RACE_LEAD), d.u16(F_LAPS))) // signed: 0 > -1
        }
        assertTrue(lap(1, 1).first)
        lap(1, 2).let { (line, d) -> assertFalse(line); assertEquals(listOf(2, 0), listOf(d.u8(RACE_LEAD), d.u16(F_LAPS))) }
        lap(2, 2).let { (line, d) ->
            assertFalse(line)
            assertEquals(listOf(3, 3, 1), listOf(d.raceLap(0), d.u8(RACE_LEAD), d.raceFin(0)))
        }
        race { // one point short
            for (i in 0..3) ds.setRacePos(i, 367)
            ds.setRaceAcc(0, 27569)
            sim.stepTrack()
            assertEquals(listOf(27599, 367, -1), listOf(ds.raceAcc(0), ds.racePos(0), ds.raceLap(0)))
        }
    }

    /** Behind another it goes no faster, pushed from behind no slower. */
    @Test
    fun contactsClampVelocity() {
        fun moved(rear: Int, front: Int) = race {
            only(0, 1, 3)
            place(0, 0, 100); place(1, 0, 53)
            ds.setRaceVel(0, rear); ds.setRaceVel(1, front)
            sim.stepTrack()
        }.ds.let { it.raceAcc(0) - 0x4074 to it.raceAcc(1) - 0x4074 }
        assertEquals(20 to 40, moved(40, 20))
        assertEquals(20 to 30, moved(20, 30))
        assertEquals(20 to 0x90, moved(0x90, 20)) // unsigned
    }

    /** Eight rows a track point, at most four a frame; a jump beyond 24 points, or out of view on the same side. */
    @Test
    fun viewRowFollowsThePlayer() {
        fun row(player: Int, own: Int, vy: Int) = race {
            ds.setRacePrevPos(3, player); ds.setRacePrevPos(0, own); ds.setRaceVy(0, vy)
        }.let { val seen = it.sim.viewRow(0); it.ds.raceVy(0) to seen }
        assertEquals(104 to 0xFFFF, row(100, 99, 100))
        assertEquals(108 to 0xFFFF, row(100, 99, 110))
        assertEquals(100 to 0xFFFF, row(100, 100, 97))
        assertEquals(260 to 0, row(100, 80, 180))
        assertEquals(174 to 0, row(100, 80, 170))
        assertEquals(166 to 0xFFFF, row(100, 95, 190))
        assertEquals(-60 to 0, row(80, 100, -30))
        assertEquals(-18 to 0xFFFF, row(80, 88, -30))
        assertEquals(292 to 0, row(100, 76, 171))
        assertEquals(300 to 0, row(100, 75, 100))
        // Exactly 24 is no jump (`ov4:BB0D`, jle), to either side; 25 is.
        assertEquals(104 to 0xFFFF, row(100, 76, 100))
        assertEquals(96 to 0xFFFF, row(76, 100, 100))
        assertEquals(-100 to 0, row(75, 100, 100))
        assertEquals(244 to 0, row(10, 360, 200)) // 18 ahead across the line
        assertEquals(100 + 8 * 184 to 0, row(184, 0, 100))
        assertEquals(100 - 8 * 183 to 0, row(185, 0, 100))
        assertEquals(100 - 8 * 184 to 0, row(0, 184, 100))
        assertEquals(100 + 8 * 183 to 0, row(0, 185, 100))
    }

    @Test
    fun spritesComeFromBeforeTheStepAndClipEndsFull() = onRace {
        val out = sim.stepTrack()
        // Horses, body and driver of each, all at frame 0.
        assertEquals(12, out.sprites.size)
        assertEquals(listOf(0, 10, 40), out.sprites.take(3).map { it.spriteIndex })
        assertEquals(TreeDrawSprite(0, 210, 100), out.sprites[9])
        assertEquals(1, ds.u8(node(3, 0) + NODE_FRAME))
        assertNull(out.medicsSeq)
        assertEquals(listOf(0, 0, 319, 199), ds.wordsAt(CLIP_RECT, 4))
        assertEquals(0xFFFF, ds.u16(RACE_OTHERS))
        val copy = out.sprites.toList()
        sim.stepTrack()
        assertEquals(copy, out.sprites)
    }

    // ------------------------------------------------------------------ orders and wrecks

    private fun Race.poses(i: Int) = (0..3).filter { ds.u16(pose(i, it) + NODE_VISIBLE) != 0 }

    @Test
    fun whippingSpendsAHorsePoint() {
        race {
            ds.w16(RACE_FRAMES, 77); ds.setRaceOrder(3, 1)
            sim.orders(3, 100)
            assertEquals(listOf(53, 19, 77, 1, 0), listOf(ds.raceSpd(3), ds.raceHorse(3), ds.raceRegen(3), ds.raceState(3), ds.raceOrder(3)))
            assertEquals(0xFFFF, ds.u16(F_HORSE))
            assertEquals(listOf(1), poses(3))
        }
        race {
            ds.setRaceOrder(3, 1); ds.setRaceHorse(3, 0); sim.orders(3, 100)
            assertEquals(listOf(43, 0, 0), listOf(ds.raceSpd(3), ds.raceHorse(3), ds.u16(F_HORSE)))
        }
        race { // over the top speed: back to it first
            ds.setRaceOrder(0, 1); ds.setRaceSpd(0, 120); sim.orders(0, 100); assertEquals(113, ds.raceSpd(0))
        }
        race { // someone ahead: no whip
            ds.setRaceOrder(0, 1); ds.w8(RACE_CONT + 8, 0x11); sim.orders(0, 100)
            assertEquals(listOf(40, 0, 1), listOf(ds.raceSpd(0), draws(), ds.raceState(0)))
        }
    }

    @Test
    fun lashWithNobodyThereIsAWhip() {
        race { ds.setRaceOrder(0, 2); sim.orders(0, 100); assertEquals(1, ds.raceState(0)); assertEquals(53, ds.raceSpd(0)) }
        race {
            ds.setRaceOrder(0, 2); ds.w8(RACE_CONT + 6, 0x21); sim.orders(0, 100)
            assertEquals(listOf(2, 19), listOf(ds.raceState(0), ds.raceCdmg(1))); assertEquals(listOf(2), poses(0))
        }
        race {
            ds.setRaceOrder(0, 3); ds.w8(RACE_CONT, 0x21); sim.orders(0, 100)
            assertEquals(listOf(3, 19), listOf(ds.raceState(0), ds.raceCdmg(1))); assertEquals(listOf(3), poses(0))
        }
    }

    @Test
    fun blockedRowGoesBackAndRams() {
        race { // pushed into the one behind
            ds.setRaceVy(1, 104); ds.w8(RACE_CONT + 10, 0x20); sim.orders(1, 100)
            assertEquals(listOf(100, 19, 2), listOf(ds.raceVy(1), ds.raceCdmg(0), draws()))
        }
        race { // into the one ahead: chariot 2 rams by its own rect 5, empty, so chariot 0's horses
            ds.setRaceVy(1, 96); ds.w8(RACE_CONT + 8, 0x22); sim.orders(1, 100)
            assertEquals(listOf(100, 19, 20, 2), listOf(ds.raceVy(1), ds.raceHorse(0), ds.raceCdmg(2), draws()))
        }
    }

    @Test
    fun crashPlaysTheWreckThenThrowsTheDriver() = onRace {
        fun visible() = (1..3).map { ds.u16(node(0, it) + NODE_VISIBLE) }
        ds.setRaceOrder(0, 0xB)
        sim.orders(0, 100)
        assertEquals(listOf(0, 0xFFFF, 0), visible())
        assertEquals(listOf(0xB, 5), listOf(ds.raceState(0), ds.raceOrder(0)))
        assertEquals(1, ds.u8(node(0, 2) + NODE_FRAME))
        repeat(3) { sim.orders(0, 100); assertEquals(0xB, ds.raceState(0)) } // until the wreck is at frame 0 again
        sim.orders(0, 100)
        assertEquals(listOf(0, 0, 0xFFFF), visible())
        assertEquals(listOf(5, 5), listOf(ds.raceState(0), ds.raceOrder(0)))
    }

    @Test
    fun wreckSteersOutOrLeaves() {
        race { // out of sight
            ds.setRaceState(0, 5); ds.setRaceWrk(0, 30); sim.wreck(0)
            assertEquals(listOf(0, 7, 31), listOf(ds.raceAct(0), ds.raceState(0), ds.raceWrk(0)))
        }
        fun late(i: Int, wrk: Int, top: Int, spd: Int) = race {
            ds.w16(RACE_VIS, 0xFFFF); ds.w16(RACE_OTHERS, 0xFFFF)
            ds.setRaceWrk(i, wrk); ds.setRaceTop(i, top); ds.setRaceSpd(i, spd)
            sim.wreck(i)
            assertEquals(0xA, ds.raceOrder(i)); assertEquals(0, draws())
        }.ds.raceSpd(i)
        assertEquals(listOf(33, 29), listOf(late(0, 23, 100, 33), late(0, 23, 100, 34)))
        assertEquals(listOf(70, 66), listOf(late(3, 23, 100, 70), late(3, 23, 100, 71)))
        assertEquals(listOf(60, 55, 60), listOf(late(3, 47, 50, 60), late(3, 48, 50, 60), late(3, 48, 60, 60)))
        // Before 24 frames: rand(2) after the lash's draw, 0 steers in.
        fun early(skip: Int) = race { ds.w16(RACE_VIS, 1); skipDraws(skip); sim.wreck(0) }.ds.raceOrder(0)
        assertEquals(listOf(0xA, 9), listOf(early(0), early(4)))
    }

    // ------------------------------------------------------------------ turns

    private fun turn(pos: Int, spd: Int, lat: Int = 0, block: Race.() -> Unit = {}) = race {
        only(0)
        ds.setRacePos(0, pos); ds.setRaceSpd(0, spd); ds.setRaceVel(0, 1); ds.setRaceLat(0, lat)
        block()
        sim.physics()
    }

    @Test
    fun turnAndApproachArcs() {
        fun vel(pos: Int) = turn(pos, 60).ds.raceVel(0)
        // Straight 60, turn 60 - 600/60 = 50, approach keeps the old one.
        val straight = listOf(0, 0x2A, 0x8E, 0xAC, 0xD5, 0x152)
        val approach = listOf(0x8F, 0xAB, 0x153, 0x16F)
        val turns = listOf(1, 0x29, 0xAD, 0xD4)
        assertEquals(List(6) { 60 }, straight.map(::vel))
        assertEquals(List(4) { 1 }, approach.map(::vel))
        assertEquals(List(4) { 50 }, turns.map(::vel))
    }

    @Test
    fun skidFollowsTheSpeedLimitSigned() {
        fun skid(pos: Int, spd: Int, start: Int) = turn(pos, spd) { ds.setRaceSkid(0, start) }
            .let { listOf(it.ds.raceSkid(0), it.ds.s8(node(0, 1) + NODE_DX)) }
        assertEquals(listOf(2, 2), skid(0x60, 40, 5))
        assertEquals(listOf(0, 0), skid(0x60, 40, 2))
        assertEquals(listOf(0, 0), skid(0x60, 40, -1))
        assertEquals(listOf(3, 3), skid(0x90, 60, 0))
        assertEquals(listOf(15, 15), skid(0x90, 60, 13))
        assertEquals(listOf(5, 5), skid(0x90, 20, 3))    // 40 under the limit: 15 - 10
        assertEquals(listOf(17, 15), skid(0x90, 60, 20)) // shown up to 15
        assertEquals(listOf(2, 2), skid(0x90, 60, -1))
        assertEquals(listOf(1, 1), skid(0x90, 200, 4))   // 60 - 200 is +116 in a byte
    }

    @Test
    fun tooFastInATurnCrashesByRand15() {
        fun crash(pos: Int, spd: Int) = turn(pos, spd).let { it.ds.raceOrder(0) to it.draws() }
        assertEquals(0xB to 1, crash(5, 66))  // 6 over, rolled 5
        assertEquals(0 to 1, crash(5, 65))
        assertEquals(0 to 0, crash(5, 60))
        assertEquals(0 to 0, crash(0x90, 80)) // only warned on the approach
        assertEquals(0 to 0, crash(5, 200))   // the byte wraps: not too fast at all
        assertEquals(0 to 1, crash(5, 188))   // -128 has no positive byte
    }

    @Test
    fun turnPushesOutwards() {
        assertEquals(2, turn(5, 60).ds.raceLat(0))
        assertEquals(0, turn(5, 20).ds.raceLat(0))     // target 5
        assertEquals(0, turn(5, 68).ds.raceLat(0))     // 8 over: not above 8
        assertEquals(2, turn(5, 69).ds.raceLat(0))
        assertEquals(4, turn(5, 84).ds.raceLat(0))     // 24 / 8 + 1
        assertEquals(0x0DF + 2, turn(5, 112, lat = 0xDF).ds.raceLat(0))
        assertEquals(0xE0, turn(5, 116, lat = 0xE0).ds.raceLat(0)) // lane 14
    }

    @Test
    fun turnRamsTheChariotOutsideBothWays() {
        fun rammed(state: Int) = race {
            only(0, 1)
            place(0, 0, 100); place(1, 43, 100)
            ds.setRacePos(0, 5); ds.setRacePos(1, 0x60)
            ds.setRaceSpd(0, 60); ds.setRaceState(0, state)
            sim.physics()
        }.let { listOf(it.ds.raceCdmg(1), it.ds.raceCdmg(0), it.draws(), it.ds.raceLat(0)) }
        assertEquals(listOf(19, 20, 4, 0), rammed(0)) // 38, 63 against 50; then 54, 83
        assertEquals(listOf(20, 20, 0, 0), rammed(5))
    }

    // ------------------------------------------------------------------ horses' wind

    @Test
    fun horsesRecoverEvery150Frames() {
        fun regen(at: Int, frames: Int, horse: Int, i: Int = 3) = race {
            for (k in 0..3) ds.setRaceRegen(k, 0x8000)
            ds.setRaceRegen(i, at); ds.w16(RACE_FRAMES, frames); ds.setRaceHorse(i, horse)
            sim.stepHorseRegen()
        }.ds.let { listOf(it.raceHorse(i), it.raceRegen(i), it.u16(F_HORSE)) }
        assertEquals(listOf(5, 0, 0), regen(0, 149, 5))
        assertEquals(listOf(6, 150, 0xFFFF), regen(0, 150, 5))
        assertEquals(listOf(6, 150, 0), regen(0, 150, 5, i = 2))
        assertEquals(listOf(20, 150, 0xFFFF), regen(0, 150, 20))
        assertEquals(20, regen(0, 150, 39)[0]) // what the gods gave above the type's 20 is lost at once
        assertEquals(listOf(6, 0x7F, 0xFFFF), regen(0xFFE0, 0x7F, 5)) // FFE0h + 96h wraps to 76h
        assertEquals(0, regen(0, 150, -1)[0])
    }

    // ------------------------------------------------------------------ medics

    private fun Race.medicsReady() {
        ds.setRaceState(3, 5); ds.setRaceWrk(3, 23); ds.setRaceSpd(3, 75)
        for (i in 0..2) { ds.setRacePos(i, 300); ds.setRacePrevPos(i, 300) }
        for (i in 0..2) ds.setRaceVy(i, 500)
    }

    @Test
    fun medicsAreRolledOnceWhenThePlayerLiesAlone() {
        for ((skip, seq) in listOf(0 to 1, 1 to 0)) race {
            medicsReady(); only(3); skipDraws(skip)
            val out = sim.stepTrack()
            assertEquals(seq, out.medicsSeq)
            assertEquals(skip + 1, draws())
            assertEquals(0xFFFF, ds.u16(RACE_OVER))
            assertEquals(List(4) { 0 }, (0..3).map(ds::raceAct))
            assertEquals(0, ds.u16(node(3, 3) + NODE_VISIBLE))
            assertEquals(0xFFFF, ds.raceFin(3))
            val state = sim.medicsInit(seq)
            while (!state.done) sim.stepMedicsFrame(state)
            sim.medicsStandingDust()
            assertEquals(skip + 1, draws())
        }
        race { // someone still on screen
            medicsReady(); ds.setRacePos(0, 0xDC); ds.setRaceVy(0, 100)
            assertNull(sim.stepTrack().medicsSeq)
        }
    }

    private class Medics(val frames: List<MedicsFrameSnapshot>) {
        fun phase(n: Int) = frames.filter { it.phase == n }
    }

    /** Made-up step tables: sprite k + 2 at (k - 5, 3 - k) in ending 0, k + 40 at (9 - k, k - 7) in ending 1. */
    private fun DsImage.madeUpMedics() {
        bytes(MED_SEQ0_FRAMES, *IntArray(28) { it + 2 })
        bytes(MED_SEQ1_FRAMES, *IntArray(26) { it + 40 })
        for (k in 0 until 28) bytes(MED_SEQ0_XY + 2 * k, k - 5, 3 - k)
        for (k in 0 until 26) bytes(MED_SEQ1_XY + 2 * k, 9 - k, k - 7)
    }

    private fun medics(
        seq: Int, lat: Int = 50, vy: Int = 100, spd: Int = 75, tables: DsImage.() -> Unit = { madeUpMedics() },
    ): Medics {
        val r = race {
            ds.tables()
            for (k in 1..7) ds.w16(node(3, k) + NODE_VISIBLE, 0)
            place(3, lat, vy); ds.setRaceSpd(3, spd)
        }
        val state = r.sim.medicsInit(seq)
        for (at in listOf(CLIP_RECT, 0xC1E4, SCREEN_CLIP)) assertEquals(listOf(0, 61, 319, 170), r.ds.wordsAt(at, 4))
        val frames = buildList { while (!state.done) add(r.sim.stepMedicsFrame(state)) }
        assertEquals(10, r.sim.medicsStandingDust().size)
        for (at in listOf(CLIP_RECT, 0xC1E4, SCREEN_CLIP)) assertEquals(listOf(0, 0, 319, 199), r.ds.wordsAt(at, 4))
        return Medics(frames)
    }

    @Test
    fun medicsPhase1WalksInWhileTheHorsesRunOff() {
        val p = medics(0).phase(1)
        assertEquals(35, p.size)
        assertEquals(listOf(Triple(29, 73, 135), Triple(0, -30, 211)), p[0].medSprites)
        assertEquals(listOf(Triple(29, 73, 135), Triple(1, -28, 209)), p[1].medSprites)
        assertEquals(Triple(0, 38, 143), p[34].medSprites[1])
        // 8 rows a frame, from 92; the last start is -20, not below -22.
        assertEquals(listOf(TreeDrawSprite(0, 50, 92)), p[0].horsesSprites)
        assertEquals(listOf(TreeDrawSprite(3, 50, -28)), p[15].horsesSprites)
        assertEquals(emptyList(), p[16].horsesSprites)
        assertTrue(p.all { it.dust.size == 10 })
    }

    @Test
    fun medicsPhase1LengthTruncatesTowardsZero() {
        assertEquals(1, medics(0, vy = 170).phase(1).size) // -29 / 2 = -14, not -15
        assertEquals(96, medics(0, vy = -22).phase(1).size)
        assertEquals(100 - 27, medics(0, spd = 0xFF).phase(1)[0].horsesSprites[0].y) // 2040 / 75
    }

    @Test
    fun medicsSequence0() {
        val m = medics(0)
        val p2 = m.phase(2)
        assertEquals(28, p2.size)
        assertEquals(listOf(Triple(29, 73, 135), Triple(2, 54, 132)), p2[0].medSprites)
        assertEquals(listOf(Triple(29, 73, 135), Triple(9, 61, 125)), p2[7].medSprites)
        assertEquals(listOf(Triple(10, 62, 124)), p2[8].medSprites)
        assertEquals(listOf(Triple(21, 73, 113)), p2[19].medSprites)
        assertEquals(listOf(Triple(29, 50, 136), Triple(22, 74, 112)), p2[20].medSprites)
        assertEquals(emptyList(), p2[0].horsesSprites)
        val p3 = m.phase(3)
        assertEquals(51, p3.size)
        assertEquals(listOf(Triple(29, 50, 136), Triple(1, 67, 123)), p3[0].medSprites) // counted from 1
        assertEquals(Triple(0, 69, 121), p3[1].medSprites[1])
        assertEquals(Triple(1, 167, 23), p3[50].medSprites[1])
    }

    @Test
    fun medicsSequence1() {
        val m = medics(1)
        assertEquals(35, m.phase(1).size)
        val p2 = m.phase(2)
        assertEquals(26, p2.size)
        assertEquals(listOf(Triple(29, 73, 135), Triple(47, 61, 129)), p2[7].medSprites)
        assertEquals(listOf(Triple(60, 48, 142)), p2[20].medSprites)
        val p3 = m.phase(3)
        assertEquals(50, p3.size)
        assertEquals(listOf(Triple(26, 76, 121)), p3[0].medSprites)
        assertEquals(listOf(Triple(25, 78, 119)), p3[1].medSprites)
        assertEquals(11, medics(0, lat = 280).phase(3).size) // off the right edge first: 297..317
    }

    /** Both endings on `OVL0`'s tables (`DS:8B04`, `8B20`, `8B3A`, `8B72`), which part after step 16. */
    @Test
    fun medicsEndingsWithTheGamesTables() {
        val dir = TestData.dataDirOrSkip() ?: return
        val ovl = OvlDgroup.load(TestData.readGameFile(dir, "OVL0.OVL"))
        fun lifted(seq: Int) = medics(seq) { ovl.bytes.copyInto(bytes, 0x8B04, 0x8B04, 0x8BA6) }.phase(2).map { it.medSprites.last() }
        fun table(frames: Int, xy: Int, n: Int) = List(n) { Triple(ovl.u8(frames + it), 59 + ovl.s8(xy + 2 * it), 129 + ovl.s8(xy + 2 * it + 1)) }
        val ending0 = lifted(0)
        val ending1 = lifted(1)
        assertEquals(table(0x8B04, 0x8B3A, 28), ending0)
        assertEquals(table(0x8B20, 0x8B72, 26), ending1)
        assertEquals(ending0.take(17), ending1.take(17))
        assertEquals(listOf(Triple(17, 53, 127), Triple(1, 67, 122)), listOf(ending0[17], ending0[27]))
        assertEquals(listOf(Triple(21, 62, 127), Triple(25, 74, 124)), listOf(ending1[17], ending1[25]))
    }

    // ------------------------------------------------------------------ the frame

    /** AI, then the player's order, then turns and track, then the horses: a held Left moves the player this frame. */
    @Test
    fun stepFrameRunsTheWholeFrameInOrder() = onRace {
        ds.w8(HELD, 2)
        ds.setRaceRegen(3, 0xFF6B) // due at frame 1, which this step reaches
        for (i in 0..3) { ds.setRacePos(i, 0xE0); ds.setRaceAcc(i, 0xE0 * 75) }
        sim.stepFrame()
        assertEquals(1, ds.u16(RACE_FRAMES))
        assertEquals(208, ds.raceLat(3))
        assertEquals(9, ds.raceState(3))
        assertEquals(1, ds.raceRegen(3))
        assertEquals(0xE0 * 75 + 40, ds.raceAcc(3)) // VEL took this frame's SPD first
        assertEquals(1, ds.raceState(0)) // the opponents whip on the straight
    }
}
