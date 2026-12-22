package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_BLOCKS
import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_DOWNS
import pl.pelotasplus.centurion.arena.ARENA_HITS
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_O_INDEX
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ARENA_P_INDEX
import pl.pelotasplus.centurion.arena.ARENA_UPS
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.ArenaSim
import pl.pelotasplus.centurion.arena.END_BOX_TEXT
import pl.pelotasplus.centurion.arena.OrderTaps
import pl.pelotasplus.centurion.arena.PICK_PLAYER_TEXT
import pl.pelotasplus.centurion.arena.ShowAssets
import pl.pelotasplus.centurion.arena.ShowEnd
import pl.pelotasplus.centurion.arena.THUMBS_TEXT
import pl.pelotasplus.centurion.arena.VERSUS_BOX_TEXT
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterLast
import pl.pelotasplus.centurion.arena.fighterState
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.loadFighters
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.manGeneration
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.SHOW_DEMAND
import pl.pelotasplus.centurion.strategic.SHOW_ODDS
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.text.FontLoader
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** `ov3:B0E0..C148`, the live gladiator show: its order, waits, songs, orders, vote and clean-up. */
class ArenaShowTest {
    /** Where [limit] says a test hangs: the last stage it asked for. */
    @Volatile
    private var stage = "start"

    /** A loop of the show that does not yield never comes back from its tick, so every test has a limit of its own. */
    @get:Rule
    val limit = TestRule { test, description ->
        object : Statement() {
            override fun evaluate() {
                var failure: Throwable? = null
                val runner = thread(isDaemon = true) {
                    try { test.evaluate() } catch (e: Throwable) { failure = e }
                }
                runner.join(LIMIT_MS)
                if (runner.isAlive) {
                    throw AssertionError("${description.methodName} hangs at $stage").apply { stackTrace = runner.stackTrace }
                }
                failure?.let { throw it }
            }
        }
    }

    private val ready by lazy(::readyOrSkip)

    /** `GameHooks.gladiatorShow` on `captures/[dir]/entry.bin`, its title just on; [before] runs on the machine first. */
    private fun live(dir: String = "slice63/up", before: GameMachine.() -> Unit = {}): LiveScene? {
        val ready = ready ?: return null
        return arenaScene(ready, capture("$dir/entry.bin") ?: return null).apply {
            m.cursor.setSprite(m.assets.init[0], 0)
            m.before()
            stage = "title"
            start { with(GameHooks()) { gladiatorShow(m) } }
        }
    }

    private val LiveScene.ds get() = m.ds
    private val LiveScene.song get() = ds.u8(GameMachine.CURRENT_SONG_DS)
    private val LiveScene.depth get() = ds.u8(SoftwareCursor.DEPTH)
    private fun LiveScene.hold(bits: Int, down: Boolean) = postAt(ticks + 1, GameAction.Direction(bits, down))

    private fun LiveScene.until(what: String, limit: Int = 6000, end: LiveScene.() -> Boolean) {
        val from = ticks
        while (!end()) { assertTrue(ticks < from + limit, "no $what"); tickTo(ticks + 1) }
    }

    /** To the empty box over the versus screen, by a key at the title. */
    private fun LiveScene.toVersus(player: Pair<Int, Int> = 0 to 1, opponent: Pair<Int, Int> = 4 to 0) = apply {
        stage = "buying"
        closeBox()
        buy(ShowSpec("", player, opponent))
        assertEquals(DEPTH + 2, depth, "the versus box")
    }

    /** To the first pass of the bout, with [held] down. */
    private fun LiveScene.toBout(player: Pair<Int, Int> = 0 to 1, opponent: Pair<Int, Int> = 4 to 0, held: Int = 0) = apply {
        toVersus(player, opponent)
        if (held != 0) hold(held, true)
        assertFalse(m.live)
        stage = "bout"
        postAt(ticks + 1, GameAction.Char('x'.code))
        assertTrue(m.live, "the bout is on")
    }

    /** The bout to its end: Left is down until he is close, then [attack]; null = nothing. Returns its ticks. */
    private fun LiveScene.fight(attack: Int?, eachTick: LiveScene.(Int) -> Unit = {}): Int {
        val from = ticks
        var walking = attack != null
        stage = "bout or walk"
        while (m.live) {
            assertTrue(ticks < from + 6000, "the bout does not end")
            if (walking && abs(ds.fighterX(ARENA_P) - ds.fighterX(ARENA_O)) < 0x14) {
                walking = false
                m.post(GameAction.Direction(LEFT, false))
                m.post(GameAction.Direction(attack!!, true))
            }
            tickTo(ticks + 1)
            eachTick(ticks - from)
        }
        return ticks - from
    }

