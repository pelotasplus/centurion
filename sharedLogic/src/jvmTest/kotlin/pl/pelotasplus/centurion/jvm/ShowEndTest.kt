package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_O_INDEX
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ARENA_P_INDEX
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.ArenaSim
import pl.pelotasplus.centurion.arena.CAT
import pl.pelotasplus.centurion.arena.ShowEnd
import pl.pelotasplus.centurion.arena.fighterDead
import pl.pelotasplus.centurion.arena.fighterState
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.loadFighters
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.manBody
import pl.pelotasplus.centurion.arena.manGeneration
import pl.pelotasplus.centurion.arena.manLost
import pl.pelotasplus.centurion.arena.manPersonality
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.manWon
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterLevel
import pl.pelotasplus.centurion.arena.setManLost
import pl.pelotasplus.centurion.arena.setManPersonality
import pl.pelotasplus.centurion.arena.setManWon
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `ov3:B313`, `BDEA..C148`: the end of a show; the numbers are `tools/arena.py`'s. */
class ShowEndTest {
    private fun sim(ds: DsImage) = ArenaSim(ds, Rng(ds), PcTimer(ds)) {}

    /** Won, lost, generation. */
    private fun DsImage.record(man: Int) = Triple(manWon(man), manLost(man), manGeneration(man))

    /** One end of the bout [b], which goes on unchanged. */
    private fun ending(b: Bout, down: Boolean): DsImage {
        val sim = b.sim.fork()
        val end = ShowEnd(sim)
        val ds = sim.ds
        assertTrue(end.settle())
        end.walk()
        end.vote(down)
        end.reward()
        end.bury()
        end.release()
        assertEquals(0 to 0, ds.manStatus(ds.u8(ARENA_P_INDEX)) to ds.manStatus(ds.u8(ARENA_O_INDEX)))
        return ds
    }

    private fun DsImage.prestigeAndRng() = GameState(this).prestige to Rng(this).state()

    @Test
    fun bothVotesOnOneBout() {
        val b = bout(0 to 1, 4 to 0)?.fight(6) ?: return
        val (p, o) = b.ds.u8(ARENA_P_INDEX) to b.ds.u8(ARENA_O_INDEX)
        val before = b.ds.record(p) to b.ds.record(o)
        val won = before.first.copy(first = before.first.first + 1)

        val up = ending(b, down = false)
        assertEquals(108 to (0x21BC to 0x5FE4), up.prestigeAndRng())
        assertEquals(won to before.second.copy(second = before.second.second + 1), up.record(p) to up.record(o))

        val down = ending(b, down = true)
        assertEquals(98 to (0xCCBE to 0x4A34), down.prestigeAndRng())
        assertEquals(won to Triple(0, 0, before.second.third + 1), down.record(p) to down.record(o))
    }

    @Test
    fun lostBout() {
        val b = bout(0 to 0, 4 to 3)?.fight(6) ?: return
        val (p, o) = b.ds.u8(ARENA_P_INDEX) to b.ds.u8(ARENA_O_INDEX)
        val before = b.ds.record(p) to b.ds.record(o)
        val won = before.second.copy(first = before.second.first + 1)

        val up = ending(b, down = false)
        assertEquals(105 to (0x616B to 0xD299), up.prestigeAndRng())
        assertEquals(before.first.copy(second = before.first.second + 1) to won, up.record(p) to up.record(o))

        val down = ending(b, down = true)
        assertEquals(95 to (0x8265 to 0xCD49), down.prestigeAndRng())
        assertEquals(Triple(0, 0, before.first.third + 1) to won, down.record(p) to down.record(o))
    }

