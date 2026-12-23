package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.ui.HIGH as HIGH_BUTTON
import pl.pelotasplus.centurion.ui.LOW as LOW_BUTTON
import pl.pelotasplus.centurion.ui.SHORT as SHORT_BUTTON
import org.junit.Rule
import org.junit.rules.Timeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gladiator show under a [GameSession], with the game data: host keys and touch buttons to the bout and the vote. */
class ArenaInputTest {
    /** A loop of the show that does not yield never comes back from its tick; the stack trace names it. */
    @get:Rule
    val limit: Timeout = Timeout.seconds(10)

    /** The show alone, or with [fromTheMap] the whole game, once [openShow] is called. */
    private open class Host(ready: LoadResult.Ready, fromTheMap: Boolean = false) {
        val s = if (fromTheMap) mapSession(ready) else GameSession(ready, BootOptions(biosTicks = 0), script = { m ->
            m.context = InputContext.StrategicMap
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.push(false)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.rng.seed(0, 0)
            GameState(m.ds).treasury = 200
            with(GameHooks()) { gladiatorShow(m) }
            BootOutcome.GameOver(MapOutcome.Quit)
        })
        protected var now = 0L
            private set
        val held get() = s.machine.ds.u8(0xA2)
        /** Italia's panel is one deeper than the map, so the show's boxes are too. */
        private var below = 0
        val depth get() = s.machine.ds.u8(SoftwareCursor.DEPTH) - below

        open fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)
        fun type(ch: Char) { s.post(GameAction.Char(ch.code)); ticks(3) }

        fun click(x: Int, y: Int) {
            s.hostPointer(GameAction.PointerMove(x, y))
            for (down in listOf(true, false)) { s.hostPointer(GameAction.PointerButton(1, down)); ticks(2) }
        }

        /** By Italia's menu; back there [depth] is 1. */
        fun openShow() {
            s.toItalia(::ticks)
            below = depth - 1
            s.machine.rng.seed(0, 0)
            type('h')
            type('g')
            assertEquals(InputContext.Arena, s.machine.context)
        }

        /** To the box over the versus screen: slot 0, trained by the menu's item [training], against slot 4 level 0. */
        fun toVersus(training: Char = '4') {
            ticks(2)
            type('x') // title
            type('x')
            click(52, 47)
            type(training)
            type('x')
            click(52, 147)
            type('1')
        }

        /** To the box "Thumbs Up or Down?", nothing held. The touch buttons win the bout. */
        fun toThumbs() = apply {
            toVersus()
            direction(LEFT, true)
            type('x')
            assertEquals(LEFT to true, held to s.live, "held since the box, it steers in the bout")
            ticks(300)
            direction(LEFT, false)
            direction(SHORT, true)
            var n = 0
            while (s.live) { assertTrue(n++ < 9000, "no end"); ticks(1) }
            direction(SHORT, false)
            while (depth != 3) { assertTrue(n++ < 9500, "no vote"); ticks(1) }
            ticks(5)
            assertEquals(0, held)
        }

        fun direction(bits: Int, down: Boolean) = s.post(GameAction.Direction(bits, down))

        /** From the map to the show's last box, the man alive. */
        fun toLastBox() {
            openShow()
            toThumbs()
            toVote()
            ticks(3)
            click(117, 50)
            assertEquals(3 to false, depth to s.live, "the last box")
        }

        /** The click that closes the box, away from the thumbs; its release is still queued. */
        fun closingClick() {
            s.hostPointer(GameAction.PointerMove(10, 190))
            s.hostPointer(GameAction.PointerButton(1, true))
            ticks(2)
            s.hostPointer(GameAction.PointerButton(1, false))
        }

        /** To the tick that closes the box. */
        fun toVote() {
            closingClick()
            var n = 0
            while (!s.live) { assertTrue(n++ < 5, "the box stands"); ticks(1) }
        }

        fun assertVoting(label: String) = assertEquals(2 to true, depth to s.live, label)

