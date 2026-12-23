package pl.pelotasplus.centurion.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.ui.SettingsStore
import pl.pelotasplus.centurion.ui.SetupReason
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/** [folder] and what the check of its files gave. */
class FoundData(val folder: File, val load: LoadResult)

/**
 * [option] alone if it is given; else [remembered] or the `game-data` in [cwd], the first that is usable.
 * With neither usable the remembered one, to say what is wrong with it. Null: nothing to show, a first start.
 */
fun findGameData(
    option: String?,
    remembered: String?,
    cwd: File,
    validate: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
): FoundData? {
    if (option != null) return checked(cwd.resolve(option), validate)
    val known = remembered?.let { checked(cwd.resolve(it), validate) }
    if (known?.load is LoadResult.Ready) return known
    val old = File(cwd, "game-data").takeIf { it.isDirectory }?.let { checked(it, validate) }
    return if (old?.load is LoadResult.Ready) old else known ?: old
}

/** [folder], or the first of its direct subfolders that is usable: the player may have chosen the one around the game. */
fun checkChosen(folder: File, validate: (DataSource) -> LoadResult = { GameDataLoader.validate(it) }): FoundData {
    val own = checked(folder, validate)
    if (own.load is LoadResult.Ready) return own
    return folder.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }.asSequence()
        .map { checked(it, validate) }
        .firstOrNull { it.load is LoadResult.Ready } ?: own
}

private fun checked(folder: File, validate: (DataSource) -> LoadResult) = FoundData(folder, validate(ListedOnce(LocalDataDirectory(folder))))

/** [LocalDataDirectory] lists again for each file that is not there: slow in a large folder. */
private class ListedOnce(private val dir: LocalDataDirectory) : DataSource {
    private val names by lazy { dir.list() }
    override fun list(): List<String> = names
    override fun read(name: String): ByteArray? = if (name in names) dir.read(name) else null
}

/** Why the game cannot start with [found]. */
fun setupReason(found: FoundData?): SetupReason {
    if (found == null) return SetupReason.FirstStart
    val path = found.folder.path
    if (!found.folder.isDirectory) return SetupReason.Gone(path)
    if (found.folder.listFiles() == null) return SetupReason.Unreadable(path)
    val load = found.load as? LoadResult.Invalid
    return SetupReason.Unusable(path, load?.missing.orEmpty(), load?.wrong.orEmpty())
}

/** The way to a usable folder. The files are checked on another thread; all else belongs to the UI thread. */
class GameFolderSetup(
    private val option: String?,
    private val settings: SettingsStore,
    private val cwd: File,
    private val validate: (DataSource) -> LoadResult = { GameDataLoader.validate(it) },
) {
    /** Usable; null until then. */
    var data by mutableStateOf<FoundData?>(null)
        private set

    /** Null until [find] is done. */
    var reason by mutableStateOf<SetupReason?>(null)
        private set

    /** The files of a chosen folder are being checked. */
    var busy by mutableStateOf(false)
        private set
    private var choosing = false

    suspend fun find() {
        val remembered = settings.current.dataDir
        take { findGameData(option, remembered, cwd, validate) }
    }

    /** [pick]: null if the player cancels. */
    suspend fun choose(pick: suspend () -> File?) {
        if (choosing) return
        choosing = true
        try {
            val folder = pick() ?: return
            busy = true
            val found = take { checkChosen(folder, validate) }
            if (found != null && option == null) settings.update { it.copy(dataDir = found.folder.absolutePath) }
        } finally {
            busy = false
            choosing = false
        }
    }

    /** What [look] found, if it is usable. */
    private suspend fun take(look: () -> FoundData?): FoundData? {
        val (found, why) = withContext(Dispatchers.IO) {
            val found = look()
            if (found?.load is LoadResult.Ready) found to null else null to setupReason(found)
        }
        reason = why
        data = found
        return found
    }
}

private const val MAC_FOLDERS = "apple.awt.fileDialogForDirectories"
private const val TITLE = "Choose the game folder"

/** The system's folder dialog over [owner]; null if the player cancels. */
suspend fun pickFolder(owner: Frame): File? = withContext(Dispatchers.Main) { // an event of its own: the dialog blocks it
    if (System.getProperty("os.name").orEmpty().contains("mac", ignoreCase = true)) macFolder(owner) else swingFolder(owner)
}

private fun macFolder(owner: Frame): File? {
    val before = System.setProperty(MAC_FOLDERS, "true")
    try {
        val dialog = FileDialog(owner, TITLE, FileDialog.LOAD)
        dialog.isVisible = true
        dialog.dispose()
        return dialog.file?.let { File(dialog.directory, it) }
    } finally {
        if (before == null) System.clearProperty(MAC_FOLDERS) else System.setProperty(MAC_FOLDERS, before)
    }
}

private fun swingFolder(owner: Frame): File? {
    val chooser = JFileChooser().apply {
        dialogTitle = TITLE
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    }
    return if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}
