package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.race.DOWN
import pl.pelotasplus.centurion.race.LAPS
import pl.pelotasplus.centurion.race.MSG_BRIBED
import pl.pelotasplus.centurion.race.MSG_FAILED
import pl.pelotasplus.centurion.race.MSG_OPPONENT
import pl.pelotasplus.centurion.race.MSG_PLACES
import pl.pelotasplus.centurion.race.MSG_QUIT_PREP
import pl.pelotasplus.centurion.race.RACE_BET
import pl.pelotasplus.centurion.race.RACE_BRIBES
import pl.pelotasplus.centurion.race.RACE_CONT
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.RACE_LAST_ROLL_TURN
import pl.pelotasplus.centurion.race.RACE_MSG_PTRS
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.RACE_SKILL_BASE
import pl.pelotasplus.centurion.race.RACE_YESNO_BET
import pl.pelotasplus.centurion.race.T_ODDS
import pl.pelotasplus.centurion.race.raceAcc
import pl.pelotasplus.centurion.race.raceFin
import pl.pelotasplus.centurion.race.raceLap
import pl.pelotasplus.centurion.race.raceLat
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.racePos
import pl.pelotasplus.centurion.race.raceProv
import pl.pelotasplus.centurion.race.raceSpd
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.raceType
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.CAREER_BETS
import pl.pelotasplus.centurion.strategic.CAREER_RACES
import pl.pelotasplus.centurion.strategic.CAREER_RACES_WON
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.strategicLoop
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The chariot race and the victory parade from the strategic map and back, with the game's own [GameHooks].
 *
 * After the setup, which runs before the map loop, the tests only post [GameAction]s and tick; DS is read, never written.
 * No DOS recording moves the mouse, presses a button or steers with left or right alone (owner capture C-49), so
 * [italiaHoldGamesBetSkulduggeryWinAndParadeReturn] is the main proof that a race can be driven, and won, that way.
 *
 * The races need their expected result, and how one ends depends on the random stream: they are tuned to it by [SEED_DRAWS].
 */
class RaceEndToEndTest {
    private companion object {
        const val RACE_DONE = 0x15DC
        const val RACE_POOR = 0x15F3
        const val SILENCE = 0xFF
        const val SPACE = ' '

        /** A driver's order and state for the one frame between the crash and [DOWN] (`ov4:D2CD`, `D584`, `B6A8`). */
        const val CRASH = 11

        /**
         * Random numbers drawn before the map: other races for the same input. The [Driver] wins two in five.
         * Re-tune it when a change that is right has moved the random stream and a race no longer ends as expected.
         */
        const val SEED_DRAWS = 0

        /** The races won take about 1,300 frames, the crash and the wreck about 200. */
        const val RACE_FRAME_LIMIT = 3_000
        const val WRECK_FRAME_LIMIT = 600

        /** `ov4:C055..C213`: frames of a parade that nobody cuts, 7 ticks each. */
        const val RACE_PARADE_TICKS = 7 * (99 + 76)
        const val VICTORY_PARADE_TICKS = 7 * (189 + 76)
    }

    /** What a flow posts, with the tick it was posted after, and what the machine did. */
    private class Flow(val r: MapRun) {
        val m = r.m
        val ds = m.ds
        val s = GameState(ds)
        val log = mutableListOf<Pair<Long, GameAction>>()

        /** Each new value, with its first tick. */
        val contexts = mutableListOf(m.ticks to m.context)
        val songs = mutableListOf(m.ticks to song)
        val relative = mutableListOf(m.ticks to m.relativePointer)

        val song get() = ds.u8(GameMachine.CURRENT_SONG_DS)
        val depth get() = ds.u8(SoftwareCursor.DEPTH)
        fun message(i: Int) = ds.ptrStr(RACE_MSG_PTRS, i)

        fun post(a: GameAction) { log += m.ticks to a; m.post(a) }

        fun tick(n: Int = 1) = repeat(n) {
            m.tick()
            if (contexts.last().second != m.context) contexts += m.ticks to m.context
            if (songs.last().second != song) songs += m.ticks to song
            if (relative.last().second != m.relativePointer) relative += m.ticks to m.relativePointer
        }

        fun until(what: String, limit: Int, done: () -> Boolean) {
            var n = 0
            while (!done()) { assertTrue(n++ < limit, "$what: not after $limit ticks, in ${m.context}"); tick() }
        }

        fun act(a: GameAction) { post(a); tick(3) }
        fun type(keys: String) = keys.forEach { act(GameAction.Char(it.code)) }
        fun click(x: Int, y: Int) {
            post(GameAction.PointerMove(x, y))
            post(GameAction.PointerButton(1, true))
            tick()
            post(GameAction.PointerButton(1, false))
            tick(3)
        }

