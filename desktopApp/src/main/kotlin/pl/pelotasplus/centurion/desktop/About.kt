package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.ui.AboutInfo
import java.io.File
import java.io.IOException

/** The files of the `licences` task and what About calls them, in its order. */
internal val LICENCE_TEXTS = listOf(
    "LICENSE" to "Centurion",
    "THIRD_PARTY_NOTICES.md" to "Third-party notices",
    "libraries.txt" to "Libraries",
    "Skia.txt" to "Skia",
    "Apache-2.0.txt" to "Apache License 2.0",
)

/** Set in the packaged app and by Gradle's `run`; null: started in another way. */
internal fun licenceDir(): File? = System.getProperty("compose.application.resources.dir")?.let(::File)

/** The game starts without its texts too: About then says that they are missing. */
internal fun aboutInfo(version: String?, dir: File?): AboutInfo {
    val texts = LICENCE_TEXTS.map { (file, title) -> title to dir?.let { read(File(it, file)) } }
    val licences =
        if (texts.all { it.second == null }) listOf("Licences" to "The licence texts cannot be read. Folder: ${dir ?: "unknown"}")
        else texts.map { (title, text) -> title to (text ?: "This text cannot be read. Folder: $dir") }
    return AboutInfo(version ?: "(unknown version)", licences)
}

private fun read(file: File): String? = try {
    file.readText()
} catch (_: IOException) {
    null
}
