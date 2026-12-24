package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.gladiatorShow
import pl.pelotasplus.centurion.battle.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.battle.GEN
import pl.pelotasplus.centurion.battle.GRID_SIZE
import pl.pelotasplus.centurion.battle.STATE_GONE
import pl.pelotasplus.centurion.battle.STATE_PANICKED
import pl.pelotasplus.centurion.battle.battleGridBase
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.landBattle
import pl.pelotasplus.centurion.battle.unitDepth
import pl.pelotasplus.centurion.battle.unitMen
import pl.pelotasplus.centurion.battle.unitSide
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitWidth
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.naval.navalHullSigned
import pl.pelotasplus.centurion.naval.seaDuel
import pl.pelotasplus.centurion.naval.setNavalHull
import pl.pelotasplus.centurion.race.CRASH
import pl.pelotasplus.centurion.race.DOWN
import pl.pelotasplus.centurion.race.PLAYER
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.race
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceFin
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.raceSpd
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.ALLIANCES
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.negoAction
import pl.pelotasplus.centurion.strategic.negoBand
import pl.pelotasplus.centurion.strategic.negoMenu
import pl.pelotasplus.centurion.strategic.nextState
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.strategic.weaker
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real battles, duels, races and bouts come to their end with the helpers used at every point; real talks go as hinted. */
class EventHelpersPlayTest {
    /** Points of the duels at which a hull was at or below 0. */
    private var decidedDuels = 0