        /** Keypad, one step of a menu. */
        fun step(bits: Int) {
            post(GameAction.Direction(bits, true))
            tick()
            post(GameAction.Direction(bits, false))
            tick(11)
        }

        /** Leaves the pointer off the boxes. */
        fun openItalia() {
            click(145, 117)
            post(GameAction.PointerMove(300, 20))
            tick()
        }
        fun openRace() { type("hr") }

        /** The map with the pointer on the sea, off everything that moves with it. */
        fun mapScreen(): ByteArray {
            post(GameAction.PointerMove(300, 20))
            tick()
            assertEquals(InputContext.StrategicMap, m.context)
            assertTrue(m.cursor.visible)
            return screen()
        }

        /** What a race leaves behind, by name; all of it is in a save. */
        fun raceResults() = mapOf(
            "turn" to s.turn, "treasury" to s.treasury, "last race" to ds.u16(LAST_RACE), "skill" to ds.u8(RACE_SKILL_BASE),
            "races" to ds.u16(CAREER_RACES), "wins" to ds.u16(CAREER_RACES_WON), "bets" to dword(CAREER_BETS),
        ) + (0..2).associate { "odds $it" to ds.u8(T_ODDS + it) }
        fun screen() = m.display.screen.pixels.copyOf()

        val crashed get() = listOf(ds.raceOrder(3), ds.raceState(3)).any { it == CRASH || it == DOWN }

        /** Why a race did not end as the test needs it: [what], the race's state (chariot 3 is the player) and what to do. */
        fun unexpected(what: String): String {
            fun all(value: (Int) -> Int) = (0..3).map(value)
            return "$what. Frame ${ds.u16(RACE_FRAMES)}, over ${ds.u16(RACE_OVER) != 0}, laps ${all(ds::raceLap)}, " +
                "finish frames ${all(ds::raceFin)}, states ${all(ds::raceState)}, orders ${all(ds::raceOrder)}, first ${first()}. " +
                "The pilot is tuned to one seed: if the random stream was changed on purpose, re-tune SEED_DRAWS (now $SEED_DRAWS)."
        }

        /** First in the results, `ov4:C9B6..CA94`: by finish frame, then by the distance in the lap; a tie swaps. */
        fun first() = (3 downTo 1).fold(0) { a, k ->
            val before = ds.raceFin(k) < ds.raceFin(a) || ds.raceFin(k) == ds.raceFin(a) && ds.raceAcc(k) >= ds.raceAcc(a)
            if (before) k else a
        }

        /** After [Driver.drive]: over, by three laps, and ahead of everyone. */
        fun assertWon() {
            val frames = ds.u16(RACE_FRAMES)
            val problem = when {
                crashed -> "RACE LOST: the player crashed"
                ds.u16(RACE_OVER) == 0 -> "RACE LOST: not over after $RACE_FRAME_LIMIT frames"
                (0..2).any { ds.raceFin(it) != 0xFFFF && ds.raceFin(it) <= ds.raceFin(3) } -> "RACE LOST: an opponent finished before the player or level"
                // With one chariot left running the race ends too, and the player is given the next frame (B431..B44F).
                ds.raceLap(3) != LAPS || ds.raceFin(3) != frames -> "RACE NOT RUN TO THE END: over without the player's three laps or finish frame"
                else -> null
            }
            if (problem != null) fail(unexpected(problem))
        }
        fun dword(at: Int) = ds.u16(at) or (ds.u16(at + 2) shl 16)

        /** The gallery's end and the 18 ticks before the first frame. */
        fun toTrack() {
            until("race song", 20) { song == 3 }
            until("track", 18) { m.relativePointer }
            assertEquals(1, ds.u16(RACE_FRAMES))
        }
    }

    /** The map of `0.CSV` with [treasury] and no race yet, then [setup]: the only writes to DS. */
    private fun flow(
        treasury: Int,
        noMouse: Boolean = false,
        saves: SaveStorage = MemorySaveStorage(),
        setup: (GameMachine) -> Unit = {},
    ): Flow? = mapLoop(noMouse, GameHooks(), saves) { run ->
        run.loadSave("0.CSV")
        GameState(run.m.ds).treasury = treasury
        // 0.CSV has them at their limits.
        GameState(run.m.ds).popularity = 50
        GameState(run.m.ds).prestige = 50
        repeat(SEED_DRAWS) { run.m.rng.next(1) }
        run.m.ds.w16(LAST_RACE, 0xFFFF)
        setup(run.m)
        redrawMap(run.m, NONE)
    }?.let(::Flow)

