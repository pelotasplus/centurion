package pl.pelotasplus.centurion.jvm

import java.io.DataInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Verifies Plan 4c Task 1 provenance invariants:
 * - all 16 raw 320x200 golden PNGs exist in `golden/`, match their expected PNG IHDR format
 *   (3 RGBA ct=6 with alpha=255 everywhere + 13 RGB ct=2), and are listed in `golden/README.md`;
 * - when `CENTURION_RE_DIR` is set, every golden PNG is byte-identical to its RE repo capture;
 * - `docs/quirks.md` records `Q-RACE-01..06` and `Q-GALLERY-01/03/04` as `decided` under the
 *   Plan 4c section, with none left under `## Pending` (while the Audio stubs stay pending).
 */
class RaceGoldenProvenanceTest {

    private data class GoldenSpec(
        val goldenName: String,
        val reRelativePath: String,
        val expectedColorType: Int, // 6 = RGBA, 2 = RGB
    )

    private val specs = listOf(
        GoldenSpec("race-anyway.png", "captures/slice16/screens/13-race-anyway-raw.png", 6),
        GoldenSpec("race-frame.png", "captures/slice16/screens/14-race-vga.png", 2),
        GoldenSpec("race-cards.png", "captures/slice17/screens/03-race-cards-raw.png", 6),
        GoldenSpec("race-card-player.png", "captures/slice17/screens/04-race-card-player-raw.png", 6),
        GoldenSpec("race-gallery.png", "captures/slice17/screens/05-gallery-vga.png", 2),
        GoldenSpec("race-wreck.png", "captures/slice17/screens/10-race-wreck-vga.png", 2),
        GoldenSpec("race-medics.png", "captures/slice17/screens/11-medics-vga.png", 2),
        GoldenSpec("race-medics-22.png", "captures/slice17/screens/12-medics-22-vga.png", 2),
        GoldenSpec("race-finish.png", "captures/slice17/screens/15-race-finish-vga.png", 2),
        GoldenSpec("race-parade-1.png", "captures/slice17/screens/16-parade1-vga.png", 2),
        GoldenSpec("race-parade-2.png", "captures/slice17/screens/17-parade2-vga.png", 2),
        GoldenSpec("race-gallery-gallop.png", "captures/slice18/screens/04-gallery-gallop-vga.png", 2),
        GoldenSpec("race-medics-runin.png", "captures/slice18/screens/05-medics-runin-vga.png", 2),
        GoldenSpec("race-medics-leave.png", "captures/slice18/screens/06-medics-leave-vga.png", 2),
        GoldenSpec("victory-parade-1.png", "captures/slice18/screens/07-victory-parade1-vga.png", 2),
        GoldenSpec("victory-parade-2.png", "captures/slice18/screens/08-victory-parade2-vga.png", 2),
    )

    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden").canonicalFile
    private val repoRoot = goldenDir.parentFile

    private data class PngHeader(val width: Int, val height: Int, val bitDepth: Int, val colorType: Int)

    private fun readPngHeader(file: File): PngHeader {
        val bytes = file.readBytes()
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue(bytes.size >= 33, "${file.name}: too short for PNG")
        for (i in sig.indices) {
            assertEquals(sig[i], bytes[i], "${file.name}: invalid PNG signature at byte $i")
        }
        DataInputStream(bytes.inputStream(8, 25)).use { dis ->
            val ihdrLen = dis.readInt()
            assertEquals(13, ihdrLen, "${file.name}: IHDR length")
            val tag = ByteArray(4).also { dis.readFully(it) }.decodeToString()
            assertEquals("IHDR", tag, "${file.name}: first chunk must be IHDR")
            val w = dis.readInt()
            val h = dis.readInt()
            val bitDepth = dis.readUnsignedByte()
            val colorType = dis.readUnsignedByte()
            return PngHeader(w, h, bitDepth, colorType)
        }
    }

