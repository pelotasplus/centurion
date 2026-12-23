package pl.pelotasplus.centurion.jvm

import org.junit.Rule
import org.junit.rules.Timeout
import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_O_INDEX
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ARENA_P_INDEX
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.END_BOX_TEXT
import pl.pelotasplus.centurion.arena.MEN
import pl.pelotasplus.centurion.arena.PICK_OPPONENT_TEXT
import pl.pelotasplus.centurion.arena.PICK_PLAYER_TEXT
import pl.pelotasplus.centurion.arena.REFUND_TEXT
import pl.pelotasplus.centurion.arena.THUMBS_TEXT
import pl.pelotasplus.centurion.arena.TWO_TOO_DEAR_TEXT
import pl.pelotasplus.centurion.arena.VERSUS_BOX_TEXT
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.manGeneration
import pl.pelotasplus.centurion.arena.manLost
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.manWon
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.AMPHITHEATRE
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHOW_DEMAND
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.redrawMap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The gladiator show from the strategic map and back, with the game's own [GameHooks].
 *
 * After the setup, which runs before the map loop, the tests only post [GameAction]s and tick; DS is read, never written.
 * Expected prestige, treasury and records are worked out by hand from the rules in `ov3:BDEA..C148`; the sums stand
 * beside them. Only the crowd at the end of a bout is read off a run: like the men on the cards it depends on the random
 * stream, see [SEED_DRAWS].
 */
class ArenaEndToEndTest {
    /** A loop of the show that does not yield never comes back from its tick. */
    @get:Rule
    val limit: Timeout = Timeout.seconds(30)

    private companion object {
        /** "You need an amphitheatre\nand cannot afford one.", "... Spend 50 Talents?", "Only One Show Per Turn". */
        const val AMPH_POOR = 0x161E
        const val AMPH_BUY = 0x164E
        const val SHOW_DONE = 0x167A

        const val SONG_WAIT = 4
        const val SONG_FIGHT = 5
        const val SONG_BUYING = 7
        const val SILENCE = 0xFF

        const val LEFT = 2
        const val DOWN = 4
        const val SHORT = 6
        const val UP = 8

        /**
         * Random numbers drawn before the map: other men on the cards and other bouts for the same input. With 0 to 3
         * draws a man of level 1 always beat one of level 0, and level 0 always lost to level 3.
         * When a change that is right has moved the random stream, the numbers of the bouts have to be worked out anew.
         */
        const val SEED_DRAWS = 0
        const val TUNED = "The men, the bouts and their numbers are tuned to one seed: if the random stream was changed on purpose, " +
            "work them out again or re-tune SEED_DRAWS (now $SEED_DRAWS)."

        const val RULES = "The flow came this far with the men and the bout it expects, so neither the input nor the seed is to blame: " +
            "look at the rule behind the value."

        /** The bouts here take 400 to 1,000 ticks. */
        const val BOUT_LIMIT = 6_000
        const val WALK_LIMIT = 1_000

        /** Between the cards and outside the thumbs. */
        val GAP = 105 to 98
        val THUMB_UP = 100 to 50
        val THUMB_DOWN = 200 to 50
    }

    /** Already says in which step the flow went wrong. */
    private class StepFailure(message: String, cause: Throwable) : AssertionError(message, cause)

    /** Generation, bouts won, bouts lost. */
    private data class Record(val generation: Int, val won: Int, val lost: Int)