    // ------------------------------------------------------------------ the driver

    /** What the player does in a frame, the actions that do it and the order (`DS:C302`) it has to give. */
    private enum class Input(val order: Int, val mouse: Pair<Int, Int>? = null, val buttons: List<Int> = emptyList(), val keys: Int = 0) {
        MOUSE_IN(9, mouse = -10 to 1),
        MOUSE_OUT(10, mouse = 10 to -1),
        MOUSE_BRAKE(8, mouse = 0 to 10),
        BUTTONS_WHIP(1, buttons = listOf(1, 2)),
        BUTTON_LASH_IN(2, buttons = listOf(1)),
        BUTTON_LASH_OUT(3, buttons = listOf(2)),
        KEY_IN(9, keys = 2),
        KEY_OUT(10, keys = 1),
        KEY_BRAKE(8, keys = 4),
        KEY_WHIP(1, keys = 8),
        KEY_LASH_IN(2, keys = 10),
        KEY_LASH_OUT(3, keys = 9),
    }

    /**
     * Drives the live race: by the outside lanes, whip on the straight, brake for the turns. It uses the mouse and the
     * keys in turn, 40 frames each, one [Input] a frame, and checks the order each one gives.
     */
    private inner class Driver(val f: Flow, val useMouse: Boolean = true) {
        /** Frames in which the input can only have given the order that stands after them. */
        val proven = mutableMapOf<Input, Int>()

        /** Frames in which mouse steering moved the chariot its two pixels that way. */
        var moved = 0

        /** Times `ov4:CF3F` put the pointer back in the middle. */
        var recentred = 0
        private var held: Input? = null
        private val ds get() = f.ds

        /** The turns and the run-up to them (`ov4:D1B3..D1DD`), roughly. */
        private fun turn(pos: Int) = pos in 0x01..0x29 || pos in 0x8F..0xD4 || pos > 0x152

        private fun choose(frame: Int): Input {
            val lat = ds.raceLat(3)
            val mouse = useMouse && frame / 40 % 2 == 0
            // To and fro between two lanes, so that both have to steer both ways.
            val lane = if (frame / 20 % 2 == 0) 146 else 166
            return when {
                turn(ds.racePos(3)) && ds.raceSpd(3) > (lat / 16 + 15) * 4 - 16 -> if (mouse) Input.MOUSE_BRAKE else Input.KEY_BRAKE
                lat < lane -> if (mouse) Input.MOUSE_OUT else Input.KEY_OUT
                lat > lane + 8 -> if (mouse) Input.MOUSE_IN else Input.KEY_IN
                // A lash that reaches nobody is a whip (ov4:B5D3).
                else -> when (frame / 8 % 3) {
                    0 -> if (mouse) Input.BUTTONS_WHIP else Input.KEY_WHIP
                    1 -> if (mouse) Input.BUTTON_LASH_IN else Input.KEY_LASH_IN
                    else -> if (mouse) Input.BUTTON_LASH_OUT else Input.KEY_LASH_OUT
                }
            }
        }

        private fun give(next: Input) {
            val before = held
            if (before != next) {
                before?.let(::release)
                next.buttons.forEach { f.post(GameAction.PointerButton(it, true)) }
                if (next.keys != 0) f.post(GameAction.Direction(next.keys, true))
            }
            next.mouse?.let { (dx, dy) -> f.post(GameAction.PointerDelta(dx, dy)) }
            held = next
        }

        fun release(input: Input) {
            input.buttons.forEach { f.post(GameAction.PointerButton(it, false)) }
            if (input.keys != 0) f.post(GameAction.Direction(input.keys, false))
        }

        /**
         * To the frame that ends the race, the player's crash or [RACE_FRAME_LIMIT]: [Flow.assertWon] tells which. What is
         * held then stays so, and is returned.
         */
        fun drive(): Input {
            while (true) {
                val frame = ds.u16(RACE_FRAMES)
                val stateBefore = ds.raceState(3)
                val latBefore = ds.raceLat(3)
                val turning = turn(ds.racePos(3))
                val xBefore = f.m.mouse.x
                val input = choose(frame)
                give(input)
                f.tick(7)
                assertEquals(frame + 1, ds.u16(RACE_FRAMES), "7 ticks a frame")
                if (ds.u16(RACE_OVER) != 0 || f.crashed || frame + 1 >= RACE_FRAME_LIMIT) return input
                check(input, stateBefore, "frame ${frame + 1}")
                input.mouse?.let { (dx, _) ->
                    // In a turn the chariot also slides (D2E0), and one beside it stands in the way (B84E, B886).
                    val beside = if (dx < 0) RACE_CONT + 4 else RACE_CONT
                    if (dx != 0 && !turning && ds.u16(beside) == 0 && ds.u16(beside + 2) == 0) {
                        assertEquals(dx / 5, ds.raceLat(3) - latBefore, "frame ${frame + 1}: $input moves the chariot")
                        moved++
                    }
                    if (f.m.mouse.x == 160 && xBefore + dx !in 20..300) recentred++
                }
            }
        }

        /**
         * An order stands until the driver's arm is down, then it is his state (`ov4:B567..B6A8`), a lash at nobody as a
         * whip. A whip or lash by key counts only with the arm down (`D009`).
         */
        private fun check(input: Input, stateBefore: Int, where: String) {
            if (input.keys and 8 != 0 && stateBefore != 0) return
            val order = ds.raceOrder(3)
            val state = ds.raceState(3)
            val states = if (input.order in 2..3) setOf(input.order, 1) else setOf(input.order)
            assertTrue(order == input.order || order == 0 && state in states, "$where: $input gave order $order, state $state")
            if (order == input.order || stateBefore !in states) proven.merge(input, 1, Int::plus)
        }
    }

