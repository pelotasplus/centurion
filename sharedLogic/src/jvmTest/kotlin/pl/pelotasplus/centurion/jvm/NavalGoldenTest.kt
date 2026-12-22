package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.naval.BoardingState
import pl.pelotasplus.centurion.naval.BoardingStepResult
import pl.pelotasplus.centurion.naval.NAVAL_BURNING
import pl.pelotasplus.centurion.naval.NAVAL_BURN_FRAME
import pl.pelotasplus.centurion.naval.NAVAL_FLAGSHIP_MENU
import pl.pelotasplus.centurion.naval.NAVAL_GRAPPLE_REQ
import pl.pelotasplus.centurion.naval.NAVAL_HUDMSG
import pl.pelotasplus.centurion.naval.NAVAL_SINK_FRAMES
import pl.pelotasplus.centurion.naval.NAVAL_TIDES_PROMPT
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.naval.NavalRect
import pl.pelotasplus.centurion.naval.NavalRenderer
import pl.pelotasplus.centurion.naval.NavalSim
import pl.pelotasplus.centurion.naval.SHARK_FRAME
import pl.pelotasplus.centurion.naval.SHARK_X
import pl.pelotasplus.centurion.naval.SinkingState
import pl.pelotasplus.centurion.naval.WreckTurnState
import pl.pelotasplus.centurion.naval.WreckTurnStepResult
import pl.pelotasplus.centurion.naval.navalCrew
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.naval.prepareFlagshipMenu
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.strategic.yesNo
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Pixel-exact verification of all 10 verified raw Overlay 5 sea captures (`slice16`, `slice17`, `slice18`,
 * provenance in `golden/README.md` and `tools/proofs.py:141, 143, 145, 189, 238, 253, 256, 258, 260, 262`):
 *
 * - 7 raw 320×200 PNG goldens in `golden/sea-*.png` (2 rect-compared menu/yesno boxes + 5 full-screen
 *   64,000/64,000 frames that also assert 64,000/64,000 raw VGA palette indices against `*-vga.bin`).
 * - 3 raw 64,000-byte VGA index dumps without PNGs (`slice16/panels/duel-{intro,start,pass}-vga.bin`),
 *   compared directly against `display.screen.pixels` (never synthesized into PNGs).
 *
 * Uncaptured sea screens (no raw 320×200 capture exists in the RE repo; tracked in `golden/README.md`
 * Owner Captures `C-40..C-45` and verified via DS, text, and unit/end-to-end assertions until captured):
 * - `C-40`: raw 320×200 RGBA PNGs + live cycled water DAC RGBs for intro, start (`BEAE`), and pass (`B32C`)
 * - `C-41`: final duel result boxes (`ov5:B59F..B695`) and boarding outcome boxes (`ov5:BCD9..BD38`)
 * - `C-42`: 2-item flagship menu (`ov5:C274`) and `--args k` (no-mouse, `DS:00BA == 0`) flagship/tides boxes
 * - `C-43`: mid-flight fire-pot/splash (`BOMBS[0..31, 51..57]`), mid-flight arrow volley (`BOMBS[32..47]`),
 *   and non-default HUD oar-speed strings (`"STOPPED"`..`"RAMMING SPEED"`)
 * - `C-44`: same-kind both-sunk sinking frame (`ov5:D6DD..D6E3`, `Q-NAVAL-06`)
 * - `C-45`: live zero-ship Marauding Fleet / Roman fleet entry (`Q-NAVAL-05`) and `3B77`/`20F2` (`Q-NAVAL-03`)
 */
class NavalGoldenTest {

    private data class Env(
        val machine: GameMachine,
        val naval: NavalAssets,
        val reDir: File,
        val rawDs: ByteArray,
    )

