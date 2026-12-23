package pl.pelotasplus.centurion.jvm

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The 11 goldens of the gladiator show, their rows in `golden/README.md`, and `Q-ARENA-01..10` in `docs/quirks.md`. */
class ArenaGoldenProvenanceTest {
    private class Golden(val name: String, val source: String, val colourType: Int)

    private val goldens = listOf(
        Golden("arena-title", "captures/slice17/screens/06-arena-title-raw.png", RGBA),
        Golden("arena-two-gladiators", "captures/slice19/amph/two-gladiators-raw.png", RGBA),
        Golden("arena-buy-cards", "captures/slice17/screens/13-arena-buy-cards-vga.png", RGB),
        Golden("arena-buy", "captures/slice17/screens/07-arena-buy-raw.png", RGBA),
        Golden("arena-training", "captures/slice18/screens/09-arena-training-raw.png", RGBA),
        Golden("arena-pick-cards", "captures/slice17/screens/14-arena-pick-cards-vga.png", RGB),
        Golden("arena-pick", "captures/slice17/screens/08-arena-pick-raw.png", RGBA),
        Golden("arena-versus", "captures/slice16/screens/15-versus-raw.png", RGBA),
        Golden("arena-bout", "captures/slice16/screens/16-bout-vga.png", RGB),
        Golden("arena-thumbs", "captures/slice16/screens/17-thumbs-raw.png", RGBA),
        Golden("arena-thumbs-crowd", "captures/slice17/screens/09-thumbs-raw.png", RGBA),
    )

    private val decisions = mapOf(
        "Q-ARENA-01" to "faithful",
        "Q-ARENA-02" to "faithful",
        "Q-ARENA-03" to "fixed",
        "Q-ARENA-04" to "fixed",
        "Q-ARENA-05" to "deterministic-default",
        "Q-ARENA-06" to "fixed",
        "Q-ARENA-07" to "deterministic-default",
        "Q-ARENA-08" to "deterministic-default",
        "Q-ARENA-09" to "faithful",
        "Q-ARENA-10" to "deterministic-default",
    )

    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden").canonicalFile

    private fun golden(g: Golden) = File(goldenDir, "${g.name}.png").also { assertTrue(it.isFile, "missing golden $it") }

    /** The text of the only [heading] in [text], up to the next heading of [level] `#`s or fewer. */
    private fun section(text: String, heading: Regex, level: Int): String {
        val found = heading.findAll(text).toList()
        assertEquals(1, found.size, "headings that match $heading")
        val start = found.single().range.first
        val end = Regex("(?m)^#{1,$level} ").find(text, found.single().range.last + 1)?.range?.first ?: text.length
        return text.substring(start, end)
    }

    @Test
    fun allElevenGoldensExistWithTheirFormat() {
        assertEquals(11, goldens.size)
        for (g in goldens) {
            val file = golden(g)
            // PNG: 8 bytes of signature, then IHDR: length, tag, width, height, bit depth, colour type.
            val head = file.readBytes().copyOf(26)
            assertContentEquals(PNG_SIGNATURE, head.copyOf(8), "${g.name}: signature")
            assertEquals("IHDR", head.decodeToString(12, 16), g.name)
            assertEquals(8 to g.colourType, head[24].toInt() to head[25].toInt(), "${g.name}: bit depth, colour type")
            val image = assertNotNull(ImageIO.read(file), "${g.name} does not decode")
            assertEquals(320 to 200, image.width to image.height, g.name)
            val seeThrough = image.getRGB(0, 0, 320, 200, null, 0, 320).count { it ushr 24 != 0xFF }
            assertEquals(0, seeThrough, "${g.name}: pixels with alpha below 255")
        }
    }

    @Test
    fun readmeNamesEachGoldenAndTheUncapturedScreens() {
        val part = section(File(goldenDir, "README.md").readText(), Regex("(?m)^## Gladiator show \\(Plan 4d\\)$"), 2)
        val rows = part.lines().filter { it.startsWith("| `") }.map { line -> line.split("|").map { it.trim() } }
        assertEquals(goldens.map { "`${it.name}`" }, rows.map { it[1] }, "table rows")
        goldens.zip(rows).forEach { (g, row) -> assertTrue("`${g.source}`" in row[2], "${g.name}: source ${g.source}") }
        for (id in 52..56) assertTrue(Regex("(?m)^- C-$id: ").containsMatchIn(part), "C-$id")
    }