    // ------------------------------------------------------------------ 1

    /** Leaving keeps the race open for the turn; `017f:3481..34A3` refuses a second race, and one that cannot be paid. */
    @Test
    fun italiaHoldGamesRefusalAffordabilityAndOncePerTurn() {
        val f = flow(200) ?: return
        val depth = f.depth
        f.openItalia()
        val italia = f.screen()
        repeat(2) {
            f.openRace()
            assertEquals(InputContext.ChariotRace, f.m.context, "visit ${it + 1}")
            f.type("e")
            f.m.assertYesNoBox(f.message(MSG_QUIT_PREP))
            f.type("n")
            assertEquals(InputContext.ChariotRace, f.m.context, "No stays")
            f.type("ey")
            assertEquals(InputContext.StrategicMap, f.m.context)
            assertEquals(listOf(0xFFFF, 200), listOf(f.ds.u16(LAST_RACE), f.s.treasury))
            assertContentEquals(italia, f.screen(), "Italia is drawn again")
        }
        f.act(GameAction.Cancel)
        assertEquals(depth, f.depth, "back on the map")
        assertTrue(f.m.cursor.visible)
        assertFalse(f.relative.any { it.second })

        // Refused: a box over Italia's menu, and no race behind it.
        fun refused(f: Flow, text: Int) {
            val treasury = f.s.treasury
            val rolled = f.ds.u16(RACE_LAST_ROLL_TURN)
            f.openItalia()
            f.openRace()
            f.m.assertBox(f.ds.cstr(text))
            f.type("x")
            assertEquals(listOf(InputContext.StrategicMap), f.contexts.map { it.second })
            assertEquals(listOf(treasury, rolled), listOf(f.s.treasury, f.ds.u16(RACE_LAST_ROLL_TURN)))
            f.act(GameAction.Cancel)
            assertTrue(f.m.cursor.visible)
        }
        val poor = assertNotNull(flow(4))
        assertEquals("You cannot afford to\nenter a chariot race.", poor.ds.cstr(RACE_POOR))
        refused(poor, RACE_POOR)
        val done = assertNotNull(flow(200) { it.ds.w16(LAST_RACE, GameState(it.ds).turn) })
        assertEquals("Only One Race Per Turn", done.ds.cstr(RACE_DONE))
        refused(done, RACE_DONE)
    }

    // ------------------------------------------------------------------ 2

    /** The skill base is low enough for a win to show: 0.CSV has it at its limit. */
    private fun moneyFlow() = flow(200) { it.ds.w8(RACE_SKILL_BASE, 80) }

    /** A heavy chariot, 20 talents bet and a bribe; the gallery cut by a click; [Driver] on the track up to the last frame. */
    private fun Flow.raceForMoney(): Pair<Driver, Input> {
        openItalia()
        openRace()
        type("h")
        m.assertBox(ds.cstr(EMPTY_TEXT))
        type("xb++d")
        assertEquals(20, ds.u16(RACE_BET))
        type("sb")
        m.assertBox(message(MSG_OPPONENT) + message(MSG_BRIBED))
        type("xd")
        assertEquals(listOf(1, 170), listOf(ds.u8(RACE_BRIBES), s.treasury))
        type("r") // with a bet there is no question
        assertEquals(listOf(2, 150), listOf(song, s.treasury))
        tick(50)
        click(160, 150)
        post(GameAction.PointerMove(300, 20))
        toTrack()
        val d = Driver(this)
        return d to d.drive()
    }

