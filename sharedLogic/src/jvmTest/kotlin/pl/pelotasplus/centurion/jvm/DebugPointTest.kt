package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.naval.NAVAL_BEAR
import pl.pelotasplus.centurion.naval.NAVAL_DIST
import pl.pelotasplus.centurion.naval.NavalRenderer
import pl.pelotasplus.centurion.naval.navalGrappleReq
import pl.pelotasplus.centurion.naval.navalHeading
import pl.pelotasplus.centurion.naval.navalOar
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.AMPHITHEATRE
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.NegoWait
import pl.pelotasplus.centurion.strategic.SHOW_DEMAND
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where the game says it safely waits, from the map through every event and back. */
class DebugPointTest {

    /** Plays by input and notes each new [GameMachine.debugPoint]; every tick the point has to fit what the machine does. */
    private class Watch(val m: GameMachine) {
        val ds = m.ds
        val points = mutableListOf(m.debugPoint)
        val song get() = ds.u8(GameMachine.CURRENT_SONG_DS)

        fun tick(n: Int = 1) = repeat(n) {
            m.tick()
            val point = m.debugPoint
            val fits = when (point) {
                null -> !m.relativePointer
                DebugPoint.Map -> m.context == InputContext.StrategicMap && m.cursor.visible
                is DebugPoint.Talk -> m.context == InputContext.StrategicMap
                is DebugPoint.Battle -> m.context == InputContext.LandBattle && !m.cursor.visible
                is DebugPoint.Sea -> m.context == InputContext.SeaDuel && !m.cursor.visible
                DebugPoint.Race -> m.relativePointer
                DebugPoint.Bout -> m.context == InputContext.Arena && m.live
            }
            assertTrue(fits, "$point at tick ${m.ticks}, in ${m.context}, live ${m.live}")
            if (point != points.last()) points += point
        }

        fun until(what: String, limit: Int = 30_000, done: () -> Boolean) {
            var n = 0
            while (!done()) { assertTrue(n++ < limit, "$what: not after $limit ticks, in ${m.context}, '${ds.cstr(MESSAGE)}'"); tick() }
        }

        fun untilMap() = until("the map", 300) { m.debugPoint == DebugPoint.Map }
        fun untilMessage(text: String) = until(text) { text in ds.cstr(MESSAGE) }

        fun act(a: GameAction) { m.post(a); tick(3) }
        fun type(keys: String) = keys.forEach { act(GameAction.Char(it.code)) }
        fun esc() = act(GameAction.Cancel)
        fun hold(bits: Int, down: Boolean) { m.post(GameAction.Direction(bits, down)); tick() }
        fun click(at: Pair<Int, Int>, button: Int = 1) {
            m.post(GameAction.PointerMove(at.first, at.second))
            m.post(GameAction.PointerButton(button, true))
            tick()
            m.post(GameAction.PointerButton(button, false))
            tick(3)
        }
        fun clickPlace(loc: Int, button: Int = 1) = click(anchor(ds, loc), button)

        /** Item [item] (from 0) of the parley's menu, or its prompt; then [wait]. */
        fun talk(item: Int, wait: Int) {
            val d = MenuDesc(ds, NEGO_MENU)
            click(d.x1 + d.boxX1(item) + 1 to d.y1 + d.boxY1(item) + 1)
            tick(wait)
        }

        fun openItalia() {
            click(ITALIA)
            m.post(GameAction.PointerMove(300, 20))
            tick()
        }

        fun assertNone(what: String) = assertNull(m.debugPoint, what)
        /** All of them so far, in order. */
        fun assertPoints(vararg expected: DebugPoint?) = assertEquals(expected.toList(), points)
        fun assertMap(what: String) = assertEquals(DebugPoint.Map, m.debugPoint, what)
    }

    private fun newMap(setup: (GameMachine) -> Unit = {}): Watch? = mapLoop { setup(it.m) }?.let { Watch(it.m) }

    /** The map of `0.CSV`, then [setup]. */
    private fun csvMap(saves: SaveStorage = MemorySaveStorage(), setup: (GameMachine) -> Unit = {}): Watch? = mapLoop(saves = saves) { run ->
        run.loadSave("0.CSV")
        setup(run.m)
        redrawMap(run.m, NONE)
    }?.let { Watch(it.m) }

