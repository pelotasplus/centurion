package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.audio.checkMusic
import java.io.File
import java.io.IOException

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

/** Where the game looks for the songs that `:audioPrep` made. */
fun desktopMusicDir(
    osName: String = System.getProperty("os.name").orEmpty(),
    env: Map<String, String> = System.getenv(),
    userHome: String = System.getProperty("user.home").orEmpty(),
): File = desktopSavesDir(osName, env, userHome).resolveSibling("music")

fun desktopSettingsFile(savesDir: File = desktopSavesDir()): File =
    savesDir.absoluteFile.normalize().resolveSibling("settings.txt")

/** The player for the songs in [dir]: silent unless they are complete. Its owner closes it. */
fun desktopMusic(dir: File): MusicPlayer {
    fun file(name: String) = File(dir, name).takeIf { it.isFile }
    val list = file(MusicManifest.FILE)?.let {
        try { it.readText() } catch (_: IOException) { "" } // there, but not usable
    }
    val (status, manifest) = checkMusic(list) { file(it)?.length() }
    return MusicPlayer(status, manifest, if (status == MusicStatus.Ready) JavaSoundOutput(dir) else null)
}
