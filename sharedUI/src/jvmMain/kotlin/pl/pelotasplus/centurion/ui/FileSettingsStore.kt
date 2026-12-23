package pl.pelotasplus.centurion.ui

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files

/** The settings in [file], read once and written at every change. A damaged file is renamed to `.bad` by the first write. */
class FileSettingsStore internal constructor(
    file: File,
    private val say: (String) -> Unit,
    private val openOutput: (File) -> OutputStream = ::FileOutputStream,
) : SettingsStore {
    constructor(file: File) : this(file, ::println)

    private val file = file.absoluteFile
    private var unknown = emptyList<String>()
    private var damaged = false
    private var newer = false

    override var current = Settings()
        private set
    override var problem: String? = null
        private set

    init {
        when (val parsed = read()) {
            null -> {}
            is ParsedSettings.Known -> {
                current = parsed.settings
                unknown = parsed.unknown
            }
            is ParsedSettings.Newer -> {
                current = parsed.settings
                newer = true
                problem = "Settings are not saved: the file is from a newer version"
            }
            ParsedSettings.Damaged -> damaged = true
        }
    }

    /** Null if there is no file. */
    private fun read(): ParsedSettings? = try {
        if (file.exists()) Settings.parse(file.readText()) else null
    } catch (_: IOException) {
        ParsedSettings.Damaged
    } catch (_: SecurityException) {
        ParsedSettings.Damaged
    }

    override fun update(change: (Settings) -> Settings) {
        val changed = change(current)
        if (changed == current) return
        current = changed
        if (newer) return
        val before = problem
        problem = if (write()) null else "Settings cannot be saved in ${file.parent ?: file}"
        if (problem != before) problem?.let(say)
    }

    private fun write(): Boolean {
        var tmp: File? = null
        return try {
            file.parentFile.mkdirs()
            if (file.exists() && (!file.isFile || !file.canWrite())) return false
            val temp = Files.createTempFile(file.parentFile.toPath(), ".${file.name}.", ".tmp").toFile()
            tmp = temp
            openOutput(temp).use {
                it.write(current.format(unknown).toByteArray())
                it.flush()
                (it as? FileOutputStream)?.fd?.sync()
            }
            if (damaged && file.exists()) moveAtomically(file.toPath(), file.resolveSibling("${file.name}.bad").toPath())
            moveAtomically(temp.toPath(), file.toPath())
            damaged = false
            true
        } catch (_: Exception) { // also a path that cannot be: the game goes on
            tmp?.let { runCatching { it.delete() } }
            false
        }
    }
}
