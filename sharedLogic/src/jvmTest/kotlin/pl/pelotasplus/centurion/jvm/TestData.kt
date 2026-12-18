package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.io.FileNotFoundException

/** Full-data test helpers; synthetic tests never need these. */
object TestData {
    /** The game-data dir from CENTURION_DATA_DIR, or null after printing a SKIPPED line. */
    fun dataDirOrSkip(): File? {
        val path = System.getenv("CENTURION_DATA_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return null
        }
        return File(path)
    }

    /** Reads [name] from [dir], matching the filename case-insensitively. */
    fun readGameFile(dir: File, name: String): ByteArray {
        val names = dir.list()?.toList() ?: throw FileNotFoundException("not a directory: $dir")
        val actual = findCaseInsensitive(names, name) ?: throw FileNotFoundException("$name not in $dir")
        return File(dir, actual).readBytes()
    }
}