    /** What a flow posts, with the tick it was posted after, and what the machine did. */
    private inner class Flow(val r: MapRun) {
        val m = r.m
        val ds = m.ds
        val s = GameState(ds)
        val log = mutableListOf<Pair<Long, GameAction>>()

        /** Each new value, with its first tick. */
        val contexts = mutableListOf(m.ticks to m.context)
        val songs = mutableListOf(m.ticks to song)

        val song get() = ds.u8(GameMachine.CURRENT_SONG_DS)
        val depth get() = ds.u8(SoftwareCursor.DEPTH)
        val player get() = ds.u8(ARENA_P_INDEX)
        val opponent get() = ds.u8(ARENA_O_INDEX)
        val statuses get() = List(MEN) { ds.manStatus(it) }
        fun record(man: Int) = Record(ds.manGeneration(man), ds.manWon(man), ds.manLost(man))
        fun screen() = m.display.screen.pixels.copyOf()

        // -------------------------------------------------------------- failures

        /** Where the show is, by what DOS keeps in DS. */
        private fun where() = when {
            m.context != InputContext.Arena -> "on the map or in Italia (${m.context})"
            m.live -> if (ds.fighterHp(ARENA_P) > 0 && ds.fighterHp(ARENA_O) > 0) "in the bout" else "in the bout's end or the vote"
            song == SONG_WAIT -> "at the title or the versus box"
            song == SONG_BUYING -> "buying the men"
            song == SILENCE -> "after the bout: the walk, the thumbs box or the last box"
            else -> "in the arena, song $song"
        }

        /** [block] is one step of the flow. A failure names it, where the machine is and, if known, the likely [cause]. */
        fun <T> step(
            name: String,
            cause: String = "If the machine is not where this step expects it, an input of this step or the one before was not taken.",
            block: () -> T,
        ): T = try {
            block()
        } catch (e: StepFailure) {
            throw e
        } catch (e: Throwable) {
            val state = "tick ${m.ticks}, pointer depth $depth, held ${ds.u8(HELD)}, treasury ${s.treasury}, men $player and $opponent, " +
                "hit points ${ds.fighterHp(ARENA_P)} and ${ds.fighterHp(ARENA_O)}, crowd ${ds.u16(ARENA_CROWD)}"
            throw StepFailure("STEP \"$name\": ${e.message ?: e}\nThe machine is ${where()}: $state.\n$cause", e)
        }

        // -------------------------------------------------------------- input

        fun post(a: GameAction) { log += m.ticks to a; m.post(a) }

        fun tick(n: Int = 1) = repeat(n) {
            m.tick()
            if (contexts.last().second != m.context) contexts += m.ticks to m.context
            if (songs.last().second != song) songs += m.ticks to song
        }

        fun act(a: GameAction) { post(a); tick(3) }
        fun type(keys: String) = keys.forEach { act(GameAction.Char(it.code)) }
        fun hold(bits: Int, down: Boolean) { post(GameAction.Direction(bits, down)); tick() }
        fun tap(at: Pair<Int, Int>) {
            post(GameAction.PointerMove(at.first, at.second))
            post(GameAction.PointerButton(1, true))
            tick()
            post(GameAction.PointerButton(1, false))
            tick(3)
        }

        /** Keypad, one step of a menu. */
        fun arrow(bits: Int) { hold(bits, true); hold(bits, false); tick(10) }

        // -------------------------------------------------------------- the map and Italia

        private val mapDepth = depth

        /** The pointer's depth in Italia before any show. */
        private var italiaDepth = NONE

        /** [open] leaves the pointer off the boxes. */
        fun openItalia(open: () -> Unit = { tap(145 to 117); post(GameAction.PointerMove(300, 20)); tick() }) = step("open Italia") {
            open()
            assertTrue(depth > mapDepth, "Italia's panel is not open: pointer depth $depth")
            if (italiaDepth == NONE) italiaDepth = depth
            assertInItalia()
        }

        fun leaveItalia() = step("leave Italia") {
            assertInItalia()
            act(GameAction.Cancel)
            assertEquals(mapDepth, depth, "pointer depth back on the map")
            assertTrue(m.cursor.visible, "the pointer is shown on the map")
        }

        fun assertInItalia() {
            assertEquals(InputContext.StrategicMap, m.context)
            assertEquals(italiaDepth, depth, "pointer depth in Italia")
            assertEquals(SILENCE, song, "song")
        }

        /** The map with the pointer on the sea, off everything that moves with it. */
        fun mapScreen(): ByteArray {
            post(GameAction.PointerMove(300, 20))
            tick()
            assertEquals(InputContext.StrategicMap, m.context)
            assertTrue(m.cursor.visible)
            return screen()
        }

        /** Italia is as when it is opened anew. */
        fun assertItaliaRedrawn() = step("Italia is drawn again") {
            post(GameAction.PointerMove(300, 20))
            tick()
            val italia = screen()
            leaveItalia()
            openItalia()
            assertScreen(screen(), italia, "Italia's panel, against the panel opened anew")
        }

        // -------------------------------------------------------------- the show

        /** From Italia: Hold Games, Gladiator Show. */
        fun chooseShow() = type("hg")

        fun assertTitle() {
            assertEquals(InputContext.Arena to SONG_WAIT, m.context to song, "the title and its song")
        }

        fun openShow() = step("open the show from Italia's menu") {
            chooseShow()
            assertTitle()
        }

        fun assertBox(text: Int) = m.assertBox(ds.cstr(text))

        /** Italia's menu answers with a box, and no show runs. */
        fun refused(text: Int) = step("refused: ${ds.cstr(text)}") {
            val shows = contexts.size
            val treasury = s.treasury
            chooseShow()
            assertBox(text)
            type("x")
            assertEquals(shows, contexts.size, "no show")
            assertEquals(treasury, s.treasury)
        }

        fun skipTitle(close: () -> Unit) = step("skip the title") {
            close()
            assertEquals(SONG_BUYING, song, "song of the buying")
        }

        /** The box over the cards, a card and a level 0..3. */
        fun buy(slot: Int, level: Int, box: Int, close: () -> Unit) = step("buy at slot $slot, level $level") {
            val treasury = s.treasury
            assertBox(box)
            close()
            tap(cardCentre(slot))
            type("${level + 1}")
            assertEquals(treasury - 10 * (level + 1), s.treasury, "treasury after the training")
        }

        /** Title and both men: ([slot][Pair.first], level). */
        fun buyBoth(mine: Pair<Int, Int>, other: Pair<Int, Int>, close: () -> Unit = { type("x") }) {
            openShow()
            skipTitle(close)
            buy(mine.first, mine.second, PICK_PLAYER_TEXT, close)
            buy(other.first, other.second, PICK_OPPONENT_TEXT, close)
        }

        /**
         * The versus box and the bout, by the script of `ArenaSimTest`: Left until the two are close, then the short
         * attack. [walkFromTheBox]: Left is down before the box is closed, which needs a mouse driver (Q-INPUT-02).
         * Short is still held at the end. Returns the bout's ticks.
         */
        fun fight(playerWins: Boolean, walkFromTheBox: Boolean = true, close: () -> Unit = { type("x") }): Int {
            step("the versus box") {
                assertBox(VERSUS_BOX_TEXT)
                if (walkFromTheBox) hold(LEFT, true)
                close()
                assertTrue(m.live, "the bout is on")
                assertEquals(SONG_FIGHT, song)
            }
            val from = m.ticks
            if (!walkFromTheBox) hold(LEFT, true)
            step("the bout", "Nobody fell. If the two never came close, the orders did not arrive; else the opponent keeps away. $TUNED") {
                var walking = true
                while (m.live) {
                    assertTrue(m.ticks - from < BOUT_LIMIT, "the bout is not over after $BOUT_LIMIT ticks, close: ${!walking}")
                    if (walking && abs(ds.fighterX(ARENA_P) - ds.fighterX(ARENA_O)) < 0x14) {
                        walking = false
                        post(GameAction.Direction(LEFT, false))
                        post(GameAction.Direction(SHORT, true))
                    }
                    tick()
                }
            }
            step("the end of the bout", TUNED) {
                val won = (ds.fighterHp(ARENA_P) > 0) to (ds.fighterHp(ARENA_O) > 0)
                assertEquals(playerWins to !playerWins, won, "WRONG WINNER: who stands, the player's man and the opponent")
            }
            return (m.ticks - from).toInt()
        }

        /** The walk, to the box "Thumbs Up or Down?". */
        fun toThumbs() = step("the walk to the thumbs box") {
            val before = depth
            var n = 0
            while (depth == before) { assertTrue(n++ < WALK_LIMIT, "no box after $WALK_LIMIT ticks"); tick() }
            assertBox(THUMBS_TEXT)
        }

        fun closeThumbs(close: () -> Unit) = step("close the thumbs box") {
            close()
            assertTrue(m.live, "the vote is open")
        }

        /** [input] votes; the crowd is [before] after the bout, and moves by [change]. */
        fun vote(before: Int, change: Int, input: () -> Unit) {
            step("the crowd before the vote", "If ArenaReplayTest fails too, the bout is wrong. $TUNED") { assertEquals(before, ds.u16(ARENA_CROWD), "crowd") }
            step("the vote") {
                input()
                assertTrue(!m.live, "the vote was not taken")
            }
            step("the crowd after the vote", "The other thumb was taken, or the rule of the vote is wrong; the seed is not to blame.") {
                assertEquals(before + change, ds.u16(ARENA_CROWD), "crowd")
            }
        }

        /** The last, empty box, and Italia. */
        fun leaveShow(close: () -> Unit = { type("x") }) = step("the last box") {
            assertTrue(!m.live, "no bout or vote is open")
            assertBox(END_BOX_TEXT)
            close()
            assertInItalia()
        }
    }

