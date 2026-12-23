package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.machine.BootOptions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DataDirArgTest {
    @Test
    fun parsesBothFormsAndDefault() {
        assertEquals("./game-data", dataDirArg(arrayOf()))
        assertEquals("/x", dataDirArg(arrayOf("--data-dir", "/x")))
        assertEquals("/y", dataDirArg(arrayOf("--data-dir=/y")))
    }

    @Test
    fun rejectsMissingOrBlankPath() {
        for (args in listOf(arrayOf("--data-dir"), arrayOf("--data-dir", " "), arrayOf("--data-dir="), arrayOf("--data-dir=  ")))
            assertFailsWith<IllegalArgumentException>(args.joinToString()) { dataDirArg(args) }
    }

    @Test
    fun parsesSeedAndNoMouse() {
        assertEquals(BootOptions(biosTicks = 4), bootOptionsArg(arrayOf("--seed", "4")) { error("clock read") })
        assertEquals(BootOptions(biosTicks = 3, noMouse = true), bootOptionsArg(arrayOf("--no-mouse", "--seed=3")) { 0 })
    }

    @Test
    fun seedBoundaries() {
        assertEquals(BootOptions(biosTicks = 0), bootOptionsArg(arrayOf("--seed=0")) { 0 })
        assertEquals(BootOptions(biosTicks = 0x1800AF), bootOptionsArg(arrayOf("--seed", "${0x1800AF}")) { 0 })
    }

    @Test
    fun seedDefaultsToLocalTime() {
        // 12:00 -> 0xC0058 BIOS ticks.
        assertEquals(BootOptions(biosTicks = 0xC0058), bootOptionsArg(arrayOf("--data-dir", "/x")) { 43_200_000 })
    }

    @Test
    fun rejectsBadSeed() {
        for (args in listOf(arrayOf("--seed"), arrayOf("--seed", "x"), arrayOf("--seed=-1"), arrayOf("--seed", "1573040"), arrayOf("--seed=")))
            assertFailsWith<IllegalArgumentException>(args.joinToString()) { bootOptionsArg(args) { 0 } }
    }

    @Test
    fun parsesSavesDirArg() {
        assertNull(savesDirArg(arrayOf()))
        assertNull(savesDirArg(arrayOf("--data-dir", "/x")))
        assertEquals("/s", savesDirArg(arrayOf("--saves-dir", "/s")))
        assertEquals("/t", savesDirArg(arrayOf("--saves-dir=/t")))
        for (args in listOf(arrayOf("--saves-dir"), arrayOf("--saves-dir", " "), arrayOf("--saves-dir="), arrayOf("--saves-dir=  ")))
            assertFailsWith<IllegalArgumentException>(args.joinToString()) { savesDirArg(args) }
    }

    @Test
    fun musicDirArgument() {
        assertNull(musicDirArg(arrayOf()))
        assertNull(musicDirArg(arrayOf("--saves-dir", "/x")))
        assertEquals("/m", musicDirArg(arrayOf("--music-dir", "/m")))
        assertEquals("/n", musicDirArg(arrayOf("--music-dir=/n")))
        for (args in listOf(arrayOf("--music-dir"), arrayOf("--music-dir", " "), arrayOf("--music-dir="), arrayOf("--music-dir=  ")))
            assertFailsWith<IllegalArgumentException>(args.joinToString()) { musicDirArg(args) }
    }

    @Test
    fun missingMusicIsExplainedInOneLine() {
        assertNull(musicHint(MusicStatus.Ready, File("/m"), "/data"))
        val command = """./gradlew :audioPrep:run --args="--data-dir '/data' --out '/m m'""""
        assertEquals(command, musicCommand(File("/m m"), "/data"), "the one that Settings shows")
        assertEquals("No music in /m m. To make it: $command", musicHint(MusicStatus.Missing, File("/m m"), "/data"))
        assertEquals("The music in /m m cannot be used. To make it again: $command", musicHint(MusicStatus.Unusable, File("/m m"), "/data"))
    }
}