    /** To "Thumbs Up or Down?", after the first of `ArenaSimTest`'s bouts: the player's man has won. */
    private fun LiveScene.toThumbs(player: Pair<Int, Int> = 0 to 1, opponent: Pair<Int, Int> = 4 to 0) = apply {
        toBout(player, opponent, LEFT)
        fight(SHORT)
        hold(SHORT, false)
        until("vote") { depth == DEPTH + 2 }
    }

    private fun LiveScene.toVote(player: Pair<Int, Int> = 0 to 1, opponent: Pair<Int, Int> = 4 to 0) = apply {
        toThumbs(player, opponent)
        stage = "vote"
        closeBox()
        assertVoting("the box is closed by a key")
    }

    private fun LiveScene.assertVoting(label: String) {
        assertEquals(DEPTH + 1 to true, depth to m.live, label)
    }

    private fun LiveScene.assertVoted(down: Boolean, before: Int, label: String) {
        assertEquals(DEPTH + 2 to false, depth to m.live, "$label: the last box")
        assertEquals(before + if (down) 1 else 0, ds.manGeneration(ds.u8(ARENA_O_INDEX)), "$label: O is a new man")
    }

    private val LiveScene.generation get() = ds.manGeneration(ds.u8(ARENA_O_INDEX))

    /** A machine of its own with this one's state and pictures. */
    private fun GameMachine.twin() = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic).also {
        it.ds.w16(SoftwareCursor.VISIBLE, 0)
        display.screen.pixels.copyInto(it.display.screen.pixels)
    }

    /** What the screen would be with [draw] on top. */
    private fun GameMachine.with(draw: GameMachine.(ShowAssets) -> Unit): ByteArray =
        twin().run { draw(loadShow(this)); display.screen.pixels }

    private fun GameMachine.box(text: Int) {
        start { messageBox(this@box, ds.cstr(text)) }
        tick()
    }

    // ------------------------------------------------------------------ title

    @Test
    fun Q_ARENA_04_theTitleLasts432TicksOrUntilAClick() {
        val s = live() ?: return
        assertContentEquals(s.m.with { ArenaRenderer.drawTitle(gfx, it) }, s.m.display.screen.pixels)
        assertEquals(InputContext.Arena, s.m.context)
        s.tickTo(431)
        assertEquals(listOf("play(4)"), s.music.events)
        s.tickTo(432)
        assertEquals(listOf("play(4)", "play(7)"), s.music.events)

        val press = { b: Int -> GameAction.PointerButton(b, true) }
        for (a in listOf(press(1), press(2), GameAction.Cancel, GameAction.Char(' '.code))) {
            val c = live() ?: return
            c.tickTo(49)
            assertEquals(4, c.song)
            c.postAt(50, a)
            assertEquals(7, c.song, "$a")
        }
        // 03AA drops keys without an ASCII code.
        val arrow = live() ?: return
        arrow.postAt(50, GameAction.Direction(8, true))
        arrow.tickTo(431)
        assertEquals(4, arrow.song)
    }

    @Test
    fun Q_ARENA_04_theMenuClickIsNotATitleClick() {
        val s = live { post(GameAction.PointerButton(1, true)); tick() } ?: return
        s.tickTo(29)
        assertEquals(4, s.song)
        s.postAt(30, GameAction.PointerButton(1, false))
        // 35DB in the port: the release is polled on tick 30 and the loop left on the next.
        s.tickTo(31 + 431)
        assertEquals(4, s.song)
        s.tickTo(31 + 432)
        assertEquals(7, s.song)
    }

    @Test
    fun aTitleClickTakesNoCard() {
        val s = live() ?: return
        s.m.post(GameAction.PointerMove(30, 30))
        s.postAt(20, GameAction.PointerButton(1, true))
        fun stands() {
            s.m.assertBox(s.ds.cstr(PICK_PLAYER_TEXT))
            assertEquals(0, (0 until 10).count { s.ds.manStatus(it) == 1 })
        }
        s.tickTo(70)
        stands()
        s.postAt(71, GameAction.PointerButton(1, false))
        s.tickTo(120)
        stands()
        s.closeBox()
        assertEquals(DEPTH + 1, s.depth)
    }

    // ------------------------------------------------------------------ order and songs

    @Test
    fun songsOfAWonShow() {
        val s = live() ?: return
        s.toVersus()
        assertEquals(listOf("play(4)", "play(7)", "play(5)", "play(4)"), s.music.events)
        s.hold(LEFT, true)
        s.postAt(s.ticks + 1, GameAction.Char('x'.code))
        assertEquals("play(5)", s.music.events.last())
        s.fight(SHORT)
        val bout = s.music.events.drop(5)
        assertEquals("stop", bout.last(), "BB30")
        assertTrue(bout.dropLast(1).all { it in setOf("play(4)", "play(5)", "play(6)") }, "$bout")
        assertEquals(0xFF, s.song)
        s.hold(SHORT, false)
        s.until("vote") { depth == DEPTH + 2 }
        s.closeBox()
        s.clickAt(100, 50)
        s.closeBox()
        assertTrue(s.done)
        assertEquals("stop", s.music.events.last(), "B327")
        assertEquals(2, s.music.events.count { it == "stop" })
        s.assertLeft("won")
    }

    /** `BBBF` in `C0BD`/`C0C9` may start a song; `B327` stops it before the last box, and that is before the men are free (`B353`). */
    @Test
    fun theVotesOwnSongIsStoppedBeforeTheLastBox() {
        val s = live()?.toVote() ?: return
        for (run in listOf(ARENA_UPS, ARENA_DOWNS)) s.ds.w16(run, 3)
        val before = s.music.events.size
        s.clickAt(200, 50)
        val after = s.music.events.drop(before)
        assertEquals(2, after.size, "$after")
        assertTrue(after[0].startsWith("play("), "$after")
        assertEquals("stop", after[1])
        assertEquals(0xFF, s.song)
        s.m.assertBox(s.ds.cstr(END_BOX_TEXT))
        val p = s.ds.u8(ARENA_P_INDEX)
        assertEquals(1, s.ds.manStatus(p), "taken until the box is closed")
        s.closeBox()
        assertTrue(s.done)
        assertEquals(0, s.ds.manStatus(p))
        assertEquals(before + 2, s.music.events.size)
    }

    /** The four recorded ways out of the buying, pointer included: B452..B473 leaves it shown, B1FC takes that back. */
    @Test
    fun songsWithoutABout() = eachBackingOut { s, dir ->
        assertEquals(listOf("play(4)", "play(7)", "stop"), s.music.events, dir)
        s.assertLeft(dir)
    }

    @Test
    fun backingOutKeepsTheTurn() = eachBackingOut { s, dir ->
        val entry = capture("$dir/entry.bin")!!
        val kept = listOf(LAST_SHOW, LAST_SHOW + 1, GAMES_HELD, GAMES_HELD + 1, SHOW_ODDS, SHOW_DEMAND, SHOW_DEMAND + 1)
        assertEquals(emptyList(), s.ds.differences(entry, kept), dir)
        val spec = SHOWS.single { it.dir == dir }
        assertEquals(emptyList(), s.ds.differences(capture("$dir/${spec.end}")!!, listOf(0x634A, 0x634B) + (0x7E3E..0x7EBF)), dir)
    }

    private fun eachBackingOut(check: (LiveScene, String) -> Unit) {
        val shows = SHOWS.filter { !it.hasBout }
        assertEquals(4, shows.size)
        for (show in shows) {
            val s = live(show.dir) ?: return
            s.closeBox()
            s.buy(show)
            assertTrue(s.done, show.dir)
            assertTrue(s.m.inputIdle, "${show.dir}: nothing sent after the end")
            check(s, show.dir)
        }
    }

    /** `ov3:B2F3..B303`, `B313`; `0ED4` is a signed byte. */
    @Test
    fun theShowIsHeldWhenTheBoutStarts() {
        for ((odds, after) in listOf(10 to 10, 11 to 10, 3 to 3, 0x80 to 0x80)) {
            val s = live { ds.w8(SHOW_ODDS, odds); ds.w16(SHOW_DEMAND, 0x0101); ds.w16(GAMES_HELD, 0xFF); ds.w16(LAST_SHOW, 0x1234) } ?: return
            s.toVersus()
            assertEquals(listOf(odds, 0x0101, 0xFF), listOf(s.ds.u8(SHOW_ODDS), s.ds.u16(SHOW_DEMAND), s.ds.u16(GAMES_HELD)))
            s.postAt(s.ticks + 1, GameAction.Char('x'.code))
            assertEquals(listOf(after, 0, 0x100), listOf(s.ds.u8(SHOW_ODDS), s.ds.u16(SHOW_DEMAND), s.ds.u16(GAMES_HELD)))
            assertEquals(0x1234, s.ds.u16(LAST_SHOW), "only after the bout")
            if (odds != 11) continue
            s.hold(LEFT, true)
            s.fight(SHORT)
            assertEquals(GameState(s.ds).turn, s.ds.u16(LAST_SHOW))
        }
    }

    // ------------------------------------------------------------------ pictures

    /** `B17F`: the names are white whatever the text colour was, on the cards and on the versus screen. */
    @Test
    fun theTextColourIsSetForTheCards() {
        val s = live { ds.w16(TEXT_COLOUR, 4) } ?: return
        val men = dealtMen(s.ds)
        s.closeBox()
        val cards = s.m.with { a ->
            ds.w16(TEXT_COLOUR, 0x0F)
            ArenaRenderer.drawBackground(gfx, a)
            men.forEachIndexed { slot, man -> ArenaRenderer.drawCard(gfx, a, mine = true, man, slot) }
            box(PICK_PLAYER_TEXT)
        }
        assertContentEquals(cards, s.m.display.screen.pixels, "cards")
        s.buy(ShowSpec("", 0 to 1, 4 to 0))
        val versus = s.m.with { a ->
            ds.w16(TEXT_COLOUR, 0x0F)
            ArenaRenderer.drawVersus(gfx, a)
            box(VERSUS_BOX_TEXT)
        }
        assertContentEquals(versus, s.m.display.screen.pixels, "versus")
    }

    private fun assertRows(expected: ByteArray, actual: ByteArray, rows: IntRange, label: String) {
        val at = { p: ByteArray -> p.copyOfRange(320 * rows.first, 320 * (rows.last + 1)) }
        assertContentEquals(at(expected), at(actual), label)
    }

    private fun GameMachine.assertCrowdBar(label: String) =
        assertRows(with { ArenaRenderer.drawCrowd(gfx) }, display.screen.pixels, 0x0A..0x13, label)

    /** `BA78`, `BAB0`, `BB60`: hit points and crowd are on the screen as soon as they change. */
    @Test
    fun theBarsFollowTheBout() {
        val s = live()?.toBout(held = LEFT) ?: return
        val first = s.m.with { a ->
            ArenaRenderer.drawArena(gfx, a)
            ArenaRenderer.drawFighters(gfx, a, loadFighters(this))
            for (player in listOf(true, false)) ArenaRenderer.drawHp(gfx, player)
            ArenaRenderer.drawCrowdBox(gfx)
            ArenaRenderer.drawCrowd(gfx)
        }
        assertContentEquals(first, s.m.display.screen.pixels, "the first pass")
        val hps = mutableSetOf<Int>()
        val crowds = mutableSetOf<Int>()
        s.fight(SHORT) { tick ->
            if (!hps.add(ds.fighterHp(ARENA_P) * 256 + ds.fighterHp(ARENA_O)) and !crowds.add(ds.u16(ARENA_CROWD))) return@fight
            m.assertCrowdBar("crowd at $tick")
            assertRows(m.with { for (p in listOf(true, false)) ArenaRenderer.drawHp(gfx, p) }, m.display.screen.pixels, 0xBC..0xC1, "hp at $tick")
        }
        assertTrue(hps.size > 5 && crowds.size > 5, "$hps $crowds")
    }

    /** `BAEB` comes before the test for the end (`BAF5`): a cooling in the last pass is drawn too. */
    @Test
    fun aCoolingInTheLastPassIsDrawn() {
        val s = live()?.toBout(0 to 3, 0 to 0, LEFT) ?: return
        var crowd = -1
        val length = s.fight(SHORT) { tick ->
            if (tick == 479) {
                crowd = ds.u16(ARENA_CROWD)
                ds.w16(0x4A, ds.u16(0x42) - 300) // timer 1
            }
        }
        assertEquals(480, length)
        assertEquals(crowd - 1, s.ds.u16(ARENA_CROWD))
        s.m.assertCrowdBar("last pass")
    }

    /**
     * The walk and the vote down, for which no capture exists: every pass of 4 ticks shows the picture that
     * [ShowEnd]'s rules give on a copy of the state, for a winner on either side.
     */
    @Test
    fun theWalkAndTheVoteDownOnTheScreen() {
        val floor = 0x7E..0xB9
        for ((player, opponent) in listOf((0 to 1) to (4 to 0), (0 to 0) to (4 to 3))) {
            val s = live()?.toBout(player, opponent, LEFT) ?: return
            var last = DsImage()
            s.fight(SHORT) { if (m.live) last = DsImage(ds.bytes.copyOf()) }
            val c = GameMachine(last, s.m.assets, strategic = s.m.strategic)
            val show = loadShow(c)
            val men = loadFighters(c)
            // The show has made its first pass already; the copy starts from the tick before, and settles itself.
            val end = ShowEnd(ArenaSim(last, Rng(last), PcTimer(last)) {})
            assertTrue(end.settle())
            var passes = 0
            do {
                end.walkBegin()
                ArenaRenderer.drawFighters(c.gfx, show, men)
                val picture = c.display.screen.pixels.copyOf()
                for (tick in 0..3) {
                    assertRows(picture, s.m.display.screen.pixels, floor, "pass $passes, tick $tick")
                    assertEquals(DEPTH + 1, s.depth)
                    s.tickTo(s.ticks + 1)
                }
                passes++
            } while (!end.walkEnd())
            assertTrue(passes > 5)
            assertEquals(DEPTH + 2, s.depth, "the box, on the tick the walk ends")
            assertTrue(0xFF in listOf(ARENA_P, ARENA_O).map(s.ds::fighterState), "as recorded at the vote")
            s.hold(SHORT, false)
            val thumbs = s.m.with { a -> ArenaRenderer.drawThumbs(gfx, a); ArenaRenderer.drawCrowd(gfx); box(THUMBS_TEXT) }
            assertContentEquals(thumbs, s.m.display.screen.pixels, "thumbs, crowd and box")

            s.closeBox()
            s.clickAt(200, 50)
            end.vote(down = true)
            ArenaRenderer.drawFighters(c.gfx, show, men)
            assertRows(c.display.screen.pixels, s.m.display.screen.pixels, floor, "after the vote down")
            s.m.assertCrowdBar("C0BD")
            s.m.assertBox("")
        }
    }

    /** `BB60` from `C0BD` and `C0C9`. */
    @Test
    fun theVoteMovesTheCrowdsBar() {
        for (x in listOf(100, 200)) {
            val s = live()?.toVote() ?: return
            val crowd = s.ds.u16(ARENA_CROWD)
            s.clickAt(x, 50)
            assertEquals(5, abs(s.ds.u16(ARENA_CROWD) - crowd))
            s.m.assertCrowdBar("$x")
        }
    }

    /** `drawFighters` throws on FFh, which would end these shows: men and a cat, either side the winner, both votes. */
    @Test
    fun noManIsEverDrawnInStateFFh() {
        class Case(val player: Pair<Int, Int>, val opponent: Pair<Int, Int>, val attack: Int?, val winner: Int, val votes: List<Int?>)
        val cases = listOf(
            Case(0 to 1, 4 to 0, SHORT, ARENA_P, listOf(100, 200)),
            Case(0 to 0, 4 to 3, SHORT, ARENA_O, listOf(100, 200)),
            Case(0 to 3, 0 to 0, SHORT, ARENA_P, listOf(null)),
            Case(0 to 3, 0 to 0, null, ARENA_O, listOf(null)),
        )
        for (c in cases) for (vote in c.votes) {
            val s = live()?.toBout(c.player, c.opponent, if (c.attack == null) 0 else LEFT) ?: return
            s.fight(c.attack)
            val loser = if (c.winner == ARENA_P) ARENA_O else ARENA_P
            assertTrue(s.ds.fighterHp(c.winner) > 0 && s.ds.fighterHp(loser) <= 0)
            if (c.attack != null) s.hold(SHORT, false)
            s.until("box") { depth == DEPTH + 2 }
            assertEquals(0xFF, s.ds.fighterState(loser))
            s.closeBox()
            if (vote != null) {
                s.clickAt(vote, 50)
                s.closeBox()
            }
            assertTrue(s.done)
            s.assertLeft("$vote")
        }
    }

    // ------------------------------------------------------------------ the bout

    /** The first bout of `ArenaSimTest.scriptedBoutsEndAsInTheModel`, by keys. */
    @Test
    fun Q_ARENA_08_fourTicksAPass() {
        val s = live()?.toBout(held = LEFT) ?: return
        assertEquals(744, s.fight(SHORT))
        assertEquals(
            listOf(18, -2, 8, 7, 0),
            listOf(s.ds.fighterHp(ARENA_P), s.ds.fighterHp(ARENA_O), s.ds.u16(ARENA_CROWD), s.ds.u16(ARENA_HITS), s.ds.u16(ARENA_BLOCKS)),
        )
        s.assertPass(from = s.ticks)
    }

    /** `BF91`: each step of the walk is 4 ticks as well, to the tick the box is up. */
    private fun LiveScene.assertPass(from: Int) {
        until("vote") { depth == DEPTH + 2 }
        assertEquals(0, (ticks - from) % 4)
    }

    /** P's state in the pass of tick [n] of the bout that started at [from]. */
    private fun LiveScene.stateAt(from: Int, n: Int): Int { tickTo(from + n); return ds.fighterState(ARENA_P) }

    @Test
    fun Q_ARENA_07_aShortPressCountsAtTheNextOrder() {
        val s = live()?.toBout(0 to 0, 4 to 0) ?: return
        val from = s.ticks
        s.postAt(from + 10, GameAction.Direction(SHORT, true))
        s.postAt(from + 12, GameAction.Direction(SHORT, false))
        for (n in 12..63) assertEquals(0, s.stateAt(from, n), "tick $n")
        assertEquals(4, s.stateAt(from, 64))
        assertEquals(4, s.ds.fighterLast(ARENA_P))
        assertEquals(0, s.stateAt(from, 128))
        assertEquals(0, s.ds.fighterLast(ARENA_P), "one press, one order")
    }

    /** A press held on, against the rules alone with `DS:00A2` itself: the same bout, pass by pass. */
    @Test
    fun Q_ARENA_07_aHeldKeyIsAsInDos() {
        val dos = bout(0 to 0, 4 to 0) ?: return
        val s = live()?.toBout(0 to 0, 4 to 0) ?: return
        val from = s.ticks
        for (pass in 1..150) {
            if (pass == 4) s.postAt(from + 10, GameAction.Direction(SHORT, true))
            s.tickTo(from + 4 * (pass - 1))
            assertTrue(dos.sim.beginPass { if (pass < 4) 0 else SHORT })
            dos.sim.endPass()
            assertEquals(emptyList(), s.ds.differences(dos.ds, (0xC8..0xCB) + (0xAA50..0xAA77)), "pass $pass")
            if (pass == 17) assertEquals(4, s.ds.fighterState(ARENA_P))
            repeat(4) { dos.sim.timer.tick() }
            assertTrue(dos.sim.cool())
        }
    }

    /** Released as `GameSession.postRelease` does it: 6 up clears the shared 2 for a tick. */
    @Test
    fun Q_ARENA_07_aTapDuringAHoldCounts() {
        val s = live()?.toBout(0 to 0, 4 to 0) ?: return
        val from = s.ticks
        s.postAt(from + 4, GameAction.Direction(LEFT, true))
        s.postAt(from + 10, GameAction.Direction(SHORT, true))
        s.postAt(from + 12, GameAction.Direction(SHORT, false))
        s.postAt(from + 13, GameAction.Direction(LEFT, true))
        assertEquals(0, s.stateAt(from, 63))
        assertEquals(4, s.stateAt(from, 64))
        assertEquals(1, s.stateAt(from, 128))
    }

    @Test
    fun Q_ARENA_07_aSharedBitComingBackIsNoPress() {
        val taps = OrderTaps(held = 0)
        for (held in listOf(4, 6, 0, 4)) taps.tick(held)
        assertEquals(listOf(6, 4), List(2) { taps.read() })
        // What is down before the bout is no press, and a press seen by a read is not seen again.
        val held = OrderTaps(held = 2)
        held.tick(0)
        assertEquals(0, held.read())
        held.tick(8)
        assertEquals(8, held.read())
        held.tick(0)
        assertEquals(0, held.read())
        // The last press counts.
        for (h in listOf(1, 0, 4, 0)) held.tick(h)
        assertEquals(listOf(4, 0), List(2) { held.read() })
        // The limit: a new tap on a bit of Short one tick after it looks the same, and is lost; after two it counts.
        for (tap in listOf(DOWN, LEFT)) for ((gap, order) in listOf(1 to SHORT, 2 to tap)) {
            val quick = OrderTaps(held = 0)
            for (h in listOf(SHORT) + List(gap) { 0 } + listOf(tap, 0)) quick.tick(h)
            assertEquals(listOf(order, 0), List(2) { quick.read() }, "$tap after $gap")
        }
    }

    /** The machine's own `live`: on for the bout and the vote only; what is queued as it goes off is dropped. */
    @Test
    fun aPressQueuedAsTheBoutEndsIsDropped() {
        val s = live()?.toBout(held = LEFT) ?: return
        s.fight(SHORT) { tick ->
            if (tick == 743) {
                m.post(GameAction.PointerButton(1, true)) // applied in the last tick, and let go there
                for (a in listOf(GameAction.PointerButton(2, true), GameAction.Char('x'.code), GameAction.Direction(8, true))) m.post(a)
            }
        }
        assertEquals(listOf(0, 0), listOf(s.m.mouse.buttons, s.m.keyboard.pending()))
        assertTrue(s.m.inputIdle)
        assertEquals(SHORT, s.ds.u8(HELD), "8 never came")
        s.hold(SHORT, false)
        s.until("vote") { assertFalse(m.live); depth == DEPTH + 2 }
        s.tickTo(s.ticks + 100)
        assertFalse(s.m.live)
        s.m.assertBox(s.ds.cstr(THUMBS_TEXT))
        s.closeBox()
        assertTrue(s.m.live, "the vote")
        s.m.post(GameAction.PointerMove(100, 50))
        s.m.post(GameAction.PointerButton(1, true))
        s.m.post(GameAction.Char('x'.code))
        s.tickTo(s.ticks + 50)
        assertEquals(DEPTH + 2 to false, s.depth to s.m.live, "voted, and the last box waits")
    }

    // ------------------------------------------------------------------ the vote

    @Test
    fun Q_ARENA_06_aHeldGuardDoesNotVote() {
        for (fromTheBout in listOf(true, false)) {
            val label = "from the bout $fromTheBout"
            val s = live()?.toBout(held = LEFT) ?: return
            val length = s.fight(SHORT) { tick ->
                if (tick == 736 && fromTheBout) for (a in listOf(GameAction.Direction(SHORT, false), GameAction.Direction(DOWN, true))) m.post(a)
            }
            assertEquals(744, length, label)
            if (!fromTheBout) s.hold(SHORT, false)
            s.until("vote") { depth == DEPTH + 2 }
            if (!fromTheBout) s.hold(DOWN, true)
            s.tickTo(s.ticks + 20)
            assertEquals(DOWN, s.ds.u8(HELD))
            s.clickAt(10, 190)
            val before = s.generation
            s.tickTo(s.ticks + 100)
            s.assertVoting(label)
            s.hold(DOWN, false)
            s.tickTo(s.ticks + 2)
            s.assertVoting(label)
            s.hold(DOWN, true)
            s.assertVoted(down = true, before, label)
        }
    }

    @Test
    fun Q_ARENA_06_aSharedBitComingBackDoesNotVote() {
        val s = live()?.toThumbs() ?: return
        s.hold(SHORT, true)
        s.clickAt(10, 190)
        s.assertVoting("6 held")
        s.hold(SHORT, false)
        assertEquals(0, s.ds.u8(HELD))
        s.hold(DOWN, true)
        s.tickTo(s.ticks + 100)
        s.assertVoting("4 is what is left of 6")
    }

    @Test
    fun votes() {
        /** On (x, y); null = still open. */
        fun click(x: Int, y: Int, down: Boolean?, button: Int = 1) {
            val s = live()?.toVote() ?: return
            assertTrue(s.m.cursor.visible, "BFF8")
            val before = s.generation
            s.clickAt(x, y, button)
            if (down == null) s.assertVoting("$x,$y") else s.assertVoted(down, before, "$x,$y")
        }
        click(100, 50, false)
        click(200, 50, true)
        click(10, 10, null)
        click(200, 50, true, button = 2)
        for ((x, y) in listOf(79 to 20, 156 to 81)) click(x, y, false)
        for ((x, y) in listOf(157 to 20, 234 to 81)) click(x, y, true)
        for ((x, y) in listOf(78 to 20, 79 to 19, 156 to 82, 235 to 81)) click(x, y, null)
        for ((bits, down) in listOf(UP to false, DOWN to true)) {
            val s = live()?.toVote() ?: return
            val before = s.generation
            s.hold(LEFT, true)
            s.hold(LEFT, false)
            s.assertVoting("Left is no vote")
            s.hold(bits, true)
            s.hold(bits, false)
            s.assertVoted(down, before, "key $bits, one tick")
        }
        // C04D, C057: Up and a click on the thumb down in one tick is down.
        val s = live()?.toVote() ?: return
        val before = s.generation
        s.ds.w16(MouseDriver.PRESENT, 0) // so that the button waits for the key
        s.m.post(GameAction.PointerMove(200, 50))
        s.postAt(s.ticks + 1, GameAction.PointerButton(1, true))
        s.assertVoting("no driver, no click")
        s.ds.w16(MouseDriver.PRESENT, 0xFFFF)
        s.hold(UP, true)
        s.assertVoted(down = true, before, "both")
    }

    /** The whole show without a mouse driver: `DS:00BA` = 0 (`B1BB`, `BFF1`, `C008`). */
    @Test
    fun noMouseVotesWithTheArrows() {
        for (bits in listOf(UP, DOWN)) {
            val s = live { ds.w16(MouseDriver.PRESENT, 0) } ?: return
            val space = GameAction.Char(' '.code)
            s.act(space) // the title
            assertEquals(7, s.song)
            s.act(space)
            assertEquals(145 to 117, s.m.pointer()) // over card 4
            s.act(space)
            s.train(1)
            s.act(space)
            s.m.hold(LEFT, 60, repeat = true) { ds.s16(MouseDriver.POS_X) < 90 }
            s.act(space)
            s.train(0)
            assertEquals(DEPTH + 2, s.depth, "versus")
            s.act(space)
            assertTrue(s.m.live)
            s.hold(LEFT, true) // 3603 would have dropped it in the box (Q-INPUT-02)
            s.fight(SHORT)
            s.hold(SHORT, false)
            s.until("vote") { depth == DEPTH + 2 }
            s.m.assertBox(s.ds.cstr(THUMBS_TEXT))
            s.act(space)
            s.assertVoting("$bits")
            assertFalse(s.m.cursor.visible)
            s.tickTo(s.ticks + 100)
            s.assertVoting("$bits")
            s.hold(bits, true)
            s.hold(bits, false)
            assertEquals(DEPTH + 2 to false, s.depth to s.m.live, "voted")
            s.act(space)
            assertTrue(s.done)
            s.assertLeft("no mouse")
        }
    }

    // ------------------------------------------------------------------ loops and clean-up

    private val stages: List<Pair<String, LiveScene.() -> Unit>> = listOf(
        "title" to {},
        "first box" to { closeBox() },
        "cards" to { closeBox(); closeBox() },
        "training" to { closeBox(); closeBox(); pickCard(0) },
        "versus" to { toVersus() },
        "bout" to { toBout() },
        "walk" to { toBout(held = LEFT); fight(SHORT); hold(SHORT, false); tickTo(ticks + 5) },
        "thumbs box" to { toThumbs() },
        "vote" to { toVote() },
        "last box" to { toVote(); clickAt(200, 50) },
    )

    /** 1,000 ticks with one input held; a loop that does not yield runs into [limit]. */
    @Test
    fun eachLoopYields() {
        val inputs = listOf(
            "nothing" to null, "a button" to GameAction.PointerButton(1, true), "a key" to GameAction.Direction(8, true),
            "right" to GameAction.Direction(1, true),
        )
        for ((at, run) in stages) for ((name, input) in inputs) {
            val s = live() ?: return
            s.run()
            stage = "$at, $name"
            input?.let(s.m::post)
            s.tickTo(s.ticks + 1000)
        }
    }

    @Test
    fun cancelInEveryStagePutsTheMachineBack() {
        for ((label, run) in stages) {
            val s = live() ?: return
            s.run()
            assertEquals(InputContext.Arena, s.m.context, label)
            assertEquals(label == "bout" || label == "vote", s.m.live, label)
            assertFalse(s.done, label)
            val plays = s.song in 4..7
            assertEquals(label !in setOf("walk", "thumbs box", "vote", "last box"), plays, "$label: song")
            val events = s.music.events.toList()
            s.cancel()
            assertIs<CancellationException>(s.failure, label)
            assertTrue(s.m.scheduler.isFinished, label)
            assertEquals(events + if (plays) listOf("stop") else emptyList(), s.music.events, label)
            s.assertLeft(label)
        }
    }

    /** The machine as the caller had it. */
    private fun LiveScene.assertLeft(label: String) {
        assertEquals(InputContext.StrategicMap, m.context, label)
        assertFalse(m.live, label)
        assertEquals(0xFF, song, label)
        assertTrue(m.display.target === m.display.screen, "$label: target")
        assertEquals(DEPTH, depth, "$label: pointer depth")
        assertFalse(m.cursor.visible, "$label: pointer")
        assertContentEquals(
            FontLoader.FONT0_DESCRIPTOR_DS.let { ds.bytes.copyOfRange(it, it + 10) }, ds.bytes.copyOfRange(0x9B56, 0x9B60), "$label: font",
        )
    }

    private companion object {
        /** The slowest test takes 0.3 s. */
        const val LIMIT_MS = 10_000L

        /** Pointer depth in every `entry.bin`: Italia and its menu have pushed it. */
        const val DEPTH = 2

        const val LEFT = 2
        const val DOWN = 4
        const val SHORT = 6
        const val UP = 8
    }
}