    /** Two screens, without printing 64,000 pixels. */
    private fun assertScreen(expected: ByteArray, actual: ByteArray, what: String) {
        val wrong = expected.indices.filter { expected[it] != actual[it] }
        if (wrong.isNotEmpty()) fail("$what: ${wrong.size} pixels differ, the first at ${wrong[0] % 320}, ${wrong[0] / 320}")
    }

    /** What a flow starts from. No show yet, and the people ask for one. */
    private class Start(val treasury: Int, val amphitheatre: Boolean = true)

    /** The map of `0.CSV` with [start], then [setup]: the only writes to DS. */
    private fun flow(
        start: Start,
        noMouse: Boolean = false,
        saves: SaveStorage = MemorySaveStorage(),
        seedDraws: Int = SEED_DRAWS,
        setup: (GameMachine) -> Unit = {},
    ): Flow? = mapLoop(noMouse, GameHooks(), saves) { run ->
        run.loadSave("0.CSV")
        val s = GameState(run.m.ds)
        s.treasury = start.treasury
        // 0.CSV has it at its limit.
        s.prestige = 50
        repeat(seedDraws) { run.m.rng.next(1) }
        run.m.ds.w16(AMPHITHEATRE, if (start.amphitheatre) 0xFFFF else 0)
        run.m.ds.w16(LAST_SHOW, 0xFFFF)
        run.m.ds.w16(SHOW_DEMAND, 0xFFFF)
        setup(run.m)
        redrawMap(run.m, NONE)
    }?.let { Flow(it) }

