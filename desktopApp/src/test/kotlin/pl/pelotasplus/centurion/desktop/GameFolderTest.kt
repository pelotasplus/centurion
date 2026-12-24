package pl.pelotasplus.centurion.desktop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.ui.MemorySettingsStore
import pl.pelotasplus.centurion.ui.Settings
import pl.pelotasplus.centurion.ui.SetupReason
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The game data here is one file, `GAME`. */
class GameFolderTest {
    private val root = Files.createTempDirectory("centurion-folder-test").toFile()
    private val cwd = File(root, "cwd").apply { mkdirs() }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun validate(source: DataSource): LoadResult =
        if ("GAME" in source.list()) LoadResult.Ready(emptyMap()) else LoadResult.Invalid(listOf("GAME"), listOf("OLD"), "")

    private fun folder(path: String) = File(root, path).apply { mkdirs() }
    private fun game(path: String) = folder(path).also { File(it, "GAME").writeText("") }
    private fun find(option: String? = null, remembered: String? = null) = findGameData(option, remembered, cwd, ::validate)
    private fun setup(settings: MemorySettingsStore, option: String? = null) = GameFolderSetup(option, settings, cwd, ::validate)
    private fun remembering(dir: File) = MemorySettingsStore(Settings(touchControls = true, dataDir = dir.path))

    private fun assertReady(folder: File, found: FoundData?) {
        assertEquals(folder.path, found?.folder?.path)
        assertIs<LoadResult.Ready>(found?.load)
    }

    @Test
    fun theOptionStandsAlone() {
        val remembered = game("remembered")
        game("cwd/game-data")
        val bad = folder("bad")
        val found = assertNotNull(find(bad.path, remembered.path))
        assertEquals(bad, found.folder)
        assertEquals(SetupReason.Unusable(bad.path, listOf("GAME"), listOf("OLD")), setupReason(found))
        assertReady(game("good"), find(File(root, "good").path, remembered.path))
        assertReady(game("cwd/mine"), find("mine", remembered.path))
    }

    @Test
    fun theRememberedFolderComesFirst() {
        game("cwd/game-data")
        val remembered = game("remembered")
        assertReady(remembered, find(remembered = remembered.path))
    }

    @Test
    fun theOldGameDataFolderStillWorks() {
        val old = game("cwd/game-data")
        assertReady(old, find())
        assertReady(old, find(remembered = File(root, "gone").path))
    }

    @Test
    fun anIncompleteGameDataFolderIsNamed() {
        val old = folder("cwd/game-data")
        assertEquals(old, find()?.folder)
        assertIs<SetupReason.Unusable>(setupReason(find()))
    }

    @Test
    fun aMissingRememberedFolderAsksAgainAndIsKept() = runBlocking<Unit> {
        val gone = File(root, "gone")
        folder("cwd/game-data")
        val settings = remembering(gone)
        val setup = setup(settings)
        setup.find()
        assertEquals(SetupReason.Gone(gone.path), setup.reason)
        assertNull(setup.data)

        setup.choose { null }
        assertEquals(SetupReason.Gone(gone.path), setup.reason, "cancelled")
        val wrong = folder("wrong")
        setup.choose { wrong }
        assertEquals(wrong.path, assertIs<SetupReason.Unusable>(setup.reason).folder)
        assertNull(setup.data)
        assertEquals(gone.path, settings.current.dataDir)

        val good = game("good")
        setup.choose { good }
        assertReady(good, setup.data)
        assertEquals(Settings(touchControls = true, dataDir = good.path), settings.current)
        assertEquals(listOf("GAME"), good.list()?.toList(), "nothing is written there")
    }

    @Test
    fun aSubfolderIsFound() = runBlocking<Unit> {
        val parent = folder("parent")
        folder("parent/a")
        File(parent, "aa").writeText("a file")
        val first = game("parent/b")
        game("parent/c")
        game("parent/a/deeper")
        assertReady(first, checkChosen(parent, ::validate))

        val settings = MemorySettingsStore()
        setup(settings).choose { parent }
        assertEquals(first.path, settings.current.dataDir)

        File(parent, "GAME").writeText("")
        assertReady(parent, checkChosen(parent, ::validate))
    }

    @Test
    fun aChosenFolderWithoutTheGameShowsItsOwnProblems() {
        val parent = folder("parent")
        folder("parent/a")
        val found = checkChosen(parent, ::validate)
        assertEquals(SetupReason.Unusable(parent.path, listOf("GAME"), listOf("OLD")), setupReason(found))
    }

    @Test
    fun aFolderThatMayNotBeReadIsSaidSo() {
        val closed = game("closed")
        if (!closed.setReadable(false) || closed.canRead()) return // Windows, root
        try {
            assertEquals(SetupReason.Unreadable(closed.path), setupReason(checkChosen(closed)))
        } finally {
            closed.setReadable(true)
        }
    }

    /** A chosen folder may be a large one: the home folder, say. */
    @Test
    fun missingFilesAreNotLookedForOneByOne() {
        val parent = folder("parent")
        checkChosen(parent) { source ->
            assertNull(source.read("GAME"))
            File(parent, "GAME").writeText("")
            assertNull(source.read("GAME"), "the folder is listed once")
            LoadResult.Invalid(listOf("GAME"), emptyList(), "")
        }
        checkChosen(parent) { source ->
            assertNotNull(source.read(source.list().single()))
            LoadResult.Ready(emptyMap())
        }
    }

    @Test
    fun nothingAnywhereIsAFirstStart() = runBlocking<Unit> {
        assertNull(find())
        assertEquals(SetupReason.FirstStart, setupReason(null))
        val setup = setup(MemorySettingsStore())
        assertNull(setup.reason, "not searched yet")
        setup.find()
        assertEquals(SetupReason.FirstStart, setup.reason)
    }

    @Test
    fun aFolderFoundWithoutTheDialogIsNotStored() = runBlocking<Unit> {
        game("cwd/game-data")
        val settings = MemorySettingsStore()
        val setup = setup(settings)
        setup.find()
        assertNotNull(setup.data)
        assertNull(settings.current.dataDir)
    }

    @Test
    fun withTheOptionTheChoiceIsNotStored() = runBlocking<Unit> {
        val remembered = game("remembered")
        val settings = remembering(remembered)
        val setup = setup(settings, option = File(root, "bad").path)
        setup.find()
        assertNull(setup.data)
        val good = game("good")
        setup.choose { good }
        assertReady(good, setup.data)
        assertEquals(remembered.path, settings.current.dataDir)
    }

    @Test
    fun theFilesAreCheckedOffTheCallersThreadAndBusyIsShown() = runBlocking<Unit> {
        val good = game("good")
        val caller = Thread.currentThread()
        lateinit var setup: GameFolderSetup
        val busy = mutableListOf<Boolean>()
        setup = GameFolderSetup(null, MemorySettingsStore(), cwd) {
            assertNotEquals(caller, Thread.currentThread())
            busy += setup.busy
            validate(it)
        }
        setup.choose { assertFalse(setup.busy, "in the dialog"); good }
        assertEquals(listOf(true), busy)
        assertFalse(setup.busy)
    }

    @Test
    fun oneDialogAtATime() = runBlocking<Unit> {
        val setup = setup(MemorySettingsStore())
        val answer = CompletableDeferred<File?>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { setup.choose { answer.await() } }
        setup.choose { error("a second dialog") }
        answer.complete(null)
        first.join()
        var asked = false
        setup.choose { asked = true; null }
        assertTrue(asked)
    }
}
