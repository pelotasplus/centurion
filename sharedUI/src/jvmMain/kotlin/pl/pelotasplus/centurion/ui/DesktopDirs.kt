package pl.pelotasplus.centurion.ui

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

/** Where the game looks for the songs that `:audioPrep` made. */
fun desktopMusicDir(
    osName: String = System.getProperty("os.name").orEmpty(),
    env: Map<String, String> = System.getenv(),
    userHome: String = System.getProperty("user.home").orEmpty(),
): File = desktopSavesDir(osName, env, userHome).resolveSibling("music")
