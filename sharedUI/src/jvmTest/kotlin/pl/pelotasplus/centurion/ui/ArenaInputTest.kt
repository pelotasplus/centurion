package pl.pelotasplus.centurion.ui

import androidx.compose.ui.input.key.Key
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.util.findCaseInsensitive
import org.junit.Rule
import org.junit.rules.Timeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gladiator show under a [GameSession], with the game data: host keys to the bout and the vote. */
class ArenaInputTest {
    /** A loop of the show that does not yield never comes back from its tick; the stack trace names it. */
    @get:Rule
    val limit: Timeout = Timeout.seconds(10)

    private fun ready(): LoadResult.Ready? {
        val path = System.getenv("CENTURION_DATA_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return null
        }
        val dir = File(path)
        val source = object : DataSource {
            override fun list() = dir.list()?.toList().orEmpty()
            override fun read(name: String) = findCaseInsensitive(list(), name)?.let { File(dir, it).readBytes() }
        }
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(source))
    }

    private class Host(ready: LoadResult.Ready) {
        val s = GameSession(ready, BootOptions(biosTicks = 0), script = { m ->
            m.context = InputContext.StrategicMap
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.push(false)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.rng.seed(0, 0)
            GameState(m.ds).treasury = 200
            with(GameHooks()) { gladiatorShow(m) }
            BootOutcome.GameOver(MapOutcome.Quit)
        })
        private var now = 0L
        val held get() = s.machine.ds.u8(0xA2)
        val depth get() = s.machine.ds.u8(SoftwareCursor.DEPTH)

        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        fun key(key: Key, ch: Char, down: Boolean) = s.hostKey((HostKeys.map(key, ch.code, down) as HostInput.Game).key)
        fun type(ch: Char) { s.post(GameAction.Char(ch.code)); ticks(3) }

        fun click(x: Int, y: Int) {
            s.hostPointer(GameAction.PointerMove(x, y))
            for (down in listOf(true, false)) { s.hostPointer(GameAction.PointerButton(1, down)); ticks(2) }
        }

        /** To the box over the versus screen: slot 0 level 1 against slot 4 level 0. */
        fun toVersus() {
            ticks(2)
            type('x') // title
            type('x')
            click(52, 47)
            type('4')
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
        val h = Host(ready() ?: return)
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
        val ready = ready() ?: return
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
        val ready = ready() ?: return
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
        val ready = ready() ?: return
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

    private companion object {
        const val LEFT = 2
        const val LOW = 4
        const val SHORT = 6
        const val HIGH = 8
    }
}
