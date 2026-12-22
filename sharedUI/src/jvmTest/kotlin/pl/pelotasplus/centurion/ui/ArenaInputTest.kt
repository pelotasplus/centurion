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
    }

    /**
     * Nothing here sets `live`: `S` types in the menus, guards in the bout, is silent once held over the end, and votes
     * when it is pressed anew.
     */
    @Test
    fun theMachinesOwnLiveTakesTheKeysFromTheBoutToTheVote() {
        val h = Host(ready() ?: return)
        val s = h.s
        h.ticks(2)
        h.type('x') // title
        h.type('x')
        h.click(52, 47)
        h.type('4')
        h.type('x')
        h.click(52, 147)
        h.type('1')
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
}
