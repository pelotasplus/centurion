package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Pictures of the Settings and About panels over the game, for the eye. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SettingsPicturesTest {
    private val noData = object : DataSource {
        override fun list() = emptyList<String>()
        override fun read(name: String): ByteArray? = null
    }

    /** The two licences of the repo stand for the app's own list. */
    private val about by lazy {
        AboutInfo("1.0.0", listOf("LICENSE", "THIRD_PARTY_NOTICES.md").map { it to File("..", it).readText() })
    }

    /** The music line without music: what the player has, and how the last run went. */
    private val works = mapOf(
        "missing" to (MusicStatus.Missing to null),
        "unusable" to (MusicStatus.Unusable to null),
        "running" to (MusicStatus.Missing to MusicWork.Running(5, 17)),
        "failed" to (MusicStatus.Missing to MusicWork.Failed("The music could not be written: No space left on device")),
    )

    @Test
    fun settingsPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val ready = readyOrSkip() ?: return
        dir.mkdirs()
        for ((w, h) in listOf(960 to 720, 640 to 360)) for (state in listOf("ready", "ctrl-s") + works.keys) {
            picture(ready, w, h, state, InputContext.StrategicMap, File(dir, "settings-map-${w}x$h-$state.png"))
        }
        for ((name, context) in listOf("race" to InputContext.ChariotRace, "arena" to InputContext.Arena)) {
            picture(ready, 640, 360, "ready", context, File(dir, "settings-$name-640x360-ready.png"))
        }
        for ((w, h) in listOf(960 to 720, 640 to 452, 640 to 360)) {
            picture(ready, w, h, "about", InputContext.StrategicMap, File(dir, "about-${w}x$h.png"))
        }
    }

    /** The small window is a phone, with touch controls. */
    private fun picture(ready: LoadResult.Ready, w: Int, h: Int, state: String, context: InputContext, file: File) {
        val s = mapSession(ready)
        var now = 0L
        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        when (context) {
            InputContext.ChariotRace -> toTrack(s, ::ticks)
            InputContext.Arena -> toBout(s, ::ticks)
            else -> toMap(s, ::ticks)
        }

        val (status, work) = works[state] ?: (MusicStatus.Ready to null)
        val music = MusicPlayer(status, null, null)
        val settings = MemorySettingsStore(Settings(volume = 70, touchControls = h < 500))
        val maker = FakeMusicMaker()
        val shell = ShellState(
            noData, "./game-data", ready, settings, music = music, maker = maker, scope = CoroutineScope(Dispatchers.Unconfined),
        )
        if (work != null) shell.makeMusic()
        if (work is MusicWork.Running) maker.progress(work.done, work.of)
        if (work is MusicWork.Failed) maker.finish(MadeMusic.Failed(work.message))
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) {
            MaterialTheme { Shell(shell, s, PointerIcon.Default, onRestart = {}, onClose = null, onToggleFullScreen = {}, about = about) }
        }
        try {
            fun frames(n: Int) = repeat(n) { now += 14; scene.render(now * 1_000_000) }
            fun key(key: Key, ctrl: Boolean = false) {
                for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type, isCtrlPressed = ctrl))
                frames(4)
            }
            frames(4)
            if (state == "ctrl-s") key(Key.S, ctrl = true)
            key(Key.F2)
            assertTrue(shell.settingsOpen)
            if (state == "about") shell.openAbout()
            frames(40)
            file.writeBytes(assertNotNull(scene.render(now * 1_000_000).encodeToData(EncodedImageFormat.PNG)).bytes)
        } finally {
            scene.close()
        }
    }

    private fun toMap(s: GameSession, ticks: (Int) -> Unit) {
        var n = 0
        while (s.machine.context != InputContext.StrategicMap) {
            assertTrue(n++ < 100, "no map")
            s.post(GameAction.Confirm)
            ticks(20)
        }
        ticks(20)
    }

    /** By Italia's menu to the running race. */
    private fun toTrack(s: GameSession, ticks: (Int) -> Unit) {
        s.toItalia(ticks)
        for (key in "hr") { s.post(GameAction.Char(key.code)); ticks(3) }
        for (key in "lxry ") { s.post(GameAction.Char(key.code)); ticks(3) }
        var n = 0
        while (!s.relativePointer) { assertTrue(n++ < 60, "no race"); ticks(1) }
        ticks(100)
    }

    /** By Italia's menu to the running bout. */
    private fun toBout(s: GameSession, ticks: (Int) -> Unit) {
        fun type(keys: String) { for (key in keys) { s.post(GameAction.Char(key.code)); ticks(3) } }
        fun card(x: Int, y: Int) {
            s.hostPointer(GameAction.PointerMove(x, y))
            for (down in listOf(true, false)) { s.hostPointer(GameAction.PointerButton(1, down)); ticks(3) }
        }
        s.toItalia(ticks)
        type("hg")
        ticks(50)
        type("xx")
        card(52, 47)
        type("1x")
        card(52, 147)
        type("1x")
        assertTrue(s.live, "no bout")
        ticks(100)
    }
}
