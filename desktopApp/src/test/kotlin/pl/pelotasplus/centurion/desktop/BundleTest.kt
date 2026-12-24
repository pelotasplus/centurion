package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.data.GameDataManifest
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BundleTest {
    private fun property(name: String): String = System.getProperty(name).orEmpty().also { assertTrue(it.isNotEmpty(), name) }

    /** What the `licences` task puts into the app. */
    private val texts get() = File(property("centurion.licences"))
    private fun text(name: String) = File(texts, name).readText()

    /** Jar name to licence. */
    private fun listed(): Map<String, String> =
        Regex("""^(\S+\.jar): (.+)$""", RegexOption.MULTILINE).findAll(text("libraries.txt")).associate { it.groupValues[1] to it.groupValues[2] }

    /** Sees only the jars of the computer it runs on. */
    @Test
    fun everyLibraryHasALicence() {
        val jars = property("centurion.libraries").split(",")
        assertTrue(jars.any { it.startsWith("skiko-awt-runtime-") } && jars.any { it.startsWith("kotlin-stdlib-") }, "$jars")
        val listed = listed()
        assertEquals(emptyList(), jars.filter { it !in listed }, "not in licenses/libraries.txt")
        val ofOtherSystems = listed.keys.filter { it.startsWith("skiko-awt-runtime-") }
        assertEquals(emptySet(), listed.keys - jars - ofOtherSystems, "no longer in the app")
        assertEquals(setOf("Apache-2.0"), listed.values.toSet(), "a licence without its text")
    }

    @Test
    fun theOtherSystemsAreListedToo() {
        val listed = listed()
        val version = property("centurion.libraries").split(",").first { it.startsWith("skiko-awt-") && "runtime" !in it }
            .removePrefix("skiko-awt-").removeSuffix(".jar")
        for (system in listOf("macos-arm64", "macos-x64", "windows-x64", "windows-arm64", "linux-x64", "linux-arm64")) {
            assertTrue("skiko-awt-runtime-$system-$version.jar" in listed, system)
        }
    }

    @Test
    fun theLicenceTextsAreThere() {
        val expected = mapOf(
            "LICENSE" to listOf("MIT License", "Aleksander Piotrowski"),
            "THIRD_PARTY_NOTICES.md" to listOf("ymfm", "Aaron Giles"),
            "libraries.txt" to listOf("Copyright 2010-2024 JetBrains", "Boost Software License", "JSR-310"),
            "Apache-2.0.txt" to listOf("Version 2.0, January 2004", "END OF TERMS AND CONDITIONS"),
            "Skia.txt" to listOf(
                "Google Inc.", "libpng", "Independent JPEG", "WebM", "Jean-loup Gailly", "Expat maintainers", "HarfBuzz", "Unicode, Inc.",
                "DNG technology under license by Adobe", "FreeType", "Advanced Micro Devices", "The Chromium Authors", "Wuffs", "piex", "SPIRV-Cross", "SpiderSymbol", "SIL OPEN FONT LICENSE Version 1.1",
            ),
        )
        assertEquals(expected.keys.sorted(), texts.list()?.sorted())
        for ((name, words) in expected) for (word in words) assertTrue(word in text(name), "$name: $word")
    }

    @Test
    fun noGameDataInTheResources() {
        val game = (GameDataManifest.required.map { it.name } + GameDataManifest.optionalSaves).toSet()
        fun isGame(path: String) = path.substringAfterLast('/').uppercase().let { it in game || it.endsWith(".WAV") }
        assertTrue(isGame("a/ovl0.ovl") && isGame("song.wav"))
        val classpath = System.getProperty("java.class.path").split(File.pathSeparator).map(::File)
        val names = (classpath + texts).flatMap { file ->
            when {
                file.isDirectory -> file.walk().filter { it.isFile }.map { it.invariantSeparatorsPath }.toList()
                file.isFile -> ZipFile(file).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
                else -> emptyList()
            }
        }
        assertTrue(names.any { it.endsWith("MainKt.class") } && names.any { it.endsWith("GameDataManifest.class") })
        assertEquals(emptyList(), names.filter(::isGame))
    }
}