    /** The result box, the parade in full, and Italia. */
    private fun Flow.throughTheWin(d: Driver, held: Input) {
        // Q-RACE-06: a button and a key still held, and what is queued on the last tick, do not close the box.
        d.release(held)
        post(GameAction.PointerButton(1, true))
        post(GameAction.Direction(8, true))
        tick(6)
        assertTrue(m.relativePointer, "until the frame's end")
        assertEquals(1, m.mouse.buttons)
        post(GameAction.Char(SPACE.code))
        post(GameAction.PointerButton(2, true))
        tick()
        assertFalse(m.relativePointer)
        m.assertBox(message(MSG_PLACES))
        tick(50)
        m.assertBox(message(MSG_PLACES))
        assertEquals(0, m.mouse.buttons)
        post(GameAction.PointerButton(1, false))
        post(GameAction.Direction(8, false))
        tick(10)
        m.assertBox(message(MSG_PLACES))
        type("x")
        until("parade", RACE_PARADE_TICKS) { m.context == InputContext.StrategicMap }
    }

    /** A race won, its parade, and back to the map, for [SongTourTest]. */
    internal fun wonRace(): MapRun? {
        val f = moneyFlow() ?: return null
        val (d, held) = f.raceForMoney()
        f.assertWon()
        f.throughTheWin(d, held)
        f.act(GameAction.Cancel)
        return f.r
    }

    /** From the map to Italia's box that refuses another race, and back. */
    private fun Flow.assertNoSecondRace() {
        openItalia()
        openRace()
        m.assertBox(ds.cstr(RACE_DONE))
        type("x")
        assertEquals(InputContext.StrategicMap, m.context)
        act(GameAction.Cancel)
    }

    /** The race, then the map as it was, and a save of it loaded into another game by the game's own menus. */
    @Test
    fun italiaHoldGamesBetSkulduggeryWinAndParadeReturn() {
        val f = moneyFlow() ?: return
        val ds = f.ds
        val before = listOf(GAMES_HELD, CAREER_RACES, CAREER_RACES_WON).map(ds::u16)
        val bets = f.dword(CAREER_BETS)
        val prestige = f.s.prestige
        val popularity = f.s.popularity
        assertEquals(4, ds.u8(T_ODDS + 2))
        val map = f.mapScreen()

        val (d, held) = f.raceForMoney()
        f.assertWon()
        println("race won in ${ds.u16(RACE_FRAMES)} frames; ${d.proven}; moved ${d.moved}, recentred ${d.recentred}")
        assertTrue(ds.u16(RACE_FRAMES) > 100)
        for (input in Input.entries) assertTrue((d.proven[input] ?: 0) >= 5, "$input gave ${d.proven[input]} orders")
        assertTrue(d.moved >= 40, "steered by mouse: ${d.moved}")
        assertTrue(d.recentred >= 2, "past the edge: ${d.recentred}")

        f.throughTheWin(d, held)
        assertEquals(listOf(false, true, false), f.relative.map { it.second })
        assertEquals(listOf(InputContext.StrategicMap, InputContext.ChariotRace, InputContext.StrategicMap), f.contexts.map { it.second })
        // The tap is up again when the gallery ends, so the race starts on the same tick.
        assertEquals(listOf(SILENCE, 2, 3, SILENCE, 2, SILENCE), f.songs.drop(1).map { it.second })
        val (from, to) = f.songs.takeLast(2).map { it.first }
        assertEquals(RACE_PARADE_TICKS.toLong(), to - from, "the parade runs out")

        // Four to one: the stake back and four times as much.
        assertEquals(150 + 100, f.s.treasury)
        assertEquals(bets + 100, f.dword(CAREER_BETS))
        assertEquals(before.map { it + 1 }, listOf(GAMES_HELD, CAREER_RACES, CAREER_RACES_WON).map(ds::u16))
        assertEquals(listOf(prestige + 10, popularity + 1), listOf(f.s.prestige, f.s.popularity))
        assertEquals(3, ds.u8(T_ODDS + 2))
        assertEquals(80 + 8 - 3, ds.u8(RACE_SKILL_BASE), "first place, difficulty 0")
        assertEquals(f.s.turn, ds.u16(LAST_RACE))

        // Italia as it is when opened anew, with the new treasury.
        f.post(GameAction.PointerMove(300, 20))
        f.tick()
        val italia = f.screen()
        f.act(GameAction.Cancel)
        f.openItalia()
        assertContentEquals(f.screen(), italia, "Italia is drawn again")
        f.act(GameAction.Cancel)
        assertContentEquals(map, f.mapScreen(), "the map is as before the race")
        f.assertNoSecondRace()

        f.act(GameAction.Cancel)
        f.type("s4Race")
        assertEquals(InputContext.SaveDescription, f.m.context)
        f.act(GameAction.Confirm)
        assertContentEquals(map, f.mapScreen(), "the map after the save")
        assertEquals(listOf(3), f.m.saves.listSlots())
        val results = f.raceResults()
        assertEquals(listOf(250, 3, 85), listOf("treasury", "odds 2", "skill").map(results::get))

        // Another game, in which nothing of it is true yet.
        val g = assertNotNull(flow(77, saves = f.m.saves) { m ->
            GameState(m.ds).turn = f.s.turn + 1
            for (at in listOf(CAREER_RACES, CAREER_RACES_WON, CAREER_BETS)) m.ds.w16(at, 9_999)
            m.ds.w8(RACE_SKILL_BASE, 90)
            for (i in 0..2) m.ds.w8(T_ODDS + i, 7)
        })
        val other = g.raceResults()
        for ((name, value) in results) assertNotEquals(value, other[name], name)
        g.act(GameAction.Cancel)
        g.type("l4")
        assertEquals(results, g.raceResults(), "loaded")
        assertContentEquals(map, g.mapScreen(), "the map after the load")
        g.assertNoSecondRace()
        assertEquals(results, g.raceResults(), "refused")
    }