    private fun loadEnv(dsRelPath: String): Env? {
        val dataDir = TestData.dataDirOrSkip() ?: return null
        val reDir = TestData.reDirOrSkip() ?: return null
        val rawDs = File(reDir, "captures/$dsRelPath").readBytes()
        val ds = DsImage().also { rawDs.copyInto(it.bytes, 0, 0, minOf(rawDs.size, it.bytes.size)) }
        ds.w16(SoftwareCursor.VISIBLE, 0)
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val strategic = GameAssets.strategic(ready)
        val naval = NavalAssets.load(strategic)
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = strategic)
        m.display.dac.loadCmap(m.assets.cmap)
        return Env(m, naval, reDir, rawDs)
    }

    private fun assertVgaExact(actual: ByteArray, reDir: File, vgaRelPath: String) {
        val expected = File(reDir, "captures/$vgaRelPath").readBytes()
        assertEquals(64_000, expected.size, "$vgaRelPath must be 64,000 bytes")
        assertEquals(64_000, actual.size)
        var diffs = 0
        var firstDiff = -1
        for (i in 0 until 64_000) {
            if (actual[i] != expected[i]) {
                if (firstDiff < 0) firstDiff = i
                diffs++
            }
        }
        assertEquals(
            0,
            diffs,
            "$vgaRelPath: $diffs / 64,000 pixels differ (first at (${firstDiff % 320}, ${firstDiff / 320}): " +
                "actual=${if (firstDiff >= 0) actual[firstDiff].toInt() and 0xFF else -1}, " +
                "expected=${if (firstDiff >= 0) expected[firstDiff].toInt() and 0xFF else -1})",
        )
    }

    private fun readJsonInt(reDir: File, relPath: String, key: String): Int {
        val text = File(reDir, "captures/$relPath").readText()
        val match = Regex(""""$key"\s*:\s*(-?\d+)""").find(text)
            ?: error("Missing integer key '$key' in $relPath")
        return match.groupValues[1].toInt()
    }

    private fun simFor(m: GameMachine, assets: NavalAssets): NavalSim = NavalSim(
        ds = m.ds,
        rng = m.rng,
        timer = m.timer,
        collide = assets.collide,
        hullBounds = assets.hullBounds,
        arrowBounds = assets.arrowBounds,
        player = 0,
        ai = 3,
        oarBounds = assets.oarBounds,
    )

    private fun preparePassBackBuffer(m: GameMachine) {
        // Lay down the static HUD strip BEAE left on the back buffer (divider, HUD bar, "SHIPS", Font 1).
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.SEA_CLIP_Y2)
    }

    private fun assertPassFrameGolden(
        beforeDsPath: String,
        goldenName: String,
        vgaRelPath: String,
        preCheck: (DsImage) -> Unit = {},
        postCheck: (DsImage, File) -> Unit = { _, _ -> },
    ) {
        val env = loadEnv(beforeDsPath) ?: return
        val m = env.machine
        preCheck(m.ds)
        val sim = simFor(m, env.naval)
        preparePassBackBuffer(m)
        NavalRenderer.drawPassFrame(m, env.naval, sim)
        m.checkGolden(goldenName)
        assertVgaExact(m.display.screen.pixels, env.reDir, vgaRelPath)
        postCheck(m.ds, env.reDir)
    }

    private fun readDs(reDir: File, relPath: String): DsImage {
        val bytes = File(reDir, "captures/$relPath").readBytes()
        return DsImage().also { bytes.copyInto(it.bytes, 0, 0, minOf(bytes.size, it.bytes.size)) }
    }

    /** 1. `ov5:C274..C2F8`: `DS:9750` 3-item flagship menu mode 2 -> `(110,70)-(210,130)` 6,161/6,161 (`tools/proofs.py:189`). */
    @Test
    fun seaFlagshipGolden() {
        val env = loadEnv("slice16/panels/flagship-menu.bin") ?: return
        val m = env.machine
        val ds = m.ds
        // Clear fields patched by prepareFlagshipMenu and prove it rebuilds DS:972C..9761 identically.
        for (i in 0 until 3) {
            ds.w16(0x972C + 12 * i, 0)
            ds.w8(0x972C + 12 * i + 2, 0)
        }
        ds.w16(NAVAL_FLAGSHIP_MENU + 6, 0)
        ds.w8(NAVAL_FLAGSHIP_MENU + 0x0E, 0)
        prepareFlagshipMenu(ds, player = 0)
        assertContentEquals(
            env.rawDs.copyOfRange(0x972C, 0x9762),
            ds.bytes.copyOfRange(0x972C, 0x9762),
            "prepareFlagshipMenu rebuilt DS:972C..9761",
        )

        m.gfx.drawMenu(MenuDesc(ds, NAVAL_FLAGSHIP_MENU), 2, m.assets)
        m.checkGoldenRect("sea-flagship", 110, 70, 210, 130)
    }

    /** 2. `ov5:B3BA..B3FB`: Tides `yesNo` box for `DS:935A` -> `(92,70)-(226,128)` 7,965/7,965 (`tools/proofs.py:238`). */
    @Test
    fun seaTidesGolden() {
        val env = loadEnv("slice17/panels/sea-tides.bin") ?: return
        val m = env.machine
        val ds = m.ds
        // Clear geometry written by yesNo (item rects & menu bounds) and verify DS:3E42..3E61 matches capture.
        for (addr in 0x3E46..0x3E4D) ds.w8(addr, 0)
        for (addr in 0x3E52..0x3E59) ds.w8(addr, 0)
        for (addr in 0x3E5A..0x3E61) ds.w8(addr, 0)

        m.start { yesNo(m, ds.cstr(NAVAL_TIDES_PROMPT)) }
        m.tick()
        assertContentEquals(
            env.rawDs.copyOfRange(0x3E42, 0x3E62),
            ds.bytes.copyOfRange(0x3E42, 0x3E62),
            "yesNo rebuilt descriptor DS:3E42..3E61",
        )
        m.checkGoldenRect("sea-tides", 92, 70, 226, 128)
    }

    /** 3. `ov5:B32F..B375`, `BA7A`: pass frame with Roman grapple hook (`BOMBS[58..65]`) -> 64,000/64,000 (`tools/proofs.py:253`). */
    @Test
    fun seaGrappleGolden() = assertPassFrameGolden(
        beforeDsPath = "slice17/panels/sea-grapple-before.bin",
        goldenName = "sea-grapple",
        vgaRelPath = "slice17/panels/sea-grapple-vga.bin",
        preCheck = { ds -> assertEquals(20, ds.u8(NAVAL_GRAPPLE_REQ + 1), "pre-BA7A DS:C3AB == 20") },
        postCheck = { ds, reDir ->
            val after = readDs(reDir, "slice17/panels/sea-grapple.bin")
            assertEquals(after.u8(NAVAL_GRAPPLE_REQ + 1), ds.u8(NAVAL_GRAPPLE_REQ + 1), "post-pass DS:C3AB")
            assertEquals(after.u8(NAVAL_HUDMSG), ds.u8(NAVAL_HUDMSG), "post-pass DS:C37C")
        },
    )

    /** 4. `ov5:B32F..B375`, `CD4B`: pass frame with burning enemy ship (`BOMBS[48..50]`) -> 64,000/64,000 (`tools/proofs.py:256`). */
    @Test
    fun seaBurnGolden() = assertPassFrameGolden(
        beforeDsPath = "slice17/panels/sea-burn-before.bin",
        goldenName = "sea-burn",
        vgaRelPath = "slice17/panels/sea-burn-vga.bin",
        postCheck = { ds, reDir ->
            val after = readDs(reDir, "slice17/panels/sea-burn.bin")
            assertEquals(after.u8(NAVAL_BURNING), ds.u8(NAVAL_BURNING), "post-pass DS:C3A0")
            assertEquals(after.u8(NAVAL_BURN_FRAME), ds.u8(NAVAL_BURN_FRAME), "post-pass DS:98E0")
            assertEquals(after.u8(NAVAL_HUDMSG), ds.u8(NAVAL_HUDMSG), "post-pass DS:C37C")
        },
    )

    /** 5. `ov5:BC62..BCA5`: boarding frame (`SMOK[1]` at midpoint, no grapple hooks) -> 64,000/64,000 (`tools/proofs.py:258`). */
    @Test
    fun seaBoardGolden() {
        val env = loadEnv("slice18/panels/sea-board-before.bin") ?: return
        val m = env.machine
        val ds = m.ds
        val sim = simFor(m, env.naval)
        val bp = readJsonInt(env.reDir, "slice18/panels/sea-board-before.json", "EBP")

        // Real stack frame from ov5:BC62 (sea-board-before.bin): bits = 3, count = 15, midX = 117, midY = 87.
        val bits = ds.u16(bp + 4)
        val count = ds.u8(bp - 1)
        val midX = ds.s16(bp - 4)
        val midY = ds.s16(bp - 6)

        // Static HUD strip + ship counts BEAE left on back buffer.
        NavalRenderer.setSeaClip(ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.drawShipCountsOnly(m)

        // Step the BC62..BCA5 body (burn ticks, smoke RNG draw, clampHulls) on the original dump.
        val burn1 = sim.stepBurning(1)
        val burn0 = sim.stepBurning(0)
        val smokeFrame = m.rng.next(3)
        assertEquals(1, smokeFrame, "sea-board smoke frame SI == 1")
        sim.clampHulls()
        val over = (ds.navalCrew(0) == 0 || ds.navalCrew(1) == 0) && count == 0
        val state = BoardingState(bits = bits, midX = midX, midY = midY, count = count)
        val step = BoardingStepResult(smokeFrame = smokeFrame, burnFrame1 = burn1, burnFrame0 = burn0, over = over)

        NavalRenderer.drawBoardingFrame(m, env.naval, state, step)
        m.checkGolden("sea-board")
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-board-vga.bin")

        // Verify the RNG step also matches the post-frame capture sea-board.bin.
        val afterDs = readDs(env.reDir, "slice18/panels/sea-board.bin")
        assertEquals(afterDs.u16(0xC8) to afterDs.u16(0xCA), m.rng.state())
    }

    /** 6. `ov5:D507..D5CE`: wreck-turn frame (`BP = 0xCB88`, `SI = 2`) -> 64,000/64,000 (`tools/proofs.py:260`). */
    @Test
    fun seaTurnGolden() {
        val env = loadEnv("slice18/panels/sea-turn.bin") ?: return
        val m = env.machine
        val ds = m.ds
        val bp = readJsonInt(env.reDir, "slice18/panels/sea-turn.json", "EBP")
        val smokeFrame = readJsonInt(env.reDir, "slice18/panels/sea-turn.json", "ESI")
        assertEquals(0xCB88, bp)
        assertEquals(2, smokeFrame)
        val wreck = ds.u16(bp - 8)
        val surv = ds.u16(bp - 6)
        val smokeX = ds.s16(bp - 0x0C)
        val smokeY = ds.s16(bp - 0x0A)

        // Static HUD + final duel-end HUD left on back buffer before wreck turn (target = back for frame 2+).
        NavalRenderer.setSeaClip(ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.drawShipCountsOnly(m)
        NavalRenderer.drawHudOnly(m, showOarLabel = false)

        val state = WreckTurnState.Turning(
            wreck = wreck,
            surv = surv,
            wreckRect = NavalRect(0, 0, 0, 0),
            survRect = NavalRect(0, 0, 0, 0),
            step = 1,
            smokeX = smokeX,
            smokeY = smokeY,
        )
        val step = WreckTurnStepResult(smokeFrame = smokeFrame, survBurnFrame = null, wreckBurnFrame = null, done = false)

        NavalRenderer.drawWreckTurnFrame(m, env.naval, state, step)
        m.checkGolden("sea-turn")
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-turn-vga.bin")
    }

    /** 7. `ov5:D7A5..D859`: incremental sinking + shark step (`BP = 0xCB88`, `SI = 9`) -> 64,000/64,000 (`tools/proofs.py:262`). */
    @Test
    fun seaSinkGolden() {
        val env = loadEnv("slice18/panels/sea-sink-before.bin") ?: return
        val m = env.machine
        val ds = m.ds
        val sim = simFor(m, env.naval)
        val bp = readJsonInt(env.reDir, "slice18/panels/sea-sink-before.json", "EBP")
        assertEquals(0xCB88, bp)

        // Seed back buffer with sea-sink-before-vga.bin (the exact incremental base before frame 9).
        val beforeVga = File(env.reDir, "captures/slice18/panels/sea-sink-before-vga.bin").readBytes()
        beforeVga.copyInto(m.display.back.pixels)
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        val romeRect = NavalRect(ds.s16(bp - 0x1C), ds.s16(bp - 0x1A), ds.s16(bp - 0x18), ds.s16(bp - 0x16))
        val enemyRect = NavalRect(ds.s16(bp - 0x24), ds.s16(bp - 0x22), ds.s16(bp - 0x20), ds.s16(bp - 0x1E))
        val sinksRome = ds.u16(bp - 8) != 0
        val sinksEnemy = ds.u16(bp - 6) != 0
        val frame = ds.u16(bp - 0x0E)
        assertEquals(9, frame, "sea-sink frame SI == 9")
        val state = SinkingState(
            bits = (if (sinksRome) 1 else 0) or (if (sinksEnemy) 2 else 0),
            romeRect = romeRect,
            enemyRect = enemyRect,
            sinksRome = sinksRome,
            sinksEnemy = sinksEnemy,
            romeFrameCount = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(1)),
            enemyFrameCount = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(0)),
            frame = frame,
            romeDone = ds.u16(bp - 2) != 0,
            enemyDone = ds.u16(bp - 4) != 0,
        )
        val step = sim.stepSinking(state)

        NavalRenderer.drawSinkingStep(m, env.naval, state, step)
        m.checkGolden("sea-sink")
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-sink-vga.bin")
        val afterDs = readDs(env.reDir, "slice18/panels/sea-sink.bin")
        assertEquals(afterDs.u8(SHARK_FRAME), ds.u8(SHARK_FRAME), "post-sink DS:AAC6")
        assertEquals(afterDs.s16(SHARK_X), ds.s16(SHARK_X), "post-sink DS:AAC8")
    }

    /** 8. `ov5:BF70`, `BFEF`, `C139..C16F`: `GALLEYS.LZW` + `FLAG[1]` -> 64,000/64,000 indices (`tools/proofs.py:141`). */
    @Test
    fun seaIntroVgaIndices() {
        val env = loadEnv("slice16/panels/duel-intro.bin") ?: return
        NavalRenderer.drawIntroBackground(env.machine, env.naval)
        NavalRenderer.drawIntroPennant(env.machine, env.naval, frame = 1)
        assertVgaExact(env.machine.display.screen.pixels, env.reDir, "slice16/panels/duel-intro-vga.bin")
    }

    /** 9. `ov5:BEAE..BF4F`: initial sea duel frame -> 64,000/64,000 indices (`tools/proofs.py:143`). */
    @Test
    fun seaStartVgaIndices() {
        val env = loadEnv("slice16/panels/duel-start.bin") ?: return
        // duel-start.bin was captured AFTER BEAE (when C71B/DC8E had already restored clip to 0xB9).
        NavalRenderer.setSeaClip(env.machine.ds, NavalRenderer.FULL_CLIP_Y2)
        NavalRenderer.drawStartFrameOnly(env.machine, env.naval)
        assertVgaExact(env.machine.display.screen.pixels, env.reDir, "slice16/panels/duel-start-vga.bin")
    }

    /** 10. `ov5:B32F..B375`: active combat pass redraw with flying enemy fire-pot -> 64,000/64,000 indices (`tools/proofs.py:145`). */
    @Test
    fun seaPassVgaIndices() {
        val env = loadEnv("slice16/panels/duel-pass.bin") ?: return
        val m = env.machine
        val sim = simFor(m, env.naval)
        preparePassBackBuffer(m)
        NavalRenderer.drawPassFrame(m, env.naval, sim)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice16/panels/duel-pass-vga.bin")
    }
}
