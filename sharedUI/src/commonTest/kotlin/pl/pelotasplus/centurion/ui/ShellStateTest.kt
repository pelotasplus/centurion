package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShellStateTest {
    private val empty = object : DataSource {
        override fun read(name: String): ByteArray? = null
        override fun list(): List<String> = emptyList()
    }

    private val ready = LoadResult.Ready(emptyMap())

    @Test
    fun overlaysToggleIndependently() {
        val state = ShellState(empty, "x", ready)
        assertFalse(state.helpOpen || state.debugOpen || state.settingsOpen)
        state.toggleHelp()
        assertTrue(state.helpOpen)
        assertFalse(state.debugOpen || state.settingsOpen)
        state.toggleDebug()
        state.toggleSettings()
        assertTrue(state.helpOpen && state.debugOpen && state.settingsOpen)
        state.toggleHelp()
        state.toggleDebug()
        state.toggleSettings()
        assertFalse(state.helpOpen || state.debugOpen || state.settingsOpen)
    }

    @Test
    fun eachPanelAndALostFocusPauseAGameThatStarts() {
        val state = ShellState(empty, "x", ready)
        assertEquals(emptySet(), state.pauses(focused = true))
        assertEquals(setOf(GameSession.Pause.FocusLost), state.pauses(focused = false))
        for ((toggle, pause) in listOf(
            state::toggleHelp to GameSession.Pause.HelpOpen,
            state::toggleDebug to GameSession.Pause.DebugOpen,
            state::toggleSettings to GameSession.Pause.SettingsOpen,
        )) {
            toggle()
            assertEquals(setOf(pause), state.pauses(focused = true))
            assertEquals(setOf(pause, GameSession.Pause.FocusLost), state.pauses(focused = false))
            toggle()
        }
        state.toggleTouchControls()
        assertEquals(emptySet(), state.pauses(focused = true))
    }

    @Test
    fun importShippedUpdatesStatusAndPreservesExisting() {
        fun makeSave(tag: String): ByteArray = ByteArray(SaveChunks.SIZE).apply {
            SaveStorage.VERSION_MAGIC.forEachIndexed { i, c -> this[i] = c.code.toByte() }
            tag.forEachIndexed { i, c -> this[4 + i] = c.code.toByte() }
        }

        val shipped0 = makeSave("Rome0")
        val shipped1 = makeSave("Rome1")
        val files = mapOf("0.csv" to shipped0, "1.CSV" to shipped1)
        val source = object : DataSource {
            override fun read(name: String): ByteArray? = files[name]?.copyOf()
            override fun list(): List<String> = files.keys.toList()
        }
        val saves = MemorySaveStorage()

        assertFalse(ShellState(empty, "x", ready).hasShippedSaves())

        val state = ShellState(source, "./game-data", ready, saves = saves)
        assertTrue(state.hasShippedSaves())
        assertNull(state.importStatus)

        assertEquals(listOf(0, 1), state.importShipped())
        assertEquals("Imported slots 1, 2.", state.importStatus)
        assertContentEquals(shipped0, assertIs<SaveReadResult.Ok>(saves.read(0)).bytes)
        assertContentEquals(shipped1, assertIs<SaveReadResult.Ok>(saves.read(1)).bytes)

        val player0 = makeSave("Player0")
        saves.write(0, player0)
        assertEquals(emptyList(), state.importShipped())
        assertEquals("No empty slots to import (1\u20133 already exist or missing).", state.importStatus)
        assertContentEquals(player0, assertIs<SaveReadResult.Ok>(saves.read(0)).bytes)
    }

    @Test
    fun hasShippedSavesCachesDirectoryListing() {
        var listCalls = 0
        val counting = object : DataSource {
            override fun read(name: String): ByteArray? = null
            override fun list(): List<String> {
                listCalls++
                return listOf("0.CSV")
            }
        }
        val state = ShellState(counting, "./game-data", ready)
        assertEquals(0, listCalls)
        assertTrue(state.hasShippedSaves())
        assertTrue(state.hasShippedSaves())
        assertTrue(state.hasShippedSaves())
        assertEquals(1, listCalls)
    }

    @Test
    fun volumeReachesThePlayer() {
        val music = MusicPlayer(MusicStatus.Ready, null, null)
        val settings = MemorySettingsStore(Settings(volume = 40))
        val state = ShellState(empty, "x", ready, settings, music = music)
        assertEquals(listOf(40, 40), listOf(music.volume, state.musicVolume), "the remembered one at first")
        for ((asked, heard) in listOf(70 to 70, 130 to 100, -5 to 0)) {
            state.changeMusicVolume(asked)
            assertEquals(heard, music.volume, "$asked")
            assertEquals(heard, state.musicVolume, "$asked")
            assertEquals(heard, settings.current.volume, "$asked")
        }
    }

    @Test
    fun eachMusicStatusHasItsText() {
        fun line(status: MusicStatus, soundOn: Boolean = true, volume: Int = 70, hint: String? = "Run: it") =
            musicLine(status, soundOn, volume, hint)
        assertEquals("Music volume: 70%", line(MusicStatus.Ready))
        assertEquals("Music: off", line(MusicStatus.Ready, volume = 0))
        for (volume in listOf(70, 0)) {
            assertEquals("Music: off (Ctrl+S turns it on)", line(MusicStatus.Ready, soundOn = false, volume = volume))
        }
        for (soundOn in listOf(true, false)) {
            assertEquals("Music is not prepared.\nRun: it", line(MusicStatus.Missing, soundOn))
            assertEquals("The prepared music is incomplete or from another version.\nRun: it", line(MusicStatus.Unusable, soundOn))
            assertEquals("No music on this platform yet.", line(MusicStatus.Unsupported, soundOn))
        }
        assertEquals("Music is not prepared.", line(MusicStatus.Missing, hint = null))
    }
}
