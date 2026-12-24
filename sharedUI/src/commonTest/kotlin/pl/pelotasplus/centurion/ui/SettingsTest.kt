package pl.pelotasplus.centurion.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest {
    private val sample = """
        centurion-settings 1
        data-dir=/Users/me/Games/Centurion
        full-screen=on

    """.trimIndent()

    private fun known(vararg lines: String) = Settings.parse((listOf("centurion-settings 1") + lines).joinToString("\n"))

    @Test
    fun roundTrip() {
        val settings = Settings(dataDir = "/Users/me/Games/Centurion", fullScreen = true)
        assertEquals(sample, settings.format())
        assertEquals(ParsedSettings.Known(settings, emptyList()), Settings.parse(sample))
        assertEquals(ParsedSettings.Known(settings, emptyList()), Settings.parse(sample.replace("\n", "\r\n")), "from a Windows editor")
        for (s in listOf(Settings(), Settings(dataDir = """C:\it's=mine\Zażółć """, fullScreen = true))) {
            assertEquals(ParsedSettings.Known(s, emptyList()), Settings.parse(s.format()))
        }
    }

    @Test
    fun badValuesFallBackOneByOne() {
        val good = Settings(dataDir = "/d", fullScreen = true)
        fun parsed(dir: String = "/d", full: String = "on") =
            known("data-dir=$dir", "full-screen=$full")
        assertEquals(ParsedSettings.Known(good, emptyList()), parsed())
        for (bad in listOf("", "yes")) {
            assertEquals(ParsedSettings.Known(good.copy(fullScreen = false), emptyList()), parsed(full = bad), bad)
        }
        assertEquals(ParsedSettings.Known(good.copy(dataDir = null), emptyList()), parsed(dir = " "))
        assertEquals(ParsedSettings.Known(Settings(), emptyList()), known(), "no keys at all")
    }

    /** Earlier versions wrote a volume and the touch controls: the lines go with the next write. */
    @Test
    fun droppedSettingsAreForgotten() =
        assertEquals(ParsedSettings.Known(Settings(fullScreen = true), emptyList()), known("volume=70", "touch-controls=on", "full-screen=on"))

    @Test
    fun aFolderNameWithALineBreakIsNotStored() {
        for (dir in listOf("/a\nfull-screen=on", "/a\rb")) assertEquals(Settings().format(), Settings(dataDir = dir).format())
    }

    @Test
    fun unknownLinesAreKept() {
        val unknown = listOf("# mine", "language=la", "=x")
        val parsed = known("# mine", "full-screen=on", "language=la", "", "=x")
        assertEquals(ParsedSettings.Known(Settings(fullScreen = true), unknown), parsed)
        assertEquals(parsed, Settings.parse(Settings(fullScreen = true).format(unknown)))
    }

    @Test
    fun aNewerFileIsReadButNotWritten() {
        for (version in listOf("2", "10", "99999999999999999999")) {
            assertEquals(
                ParsedSettings.Newer(Settings(fullScreen = true)),
                Settings.parse("centurion-settings $version\nfull-screen=on\nshape=round\ndata-dir=\n"),
            )
        }
    }

    @Test
    fun garbageIsDamaged() {
        val binary = ByteArray(300) { it.toByte() }.decodeToString()
        for (text in listOf("", "\n$sample", binary, "full-screen=on", "centurion-music 1\nfull-screen=on", "centurion-settings", "centurion-settings 0", "centurion-settings x")) {
            assertEquals(ParsedSettings.Damaged, Settings.parse(text), text)
        }
    }

    /** Some Windows editors put it there. */
    @Test
    fun aByteOrderMarkIsNoDamage() =
        assertEquals(ParsedSettings.Known(Settings(fullScreen = true), emptyList()), Settings.parse("\uFEFFcenturion-settings 1\nfull-screen=on\n"))
}