    // ------------------------------------------------------------------ 3

    /** Whipped into the first turn; Esc, and only Esc, cuts the medics (Q-GALLERY-04, `ov4:D875`). */
    @Test
    fun italiaHoldGamesCrashMedicsEscCutAndFailReturn() {
        // Unrest everywhere, so that whichever province gets calmer shows it.
        val f = flow(200) { m -> repeat(GameState.PROVINCE_COUNT) { GameState(m.ds).setUnrest(it, 50) } } ?: return
        val ds = f.ds
        val odds = ds.u8(T_ODDS)
        val skill = ds.u8(RACE_SKILL_BASE)
        val prestige = f.s.prestige
        val won = ds.u16(CAREER_RACES_WON)
        val races = ds.u16(CAREER_RACES)
        val unrest = List(GameState.PROVINCE_COUNT) { f.s.unrest(it) }
        assertTrue(odds < 5, "$odds")
        f.openItalia()
        f.openRace()
        f.type("lxr")
        f.m.assertYesNoBox(ds.cstr(RACE_YESNO_BET))
        f.type("y")
        f.type("$SPACE")
        f.toTrack()

        f.post(GameAction.Direction(8, true))
        var ticks = 0
        while (ds.u16(RACE_OVER) == 0 && ticks++ < 7 * WRECK_FRAME_LIMIT) f.tick()
        val wrecked = ds.u16(RACE_OVER) != 0 && ds.raceState(3) == DOWN && ds.raceFin(3) == 0xFFFF
        assertTrue(wrecked, f.unexpected("MISSING CRASH: the race did not end with the player's wreck"))
        val first = f.first()
        println("wreck after ${ds.u16(RACE_FRAMES)} frames; first in the results: $first")
        // The medics' first frame is drawn on this tick.
        val start = f.m.ticks
        val depth = f.depth
        assertEquals(start to SILENCE, f.songs.last())
        assertEquals(start to false, f.relative.last())
        fun inMedics() = ds.s16(SCREEN_CLIP + 2) == 61
        assertTrue(inMedics())
        f.post(GameAction.Direction(8, false))

        // Another key and a click a frame, for ten frames of the first part's.
        repeat(10) {
            f.post(GameAction.Char(SPACE.code))
            f.post(GameAction.PointerButton(1, true))
            f.post(GameAction.PointerButton(1, false))
            f.tick(7)
            assertTrue(inMedics(), "frame $it")
        }
        val shown = f.screen()
        f.post(GameAction.Cancel)
        f.tick(6)
        assertTrue(inMedics(), "Esc is read by the next frame")
        assertContentEquals(shown, f.screen())
        f.tick()
        assertFalse(inMedics(), "cut before its wait")
        assertFalse(shown.contentEquals(f.screen()), "and shown at once")
        f.tick(6)
        assertEquals(depth, f.depth, "the frame is waited out")
        f.tick()
        assertEquals(depth + 1, f.depth, "the box")
        assertEquals(7L * 12, f.m.ticks - start)
        f.m.assertBox(f.message(MSG_FAILED))
        f.type("x")

        assertEquals(InputContext.StrategicMap, f.m.context, "no parade")
        assertEquals(listOf(SILENCE, 2, 3, SILENCE), f.songs.drop(1).map { it.second })
        assertEquals(listOf(odds + 1, skill), listOf(ds.u8(T_ODDS), ds.u8(RACE_SKILL_BASE)))
        assertEquals(listOf(195, prestige), listOf(f.s.treasury, f.s.prestige))
        assertEquals(listOf(races + 1, won, f.s.turn), listOf(ds.u16(CAREER_RACES), ds.u16(CAREER_RACES_WON), ds.u16(LAST_RACE)))
        // The province of the first is calmer, and no other; none is when that is the player, wreck or not (CBB4..CBDC).
        val calmer = if (first == 3) null else ds.raceProv(first)
        assertEquals(unrest.mapIndexed { i, u -> if (i == calmer) 40 else u }, unrest.indices.map(f.s::unrest), "first $first, province $calmer")

        f.post(GameAction.PointerMove(300, 20))
        f.tick()
        val italia = f.screen()
        f.act(GameAction.Cancel)
        f.openItalia()
        assertContentEquals(f.screen(), italia, "Italia is drawn again")
    }