    /** Tillius (4), on the first card, against Publius (9), on the fifth: the whole show with taps and held buttons. */
    private fun Flow.winByTouch(): Int {
        val close = { tap(GAP) }
        openItalia()
        buyBoth(mine = 0 to 1, other = 4 to 0, close)
        step("the men on the cards", TUNED) { assertEquals(4 to 9, player to opponent) }
        val length = fight(playerWins = true, close = close)
        hold(SHORT, false)
        toThumbs()
        closeThumbs(close)
        vote(before = 11, change = 5) { tap(THUMB_UP) }
        leaveShow(close)
        return length
    }

    /** A show won, and back to the map, for [SongTourTest]. */
    internal fun wonShow(): MapRun? {
        val f = flow(Start(200)) ?: return null
        f.winByTouch()
        f.leaveItalia()
        return f.r
    }

    // ------------------------------------------------------------------ 1

    @Test
    fun showWonByTouchAndBack() {
        val f = flow(Start(200)) ?: return
        val ds = f.ds
        val held = ds.u16(GAMES_HELD)
        val map = f.mapScreen()
        assertEquals(listOf(Record(1, 2, 0), Record(2, 0, 0)), listOf(4, 9).map(f::record), "0.CSV")

        println("show won in ${f.winByTouch()} ticks")

        f.step("what the show leaves behind", RULES) {
            // 20 for level 1 and 10 for level 0.
            assertEquals(200 - 20 - 10, f.s.treasury, "treasury")
            // Won: +3; the opponent's level was not higher, so no more. The crowd wants mercy: 2 * (1 + 0 + 2) = 6 is
            // less than 11. Thumbs up is what it wants: +5. 50 + 3 + 5.
            assertEquals(58, f.s.prestige, "prestige")
            assertEquals(listOf(f.s.turn, held + 1, 0), listOf(ds.u16(LAST_SHOW), ds.u16(GAMES_HELD), ds.u16(SHOW_DEMAND)))
            // Two bouts won and now a third; the other lives, with his first defeat.
            assertEquals(listOf(Record(1, 3, 0), Record(2, 0, 1)), listOf(4, 9).map(f::record), "generation, won, lost")
            assertEquals(List(MEN) { 0 }, f.statuses, "all are free")
            assertEquals(listOf(InputContext.StrategicMap, InputContext.Arena, InputContext.StrategicMap), f.contexts.map { it.second })
            assertEquals(listOf(SONG_WAIT, SONG_BUYING, SONG_FIGHT, SONG_WAIT, SONG_FIGHT), f.r.songs.dropWhile { it != SONG_WAIT }.take(5), "songs from the title to the bout")
        }
        f.assertItaliaRedrawn()
        f.leaveItalia()
        f.step("the map after the show") { assertScreen(map, f.mapScreen(), "the map is as before the show") }
    }

