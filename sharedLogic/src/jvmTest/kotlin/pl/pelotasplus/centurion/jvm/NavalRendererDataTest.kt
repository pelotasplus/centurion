package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.naval.BoardingState
import pl.pelotasplus.centurion.naval.BoardingStepResult
import pl.pelotasplus.centurion.naval.NAVAL_SINK_FRAMES
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.naval.NavalRect
import pl.pelotasplus.centurion.naval.NavalRenderer
import pl.pelotasplus.centurion.naval.NavalSim
import pl.pelotasplus.centurion.naval.SinkingState
import pl.pelotasplus.centurion.naval.WreckTurnState
import pl.pelotasplus.centurion.naval.WreckTurnStepResult
import pl.pelotasplus.centurion.naval.navalCrew
import pl.pelotasplus.centurion.naval.navalKind
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Pixel-exact (64,000 / 64,000 VGA palette indices) verification of [NavalRenderer] against all 8
 * raw DOSBox/Spice86 VGA dumps (`slice16`, `slice17`, `slice18` in `CENTURION_RE_DIR`).
 */
class NavalRendererDataTest {

    private data class Env(val machine: GameMachine, val naval: NavalAssets, val reDir: File)

    private fun loadEnv(dsRelPath: String): Env? {
        val dataDir = TestData.dataDirOrSkip() ?: return null
        val reDir = TestData.reDirOrSkip() ?: return null
        val dsBytes = File(reDir, "captures/$dsRelPath").readBytes()
        val ds = DsImage().also { dsBytes.copyInto(it.bytes, 0, 0, minOf(dsBytes.size, it.bytes.size)) }
        ds.w16(SoftwareCursor.VISIBLE, 0)
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val strategic = GameAssets.strategic(ready)
        val naval = NavalAssets.load(strategic)
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = strategic)
        return Env(m, naval, reDir)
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

    /** `ov5:BF70`, `BFEF`, `C139..C16F`: `GALLEYS.LZW` + pennant `FLAG[1]` -> 64,000/64,000. */
    @Test
    fun duelIntroVgaMatchesPixelExact() {
        val env = loadEnv("slice16/panels/duel-intro.bin") ?: return
        NavalRenderer.drawIntroBackground(env.machine, env.naval)
        NavalRenderer.drawIntroPennant(env.machine, env.naval, frame = 1)
        assertVgaExact(env.machine.display.screen.pixels, env.reDir, "slice16/panels/duel-intro-vga.bin")
    }

    /** `ov5:BEAE..BF4F`: initial duel frame (sea, divider, HUD strip, SHIPS/MEN/counts, both ships) -> 64,000/64,000. */
    @Test
    fun duelStartVgaMatchesPixelExact() {
        val env = loadEnv("slice16/panels/duel-start.bin") ?: return
        // duel-start.bin was captured AFTER BEAE (when C71B/DC8E had already restored clip to 0xB9).
        NavalRenderer.setSeaClip(env.machine.ds, NavalRenderer.FULL_CLIP_Y2)
        NavalRenderer.drawStartFrameOnly(env.machine, env.naval)
        assertVgaExact(env.machine.display.screen.pixels, env.reDir, "slice16/panels/duel-start-vga.bin")
    }

    /** `ov5:B32F..B375`: combat pass redraw with flying enemy fire-pot -> 64,000/64,000. */
    @Test
    fun duelPassVgaMatchesPixelExact() {
        val env = loadEnv("slice16/panels/duel-pass.bin") ?: return
        val m = env.machine
        val sim = simFor(m, env.naval)
        // Lay down the static HUD strip BEAE left on back buffer (divider, HUD bar, "SHIPS", Font 1).
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.SEA_CLIP_Y2)