    /** As `BattleEndToEndTest`: Legion I to war in Alpes, to the fanfare. */
    private fun battle(): Watch? {
        val w = newMap() ?: return null
        w.clickPlace(0, button = 2)
        w.assertNone("where to move the legion")
        w.clickPlace(ALPES)
        w.assertNone("the scouts")
        w.talk(0, 5)
        w.talk(2, 80) // Aggressive
        w.talk(0, 0) // Go to War
        w.until("the battle", 200) { w.m.context == InputContext.LandBattle }
        w.fanfare()
        return w
    }

    private fun Watch.fanfare() {
        type("b")
        tick(5)
        type("1")
        until("the fanfare", 600) { !m.cursor.visible }
        assertNone("the fanfare")
    }

    /** As `NavalEndToEndTest`: Fleet I against one trireme, to the first pass of the duel. */
    private fun duel(): Watch? {
        val w = csvMap { m ->
            val s = GameState(m.ds)
            s.setFleetLoc(3, 32)
            s.setFleetHome(3, 1)
            s.setFleetStatus(3, 0)
            s.setFleetLegion(3, NONE)
            for ((kind, ships) in listOf(1, 0, 0).withIndex()) s.setShips(3, kind, ships)
        } ?: return null
        w.clickPlace(33)
        w.assertNone("where to move the fleet")
        w.click(w.m.offAnchor(32))
        w.until("the flagship menu", 100) { w.m.context == InputContext.SeaDuel && w.m.cursor.visible }
        w.assertNone("the flagship menu")
        w.type("g")
        w.until("the intro", 50) { !w.m.cursor.visible }
        w.assertNone("the intro")
        w.type(" ")
        w.until("the duel", 50) { w.ds.u16(CLIP_RECT + 6) == NavalRenderer.SEA_CLIP_Y2 }
        return w
    }

    @Test
    fun onlyTheBareMapAllowsMapHelpers() {
        val dir = TestData.dataDirOrSkip() ?: return
        val w = csvMap(shippedSaves(dir)) { GameState(it.ds).setLegionStatus(0, 0) } ?: return
        w.assertMap("the start")

        fun closed(what: String, open: Watch.() -> Unit, close: Watch.() -> Unit) {
            w.open()
            w.assertNone(what)
            w.tick(20)
            w.assertNone("$what, later")
            w.close()
            w.assertMap("after $what")
        }
        closed("Italia", { click(ITALIA) }) { type("c") }
        closed("the tribute", { click(ITALIA); type("t") }) { esc(); assertNone("Italia again"); esc() }
        closed("a province", { clickPlace(ALPES) }) { type("c") }
        closed("a name", { click(300 to 20) }) { type("x") }
        closed("the legions", { type("l") }) { click(SEA) }
        closed("the provinces, two pages", { type("p") }) { click(SEA); assertNone("the second page"); click(SEA) }
        closed("the fleets", { type("f") }) { click(SEA) }
        closed("a legion's move", { clickPlace(8, button = 2) }) { esc() }
        closed("a fleet's move", { clickPlace(33) }) { esc() }
        closed("Really Quit?", { type("q") }) { type("n") }
        closed("the control menu", { esc() }) { esc() }
        closed("the slots to save", { esc(); type("s") }) { esc() }
        closed("the name of a save", { esc(); type("s4") }) { type("ab"); act(GameAction.Confirm) }
        closed("the slots to load", { esc(); type("l") }) { type("1") }
        w.type("m")
        w.assertMap("the map drawn again")
    }

    /** A revolt: its box, the battle given up in the first menu, and the box of the lost province. */
    @Test
    fun endTurnBoxesHaveNone() {
        val w = newMap { m ->
            val s = GameState(m.ds)
            s.turn = 3
            s.setProvinceStatus(ALPES, 1)
            s.setTributeRate(ALPES, 3)
            s.setUnrest(ALPES, 60)
            m.ds.w8(GameState.PROVINCES + 32 * ALPES + 0x11, 0)
            s.setLoyalty(ALPES, 0)
            s.setManpower(ALPES, 600)
            s.setLegionLoc(0, ALPES)
        } ?: return
        w.type("e")
        w.untilMessage("Alpes")
        w.assertNone("the revolt")
        w.click(160 to 100)
        w.until("the battle", 100) { w.m.context == InputContext.LandBattle }
        w.esc()
        w.untilMessage("Rebellious citizens")
        w.assertNone("the lost province")
        w.click(160 to 100)
        w.untilMap()
        w.assertPoints(DebugPoint.Map, null, DebugPoint.Map)
    }