    // ------------------------------------------------------------------ 2

    /** `017f:34C5`: by `DS:154C`, which only a bout sets. */
    @Test
    fun onlyOneShowPerTurn() {
        val f = flow(Start(200)) ?: return
        assertEquals("Only One Show Per Turn", f.ds.cstr(SHOW_DONE))
        f.winByTouch()
        f.refused(SHOW_DONE)
        f.leaveItalia()
        f.openItalia()
        f.refused(SHOW_DONE)

        val next = assertNotNull(flow(Start(200)) { it.ds.w16(LAST_SHOW, GameState(it.ds).turn - 1) })
        next.openItalia()
        next.openShow()
    }

    // ------------------------------------------------------------------ 3

    @Test
    fun buyingTheAmphitheatre() {
        val poor = flow(Start(49, amphitheatre = false)) ?: return
        assertEquals("You need an amphitheatre\nand cannot afford one.", poor.ds.cstr(AMPH_POOR))
        poor.openItalia()
        poor.refused(AMPH_POOR)
        assertEquals(0, poor.ds.u16(AMPHITHEATRE))

        val f = assertNotNull(flow(Start(60, amphitheatre = false)))
        val ds = f.ds
        f.openItalia()
        f.step("No to the amphitheatre") {
            f.chooseShow()
            f.m.assertYesNoBox(ds.cstr(AMPH_BUY))
            f.type("n")
            f.assertInItalia()
            assertEquals(listOf(60, 0), listOf(f.s.treasury, ds.u16(AMPHITHEATRE)), "nothing bought")
        }
        f.step("Yes to the amphitheatre") {
            f.chooseShow()
            f.m.assertYesNoBox(ds.cstr(AMPH_BUY))
            f.type("y")
            f.assertTitle()
            assertEquals(listOf(60 - 50, 0xFFFF), listOf(f.s.treasury, ds.u16(AMPHITHEATRE)), "bought")
        }
        fun tooPoorForTwo(visit: String) {
            f.skipTitle { f.type("x") }
            f.step("too poor for two men, $visit") {
                f.assertBox(TWO_TOO_DEAR_TEXT)
                f.type("x")
                f.assertInItalia()
                assertEquals(listOf(10, 0xFFFF, 0xFFFF), listOf(f.s.treasury, ds.u16(LAST_SHOW), ds.u16(SHOW_DEMAND)), "no show was held")
            }
        }
        tooPoorForTwo("first visit")
        // Open again this turn, and without another question.
        f.openShow()
        tooPoorForTwo("second visit")
        f.assertItaliaRedrawn()
    }

    // ------------------------------------------------------------------ 4

