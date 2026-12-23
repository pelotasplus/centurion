package pl.pelotasplus.centurion.desktop

import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.ui.CenturionApp
import pl.pelotasplus.centurion.ui.FileSaveStorage
import pl.pelotasplus.centurion.ui.desktopMusic
import pl.pelotasplus.centurion.ui.desktopMusicDir
import pl.pelotasplus.centurion.ui.platformSaveStorage
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalTime

fun main(args: Array<String>) {
    val path = dataDirArg(args)
    val saves = savesDirArg(args)?.let { FileSaveStorage(File(it)) } ?: platformSaveStorage()
    val musicDir = musicDirArg(args)?.let(::File) ?: desktopMusicDir()
    val music = desktopMusic(musicDir)
    musicHint(music.status, musicDir, path)?.let(::println)
    val clock = { LocalTime.now().toNanoOfDay() / 1_000_000 }
    val options = bootOptionsArg(args, clock)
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
                options,
                blank,
                newOptions = { bootOptionsArg(args, clock) },
                onClose = ::exitApplication,
                saves = saves,
                music = music,
                musicHint = "Run this, then start the game again: ${musicCommand(musicDir, path)}",
            )
        }
    }
}

/** `--data-dir PATH` or `--data-dir=PATH`; default `./game-data`. */
internal fun dataDirArg(args: Array<String>): String {
    val i = args.indexOf("--data-dir")
    val path = if (i >= 0) args.getOrNull(i + 1) else args.firstOrNull { it.startsWith("--data-dir=") }?.substringAfter('=')
    if (i < 0 && path == null) return "./game-data"
    require(!path.isNullOrBlank()) { "--data-dir needs a path" }
    return path
}

/** `--saves-dir PATH` or `--saves-dir=PATH`; absent uses [platformSaveStorage]. */
internal fun savesDirArg(args: Array<String>): String? {
    val i = args.indexOf("--saves-dir")
    val path = if (i >= 0) args.getOrNull(i + 1) else args.firstOrNull { it.startsWith("--saves-dir=") }?.substringAfter('=')
    if (i < 0 && path == null) return null
    require(!path.isNullOrBlank()) { "--saves-dir needs a path" }
    return path
}

/** `--music-dir PATH` or `--music-dir=PATH`; absent uses [desktopMusicDir]. */
internal fun musicDirArg(args: Array<String>): String? {
    val i = args.indexOf("--music-dir")
    val path = if (i >= 0) args.getOrNull(i + 1) else args.firstOrNull { it.startsWith("--music-dir=") }?.substringAfter('=')
    if (i < 0 && path == null) return null
    require(!path.isNullOrBlank()) { "--music-dir needs a path" }
    return path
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

/** `--seed N` / `--seed=N` (BIOS ticks, debug pin) else local time (Q-BOOT-12); `--no-mouse`. */
internal fun bootOptionsArg(args: Array<String>, millisSinceMidnight: () -> Long): BootOptions {
    val i = args.indexOf("--seed")
    val raw = if (i >= 0) args.getOrNull(i + 1) else args.firstOrNull { it.startsWith("--seed=") }?.substringAfter('=')
    val ticks = if (i < 0 && raw == null) {
        MainStartup.biosTicks(millisSinceMidnight())
    } else {
        raw?.toLongOrNull()?.takeIf { it in 0 until MainStartup.TICKS_PER_DAY }
            ?: throw IllegalArgumentException("--seed needs BIOS ticks 0..${MainStartup.TICKS_PER_DAY - 1}")
    }
    return BootOptions(biosTicks = ticks, noMouse = "--no-mouse" in args)
}
