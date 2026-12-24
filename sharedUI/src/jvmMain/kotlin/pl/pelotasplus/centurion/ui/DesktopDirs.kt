package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.GameSongs
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.data.LoadResult
import java.io.File

fun desktopSavesDir(
    osName: String = System.getProperty("os.name").orEmpty(),
    env: Map<String, String> = System.getenv(),
    userHome: String = System.getProperty("user.home").orEmpty(),
): File = when {
    osName.contains("mac", ignoreCase = true) ->
        File(userHome, "Library/Application Support/Centurion/saves")
    osName.contains("win", ignoreCase = true) ->
        env["APPDATA"]?.takeIf { it.isNotBlank() }?.let { File(it, "Centurion/saves") }
            ?: File(userHome, "AppData/Roaming/Centurion/saves")
    else ->
        env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }?.let { File(it, "centurion/saves") }
            ?: File(userHome, ".local/share/centurion/saves")
}

fun desktopSettingsFile(savesDir: File = desktopSavesDir()): File =
    savesDir.absoluteFile.normalize().resolveSibling("settings.txt")

/** The player for the songs in the game's files. Its owner closes it. */
fun desktopMusic(data: LoadResult.Ready): MusicPlayer = MusicPlayer(GameSongs(data)::song, JavaSoundOutput())
