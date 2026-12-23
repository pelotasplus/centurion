package pl.pelotasplus.centurion.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.launch
import org.jetbrains.skiko.GraphicsApi
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.ui.CenturionApp
import pl.pelotasplus.centurion.ui.FileSaveStorage
import pl.pelotasplus.centurion.ui.FileSettingsStore
import pl.pelotasplus.centurion.ui.LocalDrawsOnGpu
import pl.pelotasplus.centurion.ui.SearchScreen
import pl.pelotasplus.centurion.ui.SettingsStore
import pl.pelotasplus.centurion.ui.SetupScreen
import pl.pelotasplus.centurion.ui.desktopMusic
import pl.pelotasplus.centurion.ui.desktopMusicDir
import pl.pelotasplus.centurion.ui.platformSaveStorage
import java.awt.Dimension
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalTime
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val options = try {
        parseOptions(args) { LocalTime.now().toNanoOfDay() / 1_000_000 }
    } catch (e: BadOption) {
        System.err.println(e.message)
        exitProcess(2)
    }
    val saves = options.savesDir?.let(::FileSaveStorage) ?: platformSaveStorage()
    val settings = FileSettingsStore(options.settingsInUse())
    val musicDir = options.musicDir ?: desktopMusicDir()
    val setup = GameFolderSetup(options.dataDir, settings, cwd = File("").absoluteFile)
    val blank = PointerIcon(
        Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank"),
    )
    application {
        val fullScreen = remember { FullScreen(firstWindow(settings), settings) }
        Window(
            ::exitApplication,
            fullScreen.window,
            title = "Centurion",
            onPreviewKeyEvent = { setup.data == null && fullScreen.onKey(it) },
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(640, 480) }
            LaunchedEffect(Unit) { fullScreen.keep() }
            LaunchedEffect(Unit) { setup.find() }
            val data = setup.data
            val reason = setup.reason
            if (data != null) {
                CompositionLocalProvider(LocalDrawsOnGpu provides { window.renderApi !in NO_GPU }) {
                    Game(data, options, saves, musicDir, settings, blank, fullScreen::toggle, onClose = ::exitApplication)
                }
            } else if (reason != null) {
                val scope = rememberCoroutineScope()
                SetupScreen(
                    reason,
                    onChoose = { scope.launch { setup.choose { pickFolder(window) } } },
                    busy = setup.busy,
                    remembers = settings.writable,
                )
            } else {
                SearchScreen()
            }
        }
    }
}

private val NO_GPU = setOf(GraphicsApi.UNKNOWN, GraphicsApi.SOFTWARE_FAST, GraphicsApi.SOFTWARE_COMPAT)

@Composable
private fun Game(
    data: FoundData,
    options: Options,
    saves: SaveStorage,
    musicDir: File,
    settings: SettingsStore,
    pointer: PointerIcon,
    onToggleFullScreen: () -> Unit,
    onClose: () -> Unit,
) {
    val path = data.folder.path
    val dir = remember { LocalDataDirectory(data.folder) }
    val boot = remember { options.boot() }
    val music = remember { desktopMusic(musicDir).also { musicNotice(it.status)?.let(::println) } }
    val maker = remember { AudioPrepMusicMaker(musicDir, data.folder) }
    val about = remember { aboutInfo(System.getProperty("centurion.version"), licenceDir()) }
    // Restart: same seed if pinned, else the clock again (Q-EXIT-01).
    CenturionApp(
        dir,
        path,
        data.load,
        boot,
        pointer,
        newOptions = options.boot,
        onClose = onClose,
        saves = saves,
        music = music,
        musicMaker = maker,
        settings = settings,
        onToggleFullScreen = onToggleFullScreen,
        about = about,
    )
}

/** For the console; null: there is music. */
internal fun musicNotice(status: MusicStatus): String? =
    if (status == MusicStatus.Ready) null else "No music yet: open Settings (F2)."
