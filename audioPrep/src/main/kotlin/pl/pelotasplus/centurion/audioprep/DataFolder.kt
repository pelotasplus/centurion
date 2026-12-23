package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.io.IOException

/** Game files in [root], matched case-insensitively as in `:desktopApp`; a missing root reads as empty. */
class DataFolder(private val root: File) : DataSource {
    override fun list(): List<String> = root.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()

    override fun read(name: String): ByteArray? {
        val actual = findCaseInsensitive(list(), name) ?: return null
        return try {
            File(root, actual).readBytes()
        } catch (_: IOException) {
            null
        }
    }
}