    @Test
    fun eachEventHasItsPoint() {
        val battle = battle() ?: return
        battle.untilMessage("A Glorious Victory!")
        battle.assertNone("the report")
        battle.click(160 to 100)
        battle.untilMap()
        battle.assertPoints(
            DebugPoint.Map, null, DebugPoint.Talk(ALPES, 0, 0), null, DebugPoint.Talk(ALPES, 0, 7), null,
            DebugPoint.Battle(0), null, DebugPoint.Map,
        )

        val duel = duel() ?: return
        duel.tick(10)
        assertEquals(DebugPoint.Sea(0), duel.m.debugPoint)
        duel.type("r")
        duel.untilMessage("You retreat to safety")
        duel.assertNone("the result of the duel")
        duel.type(" ")
        duel.untilMap()
        duel.assertPoints(DebugPoint.Map, null, DebugPoint.Sea(0), null, DebugPoint.Map)

        (race() ?: return).assertPoints(DebugPoint.Map, null, DebugPoint.Race, null, DebugPoint.Map)
        (show() ?: return).assertPoints(DebugPoint.Map, null, DebugPoint.Bout, null, DebugPoint.Map)
    }

    /** As `RaceEndToEndTest`: whipped into the first turn, ten frames of the medics, and back. */
    private fun race(): Watch? {
        val w = csvMap { m ->
            GameState(m.ds).treasury = 200
            m.ds.w16(LAST_RACE, 0xFFFF)
        } ?: return null
        w.openItalia()
        w.type("hrlxry ")
        w.until("the track", 60) { w.m.relativePointer }
        assertEquals(DebugPoint.Race, w.m.debugPoint)
        w.hold(8, true)
        w.until("the wreck", 7 * 600) { w.ds.u16(RACE_OVER) != 0 }
        w.hold(8, false)
        repeat(10) { w.assertNone("the medics"); w.tick(7) }
        w.esc()
        w.tick(20)
        w.type("x")
        w.esc()
        w.untilMap()
        return w
    }

    /** As `ArenaEndToEndTest`: a bout won, the walk, the vote, and back. */
    private fun show(): Watch? {
        val w = csvMap { m ->
            GameState(m.ds).treasury = 200
            GameState(m.ds).prestige = 50
            m.ds.w16(AMPHITHEATRE, 0xFFFF)
            m.ds.w16(LAST_SHOW, 0xFFFF)
            m.ds.w16(SHOW_DEMAND, 0xFFFF)
        } ?: return null
        val left = 2
        val short = 6
        w.openItalia()
        w.type("hg")
        w.type("xx")
        w.click(cardCentre(0))
        w.type("2x")
        w.click(cardCentre(4))
        w.type("1")
        w.hold(left, true)
        w.type("x")
        assertEquals(DebugPoint.Bout, w.m.debugPoint)
        w.until("the two are close", 6_000) { abs(w.ds.fighterX(ARENA_P) - w.ds.fighterX(ARENA_O)) < 0x14 }
        w.hold(left, false)
        w.hold(short, true)
        w.until("the end of the bout", 6_000) { !w.m.live }
        w.assertNone("the walk")
        w.hold(short, false)
        val depth = w.ds.u8(SoftwareCursor.DEPTH)
        w.until("the thumbs", 1_000) { w.ds.u8(SoftwareCursor.DEPTH) != depth }
        w.type("x")
        assertTrue(w.m.live, "the vote")
        w.tick(20)
        w.assertNone("the vote")
        w.click(100 to 50)
        assertTrue(!w.m.live, "voted")
        w.type("x")
        w.esc()
        w.untilMap()
        return w
    }

