package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * Revolt box pointer tables (`0D13`): "A Rebellion in ", place, "!!\n", numeral (`C072`), name, " meets the rebel
 * army…" at `1B4..1BF`; "Rebellious citizens in ", place, "\nthrow off…" at `1C0..1C5`; "The Revolt in\n", place,
 * " Fails!" at `1C6..1CB`. The place / name words are written before each box.
 */
private const val REBELLION = 0x1B4
private const val REBELLION_END = 0x1C0
private const val PROVINCE_LOST = 0x1C0
private const val PROVINCE_LOST_END = 0x1C6
private const val REVOLT_FAILS = 0x1C6
private const val REVOLT_FAILS_END = 0x1CC
private const val POPULAR = 75

/**
 * One End Turn (`017f:09BA`), with the stack words the original leaks between calls and a [trace] in
 * `tools/turn.py`'s message format.
 */
class EndTurn(val m: GameMachine, val hooks: StrategicHooks) {
    /** `turn.py` messages, in order. */
    val trace: MutableList<String> = mutableListOf()

    /** Q-TURN-06: a first-move ghost's dest (the word an interrupt leaves at `4F27`'s `[bp-0Ah]`). */
    var ghostDest: Int = 0x0FE2

    /** Q-TURN-07 seam: `4E2D`'s `[bp-6]` when an interrupt replaced it. */
    var staleWord: Int? = null

    /** Q-TURN-07 seam: the DX a refused duel leaves (Task 7). */
    var refusedDx: Int? = null

    /** The DX the last call left (Q-TURN-07). */
    internal var dx: Int = 0

    /** `4F27`'s `[bp-0Ah]`: the last move's dest. */
    internal var lastDest: Int? = null

    private val s = GameState(m.ds)

    /** `09BA..0D12`, steps 1–12. */
    suspend fun GameScheduler.play() {
        m.cursor.push(null)
        s.turnStart()
        var income = 0
        for (p in 0 until GameState.PROVINCE_COUNT) {
            s.provinceEconomy(p)
            if (s.revoltDue(p)) revolt(p)
            income = (income + s.provinceIncome(p)) and 0xFFFF
        }
        foreignArmies()
        if (s.popularity > POPULAR) s.addPrestige(1)
        s.rankUp()
        s.turn += 1
        m.cursor.pop()
        redrawMap(m, NONE)
        s.collect(income)
        if (s.turn > 4) randomEvent(income)
    }

    /**
     * `0D13..0EE4` (the revolt test is the caller's, [revoltDue]): popularity (`0D41`) and prestige lost, status 0,
     * `+1B` FF, natives = 20·s8(unrest) + manpower (`0D84` signed byte `imul`, 16-bit). Legions 0..11 standing in [p]
     * (`+0C` only) fight in order: lost → disbanded and `494A(p)`; won → status 1, `+1B` 0, prestige back, stop.
     */
    internal suspend fun GameScheduler.revolt(p: Int) {
        val ds = m.ds
        s.losePopularity(s.provinceStatus(p))
        s.addPrestige(-provinceLoss(p))
        s.setProvinceStatus(p, 0)
        s.setRevolt(p, NONE)
        s.setNativeInfantry(p, (20 * s.unrest(p) + s.manpower(p)) and 0xFFFF)
        s.setNativeCavalry(p, 0)
        for (k in 0 until LEGION_SLOTS) {
            if (s.legionLoc(k) != p) continue
            ds.w16(REBELLION + 2, ds.u16(PLACE_NAMES + 2 * p))
            romanNumeral(ds, s.legionNumber(k))
            ds.w16(REBELLION + 8, GameState.LEGIONS + 20 * k)
            messageBox(m, concat(REBELLION, REBELLION_END))
            m.cursor.hide()
            if (!battle(p, k, NONE, "revolt in province $p, legion $k")) {
                s.disbandLegion(k)
                redrawMap(m, p)
                continue
            }
            s.setProvinceStatus(p, 1)
            s.setRevolt(p, 0)
            s.addPrestige(provinceLoss(p))
            break
        }
        if (s.revolt(p) != 0) {
            s.navyBack(p)
            ds.w16(PROVINCE_LOST + 2, ds.u16(PLACE_NAMES + 2 * p))
            messageBox(m, concat(PROVINCE_LOST, PROVINCE_LOST_END))
            trace += "revolt: province $p lost"
        } else {
            ds.w16(REVOLT_FAILS + 2, ds.u16(PLACE_NAMES + 2 * p))
            messageBox(m, concat(REVOLT_FAILS, REVOLT_FAILS_END))
            trace += "revolt: province $p holds"
        }
    }

    /** `B06E(p, k, enemy)` through [StrategicHooks.landBattle]; DX 0 after it (Q-TURN-07). */
    internal suspend fun GameScheduler.battle(p: Int, k: Int, enemy: Int, what: String): Boolean {
        val won = with(hooks) { landBattle(m, p, k, enemy) }
        dx = 0
        trace += "$what: ${if (won) "won" else "lost"}"
        return won
    }

    /** `4C24`, step 6 (Task 6). */
    internal suspend fun GameScheduler.foreignArmies() {}

    /** `1E98`, step 12 (Task 8). */
    @Suppress("UNUSED_PARAMETER")
    internal suspend fun GameScheduler.randomEvent(income: Int) {}

    /** strcpy / strcat of the strings the words `[from, end)` point at, into `AC60` (`9E32`, `9DF2`). */
    private fun concat(from: Int, end: Int): String {
        val ds = m.ds
        val text = (from until end step 2).joinToString("") { ds.cstr(ds.u16(it)) }
        ds.strcpy(MESSAGE, text)
        return text
    }
}