        NavalRenderer.drawPassFrame(m, env.naval, sim)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice16/panels/duel-pass-vga.bin")
    }

    /** `ov5:B32F..B375`: combat pass redraw with Roman grapple hook + oar-speed HUD label -> 64,000/64,000. */
    @Test
    fun seaGrappleVgaMatchesPixelExact() {
        val env = loadEnv("slice17/panels/sea-grapple-before.bin") ?: return
        val m = env.machine
        val sim = simFor(m, env.naval)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.SEA_CLIP_Y2)

        NavalRenderer.drawPassFrame(m, env.naval, sim)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice17/panels/sea-grapple-vga.bin")
    }

    /** `ov5:B32F..B375`: combat pass redraw with enemy ship burning (`BOMBS[48..50]`) + oar-speed HUD -> 64,000/64,000. */
    @Test
    fun seaBurnVgaMatchesPixelExact() {
        val env = loadEnv("slice17/panels/sea-burn-before.bin") ?: return
        val m = env.machine
        val sim = simFor(m, env.naval)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.targetBack()
        NavalRenderer.drawStartStatic(m)
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.SEA_CLIP_Y2)

        NavalRenderer.drawPassFrame(m, env.naval, sim)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice17/panels/sea-burn-vga.bin")
    }

    /** `ov5:BC62..BCA5`: boarding step driven from `sea-board-before.bin` RNG & stack frame -> 64,000/64,000. */
    @Test
    fun seaBoardVgaMatchesPixelExact() {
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
        sim.clampHulls()
        val over = (ds.navalCrew(0) == 0 || ds.navalCrew(1) == 0) && count == 0
        val state = BoardingState(bits = bits, midX = midX, midY = midY, count = count)
        val step = BoardingStepResult(smokeFrame = smokeFrame, burnFrame1 = burn1, burnFrame0 = burn0, over = over)

        NavalRenderer.drawBoardingFrame(m, env.naval, state, step)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-board-vga.bin")

        // Verify the RNG step also matches the post-frame capture sea-board.bin.
        val afterBytes = File(env.reDir, "captures/slice18/panels/sea-board.bin").readBytes()
        val afterDs = DsImage().also { afterBytes.copyInto(it.bytes, 0, 0, minOf(afterBytes.size, it.bytes.size)) }
        assertEquals(afterDs.u16(0xC8) to afterDs.u16(0xCA), m.rng.state())
    }

    /** `ov5:D507..D5CE`: wreck-turn frame with survivor, rotating wreck, and smoke at `(BP-0Ch, BP-0Ah)` -> 64,000/64,000. */
    @Test
    fun seaTurnVgaMatchesPixelExact() {
        val env = loadEnv("slice18/panels/sea-turn.bin") ?: return
        val m = env.machine
        val ds = m.ds
        val bp = readJsonInt(env.reDir, "slice18/panels/sea-turn.json", "EBP")
        val smokeFrame = readJsonInt(env.reDir, "slice18/panels/sea-turn.json", "ESI")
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
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-turn-vga.bin")
    }

    /** `ov5:D7A5..D859`: sinking step driven via `sim.stepSinking` on `sea-sink-before.bin` -> 64,000/64,000. */
    @Test
    fun seaSinkVgaMatchesPixelExact() {
        val env = loadEnv("slice18/panels/sea-sink-before.bin") ?: return
        val m = env.machine
        val ds = m.ds
        val sim = simFor(m, env.naval)
        val bp = readJsonInt(env.reDir, "slice18/panels/sea-sink-before.json", "EBP")
        // Seed back buffer with sea-sink-before-vga.bin (the exact incremental base before frame 9).
        val beforeVga = File(env.reDir, "captures/slice18/panels/sea-sink-before-vga.bin").readBytes()
        beforeVga.copyInto(m.display.back.pixels)
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        val romeRect = NavalRect(ds.s16(bp - 0x1C), ds.s16(bp - 0x1A), ds.s16(bp - 0x18), ds.s16(bp - 0x16))
        val enemyRect = NavalRect(ds.s16(bp - 0x24), ds.s16(bp - 0x22), ds.s16(bp - 0x20), ds.s16(bp - 0x1E))
        val sinksRome = ds.u16(bp - 8) != 0
        val sinksEnemy = ds.u16(bp - 6) != 0
        val state = SinkingState(
            bits = (if (sinksRome) 1 else 0) or (if (sinksEnemy) 2 else 0),
            romeRect = romeRect,
            enemyRect = enemyRect,
            sinksRome = sinksRome,
            sinksEnemy = sinksEnemy,
            romeFrameCount = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(1)),
            enemyFrameCount = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(0)),
            frame = ds.u16(bp - 0x0E),
            romeDone = ds.u16(bp - 2) != 0,
            enemyDone = ds.u16(bp - 4) != 0,
        )
        val step = sim.stepSinking(state)

        NavalRenderer.drawSinkingStep(m, env.naval, state, step)
        assertVgaExact(m.display.screen.pixels, env.reDir, "slice18/panels/sea-sink-vga.bin")
    }
}