    /** Only in the menu: not in the scouts' prompt, the pauses, the banquet, the guards or the barge. */
    @Test
    fun aTalkHasItsPointOnlyInItsMenu() {
        for (v in NEGO_VECTORS.filter { it.battle == null }) {
            replayNego(v) { wait, i ->
                val parley = hooks.parleys.single()
                val expected = if (wait == NegoWait.Menu) DebugPoint.Talk(v.prov, 0, parley.state) else null
                assertEquals(expected, m.debugPoint, "${v.name}, wait $i")
            } ?: return
        }
    }

    @Test
    fun theCommandBarHasNone() {
        val w = battle() ?: return
        w.type(" ") // ends the fanfare
        w.tick(3)
        w.type(" ")
        w.until("the command bar", 60) { w.m.cursor.visible }
        w.assertNone("the command bar")
        w.tick(50)
        w.type("s")
        w.assertNone("all orders")
        w.click(160 to 100)
        w.assertNone("the command bar again")
        w.type("d")
        w.until("the battle goes on", 30) { !w.m.cursor.visible }
        w.tick(24)
        assertEquals(DebugPoint.Battle(0), w.m.debugPoint)
        w.type(" ")
        w.until("the command bar once more", 60) { w.m.cursor.visible }
        w.assertNone("the command bar once more")
        // The first step of the battle comes before the bar opens.
        assertEquals(listOf(DebugPoint.Battle(0), null, DebugPoint.Battle(0), null), w.points.takeLast(4))
    }

    /** The boarding, its box, the sinking, the fleet's rolls and the result. */
    @Test
    fun aBoardingHasNone() {
        val w = duel() ?: return
        val ds = w.ds
        val held = mutableMapOf("turn" to 0, "oars" to 0)
        fun steer(what: String, bits: Int) {
            val before = held.getValue(what)
            if (bits == before) return
            if (before != 0) w.m.post(GameAction.Direction(before, false))
            if (bits != 0) w.m.post(GameAction.Direction(bits, true))
            held[what] = bits
        }
        // Rome's oars stay below the speed that has this song too.
        w.until("the boarding", 12_000) {
            if (w.m.inputIdle) {
                if (ds.u16(NAVAL_DIST) < 60 && ds.navalGrappleReq(1) == 0) {
                    w.m.post(GameAction.Confirm)
                } else {
                    val off = (ds.u8(NAVAL_BEAR) - ds.navalHeading(1)) and 0x0F
                    steer("turn", if (off == 0) 0 else if (off <= 8) 1 else 2)
                    steer("oars", if (ds.navalOar(1) < 3) 8 else if (ds.navalOar(1) > 3) 4 else 0)
                }
            }
            w.song == SONG_BOARDING
        }
        for (what in held.keys.toList()) steer(what, 0)
        w.assertNone("the boarding")
        w.until("its box") { "board" in ds.cstr(MESSAGE).lowercase() }
        w.assertNone("the box of the boarding")
        w.type(" ")
        w.untilMessage("met the ")
        w.assertNone("the result")
        w.type(" ")
        w.untilMap()
        w.assertPoints(DebugPoint.Map, null, DebugPoint.Sea(0), null, DebugPoint.Map)
    }

    @Test
    fun thePointIsGoneAfterAnException() {
        for (failure in listOf(IllegalStateException("broken"), CancellationException("cancelled"))) {
            val m = GameMachine(SyntheticBoot.ds(), SyntheticBoot.assets())
            assertNull(m.debugPoint)
            m.start {
                val answer = m.at(DebugPoint.Race) { nextTick(); 7 }
                assertEquals(7 to null, answer to m.debugPoint)
                nextTick()
                m.at(DebugPoint.Map) { nextTick(); throw failure }
            }
            assertEquals(DebugPoint.Race, m.debugPoint)
            m.tick()
            assertNull(m.debugPoint)
            m.tick()
            assertEquals(DebugPoint.Map, m.debugPoint)
            assertEquals(failure.message, assertFailsWith<IllegalStateException> { m.tick() }.message)
            assertNull(m.debugPoint)
        }
    }

    private companion object {
        const val ALPES = 11
        const val SONG_BOARDING = 16
        val ITALIA = 145 to 117
        val SEA = 125 to 114
    }
}