    @Test
    fun refundWhenTheSecondIsTooDear() {
        val f = flow(Start(45)) ?: return
        val held = f.ds.u16(GAMES_HELD)
        f.openItalia()
        f.openShow()
        f.skipTitle { f.type("x") }
        f.buy(0, 3, PICK_PLAYER_TEXT) { f.type("x") } // leaves 5, and a man costs 10
        f.step("the refund") {
            assertEquals(1, f.statuses.count { it == 1 }, "one man taken")
            f.assertBox(REFUND_TEXT)
            f.type("x")
            f.assertInItalia()
            assertEquals(45, f.s.treasury)
            assertEquals(List(MEN) { 0 }, f.statuses, "all are free")
            assertEquals(listOf(0xFFFF, held, 0xFFFF), listOf(LAST_SHOW, GAMES_HELD, SHOW_DEMAND).map(f.ds::u16), "no show was held")
        }
        f.openShow() // open again this turn
    }

    // ------------------------------------------------------------------ 5

    /** The first card holds a cat once its man is bought. */
    @Test
    fun lostToACat() {
        val f = flow(Start(200)) ?: return
        f.openItalia()
        f.buyBoth(mine = 0 to 0, other = 0 to 3)
        f.step("the men on the cards", TUNED) { assertEquals(4 to 12, f.player to f.opponent) }
        f.fight(playerWins = false)
        f.hold(SHORT, false)
        // No walk and no vote.
        f.leaveShow()
        f.step("what the show leaves behind", RULES) {
            assertEquals(200 - 10 - 40, f.s.treasury, "treasury")
            // Lost: nothing. A gap counts only when the lower level wins, and nobody votes.
            assertEquals(50, f.s.prestige, "prestige")
            assertEquals(f.s.turn, f.ds.u16(LAST_SHOW))
            // He had won two bouts and lost none: a new man has the name.
            assertEquals(Record(2, 0, 0), f.record(4))
            assertEquals(Record(0, 1, 0), f.record(12), "the cat")
            assertEquals(List(MEN) { 0 }, f.statuses, "all are free")
        }
    }

    // ------------------------------------------------------------------ 6

    /** Down held from the bout until the box has closed is no vote (Q-ARENA-06); pressed again it kills the loser. */
    @Test
    fun thumbsDownKillsTheMan() {
        val f = flow(Start(200)) ?: return
        f.openItalia()
        f.buyBoth(mine = 0 to 1, other = 2 to 0)
        f.step("the men on the cards", TUNED) {
            assertEquals(4 to 1, f.player to f.opponent)
            assertEquals(Record(1, 2, 0), f.record(1))
        }
        f.fight(playerWins = true)
        f.hold(SHORT, false)
        f.hold(DOWN, true)
        f.toThumbs()
        f.closeThumbs { f.type("x") }
        f.step("Down held since the bout is no vote") {
            f.tick(100)
            assertTrue(f.m.live, "the vote is still open")
            f.hold(DOWN, false)
            f.tick(2)
            assertTrue(f.m.live, "the vote is still open")
        }
        f.vote(before = 9, change = -5) { f.hold(DOWN, true) }
        f.hold(DOWN, false)
        f.tick(2)
        f.leaveShow()
        f.step("what the show leaves behind", RULES) {
            assertEquals(200 - 20 - 10, f.s.treasury, "treasury")
            // Won: +3. The crowd wants mercy, 2 * (1 + 0 + 2) = 6 is less than 9, and does not get it: -5. 50 + 3 - 5.
            assertEquals(48, f.s.prestige, "prestige")
            assertEquals(Record(1, 3, 0), f.record(4))
            // He had won two bouts and has just lost one: a new man has the name.
            assertEquals(Record(2, 0, 0), f.record(1))
            assertEquals(List(MEN) { 0 }, f.statuses, "all are free")
        }
    }

    // ------------------------------------------------------------------ 7