    @Test
    fun allSixteenRaceGoldensExistWithExpectedPngFormat() {
        assertEquals(16, specs.size)
        assertEquals(3, specs.count { it.expectedColorType == 6 })
        assertEquals(13, specs.count { it.expectedColorType == 2 })

        for (spec in specs) {
            val file = File(goldenDir, spec.goldenName)
            assertTrue(file.isFile, "Missing golden file: ${file.path}")
            val hdr = readPngHeader(file)
            assertEquals(320, hdr.width, "${spec.goldenName}: width")
            assertEquals(200, hdr.height, "${spec.goldenName}: height")
            assertEquals(8, hdr.bitDepth, "${spec.goldenName}: bit depth")
            assertEquals(spec.expectedColorType, hdr.colorType, "${spec.goldenName}: PNG color type")

            val img = assertNotNull(ImageIO.read(file), "${spec.goldenName}: ImageIO failed to decode")
            assertEquals(320, img.width, "${spec.goldenName}: decoded width")
            assertEquals(200, img.height, "${spec.goldenName}: decoded height")
            assertTrue(img.colorModel.colorSpace.isCS_sRGB, "${spec.goldenName}: must be sRGB")
            assertTrue(img.colorModel.componentSize.all { it == 8 }, "${spec.goldenName}: must be 8-bit per channel")

            if (spec.expectedColorType == 6) {
                val argb = img.getRGB(0, 0, 320, 200, null, 0, 320)
                val nonOpaque = argb.indexOfFirst { (it ushr 24) != 0xFF }
                assertEquals(-1, nonOpaque, "${spec.goldenName}: expected alpha=255 everywhere, first diff at px $nonOpaque")
            }
        }
    }

    private fun extractH2Section(text: String, heading: String, fileLabel: String): String {
        val headingRegex = Regex("(?m)^${Regex.escape(heading)}$")
        val matches = headingRegex.findAll(text).toList()
        assertEquals(1, matches.size, "$fileLabel must contain exactly one '$heading' section (found ${matches.size})")
        val start = matches.single().range.first
        val afterHeading = matches.single().range.last + 1
        val nextH2 = text.indexOf("\n## ", afterHeading)
        return if (nextH2 >= 0) text.substring(start, nextH2) else text.substring(start)
    }

    @Test
    fun goldenReadmeDocumentsAllSixteenAndUncapturedScreens() {
        val readme = File(goldenDir, "README.md")
        assertTrue(readme.isFile, "Missing golden/README.md")
        val plan4cSection = extractH2Section(
            readme.readText(),
            "## Chariot race & victory parade (Plan 4c)",
            "golden/README.md",
        )

        val dataRows = plan4cSection.lines()
            .map { it.trim() }
            .filter { it.startsWith("|") && it.endsWith("|") }
            .map { line -> line.split("|").drop(1).dropLast(1).map { it.trim() } }
            .filter { cells ->
                cells.isNotEmpty() &&
                    cells[0] != "golden" &&
                    !cells.all { cell -> cell.isNotEmpty() && cell.all { ch -> ch == '-' || ch == ':' } }
            }
        assertEquals(
            specs.size,
            dataRows.size,
            "golden/README.md Plan 4c table should have exactly ${specs.size} provenance rows (found ${dataRows.size})",
        )

        for (spec in specs) {
            val stem = spec.goldenName.removeSuffix(".png")
            val matchingRows = dataRows.filter { cells ->
                cells.size >= 2 &&
                    (cells[0] == "`$stem`" || cells[0] == "`${spec.goldenName}`") &&
                    cells[1].contains(spec.reRelativePath)
            }
            assertEquals(
                1,
                matchingRows.size,
                "golden/README.md Plan 4c table must bind ${spec.goldenName} and ${spec.reRelativePath} in the same row (found ${matchingRows.size})",
            )
        }

        for (captureId in listOf("C-46", "C-47", "C-48", "C-49", "C-50", "C-51")) {
            assertTrue(plan4cSection.contains(captureId), "golden/README.md Plan 4c section missing uncaptured note for $captureId")
        }

        val exclStart = plan4cSection.indexOf("Excluded non-raw captures")
        assertTrue(exclStart >= 0, "golden/README.md Plan 4c section missing 'Excluded non-raw captures' block")
        val exclEnd = plan4cSection.indexOf("\n\n", exclStart)
        val exclBlock = if (exclEnd >= 0) plan4cSection.substring(exclStart, exclEnd) else plan4cSection.substring(exclStart)
        assertTrue(
            exclBlock.contains("captures/slice69/screens/01-key-phase1.png"),
            "golden/README.md Plan 4c exclusion block missing 01-key-phase1.png",
        )
        assertTrue(
            exclBlock.contains("captures/slice69/screens/02-mouse-phase1.png"),
            "golden/README.md Plan 4c exclusion block missing 02-mouse-phase1.png",
        )
        assertTrue(
            exclBlock.contains("320×240") || exclBlock.contains("320x240"),
            "golden/README.md Plan 4c exclusion block missing 320x240 exclusion reason",
        )
    }

