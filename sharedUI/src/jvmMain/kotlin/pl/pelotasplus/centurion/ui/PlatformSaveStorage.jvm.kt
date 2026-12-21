package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.formatSaveMeta
import pl.pelotasplus.centurion.state.parseSaveMeta
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal fun moveAtomically(
    src: Path,
    dst: Path,
    move: (Path, Path, Array<out CopyOption>) -> Path = Files::move,
) {
    try {
        move(src, dst, arrayOf(StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE))
    } catch (_: AtomicMoveNotSupportedException) {
        move(src, dst, arrayOf(StandardCopyOption.REPLACE_EXISTING))
    }
}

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

class FileSaveStorage internal constructor(
    val dir: File,
    private val openOutput: (File) -> OutputStream,
) : SaveStorage {
    constructor(dir: File) : this(dir, ::FileOutputStream)

    private fun listEntries(): Array<File>? = try {
        dir.listFiles()
    } catch (_: SecurityException) {
        null
    }

    private fun findEntry(name: String, filesOnly: Boolean): File? {
        val entries = listEntries() ?: return null
        val matching = entries.filter { (!filesOnly || it.isFile) && it.name.equals(name, ignoreCase = true) }
        return matching.firstOrNull { it.name == name } ?: matching.minByOrNull { it.name }
    }

    override fun listSlots(): List<Int> =
        listEntries()
            ?.filter { it.isFile }
            ?.mapNotNull { SaveStorage.slotFromFileName(it.name) }
            ?.distinct()
            ?.sorted()
            ?: emptyList()

    override fun read(slot: Int): SaveReadResult {
        if (slot !in 0 until SaveStorage.SLOTS) return SaveReadResult.OpenFailed
        val file = findEntry(SaveStorage.fileName(slot), filesOnly = true) ?: return SaveReadResult.OpenFailed
        return try {
            if (!file.isFile) SaveReadResult.OpenFailed else SaveReadResult.Ok(file.readBytes())
        } catch (_: IOException) {
            SaveReadResult.OpenFailed
        } catch (_: SecurityException) {
            SaveReadResult.OpenFailed
        }
    }

    override fun write(slot: Int, bytes: ByteArray): SaveWriteResult {
        if (slot !in 0 until SaveStorage.SLOTS) return SaveWriteResult.CreateFailed
        try {
            if (!dir.exists()) dir.mkdirs()
            if (!dir.isDirectory) return SaveWriteResult.CreateFailed
        } catch (_: SecurityException) {
            return SaveWriteResult.CreateFailed
        }
        val fileName = SaveStorage.fileName(slot)
        val target = findEntry(fileName, filesOnly = false) ?: File(dir, fileName)
        val tmp: File
        val stream: OutputStream
        try {
            if (target.isDirectory || (target.exists() && !target.canWrite())) return SaveWriteResult.CreateFailed
            tmp = Files.createTempFile(dir.toPath(), ".${target.name}.", ".tmp").toFile()
            stream = try {
                openOutput(tmp)
            } catch (_: IOException) {
                runCatching { tmp.delete() }
                return SaveWriteResult.CreateFailed
            } catch (_: SecurityException) {
                runCatching { tmp.delete() }
                return SaveWriteResult.CreateFailed
            }
        } catch (_: IOException) {
            return SaveWriteResult.CreateFailed
        } catch (_: SecurityException) {
            return SaveWriteResult.CreateFailed
        }
        return try {
            stream.use {
                it.write(bytes)
                it.flush()
                (it as? FileOutputStream)?.fd?.sync()
            }
            moveAtomically(tmp.toPath(), target.toPath())
            SaveWriteResult.Ok
        } catch (_: IOException) {
            runCatching { tmp.delete() }
            SaveWriteResult.WriteFailed
        } catch (_: SecurityException) {
            runCatching { tmp.delete() }
            SaveWriteResult.WriteFailed
        }
    }

    override fun readMeta(slot: Int): SaveMeta? {
        if (slot !in 0 until SaveStorage.SLOTS) return null
        val file = findEntry(SaveStorage.metaFileName(slot), filesOnly = true) ?: return null
        return try {
            parseSaveMeta(file.readText(Charsets.UTF_8))
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    override fun writeMeta(slot: Int, meta: SaveMeta?) {
        if (slot !in 0 until SaveStorage.SLOTS) return
        val metaName = SaveStorage.metaFileName(slot)
        if (meta == null || !meta.debugModified) {
            val entries = listEntries() ?: return
            for (entry in entries) {
                if (entry.isFile && entry.name.equals(metaName, ignoreCase = true)) {
                    try {
                        entry.delete()
                    } catch (_: SecurityException) {
                        // Best-effort sidecar cleanup.
                    }
                }
            }
            return
        }
        var tmp: File? = null
        try {
            if (!dir.exists()) dir.mkdirs()
            if (!dir.isDirectory) return
            val target = findEntry(metaName, filesOnly = false) ?: File(dir, metaName)
            if (target.isDirectory || (target.exists() && !target.canWrite())) return
            val temp = Files.createTempFile(dir.toPath(), ".${target.name}.", ".tmp").toFile()
            tmp = temp
            openOutput(temp).use {
                it.write(formatSaveMeta(meta).toByteArray(Charsets.UTF_8))
                it.flush()
                (it as? FileOutputStream)?.fd?.sync()
            }
            moveAtomically(temp.toPath(), target.toPath())
        } catch (_: IOException) {
            tmp?.let { runCatching { it.delete() } }
            // Best-effort sidecar write; never alters the .csv save.
        } catch (_: SecurityException) {
            tmp?.let { runCatching { it.delete() } }
            // Best-effort sidecar write.
        }
    }
}

actual fun platformSaveStorage(): SaveStorage = FileSaveStorage(desktopSavesDir())
