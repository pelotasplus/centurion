package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.naval.EntryCheck
import pl.pelotasplus.centurion.naval.FlagshipChoice
import pl.pelotasplus.centurion.naval.NAVAL_FLAGSHIP_ITEMS
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.naval.checkZeroShipEntry
import pl.pelotasplus.centurion.naval.clampHullsAndTickHud
import pl.pelotasplus.centurion.naval.initDuelCounters
import pl.pelotasplus.centurion.naval.initEnemyAndHulls
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.naval.navalShipRect
import pl.pelotasplus.centurion.naval.prepareFlagshipMenu
import pl.pelotasplus.centurion.naval.resetRound
import pl.pelotasplus.centurion.naval.updateShipCounts
import pl.pelotasplus.centurion.naval.updateShipRect
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NavalSetupParityTest {
    /**
     * All 34 setup-clean captures in the RE repo:
     * - 29 from `tools/proofs.py` (`slice6/duel1..3`, `slice14/duel4..6`, and 23 targeted/campaign duels)
     * - 4 clean `slice42..44` captures (`slice42/duel-stale`, `slice43/nowhere`, `slice43/retreat`, `slice44/disband`)
     * - 1 `slice42/duel-army0` capture
     * (`slice42/duel-army10/t037-duel1` missed pass 0 at capture time and is intentionally excluded.)
     */
    private val setupDirs = listOf(
        "slice6/duel1",
        "slice6/duel2",
        "slice6/duel3",
        "slice14/duel4",
        "slice14/duel5",
        "slice14/duel6",
        "slice21/both-sunk",
        "slice21/cross/t037-duel1",
        "slice21/cross2/t037-duel1",
        "slice21/flight",
        "slice21/tides-no",
        "slice22/cross-lost/t037-duel1",
        "slice22/cross-won/t037-duel1",
        "slice30/onto/m-duel1",
        "slice30/onto2/m-duel1",
        "slice30/onto2/m-duel2",
        "slice30/two/t037-duel1",
        "slice30/two/t037-duel2",
        "slice31/won/m-duel1",
        "slice31/won/m-duel2",
        "slice31/won/m-duel3",
        "slice31/won/m-duel4",
        "slice32/sunk/m-duel1",
        "slice35/drive",
        "slice35/oar0",
        "slice37/ghost/t037-duel1",
        "slice37/ghost/t037-duel2",
        "slice42/duel-army0/t037-duel1",
        "slice42/duel-stale/t037-duel1",
        "slice43/nowhere/t037-duel1",
        "slice43/retreat/t037-duel1",
        "slice44/disband/t037-duel1",
        "slice70/tides-natural",
        "slice73/flight-natural",
    )

    /**
     * Exact ignored bytes (matching `ov5:BF50..C0E0` heap pointers and `tools/naval.py:1135` `IGNORE`,
     * strictly tighter because `C3AA..C3AB` `NAVAL_GRAPPLE_REQ` and `C3BA..C3BB` `NAVAL_ARROW` ARE compared):
     * - `C3A2..C3A9`: DOS heap sprite-sheet pointers for enemy hull (`C3A2`), Rome hull (`C3A4`), `OARS1` (`C3A6`), `OARS2` (`C3A8`)
     * - `C3AC..C3AF`: DOS heap sprite-sheet pointers for `SMOK` (`C3AC`) and `BOMBS` (`C3AE`)
     * - `C3B0..C3B9`: DOS heap pointers to the 5 unpacked `COLLIDE.LZW` sub-tables (`ov5:C0A8..C0C0`)
     * - `C3BC..C3BD`: DOS heap sprite-sheet pointer for `FLAG` (`ov5:C0D7`)
     * - `C0CC..C0E1`: DOS sprite-sheet loader state (`017f:163B`, `C0CC..C0CF`) and DOS graphics port / back-buffer segment / clip rect (`C0D0..C0E1`)
     */
    private val ignoredDuelBytes: Set<Int> = buildSet {
        addAll(0xC3A2..0xC3A9)
        addAll(0xC3AC..0xC3AF)
        addAll(0xC3B0..0xC3B9)
        addAll(0xC3BC..0xC3BD)
    }

    private val ignoredCareerBytes: Set<Int> = (0xC0CC..0xC0E1).toSet()

    private fun parseArg(json: String, key: String): Int {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json)
            ?: error("Missing $key in $json")
        return m.groupValues[1].toInt()
    }

    private fun diffRange(
        label: String,
        model: DsImage,
        game: DsImage,
        range: IntRange,
        ignore: Set<Int> = emptySet(),
        diffs: MutableList<String>,
    ) {
        for (addr in range) {
            if (addr in ignore) continue
            val a = model.u8(addr)
            val b = game.u8(addr)
            if (a != b) {
                diffs += "$label DS:${addr.toString(16).uppercase().padStart(4, '0')}: " +
                    "model=${a.toString(16).padStart(2, '0')} game=${b.toString(16).padStart(2, '0')}"
            }
        }
    }

    @Test
    fun setupMatchesAll34Captures() {
        val reDir = TestData.reDirOrSkip() ?: return
        assertEquals(34, setupDirs.size)

        var compared = 0
        for (rel in setupDirs) {
            val dir = File(reDir, "captures/$rel")
            assertTrue(dir.isDirectory, "Missing capture directory: $dir")

            val entryFile = File(dir, "entry.bin")
            assertTrue(entryFile.isFile, "Missing entry.bin in $dir")
            val unpokedFile = File(dir, "pass0-unpoked.bin")
            val pass0File = if (unpokedFile.isFile) unpokedFile else File(dir, "pass0.bin")
            assertTrue(pass0File.isFile, "Missing pass0.bin in $dir")
            val argsFile = File(dir, "args.json")
            assertTrue(argsFile.isFile, "Missing args.json in $dir")

            val entry = DsImage(entryFile.readBytes())
            val pass0 = DsImage(pass0File.readBytes())
            val argsJson = argsFile.readText()
            val player = parseArg(argsJson, "player_fleet")
            val ai = parseArg(argsJson, "ai_fleet")
            val playerKind = pass0.navalKind(1)

            assertEquals(EntryCheck.Proceed, checkZeroShipEntry(entry, player, ai), "$rel: unexpected empty fleet")

            // ov5:C274..C2E5 flagship menu preparation (validates Auto vs Menu choice against pass0)
            when (val choice = prepareFlagshipMenu(entry, player)) {
                is FlagshipChoice.Auto -> assertEquals(playerKind, choice.kind, "$rel: auto-selected flagship kind mismatch")
                is FlagshipChoice.Menu -> assertTrue(
                    playerKind in choice.kinds,
                    "$rel: pass0 flagship kind $playerKind not in menu choices ${choice.kinds}",
                )
            }

            // ov5:BDA0..BDF6, ov5:BE0F..BEAD, ov5:B152..B230, and ov5:BEAE DS writes (C71B + DC8E).
            // Listing check: ov5:BEAE does NOT call ov5:CF7F (shipRect); CF7F is only called at B2BC/B2C2 in the pass loop.
            initEnemyAndHulls(entry, ai, playerKind)
            resetRound(entry)
            initDuelCounters(entry, player, ai)
            clampHullsAndTickHud(entry)
            updateShipCounts(entry, player, ai)

            val diffs = mutableListOf<String>()
            diffRange("duel", entry, pass0, 0xC36E..0xC40F, ignoredDuelBytes, diffs)
            diffRange("flagshipMenu", entry, pass0, NAVAL_FLAGSHIP_ITEMS..0x9761, emptySet(), diffs)
            diffRange("fleets", entry, pass0, GameState.FLEETS..(GameState.FLEETS + 7 * 12 - 1), emptySet(), diffs)
            diffRange("career", entry, pass0, 0xC080..0xC111, ignoredCareerBytes, diffs)
            diffRange("rng", entry, pass0, 0x00C8..0x00CB, emptySet(), diffs)

            assertEquals(emptyList(), diffs, "$rel had ${diffs.size} diffs (first 12: ${diffs.take(12)})")
            compared++
        }

        assertEquals(34, compared)
    }

    @Test
    fun shipRectMatchesRealHullBoundsOnPass1() {
        val dataDir = TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val naval = NavalAssets.load(GameAssets.strategic(ready))

        val pass0File = File(reDir, "captures/slice6/duel1/pass0.bin")
        assertTrue(pass0File.isFile, "Missing pass0.bin: $pass0File")
        val ds = DsImage(pass0File.readBytes())

        // At pass0, ov5:BEAE has not called ov5:CF7F yet (all zeros).
        assertEquals(listOf(0, 0, 0, 0), ds.navalShipRect(0))
        assertEquals(listOf(0, 0, 0, 0), ds.navalShipRect(1))

        // Running ov5:CF7F with NavalAssets.hullBounds matches slice6/duel1 pass 1 (t=10462) exactly.
        updateShipRect(ds, side = 1, hullBounds = naval.hullBounds)
        updateShipRect(ds, side = 0, hullBounds = naval.hullBounds)
        assertEquals(listOf(22, 32, 65, 49), ds.navalShipRect(0))
        assertEquals(listOf(256, 152, 299, 170), ds.navalShipRect(1))
    }
}