    // ------------------------------------------------------------------ 4

    /** `DS:00BA` 0: menus by arrows and Enter (`017f:5901`), the race by keypad, boxes by any key. */
    @Test
    fun noMouseChariotRaceMenuAndKeypadFlow() {
        val f = flow(200, noMouse = true) ?: return
        val ds = f.ds
        val depth = f.depth
        val enter = GameAction.Confirm
        assertEquals(0, ds.u16(MouseDriver.PRESENT))
        assertEquals("Hit any key to continue", ds.cstr(ds.u16(FOOTER)))
        f.m.noMouseItalia()
        f.tick(10) // a menu steps no sooner after the pointer's last move
        repeat(2) { f.step(4) }
        f.act(enter)
        f.act(enter)
        assertEquals(InputContext.ChariotRace, f.m.context)
        f.step(4)
        f.act(enter)
        assertEquals(listOf(1, 190), listOf(ds.raceType(3), f.s.treasury), "the medium chariot")
        f.m.assertBox(ds.cstr(EMPTY_TEXT))
        f.act(enter)
        // Up from the first item is the last: Exit, and No.
        f.step(8)
        f.act(enter)
        f.m.assertYesNoBox(f.message(MSG_QUIT_PREP))
        f.type("n")
        assertEquals(InputContext.ChariotRace, f.m.context)
        // The bet menu opens again on "more".
        repeat(2) { f.step(4) }
        repeat(4) { f.act(enter) }
        assertEquals(30, ds.u16(RACE_BET))
        repeat(3) { f.step(4) }
        f.act(enter)
        f.act(enter)
        assertEquals(listOf(2, 160), listOf(f.song, f.s.treasury))
        f.act(enter)
        f.toTrack()

        val d = Driver(f, useMouse = false)
        val held = d.drive()
        f.assertWon()
        println("no mouse: ${ds.u16(RACE_FRAMES)} frames; ${d.proven}")
        for (input in Input.entries.filter { it.keys != 0 }) assertTrue((d.proven[input] ?: 0) >= 5, "$input gave ${d.proven[input]} orders")
        assertTrue(f.log.none { it.second is GameAction.PointerDelta || it.second is GameAction.PointerMove || it.second is GameAction.PointerButton })
        f.tick(7)
        d.release(held)
        f.tick(10)
        f.m.assertBox(f.message(MSG_PLACES))
        f.act(enter)
        assertEquals(2, f.song)
        f.act(enter)
        f.until("Italia", 7) { f.m.context == InputContext.StrategicMap }
        assertEquals(f.s.turn, ds.u16(LAST_RACE))
        f.act(GameAction.Cancel)
        assertEquals(depth, f.depth, "back on the map")
        assertEquals(listOf(InputContext.StrategicMap, InputContext.ChariotRace, InputContext.StrategicMap), f.contexts.map { it.second })
    }

    // ------------------------------------------------------------------ 5