    @Test
    fun escapedMenStaySavedAndTheCardsStillWork() {
        val f = flow(Start(200)) ?: return
        f.openItalia()
        for (n in 1..5) {
            f.openShow()
            f.skipTitle { f.type("x") }
            f.step("Escape $n") {
                f.assertBox(PICK_PLAYER_TEXT)
                f.type("x")
                f.tap(cardCentre(0))
                f.act(GameAction.Cancel)
                f.assertInItalia()
                assertEquals(n, f.statuses.count { it == 1 }, "men taken")
            }
        }
        // rand(10) for the first card of each visit gives 4, 4, 9, 6 and 9; the first free man from there on is 4, 5, 9, 6 and 0.
        val taken = listOf(1, 0, 0, 0, 1, 1, 1, 0, 0, 1)
        f.step("the men taken", TUNED) { assertEquals(taken, f.statuses) }
        f.step("save") {
            f.leaveItalia()
            f.act(GameAction.Cancel)
            f.type("s4Show")
            assertEquals(InputContext.SaveDescription, f.m.context)
            f.act(GameAction.Confirm)
            assertEquals(listOf(3), f.m.saves.listSlots())
        }

        // Another game, with the men free and other cards than the first.
        val g = assertNotNull(flow(Start(77), saves = f.m.saves, seedDraws = SEED_DRAWS + 2))
        assertEquals(List(MEN) { 0 }, g.statuses, "another game")
        g.step("load") {
            g.act(GameAction.Cancel)
            g.type("l4")
            assertEquals(taken, g.statuses, "the men stay taken")
            assertEquals(listOf(200, 50), listOf(g.s.treasury, g.s.prestige))
        }
        g.openItalia()
        g.openShow()
        // rand(10) from F729/75A9 gives 1, 2, 9, 0, 7, 4. Men 1, 2, 3, 7 and 8 are free, and a card goes to the first free
        // man from the one drawn: 1, 2, 9 -> 3, 0 -> 7, 7 -> 8. Nobody is left for the sixth: 4's card, though he is
        // taken (Q-ARENA-05).
        val dealt = listOf(1, 2, 3, 7, 8, 4)
        g.step("the random stream at the deal", TUNED) { assertEquals(0xF729 to 0x75A9, Rng(g.ds).state()) }
        g.skipTitle { g.type("x") }
        g.step("the six cards", RULES) {
            assertEquals(listOf(1, 3, 3, 3, 1, 1, 1, 3, 3, 1), g.statuses, "1 taken, 3 on a card")
            assertScreen(g.m.cards(dealt), g.screen(), "the cards of $dealt with the first box")
        }
        g.buy(5, 1, PICK_PLAYER_TEXT) { g.type("x") }
        g.buy(4, 0, PICK_OPPONENT_TEXT) { g.type("x") }
        assertEquals(4 to 8, g.player to g.opponent, "the men of the sixth and the fifth card")
        g.fight(playerWins = true)
        g.hold(SHORT, false)
        g.toThumbs()
        g.closeThumbs { g.type("x") }
        g.vote(before = 9, change = 5) { g.tap(THUMB_UP) }
        g.leaveShow()
        g.step("what the show leaves behind", RULES) {
            assertEquals(200 - 20 - 10, g.s.treasury, "treasury")
            assertEquals(g.s.turn, g.ds.u16(LAST_SHOW))
            // As in the other wins: 50 + 3, and mercy, which 9 > 2 * (1 + 0 + 2) asks for: + 5.
            assertEquals(58, g.s.prestige, "prestige")
            assertEquals(listOf(Record(1, 3, 0), Record(1, 0, 2)), listOf(4, 8).map(g::record), "generation, won, lost")
            // 4 has fought and is free again; the other four stay taken.
            assertEquals(listOf(1, 0, 0, 0, 0, 1, 1, 0, 0, 1), g.statuses, "taken men")
        }
        g.refused(SHOW_DONE)
    }

