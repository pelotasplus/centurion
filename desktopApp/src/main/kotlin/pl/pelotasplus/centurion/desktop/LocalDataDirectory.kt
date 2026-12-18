package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File

/** Game files in [root], matched case-insensitively; a missing root reads as empty. */
class LocalDataDirectory(val root: File) : DataSource {
    override fun list(): List<String> = root.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()

    override fun read(name: String): ByteArray? {
        val actual = findCaseInsensitive(list(), name) ?: return null
        return runCatching { File(root, actual).readBytes() }.getOrNull()
    }
}
