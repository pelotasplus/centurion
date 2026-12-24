package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileSystemException

/** The settings in [file], read once and written at every change. A damaged file is renamed to `.bad` by the first write. */
class FileSettingsStore internal constructor(
    file: File,
    private val say: (String) -> Unit,
    private val openOutput: (File) -> OutputStream = ::FileOutputStream,
) : SettingsStore {
    constructor(file: File) : this(file, ::println)

    private val file = file.absoluteFile
    private var unknown = emptyList<String>()

    /** What was in the damaged file, to be set aside. */
    private var damaged: ByteArray? = null
    private var readOnly = false

    override var current = Settings()
        private set
    override var problem by mutableStateOf<String?>(null)
        private set

    init {
        try {
            if (this.file.isFile) read(this.file.readBytes())
        } catch (e: IOException) {
            unreadable(e)
        } catch (e: SecurityException) {
            unreadable(e)
        }
    }

    private fun read(bytes: ByteArray) {
        val text = bytes.decodeToString()
        val broken = !text.encodeToByteArray().contentEquals(bytes)
        // Lines with broken characters are left out: a folder of that name does not exist.
        when (val parsed = Settings.parse(if (broken) text.lines().filter { '\uFFFD' !in it }.joinToString("\n") else text)) {
            is ParsedSettings.Known -> {
                current = parsed.settings
                unknown = parsed.unknown
                if (broken) damaged = bytes
            }
            is ParsedSettings.Newer -> {
                current = parsed.settings
                readOnly = true
                problem = "Settings are not saved: the file is from a newer version"
            }
            ParsedSettings.Damaged -> damaged = bytes
        }
    }

    /** It may be a good file: it stays as it is. */
    private fun unreadable(e: Exception) {
        readOnly = true
        problem = "Settings are not saved: the file cannot be read"
        say("$problem: ${reason(e)}")
    }

    override fun update(change: (Settings) -> Settings) {
        val changed = change(current)
        if (changed == current) return
        current = changed
        if (readOnly) return
        try {
            write()
            problem = null
        } catch (e: Exception) { // also a path that cannot be: the game goes on
            val before = problem
            problem = "Settings cannot be saved in ${file.parent ?: file}"
            if (problem != before) say("$problem: ${reason(e)}")
        }
    }

    /** The message of a [FileSystemException] may be only the path. */
    private fun reason(e: Exception): String =
        (if (e is FileSystemException) e.reason else e.message) ?: e::class.java.simpleName

    private fun write() {
        val folder = file.parentFile ?: throw IOException("not a file")
        folder.mkdirs()
        if (file.exists() && (!file.isFile || !file.canWrite())) throw IOException("${file.name} cannot be written")
        writeAtomically(file, current.format(unknown).encodeToByteArray(), openOutput) {
            // Another game may have written a good file since.
            if (damaged != null && file.exists() && file.readBytes().contentEquals(damaged)) {
                moveAtomically(file.toPath(), file.resolveSibling("${file.name}.bad").toPath())
            }
        }
        damaged = null
    }
}
