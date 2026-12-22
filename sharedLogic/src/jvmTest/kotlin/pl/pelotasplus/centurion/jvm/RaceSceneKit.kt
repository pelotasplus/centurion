package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.race.GalleryAssets
import pl.pelotasplus.centurion.race.RACE_BRAZIER
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceRenderer
import pl.pelotasplus.centurion.race.loadGallery
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Shared by the race and parade tests: drawing on a scene's state, and scenes put back to the start of a DOS dump. */

/** The game data, or null (SKIPPED) without `CENTURION_DATA_DIR`; a directory without it fails. */
internal fun readyOrSkip(): LoadResult.Ready? {
    val dir = TestData.dataDirOrSkip() ?: return null
    return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
}

/** DOS video memory `captures/[path]-vga.bin`, or null (SKIPPED) without the RE repo; a missing file fails. */
internal fun vgaDump(path: String): ByteArray? =
    TestData.reDirOrSkip()?.let { File(it, "captures/$path-vga.bin").readBytes() }?.also { assertEquals(64000, it.size, path) }

/**
 * Changing the colour is part of drawing: `DS:9AFA`, a word (`ov4:B1A2`, `B2E8`, `B3FE`, `C5D2`, `D408`, `D4A2`, `D4F4`,
 * `DA3B`). The static screen also sets the text colour, `DS:9B69` (`C66E`).
 */
internal val RACE_DRAW_COLOUR = setOf(FILL_COLOUR, FILL_COLOUR + 1)

/** A race on [ds] that [RaceRenderer] draws. */
internal class RaceCanvas(val ds: DsImage, val gfx: Gfx, val assets: RaceAssets) {
    val screen get() = gfx.display.screen
    val back get() = gfx.display.back

    /** Runs [draw]; of all 64 KiB of DS only [scratch] may differ after it. */
    fun draws(scratch: Set<Int> = RACE_DRAW_COLOUR, draw: RaceRenderer.() -> Unit) {
        val before = ds.bytes.copyOf()
        RaceRenderer.draw()
        assertEquals(emptyList(), before.indices.filter { before[it] != ds.bytes[it] && it !in scratch }.map { "%04X".format(it) }, "DS")
    }

    fun clip(rect: Int) = ds.bytes.copyInto(ds.bytes, CLIP_RECT, rect, rect + 8)
    fun words(at: Int, vararg v: Int) = v.forEachIndexed { i, w -> ds.w16(at + 2 * i, w) }
}

/** A machine on a captured [ds], with its mouse, on its way into the preparation. */
internal fun prepMachine(ready: LoadResult.Ready, ds: DsImage) =
    GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready)).also {
        it.context = InputContext.StrategicMap
        it.mouse.hostMove(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
    }

/** A live gallery or parade. */
internal class GalleryScene(m: GameMachine, music: SceneMusic) : LiveScene(m, music) {
    val assets: GalleryAssets = loadGallery(m)
    val brazier get() = m.ds.u16(RACE_BRAZIER)

    /** The back buffer after [frames] drawn over a fresh picture, on a machine of its own. */
    fun render(frames: GameMachine.() -> Unit): ByteArray {
        val c = GameMachine(DsImage(m.ds.bytes.copyOf()), m.assets, strategic = m.strategic)
        c.gfx.targetBack()
        c.ds.w16(FILL_COLOUR, 0)
        c.gfx.fill(0, 0, 319, 199)
        c.gfx.sprite(assets.gallery1, 0, 0)
        c.frames()
        return c.display.back.pixels
    }
}

internal fun galleryScene(ready: LoadResult.Ready, ds: DsImage): GalleryScene {
    val music = SceneMusic()
    val m = GameMachine(ds, GameAssets.boot(ready), music, GameAssets.strategic(ready))
    m.context = InputContext.StrategicMap
    return GalleryScene(m, music)
}

internal fun rngAfter(steps: Int, from: Pair<Int, Int> = 0 to 0): Pair<Int, Int> =
    Rng(DsImage()).apply { seed(from.first, from.second); repeat(steps) { next(1) } }.state()

private fun inverse(a: Int): Int = (1..0xFFFF step 2).first { (it * a) and 0xFFFF == 1 }

/** The RNG state [steps] draws before [state] (both LCGs of `017f:076B` run backwards). */
internal fun rngBefore(steps: Int, state: Pair<Int, Int>): Pair<Int, Int> {
    val ia = inverse(0x7ABD); val ib = inverse(0x1B0F)
    var (a, b) = state
    repeat(steps) { a = ((a - 0x1B0F) * ia) and 0xFFFF; b = ((b - 0x7ABD) * ib) and 0xFFFF }
    assertEquals(state, rngAfter(steps, a to b))
    return a to b
}

/** A scene on [dump]'s DS put back to its entry: [draws] RNG steps and [frames] brazier steps earlier, no song, its mouse. */
internal fun rewoundGallery(ready: LoadResult.Ready, dump: DsImage, frames: Int, draws: Int) =
    galleryScene(ready, DsImage(dump.bytes.copyOf())).apply {
        val (a, b) = rngBefore(draws, dump.u16(0xC8) to dump.u16(0xCA))
        m.rng.seed(a, b)
        m.ds.w16(RACE_BRAZIER, (dump.u16(RACE_BRAZIER) - frames).mod(5))
        m.mouse.hostMove(dump.s16(MouseDriver.POS_X), dump.s16(MouseDriver.POS_Y))
        m.stopSong()
        music.events.clear()
    }