        fun assertVoted(down: Boolean, before: Int, label: String) {
            assertEquals(3 to false, depth to s.live, "$label: the last box")
            assertEquals(before + if (down) 1 else 0, generation, "$label: O is a new man")
        }

        /** Of the opponent's man (`DS:AA50`): one more when he is dead. */
        val generation get() = s.machine.ds.run { u8(0x7E3E + 10 * u8(0xAA50) + 2) }
    }

    /**
     * Nothing here sets `live`: `S` types in the menus, guards in the bout, is silent once held over the end, and votes
     * when it is pressed anew.
     */
    @Test
    fun theMachinesOwnLiveTakesTheKeysFromTheBoutToTheVote() {
        val h = Host(readyOrSkip() ?: return)
        val s = h.s
        h.toVersus()
        assertEquals(3, h.depth, "versus")
        h.key(Key.S, 's', true)
        h.ticks(2)
        assertEquals(0, h.held)
        assertTrue(s.live, "a letter closes the box")
        h.key(Key.S, 's', false)
        h.ticks(2)
        assertTrue(s.actionStarted)

        // A walks up, Left and Down (End) attack; S is on top of them at the end.
        h.key(Key.A, 'a', true)
        h.ticks(2)
        assertEquals(2, h.held)
        h.ticks(300)
        h.key(Key.A, 'a', false)
        h.ticks(2)
        s.post(GameAction.Direction(6, true))
        var n = 0
        while (s.machine.ds.u8(0xAA74).toByte() > 0) { assertTrue(n++ < 9000, "no winner"); h.ticks(1) }
        s.post(GameAction.Direction(6, false))
        h.key(Key.S, 's', true)
        h.ticks(3)
        assertEquals(4, h.held)
        assertTrue(s.live)
        while (s.live) { assertTrue(n++ < 9500, "no end"); h.key(Key.S, 's', true); h.ticks(1) }
        repeat(400) { h.key(Key.S, 's', true); h.ticks(1) }
        assertEquals(0, h.held, "let go by the session, its repeats silent")
        assertEquals(3, h.depth, "the box 'Thumbs Up or Down?' stands")

        h.click(10, 190)
        assertTrue(s.live, "the vote")
        repeat(50) { h.key(Key.S, 's', true); h.ticks(1) }
        assertTrue(s.live, "S of the bout is no vote")
        h.key(Key.S, 's', false)
        h.ticks(2)
        h.key(Key.S, 's', true)
        h.ticks(1)
        assertFalse(s.live, "voted")
        assertEquals(3, h.depth, "the last box")
        repeat(50) { h.key(Key.S, 's', true); h.ticks(1) }
        assertNull(s.outcome, "the repeats of the vote do not close it")
        h.key(Key.S, 's', false)
        h.type('x')
        assertNotNull(s.outcome)
        assertEquals(InputContext.StrategicMap, s.machine.context)
        assertFalse(s.actionStarted)
    }

    /** Low is held, and Short, which shares its bit, let go around the tick that closes the box: Low comes back after it. */
    @Test
    fun Q_ARENA_06_aSharedBitComingBackAsTheBoxClosesDoesNotVote() {
        val ready = readyOrSkip() ?: return
        for (lowByKey in listOf(false, true)) for (later in 0..3) {
            val label = "Low by key: $lowByKey, Short let go $later ticks after the click"
            val h = Host(ready).toThumbs()
            fun low(down: Boolean) = if (lowByKey) h.key(Key.DirectionDown, '\u0000', down) else h.direction(LOW, down)
            low(true)
            h.direction(SHORT, true)
            h.ticks(3)
            assertEquals(SHORT, h.held, label)
            h.closingClick()
            h.ticks(later)
            h.direction(SHORT, false)
            h.ticks(100)
            h.assertVoting(label)
            assertEquals(0, h.held, label)

            val before = h.generation
            low(false)
            low(true)
            h.ticks(1)
            h.assertVoted(down = true, before, "$label, pressed anew")
        }
    }

    /** End and Down are held, only Down repeats: its bit is clear from End's release to the next repeat. */
    @Test
    fun Q_ARENA_06_aKeyRepeatAfterTheVoteBeganDoesNotVote() {
        val ready = readyOrSkip() ?: return
        for (period in listOf(3, 6, 2, 1)) {
            val h = Host(ready).toThumbs()
            fun down(on: Boolean) = h.key(Key.DirectionDown, '\u0000', on)
            h.key(Key.MoveEnd, '\u0000', true)
            down(true)
            h.ticks(3)
            assertEquals(SHORT, h.held)
            h.toVote()
            h.ticks(5)
            h.key(Key.MoveEnd, '\u0000', false)
            repeat(100) { if (it % period == period - 1) down(true); h.ticks(1) }
            h.assertVoting("a repeat every $period ticks")

            val before = h.generation
            down(false)
            down(true)
            h.ticks(1)
            h.assertVoted(down = true, before, "pressed anew")
        }
    }

    private class Press(val name: String, val bits: Int, val down: Boolean, val press: Host.(Boolean) -> Unit)

    /** Posted on the very tick the box has closed, with and without a guard held since the box. */
    @Test
    fun Q_ARENA_06_aPressAfterTheBoxHasClosedVotes() {
        val ready = readyOrSkip() ?: return
        val presses = listOf(
            Press("High", HIGH, down = false) { direction(HIGH, it) },
            Press("Low", LOW, down = true) { direction(LOW, it) },
            Press("W", HIGH, down = false) { key(Key.W, 'w', it) },
            Press("S", LOW, down = true) { key(Key.S, 's', it) },
            Press("the thumb down", 0, down = true) {
                s.hostPointer(GameAction.PointerMove(200, 50))
                s.hostPointer(GameAction.PointerButton(1, it))
            },
        )
        for (guard in listOf(0, LEFT, SHORT, HIGH)) for (p in presses) for (tap in listOf(true, false)) {
            val label = "${p.name}, tap $tap, held since the box: $guard"
            val h = Host(ready).toThumbs()
            if (guard != 0) h.direction(guard, true)
            h.toVote()
            if (guard and p.bits != 0) h.ticks(2) // the same bit again: it must have been clear for two ticks
            val before = h.generation
            p.press(h, true)
            if (tap) p.press(h, false)
            h.ticks(3)
            h.assertVoted(p.down, before, label)
        }
    }

    /** Repeated on every tick: Esc would leave Italia, H open its games. */
    @Test
    fun aKeyHeldOverTheLastBoxDoesNothingOnTheMap() {
        val ready = readyOrSkip() ?: return
        for ((key, ch) in listOf(Key.Escape to '\u001B', Key.H to 'h')) {
            val label = "$key"
            val h = Host(ready, fromTheMap = true)
            h.toLastBox()
            h.key(key, ch, true)
            var n = 0
            while (h.s.machine.context == InputContext.Arena) { assertTrue(n++ < 5, "$label: the box stands"); h.ticks(1) }
            repeat(200) {
                h.key(key, ch, true)
                h.ticks(1)
                assertEquals(1, h.depth, "$label: Italia, $it ticks after the show")
            }
            h.key(key, ch, false)
            h.key(key, ch, true)
            h.ticks(3)
            assertNotEquals(1, h.depth, "$label: pressed anew")
        }
    }

    // ------------------------------------------------------------------ the touch buttons

    /** The show in a window of [w]x[h] dp, with the touch buttons on. */
    private class Ui(
        ready: LoadResult.Ready, val w: Int, val h: Int, density: Float, fontScale: Float, fromTheMap: Boolean,
    ) : Host(ready, fromTheMap) {
        private val scene = SessionScene(s, w, h, density, fontScale) { now }

        override fun ticks(n: Int) { super.ticks(n); scene.render() }

        fun rotate(w: Int, h: Int) = scene.rotate(w, h)
        fun finger(id: Long, at: Offset?) = scene.finger(id, at)
        fun buttonRects() = scene.buttonRects()
        fun button(label: String) = scene.button(label)
        fun touchButtons() = scene.touchButtons()
        fun itemRect(d: MenuDesc, i: Int) = scene.itemRect(d, i)
        fun itemHitRect(d: MenuDesc, i: Int) = scene.itemHitRect(d, i)
        fun trainingMenu() = MenuDesc(s.machine.ds, 0x7CB0).also { assertEquals(4, it.count) }
        fun save(file: File) = scene.save(file)
        fun close() = scene.scene.close()

        /** The middle of game pixel [x],[y] on the canvas. */
        fun at(x: Int, y: Int): Offset = scene.gameRect(x, y, x + 1, y + 1).center

        /** Press and release in one frame, the shortest there is. */
        fun tap(at: Offset) { finger(9, at); finger(9, null); ticks(4) }

        /** Picks a card at its top left, by finger. */
        fun pick(slot: Int) = tap(at(106 * (slot % 3) + 17, 100 * (slot / 3) + 12))

        /** To the first pass of a bout against the man of level 0. */
        fun toBout(training: Char = '4') {
            toVersus(training)
            assertFalse(s.live)
            s.post(GameAction.Char('x'.code))
            var n = 0
            while (!s.live) { assertTrue(n++ < 5, "no bout"); ticks(1) }
        }

        /** State of the player's last order (`DS:AA59`): 0 stand, 1 advance, 4 short attack. */
        val order get() = s.machine.ds.u8(0xAA59)

        /** His orders over the next [n] ticks, each once. */
        fun orders(n: Int): List<Int> = List(n) { ticks(1); order }.fold(emptyList()) { all, o -> if (all.lastOrNull() == o) all else all + o }
    }

    private val fighting = mapOf(ADVANCE to 2, BACK to 1, LONG to 0x0A, SHORT_BUTTON to 6, HIGH_BUTTON to 8, LOW_BUTTON to 4)
    private val phoneSizes = listOf(360 to 640, 640 to 360, 800 to 360)

    private fun ui(
        w: Int = 360, h: Int = 640, density: Float = 1f, fontScale: Float = 1f, fromTheMap: Boolean = false, test: Ui.() -> Unit,
    ) {
        val ui = Ui(readyOrSkip() ?: return, w, h, density, fontScale, fromTheMap)
        try { ui.test() } finally { ui.close() }
    }

    @Test
    fun buttonsGiveTheirOrders() {
        for ((w, h) in phoneSizes) ui(w, h) {
            toBout()
            assertEquals(fighting.keys + CANCEL, touchButtons())
            for ((label, bits) in fighting) {
                finger(1, button(label))
                ticks(2)
                assertEquals(bits, held, "${w}x$h: $label")
                finger(1, null)
                ticks(2)
                assertEquals(0, held, "${w}x$h: $label up")
            }
        }
    }

    @Test
    fun advanceAndLowTogetherAreShort() {
        for ((first, second) in listOf(ADVANCE to LOW_BUTTON, LOW_BUTTON to ADVANCE)) ui {
            toBout()
            finger(1, button(first))
            ticks(2)
            finger(2, button(second))
            ticks(2)
            assertEquals(6, held, "$first, then $second")
            finger(1, null)
            ticks(2)
            assertEquals(fighting[second], held, "$first up")
            finger(2, null)
            ticks(2)
            assertEquals(0, held)
        }
    }

    /** At level 0 an order is taken every 64 ticks; the tap falls between two. */
    @Test
    fun aTapOnShortAttacks() {
        for ((w, h) in phoneSizes) ui(w, h) {
            toBout('1')
            ticks(10)
            assertEquals(0, order)
            tap(button(SHORT_BUTTON))
            assertEquals(0, held, "let go before the next order")
            assertEquals(listOf(0, 4, 0), orders(150), "${w}x$h: one tap, one attack")
        }
    }

    @Test
    fun aTapOnShortWhileAdvanceIsHeldAttacks() {
        for ((w, h) in phoneSizes) ui(w, h) {
            toBout('1')
            ticks(3)
            finger(1, button(ADVANCE))
            ticks(8)
            assertEquals(2, held)
            tap(button(SHORT_BUTTON))
            assertEquals(2, held, "Advance is still down")
            assertEquals(listOf(0, 4, 1), orders(150), "${w}x$h: the attack, then the advance goes on")
        }
    }

    /** Held since the bout, or since the box: neither votes until it is let go and pressed anew. */
    @Test
    fun Q_ARENA_06_aGuardButtonHeldOverTheEndDoesNotVote() {
        for ((w, h) in listOf(360 to 640, 640 to 360)) for (guard in listOf(HIGH_BUTTON, LOW_BUTTON)) for (inTheBox in listOf(false, true)) ui(w, h) {
            val label = "${w}x$h: $guard, pressed in the box: $inTheBox"
            fun hold() { finger(1, button(guard)); ticks(2); assertEquals(fighting[guard], held, label) }
            if (inTheBox) {
                toThumbs()
                hold()
            } else {
                toBout()
                direction(LEFT, true)
                ticks(300)
                direction(LEFT, false)
                direction(SHORT, true)
                var n = 0
                while (s.machine.ds.u8(0xAA74).toByte() > 0) { assertTrue(n++ < 9000, "$label: no winner"); ticks(1) }
                direction(SHORT, false)
                ticks(2)
                hold()
                assertTrue(s.live, label)
                while (depth != 3) { assertTrue(n++ < 9500, "$label: no vote"); ticks(1) }
                ticks(5)
                assertEquals(0, held, label)
            }
            tap(at(10, 100))
            ticks(100)
            assertVoting(label)
            assertEquals(0, held, label)
            finger(1, null)
            ticks(5)
            assertVoting("$label, let go")

            val before = generation
            finger(1, button(guard))
            ticks(3)
            assertVoted(down = guard == LOW_BUTTON, before, "$label, pressed anew")
        }
    }

    /** It rests on a thumb while the box is closed by a key or by a second finger on Cancel. */
    @Test
    fun Q_ARENA_06_aFingerDownSinceTheBoxDoesNotVote() {
        for ((w, h) in listOf(360 to 640, 640 to 360)) for ((x, down) in listOf(117 to false, 195 to true)) {
            for (byCancel in listOf(false, true)) for (rest in listOf(1, 5, 20)) ui(w, h) {
                val label = "${w}x$h, thumb down: $down, by Cancel: $byCancel, lifted after $rest ticks"
                toThumbs()
                finger(1, at(x, 50))
                ticks(2)
                if (byCancel) {
                    val cancel = button(CANCEL)
                    finger(2, cancel)
                    finger(2, null)
                } else {
                    s.post(GameAction.Char('x'.code))
                }
                var n = 0
                while (!s.live) { assertTrue(n++ < 5, "$label: the box stands"); ticks(1) }
                ticks(rest)
                finger(1, null)
                ticks(20)
                assertVoting(label)
                val before = generation
                tap(at(x, 50))
                assertVoted(down, before, "$label, a new tap")
            }
        }
    }

    /** The first tap after the box has closed, on the very next event, votes. */
    @Test
    fun Q_ARENA_06_aTapRightAfterTheBoxVotes() = ui {
        toThumbs()
        toVote()
        val before = generation
        tap(at(195, 50))
        assertVoted(down = true, before, "a tap")
    }

    /** Down in the last box, which a key closes, then lifted on "Hold Games" in Italia's menu. */
    @Test
    fun aFingerDownSinceTheLastBoxDoesNotClickOnTheMap() {
        for ((w, h) in listOf(360 to 640, 640 to 360)) for (rest in listOf(0, 5, 20)) ui(w, h, fromTheMap = true) {
            val label = "${w}x$h, lifted after $rest ticks"
            toLastBox()
            finger(1, at(HOLD_GAMES.first, HOLD_GAMES.second))
            ticks(2)
            s.post(GameAction.Char('x'.code))
            var n = 0
            while (s.machine.context == InputContext.Arena) { assertTrue(n++ < 5, "$label: the box stands"); ticks(1) }
            ticks(rest)
            finger(1, null)
            repeat(20) {
                ticks(1)
                assertEquals(1 to 0, depth to s.machine.mouse.buttons, "$label: Italia")
            }
            tap(at(HOLD_GAMES.first, HOLD_GAMES.second))
            assertNotEquals(1, depth, "$label: a new tap opens the games")
        }
    }

    /**
     * Between the buttons and beside a short row, over the box "Thumbs Up or Down?", which any click closes. In portrait
     * the rows are below the picture; at 600x400 they are over it.
     */
    @Test
    fun aTapInAGapReachesNothing() {
        for ((w, h) in phoneSizes + (600 to 400)) ui(w, h) {
            toThumbs()
            val all = buttonRects()
            val columns = all.getValue(ADVANCE).left == all.getValue(BACK).left
            val rects = (fighting.keys + CANCEL + if (columns) setOf("Help", "Settings") else emptySet()).map(all::getValue)
            val gaps = if (columns) {
                rects.groupBy { it.left }.values.flatMap { c -> c.sortedBy { it.top }.zipWithNext { a, b -> Offset(a.center.x, (a.bottom + b.top) / 2) } } +
                    all.getValue("Settings").let { Offset(it.center.x, it.bottom + 4) }
            } else {
                val rows = rects.groupBy { it.center.y }.toSortedMap().values.toList()
                rows.flatMap { row -> row.sortedBy { it.left }.zipWithNext { a, b -> Offset((a.right + b.left) / 2, a.center.y) } } +
                    rows.zipWithNext { a, b -> Offset(w / 2f, (a.maxOf { it.bottom } + b.minOf { it.top }) / 2) } +
                    // Beside a short row, still in the group.
                    rows.map { Offset(rects.minOf { r -> r.left } + 2, it[0].center.y) }.filter { p -> rects.none { it.contains(p) } }
            }
            for (gap in gaps) {
                assertTrue(rects.none { it.contains(gap) }, "${w}x$h: $gap is no gap")
                tap(gap)
                assertEquals(3 to false, depth to s.live, "${w}x$h: a tap at $gap closes the box")
            }
            if (w == 600) assertEquals(6, gaps.count { it.y < at(0, 199).y }, "gaps over the picture")
            tap(at(10, 100))
            assertVoting("${w}x$h: a tap on the picture closes it")
        }
    }

    /** The buttons move between rows and columns: a held one is let go once, and the finger left over does nothing. */
    @Test
    fun rotationLetsGoOfAHeldButton() {
        val (portrait, landscape) = phoneSizes
        for ((from, to) in listOf(portrait to landscape, landscape to portrait)) for (label in listOf(ADVANCE, SHORT_BUTTON, LONG)) ui(from.first, from.second) {
            val ctx = "$label, $from to $to"
            val bits = fighting.getValue(label)
            fun trace(n: Int) = List(n) { ticks(1); held }
            toBout()
            val at = button(label)
            finger(1, at)
            ticks(2)
            assertEquals(bits, held, ctx)
            rotate(to.first, to.second)
            assertEquals(listOf(0), trace(10).dropWhile { it == bits }.distinct(), "$ctx: let go")
            assertTrue(s.live, "$ctx: the bout goes on")
            assertFalse(buttonRects().getValue(label).contains(at), "$ctx: the button moved from under the finger")
            finger(1, at + Offset(3f, 3f))
            assertEquals(listOf(0), trace(5).distinct(), "$ctx: the finger moves")
            finger(2, button(label))
            ticks(2)
            assertEquals(bits, held, "$ctx: pressed anew")
            finger(1, null)
            assertEquals(listOf(bits), trace(5).distinct(), "$ctx: the first finger up")
            finger(2, null)
            ticks(2)
            assertEquals(0, held, ctx)
        }
    }

    /**
     * Cancel is alone until the bout and leaves every item of the training menu free: a tap on it there loses the man
     * (Q-ARENA-01). In landscape it stands beside the picture, where it stays in the bout.
     */
    @Test
    fun onlyCancelCoversThePictureBeforeTheBout() {
        for ((w, h) in phoneSizes) for (slot in 0..5) ui(w, h) {
            fun cancel() = buttonRects().getValue(CANCEL)
            val place = cancel()
            fun shell() = listOf("Help", "Settings").map(buttonRects()::getValue)
            val shellPlaces = shell()
            fun assertOnlyCancel(label: String) {
                assertEquals(setOf(CANCEL), touchButtons(), "${w}x$h: $label")
                assertEquals(place, cancel(), "${w}x$h: $label")
                assertEquals(shellPlaces, shell(), "${w}x$h: $label: Help and Settings")
                val picture = CanvasMapping.destRect(w.toFloat(), h.toFloat())
                for ((name, rect) in buttonRects()) assertFalse(rect.overlaps(picture), "${w}x$h: $label: $name over the picture")
            }
            fun assertTrainingFree(label: String) {
                assertOnlyCancel(label)
                val menu = trainingMenu()
                for (i in 0 until menu.count) for ((name, rect) in buttonRects()) {
                    assertFalse(itemRect(menu, i).overlaps(rect), "${w}x$h: $label: $name $rect over '${menu.label(i)}'")
                }
            }
            ticks(2)
            assertOnlyCancel("title")
            tap(button(CANCEL))
            assertOnlyCancel("the box over the cards")
            tap(button(CANCEL))
            assertOnlyCancel("cards")
            val treasury = GameState(s.machine.ds).treasury
            pick(slot)
            assertTrainingFree("the player's training")
            type('1')
            assertEquals(treasury - 10, GameState(s.machine.ds).treasury, "${w}x$h: slot $slot is bought")
            tap(button(CANCEL))
            assertOnlyCancel("the opponent's cards")
            pick(5 - slot)
            assertTrainingFree("the opponent's training")
            if (slot == 0) {
                tap(button(CANCEL))
                assertNotNull(s.outcome, "${w}x$h: Cancel leaves the menu")
                return@ui
            }
            type('1')
            assertEquals(3, depth, "versus")
            assertOnlyCancel("versus")
            tap(button(CANCEL))
            assertTrue(s.live)
            assertEquals(fighting.keys + CANCEL, touchButtons(), "${w}x$h: bout")
            if (w > h) assertEquals(place, cancel(), "${w}x$h: Cancel does not move")
            assertEquals(shellPlaces, shell(), "${w}x$h: nor do Help and Settings")
        }
    }

    /**
     * Also where the columns do not fit and Cancel is in a row over the picture: it covers no item of the training menu
     * (Q-ARENA-01), and a tap on the middle of a message box closes it.
     */
    @Test
    fun Q_ARENA_01_cancelLeavesTheTrainingMenuFree() {
        for ((w, h) in phoneSizes + (568 to 320)) for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) ui(w, h, fontScale = fontScale) {
            val label = "${w}x$h font x$fontScale"
            val middle = at(0x9F, 0x63)
            fun treasury() = GameState(s.machine.ds).treasury
            fun assertCancelOffTheMenu(of: String) {
                val menu = trainingMenu()
                val cancel = buttonRects().getValue(CANCEL)
                for (i in 0 until menu.count) for (rect in listOf(itemRect(menu, i), itemHitRect(menu, i))) {
                    assertFalse(rect.overlaps(cancel), "$label: $of training: Cancel $cancel over '${menu.label(i)}' $rect")
                }
            }
            /** Low in the middle of the item's text. */
            fun tapItem(i: Int) = itemRect(trainingMenu(), i).let { tap(Offset(it.center.x, it.bottom - 2)) }
            ticks(2)
            tap(middle) // title
            tap(middle) // the box over the cards
            pick(0)
            assertCancelOffTheMenu("the player's")
            tapItem(3)
            assertEquals(160, treasury(), "$label: trained as a master")
            tap(middle)
            pick(4)
            assertCancelOffTheMenu("the opponent's")
            tapItem(0)
            assertEquals(150, treasury(), "$label: the opponent is bought")
            assertEquals(3 to false, depth to s.live, "$label: versus")
            tap(middle)
            assertTrue(s.live, "$label: the bout")
        }
    }

    @Test
    fun tapOnTheThumbVotes() {
        for ((w, h) in phoneSizes) for ((x, down) in listOf(117 to false, 195 to true)) ui(w, h) {
            toThumbs()
            assertEquals(fighting.keys + CANCEL, touchButtons(), "${w}x$h: they stay")
            tap(at(10, 100))
            assertVoting("${w}x$h")
            val before = generation
            tap(at(x, 50))
            assertVoted(down, before, "${w}x$h, down: $down")
            tap(button(CANCEL))
            assertNotNull(s.outcome, "${w}x$h: Cancel closes the last box")
        }
    }

    /** Pictures of a real show under its touch buttons, for the eye. */
    @Test
    fun arenaControlsPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        for ((w, h) in phoneSizes) {
            fun picture(name: String, to: Ui.() -> Unit) = ui(w, h, density = 2f) { to(); save(File(dir, "task-9b-$name-${w}x$h-after.png")) }
            picture("cards") {
                ticks(2)
                type('x')
                type('x')
            }
            picture("bout") {
                toBout()
                finger(1, button(ADVANCE))
                ticks(60)
                finger(1, null)
                finger(1, button(SHORT_BUTTON))
                ticks(20)
            }
            picture("vote") {
                toThumbs()
                tap(at(10, 100))
                assertVoting("vote")
            }
        }
        ui(640, 360) {
            toBout()
            ticks(60)
            shellPicture(s, "Settings", File(dir, "arena-settings-640x360-after.png"))
        }
        for ((w, h, fontScale) in listOf(Triple(568, 320, 1f), Triple(640, 360, 1.3f))) ui(w, h, density = 2f, fontScale) {
            ticks(2)
            type('x')
            type('x')
            pick(0)
            save(File(dir, "task-9b-training-${w}x$h${if (fontScale == 1f) "" else "-font$fontScale"}-after.png"))
        }
    }

    /** The whole shell over [s] at 640x360, after a tap on [button]. */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun shellPicture(s: GameSession, button: String, file: File) {
        val noData = object : DataSource {
            override fun list() = emptyList<String>()
            override fun read(name: String): ByteArray? = null
        }
        val state = ShellState(noData, "game data", MemorySettingsStore(Settings(touchControls = true))) { LoadResult.Ready(emptyMap()) }
        val scene = ImageComposeScene(1280, 720, Density(2f)) {
            MaterialTheme { Shell(state, s, PointerIcon.Default, onRestart = {}, onClose = null) }
        }
        try {
            var now = 0L
            fun frames(n: Int) = repeat(n) { now += 14; scene.render(now * 1_000_000) }
            frames(4)
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            val at = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
                .first { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == button } == true }.boundsInRoot.center
            for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                scene.sendPointerEvent(type, at, timeMillis = now, type = PointerType.Touch)
                frames(4)
            }
            assertTrue(state.settingsOpen)
            frames(40) // the ripple
            file.writeBytes(assertNotNull(scene.render(now * 1_000_000).encodeToData(EncodedImageFormat.PNG)).bytes)
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val LEFT = 2
        const val LOW = 4
        const val SHORT = 6
        const val HIGH = 8
    }
}