    /** The screen with the [men]'s cards and the box over them, drawn on a machine of its own. */
    private fun GameMachine.cards(men: List<Int>): ByteArray {
        val twin = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic)
        twin.ds.w16(SoftwareCursor.VISIBLE, 0)
        val show = loadShow(twin)
        ArenaRenderer.drawBackground(twin.gfx, show)
        men.forEachIndexed { slot, man -> ArenaRenderer.drawCard(twin.gfx, show, mine = true, man, slot) }
        twin.start { messageBox(twin, twin.ds.cstr(PICK_PLAYER_TEXT)) }
        twin.tick()
        return twin.display.screen.pixels
    }

    // ------------------------------------------------------------------ 8

    /** `DS:00BA` 0: menus by arrows and Enter (`017f:5901`), cards by keypad and Space, boxes by any key, the vote by an arrow. */
    @Test
    fun noMouseShow() {
        val f = flow(Start(200), noMouse = true) ?: return
        val ds = f.ds
        val enter = { f.act(GameAction.Confirm) }
        val space = { f.type(" ") }
        assertEquals(0, ds.u16(MouseDriver.PRESENT))
        f.openItalia {
            f.m.noMouseItalia()
            f.tick(10) // a menu steps no sooner after the pointer's last move
        }
        f.step("Hold Games and Gladiator Show by arrows") {
            repeat(2) { f.arrow(DOWN) }
            enter()
            f.arrow(DOWN)
            enter()
            f.assertTitle()
        }
        f.skipTitle(space)
        f.step("the first man") {
            f.assertBox(PICK_PLAYER_TEXT)
            space()
            assertEquals(133 to 122, f.m.pointer(), "over the fifth card")
            space()
            f.tick(10)
            f.arrow(DOWN)
            enter()
            assertEquals(200 - 20, f.s.treasury, "treasury")
        }
        f.step("the second man") {
            f.assertBox(PICK_OPPONENT_TEXT)
            space()
            f.m.hold(LEFT, 60, repeat = true) { ds.s16(MouseDriver.POS_X) < 90 }
            space()
            enter()
            assertEquals(200 - 20 - 10, f.s.treasury, "treasury")
        }
        f.step("the men on the cards", TUNED) { assertEquals(9 to 2, f.player to f.opponent) }
        println("no mouse: ${f.fight(playerWins = true, walkFromTheBox = false, close = space)} ticks")
        f.hold(SHORT, false)
        f.toThumbs()
        f.closeThumbs(space)
        f.vote(before = 10, change = 5) { f.arrow(UP) }
        f.leaveShow(space)
        f.step("what the show leaves behind", RULES) {
            // Won: +3. The crowd wants mercy, 2 * (1 + 0 + 2) = 6 is less than 10, and gets it: +5. 50 + 3 + 5.
            assertEquals(58, f.s.prestige, "prestige")
            assertEquals(f.s.turn, ds.u16(LAST_SHOW))
            assertEquals(listOf(Record(2, 1, 0), Record(1, 0, 1)), listOf(9, 2).map(f::record), "generation, won, lost")
            assertEquals(List(MEN) { 0 }, f.statuses, "all are free")
            assertTrue(f.log.none { it.second is GameAction.PointerMove || it.second is GameAction.PointerButton }, "keys only")
        }
        f.leaveItalia()
    }

    // ------------------------------------------------------------------ 9

    /** The second run gets the first one's actions, by tick. */
    @Test
    fun sameInputSameShow() {
        val a = flow(Start(200)) ?: return
        val b = assertNotNull(flow(Start(200)))
        assertEquals(a.contexts.first(), b.contexts.first(), "both start on one tick")
        a.winByTouch()
        assertTrue(a.log.size > 30, "${a.log.size} actions")
        var next = 0
        while (b.m.ticks < a.m.ticks) {
            while (next < a.log.size && a.log[next].first == b.m.ticks) b.post(a.log[next++].second)
            b.tick()
        }
        assertEquals(a.log.size, next, "actions")
        assertEquals(listOf(a.contexts, a.songs, a.r.songs), listOf(b.contexts, b.songs, b.r.songs), "the runs differ: contexts and songs")
        assertContentEquals(a.ds.bytes, b.ds.bytes, "the runs differ: DS")
        assertScreen(a.screen(), b.screen(), "the runs differ: screen")
    }
}