    @Test
    fun goldensAreCopiesOfTheReFiles() {
        val re = TestData.reDirOrSkip() ?: return
        for (g in goldens) assertContentEquals(File(re, g.source).readBytes(), golden(g).readBytes(), "${g.name} and ${g.source}")
    }

    @Test
    fun registerHasTenArenaQuirksDecidedAndNonePending() {
        val text = File(goldenDir.parentFile, "docs/quirks.md").readText()
        val part = section(text, Regex("(?m)^## Gladiator show \\(Plan 4d\\)$"), 2)
        assertEquals(decisions.keys.toList(), Regex("(?m)^### (Q-ARENA-\\d+) ").findAll(part).map { it.groupValues[1] }.toList())
        for ((id, decision) in decisions) {
            val entry = section(text, Regex("(?m)^#{2,4} $id .*$"), 4).lines()
            for (field in FIELDS) assertTrue(entry.any { it.startsWith("- $field: ") && it.length > field.length + 4 }, "$id: $field")
            assertTrue("- Decision: $decision" in entry, "$id: $decision")
            assertTrue("- Owner discussion: 2026-12-22, Recommend value confirmed by the owner" in entry, "$id: owner")
            assertTrue("- Status: decided" in entry, "$id: status")
        }
        assertFalse("Q-ARENA" in section(text, Regex("(?m)^## Pending$"), 2), "arena quirks under Pending")
    }

    /** Every name on a `Tests:` line of the register is a test. Only `Q-ARENA-10`, which has no failure path, names none. */
    @Test
    fun registerNamesTestsThatExist() {
        val sources = testSources()
        val text = File(goldenDir.parentFile, "docs/quirks.md").readText()
        for (id in decisions.keys) {
            val line = section(text, Regex("(?m)^#{2,4} $id .*$"), 4).lines().single { it.startsWith("- Tests: ") }
            val names = Regex("`([^`]*)`").findAll(line).map { it.groupValues[1] }.toList()
            if (names.isNotEmpty()) assertEquals("- Tests: " + names.joinToString { "`$it`" }, line, "$id: only names in backticks")
            assertEquals(id == "Q-ARENA-10", names.isEmpty(), "$id names no test: $line")
            assertEquals(emptyList(), names.filterNot { isTest(it, sources) }, "$id: no such test")
        }
    }

    /** The check above can fail: on the method, the class, the form, and a function that is no test. */
    @Test
    fun aWrongTestNameIsFound() {
        val sources = testSources()
        val self = "ArenaGoldenProvenanceTest"
        assertTrue(isTest("$self.aWrongTestNameIsFound", sources))
        assertTrue(isTest("ArenaInputTest.aTapOnShortAttacks", sources), "a test of :sharedUI")
        for (wrong in listOf("$self.aWrongTestName", "$self.testSources", "ArenaShowTest.aWrongTestNameIsFound", "NoSuchTest.aWrongTestNameIsFound", self, "")) {
            assertFalse(isTest(wrong, sources), wrong)
        }
    }

    /** Test class -> its file's text, over all modules. The two that the register names must be there. */
    private fun testSources(): Map<String, String> {
        val root = goldenDir.parentFile
        val byModule = listOf("sharedLogic", "sharedUI").associateWith { module ->
            File(root, "$module/src").listFiles { dir -> dir.isDirectory && dir.name.endsWith("Test") }.orEmpty()
                .flatMap { dir -> dir.walkTopDown().filter { it.name.endsWith("Test.kt") } }
        }
        for ((module, files) in byModule) assertTrue(files.isNotEmpty(), "no test sources of $module under $root")
        return byModule.values.flatten().associate { it.name.removeSuffix(".kt") to it.readText() }
    }

    /** [name] is `Class.method`, and `Class.kt` has that method with `@Test` above or before it. */
    private fun isTest(name: String, sources: Map<String, String>): Boolean {
        val (type, method) = Regex("(\\w+)\\.(\\w+)").matchEntire(name)?.destructured ?: return false
        val source = sources[type] ?: return false
        return Regex("(?m)^\\s*@Test\\s+(@.*\\s+)*fun $method\\(").containsMatchIn(source)
    }

    private companion object {
        const val RGB = 2
        const val RGBA = 6
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val FIELDS = listOf("Subsystem", "Proof", "Observed", "Test vector", "Decision", "Rationale", "Owner discussion", "Tests", "Status")
    }
}