    private class Game(ready: LoadResult.Ready, seed: Int) {
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 0)) }
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val s = GameState(ds)
        val menu = DebugMenu(m)
        val used = mutableSetOf<String>()

        init {
            ds.w16(0x00C8, seed)
            ds.w16(0x00CA, 0xE6F9)
            for (k in 0 until 4) ds.w8(LEVELS + k, seed % 4)
            m.display.dac.loadCmap(m.assets.cmap)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.show()
            m.context = InputContext.StrategicMap
        }

        /** Each of [ids] that is not grey, once; all are looked at. */
        fun use(ids: Set<String>?) {
            val point = m.debugPoint ?: return
            val rng = m.rng.state()
            for (h in menu.helpers()) {
                h.value(ds, point, 0)
                if (ids != null && h.id !in ids || h.why(ds, point, 0) != null) continue
                menu.run(h)
                used += h.id
            }
            assertEquals(rng, m.rng.state())
        }

        fun until(what: String, limit: Int = 30_000, each: () -> Unit = {}, done: () -> Boolean) {
            var n = 0
            while (!done()) {
                assertTrue(n++ < limit, "$what: not after $limit ticks, in ${m.context}, '${ds.cstr(MESSAGE)}'")
                each()
                m.tick()
            }
        }

        fun u32(at: Int) = ds.u16(at).toLong() or (ds.u16(at + 2).toLong() shl 16)
    }

    private fun Game.goneMen() = (1 until ds.battleUnitCount()).filter { ds.unitState(it) == STATE_GONE }.associateWith(ds::unitMen)

    private fun Game.stands(side: Int) = (1 until ds.battleUnitCount()).any {
        ds.unitSide(it) == side && ds.unitMen(it) > 0 && ds.unitType(it) != GEN && ds.unitState(it) < STATE_PANICKED
    }

    /** A unit that stands has all its cells: else nobody can hit or click it. */
    private fun Game.assertOnTheirCells(what: String) {
        val cells = (0 until GRID_SIZE).groupingBy { ds.u8(ds.battleGridBase() + it) }.eachCount()
        for (i in 1 until ds.battleUnitCount()) if (ds.unitMen(i) > 0 && ds.unitState(i) < STATE_PANICKED) {
            assertEquals(ds.unitWidth(ds.unitType(i)) * ds.unitDepth(ds.unitType(i)), cells[i], "$what: the cells of unit $i")
        }
    }

    /**
     * [ids]: the helpers used, null for all; [every]: at each point, or only at some; [late]: only
     * once it is decided. The legion attacks again and again:
     * refilled units that only stand there can hold out for ever.
     */
    private fun battle(ready: LoadResult.Ready, seed: Int, ids: Set<String>? = null, every: Int = 1, late: Boolean = false): Set<String> {
        val g = Game(ready, seed)
        val m = g.m
        val s = g.s
        val what = "battle $seed, ${ids ?: "all"}, every $every, late $late"
        val (inf, cav) = listOf(4200 to 0, 3000 to 300, 5000 to 600, 1500 to 100)[seed % 4]
        s.setInfantry(LEGION, inf)
        s.setCavalry(LEGION, cav)
        s.setLegionCourage(LEGION, 40)
        val lost = g.u32(CAREER_ROMAN_LOST)
        var won: Boolean? = null
        var decided: Boolean? = null
        m.start { won = landBattle(m, PROVINCES[seed % PROVINCES.size], LEGION, NONE) }
        m.tick()
        m.char('b')
        m.char('1')
        g.until("$what: the start") { m.debugPoint == DebugPoint.Battle(LEGION) }
        var n = 0
        g.until("$what: the end", each = {
            if (m.debugPoint == null) {
                m.click(160, 100) // the report
            } else {
                val gone = g.goneMen()
                if (decided == null && !(g.stands(0) && g.stands(1))) decided = g.stands(0)
                if (++n % every == 0 && (!late || decided != null)) g.use(ids)
                assertEquals(gone, g.goneMen(), what)
                g.assertOnTheirCells(what)
                if (n % 1200 == 0) {
                    m.char(' ')
                    g.until("$what: the bar", 100) { m.cursor.visible }
                    m.char('m')
                    m.click(160, 100)
                }
            }
        }) { won != null }
        assertEquals(decided, won, "$what: the winner when it was decided")
        val men = if (s.legionActive(LEGION)) s.infantry(LEGION) + s.cavalry(LEGION) else 0
        assertTrue(men == 0 || s.infantry(LEGION) <= inf && s.cavalry(LEGION) <= cav, what)
        assertEquals((inf + cav - men).toLong(), g.u32(CAREER_ROMAN_LOST) - lost, "$what: the casualties")
        assertTrue(s.legionCourage(LEGION) <= 99, what)
        return g.used
    }

    @Test
    fun battlesPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 4).flatMap { battle(ready, it) }.toSet()
        assertEquals(setOf("steady", "reinforce", "shake"), used - "back")
        // With the best morale hardly anyone runs.
        for (every in listOf(1, 120)) {
            val back = (0 until 8).flatMap { battle(ready, it, setOf("back"), every) }
            assertTrue(back.isNotEmpty(), "nobody was brought back, every $every")
        }
        for (seed in 0 until 8) battle(ready, seed, late = true)
    }

    /** [hull]: what both start with, null for their own; [presses]: how often at each point. */
    private fun duel(ready: LoadResult.Ready, seed: Int, ids: Set<String>? = null, hull: Int? = null, presses: Int = 1): Set<String> {
        val g = Game(ready, seed)
        val what = "duel $seed, ${ids ?: "all"}"
        val m = g.m
        val s = g.s
        val aboard = seed % 2 == 0
        // The enemy sails one kind: the game's own rolls never sink the others.
        val fleets = mapOf(0 to listOf(4, 3, 2), 3 to List(3) { if (it == seed % 3) 6 else 0 })
        for ((f, ships) in fleets) {
            s.setFleetLoc(f, 33)
            s.setFleetHome(f, if (f == 0) 0 else 1)
            s.setFleetStatus(f, 0)
            s.setFleetLegion(f, NONE)
            ships.forEachIndexed { kind, n -> s.setShips(f, kind, n) }
        }
        s.setInfantry(LEGION, 800)
        s.setCavalry(LEGION, 0)
        if (aboard) {
            s.setFleetLegion(0, LEGION)
            s.setLegionFleet(LEGION, 0)
        }
        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        m.char("tqg"[seed % 3])
        m.char(' ')
        g.until("$what: the start", 100) { m.debugPoint == DebugPoint.Sea(0) }
        if (hull != null) for (side in 0..1) m.ds.setNavalHull(side, hull)
        var n = 0
        g.until("$what: the end", each = {
            val alive = (0..1).all { m.ds.navalHullSigned(it) > 0 }
            if (!alive) decidedDuels++
            repeat(presses) { g.use(ids) }
            assertEquals(alive, (0..1).all { m.ds.navalHullSigned(it) > 0 }, what)
            // Fire pots; again after the tides; and through every box.
            if (++n % 40 == 0) m.char(if (n % 80 == 0) 'y' else ' ')
        }) { outcome != null }
        assertTrue(outcome in 1..4, what)
        for ((f, ships) in fleets) ships.forEachIndexed { kind, before -> assertTrue(s.ships(f, kind) in 0..before, "$what: ships of $f") }
        assertTrue(s.infantry(LEGION) in 0..800, what)
        return g.used
    }

    @Test
    fun duelsPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 6).flatMap { duel(ready, it) + duel(ready, it, setOf("damage")) }.toSet()
        assertEquals(setOf("repair", "fire", "crew", "damage"), used)
    }

    /** One press brings only a hull near -128 back above 0, many bring any. */
    @Test
    fun aSunkenShipStaysSunken() {
        val ready = readyOrSkip() ?: return
        for (seed in 0 until 12) duel(ready, seed, setOf("damage"), hull = 3 + seed % 4, presses = 100)
        assertTrue(decidedDuels > 0, "no duel waited with a hull at or below 0")
    }

    /** [careful]: slow through the turns, to the finish; else whipped until the driver falls. [late]: help only from then on. */
    private fun race(ready: LoadResult.Ready, seed: Int, careful: Boolean, late: Boolean = false): Set<String> {
        val g = Game(ready, seed)
        val what = "race $seed, careful $careful, late $late"
        val m = g.m
        val ds = g.ds
        g.s.treasury = 200
        m.cursor.push(false)
        var done = false
        m.start { race(m); done = true }
        m.tick()
        for (key in "${"lmh"[seed % 3]}xry ") m.char(key)
        g.until("$what: the start", 300) { m.debugPoint == DebugPoint.Race }
        ds.setRaceCdmg(PLAYER, 2) // not every race has a ram
        var held = false
        var wrecks = 0
        var overs = 0
        g.until("$what: the end", limit = 60_000, each = {
            val whip = m.debugPoint == DebugPoint.Race && (!careful || ds.raceSpd(PLAYER) < 45)
            if (whip != held) m.post(GameAction.Direction(8, whip))
            held = whip
            when {
                m.debugPoint == null -> if (m.ticks % 20 == 0L) m.post(GameAction.Cancel)
                ds.u16(RACE_OVER) != 0 -> {
                    overs++
                    val before = ds.bytes.copyOf()
                    g.use(null)
                    assertTrue(before.contentEquals(ds.bytes), "$what: over")
                }
                else -> {
                    val wreck = listOf(ds.raceState(PLAYER), ds.raceOrder(PLAYER)).any { it == CRASH || it == DOWN }
                    val before = listOf(ds.raceCdmg(PLAYER), ds.raceHorse(PLAYER))
                    if (!late || wreck) g.use(null)
                    if (wreck) {
                        wrecks++
                        assertEquals(before, listOf(ds.raceCdmg(PLAYER), ds.raceHorse(PLAYER)), what)
                    }
                }
            }
        }) { done }
        if (careful) {
            assertTrue(overs > 0, "$what: no wait after the last frame")
            assertTrue(ds.raceFin(PLAYER) != 0xFFFF, "$what: not finished")
        } else {
            assertTrue(wrecks > 0, "$what: no wreck")
        }
        return g.used
    }

    @Test
    fun racesPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 6).flatMap { race(ready, it, careful = it % 2 == 0) }.toSet()
        assertEquals(setOf("mend", "rest", "slow"), used)
        for (seed in 0 until 3) race(ready, seed, careful = false, late = true)
    }

    /** The player walks up and strikes. */
    private fun bout(ready: LoadResult.Ready, seed: Int, ids: Set<String>?): Set<String> {
        val g = Game(ready, seed)
        val what = "bout $seed, ${ids ?: "all"}"
        val m = g.m
        val ds = g.ds
        g.s.treasury = 200
        var done = false
        m.start { gladiatorShow(m); done = true }
        m.tick()
        fun pick(slot: Int, level: Int) {
            m.char('x')
            cardCentre(slot).let { (x, y) -> m.click(x, y) }
            m.char('1' + level)
        }
        m.char('x')
        pick(0, seed % 4)
        pick(if (seed % 2 == 0) 4 else 0, (seed + 2) % 4) // a man, or the cat in the first one's place
        m.char('x')
        g.until("$what: the start", 300) { m.debugPoint == DebugPoint.Bout }
        fun hp() = listOf(ARENA_P, ARENA_O).map(ds::fighterHp)
        var order = 0
        fun hold(bits: Int) {
            if (bits == order) return
            if (order != 0) m.post(GameAction.Direction(order, false))
            if (bits != 0) m.post(GameAction.Direction(bits, true))
            order = bits
        }
        var decided = 0
        g.until("$what: the end", each = {
            if (m.debugPoint == null) {
                hold(0)
                if (m.ticks % 10 == 0L) if (m.live) m.click(100, 50) else m.char('x')
            } else {
                val close = abs(ds.fighterX(ARENA_P) - ds.fighterX(ARENA_O)) < 0x14
                hold(if (close) 6 else 2)
                val before = hp()
                repeat(3) { g.use(ids) }
                if (before.any { it <= 0 }) {
                    decided++
                    assertEquals(before, hp(), what)
                } else {
                    assertTrue(hp().all { it > 0 }, what)
                }
                assertTrue(ds.s16(ARENA_CROWD) in 0..30, what)
            }
        }) { done }
        assertTrue(decided > 0, "$what: nobody fell")
        return g.used
    }

    @Test
    fun boutsPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 8).flatMap { bout(ready, it, setOf("weaken", "crowd")) + bout(ready, it, setOf("crowd")) + bout(ready, it, null) }.toSet()
        assertEquals(setOf("heal", "weaken", "crowd"), used)
    }

    /** What decides a talk with province [p]: its [band], whether the legion is [weaker], and by [rank] how it opens. */
    private class Mood(val p: Int, val band: Int, val weaker: Boolean, val rank: Int)

    private fun Game.set(mood: Mood) {
        s.rank = mood.rank
        s.popularity = listOf(67, 100, 100)[mood.band]
        s.setUnrest(mood.p, if (mood.band == 2) 0 else 80)
        s.setInfantry(LEGION, if (mood.weaker) 900 else 1000)
        s.setCavalry(LEGION, 0)
        s.setNativeInfantry(mood.p, 1000)
        s.setNativeCavalry(mood.p, 0)
        assertEquals(mood.band to mood.weaker, negoBand(s.popularity, s.unrest(mood.p)) to s.weaker(LEGION, mood.p))
    }

    /** The answers of [state] still to be given. */
    private fun Game.open(p: Int, state: Int, given: Set<Pair<Int, Int>>) = (0 until s.negoMenu(p, state).count).filter { state to it !in given }

    /** From state [from], the answer on the way to the nearest state with an [open] one; null: there is none. */
    private fun Game.way(mood: Mood, from: Int, given: Set<Pair<Int, Int>>): Int? {
        open(mood.p, from, given).firstOrNull()?.let { return it }
        val first = mutableMapOf(from to -1)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val state = queue.removeFirst()
            if (open(mood.p, state, given).isNotEmpty()) return first[state]
            val menu = s.negoMenu(mood.p, state)
            for (i in 0 until menu.count) {
                if (ds.negoAction(menu.codes[i]) <= 1) continue
                val next = s.nextState(mood.p, menu.codes[i], mood.band, mood.weaker).let { if (it == 2 && mood.p == AEGYPTUS) 15 else it }
                if (next == 2 || mood.p == AEGYPTUS && next in ENDINGS || next in first) continue
                first[next] = if (state == from) i else first.getValue(state)
                queue += next
            }
        }
        return null
    }

    /** One talk, each answer compared with its hint, until it ends or has nothing new; the states seen. */
    private fun Game.talk(mood: Mood, given: MutableSet<Pair<Int, Int>>): Set<Int> {
        val p = mood.p
        val hooks = NegoHooks()
        var done = false
        m.start { with(hooks) { parley(m, p, LEGION) }; done = true }
        fun untilMenu(line: Int) = until("the talk with $p", 6000, each = {
            if (hooks.parleys.lastOrNull()?.waiting != null) m.click(0x58, 0xAB) else if (m.inputIdle) m.post(GameAction.Char('x'.code))
        }) { done || m.debugPoint is DebugPoint.Talk && hooks.parleys.single().trace.size > line }
        untilMenu(0)
        val seen = mutableSetOf<Int>()
        while (!done) {
            val point = m.debugPoint as DebugPoint.Talk
            seen += point.state
            val before = ds.bytes.copyOf()
            val hint = menu.helpers().single().value(ds, point, 0).lines()
            use(null)
            assertTrue(before.contentEquals(ds.bytes), "looking changes nothing")
            val i = way(mood, point.state, given) ?: break
            given += point.state to i
            val d = MenuDesc(ds, NEGO_MENU)
            assertEquals((0 until d.count).map(d::label), hint.map { it.substringBefore(": ") })
            val alliances = ds.u16(ALLIANCES)
            m.click(d.x1 + d.boxX1(i) + 1, d.y1 + d.boxY1(i) + 1)
            untilMenu(hooks.parleys.single().trace.size)
            val allied = ds.u16(ALLIANCES) > alliances
            val then = when {
                hooks.parleys.single().outcome == "withdraw" -> "leave"
                hooks.calls.any { it.startsWith("landBattle") } -> "war"
                allied && !done -> "alliance, and a banquet"
                allied -> "alliance"
                done -> "the talk ends, the alliance stays"
                else -> "they go on talking"
            }
            assertEquals(then, hint[i].substringAfter(": "), "province $p, band ${mood.band}, weaker ${mood.weaker}, state ${point.state}, answer $i")
            if (then == "the talk ends, the alliance stays") {
                assertEquals(ALLIED, s.provinceStatus(p), "province $p, state ${point.state}, answer $i")
                seen += s.nextState(p, s.negoMenu(p, point.state).codes[i], mood.band, mood.weaker)
            }
        }
        return seen
    }

    /** Every answer in every state that a talk can reach, with every province but Italia; in Aegyptus up to the guards and the barge. */
    @Test
    fun theHintIsRight() {
        val ready = readyOrSkip() ?: return
        var answers = 0
        val queen = mutableSetOf<Int>()
        for (p in 1 until GameState.PROVINCE_COUNT) for (band in 0..2) for (weaker in listOf(false, true)) {
            val given = mutableSetOf<Pair<Int, Int>>()
            for (rank in listOf(0, 7)) do {
                val before = given.size
                val g = Game(ready, p)
                val mood = Mood(p, band, weaker, rank)
                g.set(mood)
                val seen = g.talk(mood, given)
                if (p == AEGYPTUS) queen += seen
            } while (given.size > before)
            answers += given.size
        }
        println("theHintIsRight: $answers answers, Aegyptus $queen")
        assertTrue(queen.containsAll((15..22).toSet()), "$queen")
    }

    private companion object {
        const val LEGION = 0
        const val AEGYPTUS = 2
        const val ALLIED = 2
        val ENDINGS = setOf(17, 18, 19, 21, 22)
        val PROVINCES = listOf(11, 5, 8, 14)
    }
}
