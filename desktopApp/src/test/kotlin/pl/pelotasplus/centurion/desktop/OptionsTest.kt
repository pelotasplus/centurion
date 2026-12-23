package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.ui.FileSettingsStore
import pl.pelotasplus.centurion.ui.Settings
import pl.pelotasplus.centurion.ui.ShellState
import pl.pelotasplus.centurion.ui.desktopSettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OptionsTest {
    private fun parse(vararg args: String, millis: () -> Long = { 0 }) = parseOptions(arrayOf(*args), millis)

    @Test
    fun parsesBothFormsOfEachPath() {
        for ((name, value) in listOf<Pair<String, (Options) -> String?>>(
            "--data-dir" to { it.dataDir },
            "--saves-dir" to { it.savesDir?.path },
            "--music-dir" to { it.musicDir?.path },
            "--settings-file" to { it.settingsFile?.path },
        )) {
            assertNull(value(parse()), name)
            assertNull(value(parse("--other-dir", "/o")), name)
            assertEquals("/x", value(parse(name, "/x")), name)
            assertEquals("/y=z", value(parse("$name=/y=z")), name)
            for (args in listOf(arrayOf(name), arrayOf(name, " "), arrayOf("$name="), arrayOf("$name=  ")))
                assertFailsWith<BadOption>(args.joinToString()) { parse(*args) }
        }
    }

    @Test
    fun parsesSeedAndNoMouse() {
        assertEquals(BootOptions(biosTicks = 4), parse("--seed", "4") { error("clock read") }.boot())
        assertEquals(BootOptions(biosTicks = 3, noMouse = true), parse("--no-mouse", "--seed=3").boot())
    }

    @Test
    fun seedBoundaries() {
        assertEquals(BootOptions(biosTicks = 0), parse("--seed=0").boot())
        assertEquals(BootOptions(biosTicks = 0x1800AF), parse("--seed", "${0x1800AF}").boot())
    }

    @Test
    fun seedDefaultsToTheLocalTimeOfEachStart() {
        var millis = 43_200_000L
        val options = parse("--data-dir", "/x") { millis }
        // 12:00 -> 0xC0058 BIOS ticks.
        assertEquals(BootOptions(biosTicks = 0xC0058), options.boot())
        millis = 0
        assertEquals(BootOptions(biosTicks = 0), options.boot(), "a restart")
    }

    @Test
    fun rejectsBadSeed() {
        for (args in listOf(arrayOf("--seed"), arrayOf("--seed", "x"), arrayOf("--seed=-1"), arrayOf("--seed", "1573040"), arrayOf("--seed=")))
            assertFailsWith<BadOption>(args.joinToString()) { parse(*args) }
    }

    @Test
    fun aBadOptionIsOneLine() {
        for ((args, name) in listOf(
            arrayOf("--seed", "abc") to "--seed",
            arrayOf("--seed", "a\nb") to "--seed",
            arrayOf("--data-dir") to "--data-dir",
            arrayOf("--settings-file=") to "--settings-file",
        )) {
            val message = assertFailsWith<BadOption> { parse(*args) }.message.orEmpty()
            assertTrue(message.startsWith(name), message)
            assertEquals(1, message.lines().size, message)
        }
    }

    @Test
    fun theSettingsFollowTheSaves() {
        assertEquals(File("/a/s.txt"), parse("--settings-file", "/a/s.txt", "--saves-dir", "/b/saves").settingsInUse())
        assertEquals(File("/b/settings.txt"), parse("--saves-dir", "/b/saves").settingsInUse())
        assertEquals(desktopSettingsFile(), parse("--data-dir", "/d", "--music-dir", "/m").settingsInUse())
    }

    @Test
    fun optionsAreNotStored() {
        val root = Files.createTempDirectory("centurion-options-test").toFile()
        try {
            val options = parse("--data-dir", "/X", "--saves-dir", "$root/saves", "--music-dir", "$root/music", "--seed", "4")
            val file = options.settingsInUse()
            val state = ShellState(LocalDataDirectory(root), options.dataDir!!, LoadResult.Ready(emptyMap()), FileSettingsStore(file))
            state.changeMusicVolume(40)
            assertEquals(File(root, "settings.txt"), file)
            assertEquals(Settings(volume = 40).format(), file.readText())
            assertFalse("data-dir" in file.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missingMusicIsExplainedInOneLine() {
        assertNull(musicNotice(MusicStatus.Ready))
        for (status in listOf(MusicStatus.Missing, MusicStatus.Unusable)) {
            assertEquals("No music yet: open Settings (F2).", musicNotice(status))
        }
    }

    /** The renderer belongs to the button alone: playback must not need it. */
    @Test
    fun onlyTheDesktopAppUsesAudioPrep() {
        fun users(module: String, sources: String, word: String, ignoreCase: Boolean): List<String> {
            val files = File("../$module/$sources").walk().filter { it.extension == "kt" }.toList()
            assertTrue(files.isNotEmpty(), module)
            return (files + File("../$module/build.gradle.kts")).filter { it.readText().contains(word, ignoreCase) }.map { it.name }
        }
        for (module in listOf("sharedLogic", "sharedUI")) assertEquals(emptyList(), users(module, "src", "audioprep", ignoreCase = true), module)
        assertEquals(listOf("AudioPrepMusicMaker.kt"), users("desktopApp", "src/main", "audioprep", ignoreCase = false))
    }
}