    @Test
    fun Q_ARENA_02_catsDieWithoutANewBody() {
        /** [man] loses as the opponent; [vote] sends him to his death, a cat dies without one. */
        fun death(man: Int, vote: Boolean): DsImage? {
            val ds = capture("slice63/gap/setup.bin") ?: return null
            assertEquals(0x1057 to 0x7DB9, Rng(ds).state())
            ds.w8(ARENA_O_INDEX, man)
            ds.setFighterHp(ARENA_P, 1)
            ds.setFighterHp(ARENA_O, 0)
            ds.setManWon(man, 7)
            ds.setManLost(man, 7)
            val end = ShowEnd(sim(ds))
            assertEquals(vote, end.settle())
            assertEquals(8, ds.manLost(man))
            if (vote) end.vote(down = true)
            end.bury()
            assertEquals(Triple(0, 0, 0), Triple(ds.manWon(man), ds.manLost(man), ds.manStatus(man)))
            return ds
        }

        val cat = death(12, vote = false) ?: return
        assertEquals(listOf(1, 4, CAT), listOf(cat.manGeneration(12), cat.manBody(12), cat.manPersonality(12)))
        assertEquals(0x1057 to 0x7DB9, Rng(cat).state())

        val man = death(4, vote = true) ?: return
        assertEquals(listOf(3, 1, 0), listOf(man.manGeneration(4), man.manBody(4), man.manPersonality(4)))
        assertEquals(0x72B1 to 0x7469, Rng(man).state())
    }

    @Test
    fun mercyNeedsMoreThanTwiceTheLevels() {
        fun mercy(crowd: Int): Boolean {
            val ds = DsImage(ByteArray(0x10000))
            ds.setFighterLevel(ARENA_P, 1)
            ds.setFighterLevel(ARENA_O, 0)
            ds.w16(ARENA_CROWD, crowd)
            return ShowEnd(sim(ds)).apply { settle() }.mercyWanted
        }
        assertFalse(mercy(6))
        assertTrue(mercy(7))
    }

    /** `Q-ARENA-05`: with too few free men one can be bought twice. */
    @Test
    fun aManFacingHimself() {
        val ds = DsImage(ByteArray(0x10000))
        ds.w8(ARENA_P_INDEX, 9)
        ds.w8(ARENA_O_INDEX, 9)
        ds.setManPersonality(9, 2)
        ds.setManWon(9, 3)
        ds.setManLost(9, 5)
        ds.setFighterHp(ARENA_P, 5)
        ds.setFighterHp(ARENA_O, 0)
        assertTrue(ShowEnd(sim(ds)).settle())
        assertEquals(4 to 6, ds.manWon(9) to ds.manLost(9))
    }

    /** `ov3:BF8E`, `C0A8`: DOS draws in the walk and after a vote down only, and there nobody is in state FFh. */
    @Test
    fun theLoserIsDrawnDead() {
        for ((player, opponent, playerWins) in listOf(Triple(0 to 1, 4 to 0, true), Triple(0 to 0, 4 to 3, false))) {
            val b = bout(player, opponent)?.fight(6) ?: return
            val (winner, loser) = if (playerWins) ARENA_P to ARENA_O else ARENA_O to ARENA_P
            val end = ShowEnd(b.sim)
            val show = loadShow(b.m)
            val sprites = loadFighters(b.m)
            var drawn = 0
            fun draw() {
                assertEquals(b.ds.fighterDead(loser), b.ds.fighterState(loser))
                ArenaRenderer.drawFighters(b.m.gfx, show, sprites)
                drawn++
            }
            assertTrue(end.settle())
            val passes = end.walk(::draw)
            assertTrue(passes > 1)
            assertEquals(passes, drawn)
            assertTrue(b.ds.fighterX(ARENA_O) > b.ds.fighterX(ARENA_P), "the winner has walked past")
            assertEquals(0xFF, b.ds.fighterState(loser), "BFB5..BFCE, as in the recordings")
            end.vote(down = true)
            draw()
            assertEquals(8, b.ds.fighterState(winner))
        }
    }

    /** `ov3:BF17`, `BF91`: a pass of the walk is timed from its beginning. */
    @Test
    fun aPassOfTheWalkStartsTheTimer() {
        val b = bout(0 to 1, 4 to 0)?.fight(6) ?: return
        val end = ShowEnd(b.sim)
        end.settle()
        repeat(9) { b.sim.timer.tick() }
        end.walkBegin()
        assertEquals(0, b.sim.timer.elapsed0())
    }
}
