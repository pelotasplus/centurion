package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.io.IOException

/** Game files in [root], matched case-insensitively; a missing root reads as empty. [read] reuses the last [list], relisting once on a miss. */
class LocalDataDirectory(val root: File) : DataSource {
    private var names: List<String>? = null

    override fun list(): List<String> {
        val files = try {
            root.listFiles()?.filter { it.isFile }?.map { it.name }
        } catch (e: SecurityException) {
            null
        }
        return files.orEmpty().also { names = it }
    }

    override fun read(name: String): ByteArray? {
        val actual = names?.let { findCaseInsensitive(it, name) } ?: findCaseInsensitive(list(), name) ?: return null
        return try {
            File(root, actual).readBytes()
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }
}