    @Test
    fun allSixteenRaceGoldensAreByteIdenticalToReRepoSources() {
        val reDir = TestData.reDirOrSkip() ?: return
        for (spec in specs) {
            val goldenFile = File(goldenDir, spec.goldenName)
            val reFile = File(reDir, spec.reRelativePath)
            assertTrue(goldenFile.isFile, "Missing golden file: ${goldenFile.path}")
            assertTrue(reFile.isFile, "Missing RE source file: ${reFile.path}")
            assertTrue(
                goldenFile.readBytes().contentEquals(reFile.readBytes()),
                "${spec.goldenName} is not byte-identical to ${spec.reRelativePath}",
            )
        }
    }

    @Test
    fun quirksRegisterHasAllPlan4cQuirksDecidedAndRemovedFromPending() {
        val quirksFile = File(repoRoot, "docs/quirks.md")
        assertTrue(quirksFile.isFile, "Missing docs/quirks.md")
        val text = quirksFile.readText()

        val pendingIdx = text.indexOf("\n## Pending\n")
        assertTrue(pendingIdx > 0, "docs/quirks.md missing ## Pending section")
        val decidedPart = text.substring(0, pendingIdx)
        val pendingPart = text.substring(pendingIdx)

        val plan4cHeading = "## Chariot race & victory parade (Plan 4c)"
        val plan4cPart = extractH2Section(decidedPart, plan4cHeading, "docs/quirks.md")

        val decidedIds = listOf(
            "Q-RACE-01",
            "Q-RACE-02",
            "Q-RACE-03",
            "Q-RACE-04",
            "Q-RACE-05",
            "Q-RACE-06",
            "Q-GALLERY-01",
            "Q-GALLERY-03",
            "Q-GALLERY-04",
        )
        for (id in decidedIds) {
            assertFalse(
                pendingPart.contains("#### $id") || pendingPart.contains("### $id"),
                "$id must not remain under ## Pending",
            )
            val headingRegex = Regex("(?m)^### ${Regex.escape(id)}(?:\\s|$)")
            val decidedMatches = headingRegex.findAll(decidedPart).toList()
            assertEquals(
                1,
                decidedMatches.size,
                "$id must appear exactly once as a ### heading in decided sections (found ${decidedMatches.size})",
            )
            val plan4cMatches = headingRegex.findAll(plan4cPart).toList()
            assertEquals(
                1,
                plan4cMatches.size,
                "$id must appear exactly once under '$plan4cHeading' (found ${plan4cMatches.size})",
            )
            val entryStart = plan4cMatches.single().range.first
            val nextEntry = plan4cPart.indexOf("\n### ", plan4cMatches.single().range.last + 1)
            val entryBody = if (nextEntry >= 0) plan4cPart.substring(entryStart, nextEntry) else plan4cPart.substring(entryStart)
            assertTrue(entryBody.contains("- Status: decided"), "$id must have '- Status: decided'")
            assertTrue(
                entryBody.contains("- Owner discussion: 2026-12-22, Recommend value adopted"),
                "$id must record Owner discussion: 2026-12-22, Recommend value adopted",
            )
        }

        val audioPart = extractH2Section(decidedPart, "## Audio (Plan 5)", "docs/quirks.md")
        for (n in 1..7) {
            val audioId = "Q-AUDIO-0$n"
            assertFalse(pendingPart.contains(audioId), "$audioId must not remain under ## Pending")
            assertEquals(1, Regex("(?m)^### $audioId(?:\\s|$)").findAll(audioPart).count(), "$audioId must be one ### heading under Audio")
        }
    }
}