    /** The second run has no [Driver]: it gets the first one's actions, by tick. Compared before the race's result matters. */
    @Test
    fun chariotRaceDeterministicAcrossIdenticalActionLogs() {
        val a = moneyFlow() ?: return
        val b = assertNotNull(moneyFlow())
        assertEquals(a.contexts.first(), b.contexts.first(), "both start on one tick")
        var next = 0
        fun compare(where: String) {
            while (b.m.ticks < a.m.ticks) {
                while (next < a.log.size && a.log[next].first == b.m.ticks) b.post(a.log[next++].second)
                b.tick()
            }
            assertEquals(a.log.size, next, "actions, $where")
            assertContentEquals(a.ds.bytes, b.ds.bytes, "the runs differ: DS $where")
            assertContentEquals(a.screen(), b.screen(), "the runs differ: screen $where")
            assertEquals(listOf(a.contexts, a.songs, a.relative), listOf(b.contexts, b.songs, b.relative), "the runs differ, $where")
        }

        val (d, held) = a.raceForMoney()
        compare("at the race's end")
        a.assertWon()
        a.throughTheWin(d, held)
        assertTrue(a.log.size > 500, "${a.log.size} actions")
        compare("in Italia")
    }

    // ------------------------------------------------------------------ 6

    private enum class Cut { NONE, KEY, MOUSE }

    /** `099E`, `ov4:DF58`: Caesar on the map, his two boxes, the ten chariots, and the credits to song 0. */
    @Test
    fun rank8VictoryRunsCareerBoxesTenChariotParadeWithSong0AndEndCredits() {
        for (cut in Cut.entries) {
            var outcome: MapOutcome? = null
            val r = mapHandoff { run ->
                run.loadSave("0.CSV")
                run.m.rank(8)
                redrawMap(run.m, NONE)
                outcome = strategicLoop(run.m, GameHooks())
            } ?: return
            val f = Flow(r)
            val ds = f.ds
            f.tick(5)
            assertEquals(1, f.contexts.size)
            f.click(300, 20)
            assertEquals("Scythia", ds.cstr(MESSAGE))
            f.m.assertBox("Scythia") // the rank is looked at after the click is dealt with
            f.act(GameAction.Char(SPACE.code))
            f.until("career box", 20) { ds.cstr(MESSAGE).startsWith("THE MAKING OF A CONQUEROR\n") }
            f.tick(20)
            f.click(160, 100)
            assertTrue(ds.cstr(MESSAGE).startsWith("The known world lies at your feet."), "$cut: ${ds.cstr(MESSAGE)}")
            f.tick(20)
            val box = f.screen()
            assertEquals(0, ds.u16(RACE_GALLERY_LOADED))
            f.post(GameAction.Char(SPACE.code))
            f.tick()
            assertEquals(0xFFFF, ds.u16(RACE_GALLERY_LOADED), "$cut: the parade")
            assertEquals(f.m.ticks to 0, f.songs.last())
            val start = f.m.ticks

            // A new picture every 7 ticks and at no other time.
            val changes = mutableListOf<Long>()
            var last = f.screen()
            assertTrue(last.indices.count { last[it] != box[it] } > 32_000, "$cut: another picture than the box")
            fun watch(n: Int) = repeat(n) {
                f.tick()
                val now = f.screen()
                if (ds.u16(RACE_GALLERY_LOADED) != 0 && !now.contentEquals(last)) changes += f.m.ticks - start
                last = now
            }
            val length = when (cut) {
                Cut.NONE -> { watch(VICTORY_PARADE_TICKS - 1); VICTORY_PARADE_TICKS }
                Cut.KEY -> { watch(7 * 20); f.post(GameAction.Char(SPACE.code)); watch(6); 7 * 21 }
                // Seen by the poll at a frame's start (Q-GALLERY-03), and waited out.
                Cut.MOUSE -> {
                    watch(7 * 20 - 1)
                    f.post(GameAction.PointerButton(1, true))
                    watch(30)
                    f.post(GameAction.PointerButton(1, false))
                    watch(1)
                    7 * 20 + 31
                }
            }
            assertEquals(0xFFFF, ds.u16(RACE_GALLERY_LOADED), "$cut: not a tick too soon")
            f.tick()
            assertEquals(0, ds.u16(RACE_GALLERY_LOADED), "$cut: over")
            assertEquals(length.toLong(), f.m.ticks - start, "$cut")
            assertTrue(changes.all { it % 7 == 0L }, "$cut: $changes")
            assertEquals(when (cut) { Cut.NONE -> 189 + 76 - 1; Cut.KEY -> 20; Cut.MOUSE -> 21 }, changes.size, "$cut: frames")

            assertNull(outcome)
            assertEquals(0, f.song, "$cut: the song plays on")
            val credits = f.m.ticks
            f.until("end credits", 18 * 0xD8 + 0x168) { outcome != null }
            assertEquals(18L * 0xD8 + 0x168, f.m.ticks - credits, "$cut: 18 pages and the ides")
            assertEquals(MapOutcome.Victory, outcome)
            assertEquals(0, f.song, "$cut: to the end")
            assertEquals(1, r.songs.count { it == 0 }, "$cut: started once")
        }
    }
}
