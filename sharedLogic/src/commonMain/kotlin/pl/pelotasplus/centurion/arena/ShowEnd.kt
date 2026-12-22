package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.addPrestige

/** What the prestige gains for the show, and again when a lower level has won. */
private const val SHOW_PRESTIGE = 3
private const val VOTE_CHANGE = 5

/** The state of a man who has killed the other by the vote. */
private const val VICTORY = 8

/**
 * `ov3:B313`, `BDEA..C148`, `B349..B361`: the rules of a show after its bout, without pictures, waits and input. In
 * order: [settle]; if it returns true, the walk ([walkBegin], the picture `C1A4`, a wait of 4 ticks on timer 0,
 * [walkEnd], until that is true), [vote], on a vote down the picture again, [reward]; then always [bury] and [release].
 *
 * The loser is in state FFh, which has no picture, except from [walkBegin] to [walkEnd] and after a vote down.
 */
class ShowEnd(private val sim: ArenaSim) {
    private val ds = sim.ds
    private val state = GameState(ds)
    private val p = ds.u8(ARENA_P_INDEX)
    private val o = ds.u8(ARENA_O_INDEX)

    private var pWon = false
    private val winner get() = if (pWon) ARENA_P else ARENA_O
    private val loser get() = if (pWon) ARENA_O else ARENA_P
    private var pDies = false
    private var oDies = false
    private var down = false

    /** The crowd wants the loser to live (`BE0F..BE26`). */
    var mercyWanted = false
        private set

    /** `B313`, `BDEA..BF11`: the turn is used, the bout goes into the records; true when a vote follows. */
    fun settle(): Boolean {
        ds.w16(LAST_SHOW, state.turn)
        val levelP = ds.fighterLevel(ARENA_P)
        val levelO = ds.fighterLevel(ARENA_O)
        mercyWanted = 2 * (levelP + levelO + 2) < ds.s16(ARENA_CROWD)

        pWon = ds.fighterHp(ARENA_P) > 0
        val oWon = ds.fighterHp(ARENA_O) > 0
        var upset = false
        if (pWon) {
            ds.setManWon(p, ds.manWon(p) + 1)
            if (levelO > levelP) {
                state.addPrestige(levelO - levelP)
                upset = true
            }
            state.addPrestige(SHOW_PRESTIGE)
        } else {
            ds.setManLost(p, ds.manLost(p) + 1)
        }
        if (oWon) {
            ds.setManWon(o, ds.manWon(o) + 1)
            if (levelP > levelO) {
                state.addPrestige(levelP - levelO)
                upset = true
            }
        } else {
            ds.setManLost(o, ds.manLost(o) + 1)
        }
        if (upset) state.addPrestige(SHOW_PRESTIGE)

        val cat = ds.manPersonality(o) == CAT
        val noneWon = !pWon && !oWon
        if (noneWon) state.addPrestige(SHOW_PRESTIGE)
        pDies = noneWon || cat && oWon
        oDies = noneWon || cat && !oWon
        return !pDies && !oDies
    }

    /** `BF17..BF8A`: the loser lies dead, the winner walks past him. */
    fun walkBegin() {
        sim.timer.mark0()
        ds.setFighterState(loser, ds.fighterDead(loser))
        if (ds.fighterIdle(winner)) ds.setFighterState(winner, ADVANCE)
        ds.setFighterX(winner, ds.fighterX(winner) + ds.fighterStep(winner))
    }

    /** `BF99..BFD1`: true when O is right of P, after the last pass. */
    fun walkEnd(): Boolean {
        val passed = ds.fighterX(ARENA_O) > ds.fighterX(ARENA_P)
        for (f in intArrayOf(ARENA_P, ARENA_O)) ds.setFighterState(f, ds.fighterNext(f))
        return passed
    }

    /** `C076..C0A8`: a vote [down] kills the loser; then DOS draws the two again. */
    fun vote(down: Boolean) {
        this.down = down
        if (!down) return
        if (pWon) oDies = true else pDies = true
        ds.setFighterState(winner, VICTORY)
        ds.setFighterState(loser, ds.fighterDead(loser))
    }

    /** `C0AB..C0D2`: did the vote please the crowd? DOS draws the crowd's bar in between (`BB60`). */
    fun reward() {
        val change = if (down != mercyWanted) VOTE_CHANGE else -VOTE_CHANGE
        sim.crowd(change)
        state.addPrestige(change)
    }

    /** `C0D3..C0EE`. */
    fun bury() {
        if (oDies) die(o)
        if (pDies) die(p)
    }

    /** `B349..B361`: both are free again. */
    fun release() {
        ds.setManStatus(p, 0)
        ds.setManStatus(o, 0)
    }

    /** `C0F9`: a new man takes the name. A cat stays as it is (Q-ARENA-02). */
    private fun die(man: Int) {
        ds.setManLost(man, 0)
        ds.setManWon(man, 0)
        ds.setManGeneration(man, ds.manGeneration(man) + 1)
        if (ds.manPersonality(man) != CAT) {
            ds.setManBody(man, sim.rng.next(2))
            ds.setManPersonality(man, sim.rng.next(4))
        }
        ds.setManStatus(man, 0)
    }
}
