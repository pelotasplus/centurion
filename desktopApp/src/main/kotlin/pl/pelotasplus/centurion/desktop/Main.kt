package pl.pelotasplus.centurion.desktop

import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.ui.CenturionApp
import pl.pelotasplus.centurion.ui.FileSaveStorage
import pl.pelotasplus.centurion.ui.FileSettingsStore
import pl.pelotasplus.centurion.ui.desktopMusic
import pl.pelotasplus.centurion.ui.desktopMusicDir
import pl.pelotasplus.centurion.ui.platformSaveStorage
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
    val path = options.dataDir ?: "./game-data"
    val saves = options.savesDir?.let(::FileSaveStorage) ?: platformSaveStorage()
    val settings = FileSettingsStore(options.settingsInUse())
    val musicDir = options.musicDir ?: desktopMusicDir()
    val music = desktopMusic(musicDir)
    musicHint(music.status, musicDir, path)?.let(::println)
    val boot = options.boot()
    val dir = LocalDataDirectory(File(path))
    val blank = PointerIcon(
        Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank"),
    )
    application {
        Window(::exitApplication, rememberWindowState(size = DpSize(960.dp, 760.dp)), title = "Centurion") {
            // Restart: same seed if pinned, else the clock again (Q-EXIT-01).
            CenturionApp(
                dir,
                path,
                boot,
                blank,
                newOptions = options.boot,
                onClose = ::exitApplication,
                saves = saves,
                music = music,
                musicHint = "Run this, then start the game again: ${musicCommand(musicDir, path)}",
                settings = settings,
            )
        }
    }
}

/** Makes the songs of [dataDir] into [musicDir]. */
internal fun musicCommand(musicDir: File, dataDir: String): String =
    "./gradlew :audioPrep:run --args=\"--data-dir '$dataDir' --out '${musicDir.absolutePath}'\""

/** How to get music into [musicDir], in one line; null if it is there. */
internal fun musicHint(status: MusicStatus, musicDir: File, dataDir: String): String? {
    val command = musicCommand(musicDir, dataDir)
    return when (status) {
        MusicStatus.Ready -> null
        MusicStatus.Unusable -> "The music in ${musicDir.absolutePath} cannot be used. To make it again: $command"
        MusicStatus.Missing, MusicStatus.Unsupported -> "No music in ${musicDir.absolutePath}. To make it: $command"
    }
}
