package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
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

/** Pictures of the Settings panel over the game, for the eye. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SettingsPicturesTest {
    private val noData = object : DataSource {
        override fun list() = emptyList<String>()
        override fun read(name: String): ByteArray? = null
    }
    private val hint = "Run: ./gradlew :audioPrep:run --args=\"--data-dir './game-data' --out '/Users/somebody/Library/Application Support/Centurion/music'\""

    @Test
    fun settingsPictures() {
        val dir = System.getenv("CENTURION_EVIDENCE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val ready = readyOrSkip() ?: return
        dir.mkdirs()
        for ((w, h) in listOf(960 to 720, 640 to 360)) for (state in listOf("ready", "ctrl-s", "missing")) {
            picture(ready, w, h, state, race = false, File(dir, "settings-map-${w}x$h-$state.png"))
        }
        picture(ready, 640, 360, "ready", race = true, File(dir, "settings-race-640x360-ready.png"))
    }

    /** The small window is a phone, with touch controls. */
    private fun picture(ready: LoadResult.Ready, w: Int, h: Int, state: String, race: Boolean, file: File) {
        val s = mapSession(ready)
        var now = 0L
        fun ticks(n: Int) = repeat(n) { now += 14; s.onFrame(now) }
        if (race) toTrack(s, ::ticks) else toMap(s, ::ticks)

        val music = MusicPlayer(if (state == "missing") MusicStatus.Missing else MusicStatus.Ready, null, null)
        music.volume = 70
        val shell = ShellState(noData, "./game-data", touchControls = h < 500, music = music, musicHint = hint) { LoadResult.Ready(emptyMap()) }
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) {
            MaterialTheme { Shell(shell, s, PointerIcon.Default, onRestart = {}, onClose = null) }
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
            frames(40)
            fun save(to: File) = to.writeBytes(assertNotNull(scene.render(now * 1_000_000).encodeToData(EncodedImageFormat.PNG)).bytes)
            save(file)
            if (race) {
                // The panel is a little too tall here: its end, after scrolling.
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(w * 1.4f, 100f), Offset(0f, 20f), type = PointerType.Mouse)
                frames(60)
                save(File(file.parentFile, "${file.nameWithoutExtension}-scrolled.png"))
            }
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
}
