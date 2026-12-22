package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.math.max
import kotlin.math.min

/** The empty part of a bar. */
private const val BAR_EMPTY = 7
private const val WHITE = 0x0F

private const val DUST_LEFT = 0x52
private const val DUST_RIGHT = 0x56
private const val DUST_ROWS = 16

/**
 * The race screen on VGA. It draws what [RaceSim] returns and changes nothing of the race: of DS only the drawing
 * colours, the font and the clip rect, which the original's drawing sets too.
 *
 * A frame is [drawTrackFrame], the 7 ticks' wait, [drawPanel], and then [RaceSim.updatePanelStackWord], which clears the
 * flags the panel is drawn from.
 *
 * When [TrackFrameResult.medicsSeq] is set, the medics play in the middle of the frame:
 * - [drawTrackBack], [RaceSim.medicsInit], and the type-ahead is flushed (`ov4:D80A`);
 * - each of their frames: mark, [RaceSim.stepMedicsFrame], [drawMedicsFrame], *then* one key is read (`D875`, `D922`,
 *   `D9CA`), then the wait and [presentView]. Esc in phases 1 and 2 leaves before that wait and skips the rest; in
 *   phase 3 it leaves after the copy (`D9F2`);
 * - [RaceSim.medicsEnd], a second flush (`DA25`), and [presentTrack], which leaves the medics' last picture standing.
 *
 * The frame's own wait and panel follow, without a new mark: that wait runs from the last medics frame's.
 */
object RaceRenderer {
    /** `ov4:C5C4..C6C8`. */
    fun drawStaticRaceScreen(gfx: Gfx, assets: RaceAssets) {
        val ds = gfx.ds
        gfx.sprite(assets.circus, 0, 0)
        ds.w16(FILL_COLOUR, RACE_GROUND)
        gfx.fill(0, 0x3D, 0x13F, 0xC7)
        gfx.bevel(1, 0xAB, 0x13E, 0xC6, 0)
        val inside = ds.u16(PANEL_COLOUR)
        gfx.insetBox(0x0B, 0xB4, 0x7F, 0xBD, inside)
        gfx.insetBox(0xC4, 0xB0, 0x138, 0xB8, inside)
        gfx.insetBox(0xC4, 0xB9, 0x138, 0xC1, inside)
        gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        ds.w16(TEXT_COLOUR, WHITE)
        gfx.text(ds.cstr(RACE_PANEL_LETTERS), 7, 0xB5)
        gfx.text(ds.cstr(RACE_PANEL_LETTERS + 2), 0xBF, 0xB1)
        gfx.text(ds.cstr(RACE_PANEL_LETTERS + 4), 0xBF, 0xBA)
        gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        drawPanel(gfx, assets, drawAll = true)
        gfx.saveToBack(0, 0, 0x13F, 0xC7)
    }

    /** `ov4:DE64`, `DEC4`: bit 15 of the pattern is the top row. Clipped by rows only. */
    fun drawDustDot(gfx: Gfx, dot: DustDrawDot) {
        val ds = gfx.ds
        val top = ds.s16(CLIP_RECT + 2)
        val above = top - dot.y
        if (above >= DUST_ROWS) return
        // Both edges are measured from the dot's own row, even once the top has cut it (DE8C).
        val below = ds.s16(CLIP_RECT + 6) - dot.y
        if (below <= 0) return
        var pattern = dot.pattern
        if (above > 0) pattern = pattern shl above
        if (below < DUST_ROWS) pattern = pattern and ds.u16(DUST_CLIP_MASK + 2 * below)
        val y = max(dot.y, top)
        val fb = gfx.display.target
        for (row in 0 until DUST_ROWS) {
            if (pattern and (0x8000 shr row) == 0) continue
            fb.set(dot.x, y + row, DUST_LEFT)
            fb.set(dot.x + 1, y + row, DUST_RIGHT)
        }
    }

    /** `ov4:B190..B421`, the drawing: a frame without medics. Call it before anything else changes [RaceSim]'s state. */
    fun drawTrackFrame(gfx: Gfx, assets: RaceAssets, track: TrackTable, frame: TrackFrameResult) {
        require(frame.medicsSeq == null) { "the medics play between drawTrackBack and presentTrack" }
        drawTrackBack(gfx, assets, frame)
        presentTrack(gfx, track)
    }

    /** `ov4:B1A2..B3A8`: the frame in the back buffer. The finish line, once drawn there, stays. */
    fun drawTrackBack(gfx: Gfx, assets: RaceAssets, frame: TrackFrameResult) {
        gfx.targetBack()
        drawGround(gfx, frame.dust)
        if (frame.finishLineTriggered) {
            setClip(gfx, RACE_FULL_RECT)
            gfx.ds.w16(FILL_COLOUR, WHITE)
            gfx.line(0x78, 0x16, 0x78, 0x1C)
            setClip(gfx, RACE_VIEW_RECT)
        }
        for (s in frame.sprites) gfx.sprite(assets.race[s.spriteIndex], s.x, s.y)
        setClip(gfx, RACE_FULL_RECT)
    }

    /** `ov4:B3B0..B421`: the view and the overview's monuments to the screen, and there a dot for each running chariot. */
    fun presentTrack(gfx: Gfx, track: TrackTable) {
        val ds = gfx.ds
        presentView(gfx)
        gfx.copyBack(0x68, 0x16, 0x113, 0x27)
        for (i in 0..PLAYER) {
            if (ds.raceAct(i) == 0 || ds.raceLap(i) == LAPS) continue
            ds.w16(FILL_COLOUR, ds.u16(RACE_COLORS + 2 * i))
            // In the gaps behind the monuments the point is -1, -1: clipped.
            gfx.putPixel(track.xs[ds.racePos(i)], track.ys[ds.racePos(i)])
        }
    }

    /** `ov4:B3B0..B3C3`, `D884..D897`, `D931..D944`, `D9DC..D9EF`: the race view to the screen, which is then the target. */
    fun presentView(gfx: Gfx) {
        val ds = gfx.ds
        gfx.targetScreen()
        gfx.copyBack(ds.s16(RACE_VIEW_RECT), ds.s16(RACE_VIEW_RECT + 2), ds.s16(RACE_VIEW_RECT + 4), ds.s16(RACE_VIEW_RECT + 6))
    }

    /**
     * `ov4:D3C2`: the speed always, horses, chariot and laps when their flags are set; [drawAll] is the prep's
     * `C6B0..C6B9`. While the player is on the ground the bars stay as they were.
     */
    fun drawPanel(gfx: Gfx, assets: RaceAssets, drawAll: Boolean) {
        val ds = gfx.ds
        fun due(flag: Int) = drawAll || ds.u16(flag) != 0
        if (ds.raceState(PLAYER) != DOWN) {
            drawBar(gfx, 0x0E, 0x7C, 0xB7..0xBA, ds.raceSpd(PLAYER), 0x82, colour = 2)
            drawSteeringMark(gfx)
            if (due(F_HORSE)) drawBar(gfx, 0xC7, 0x135, 0xB3..0xB5, ds.raceHorse(PLAYER), 0x3C, colour = 4)
            if (due(F_CDMG)) drawBar(gfx, 0xC7, 0x135, 0xBC..0xBE, ds.raceCdmg(PLAYER), 0x14, colour = 1)
        }
        // Four pictures; DS:C350 can pass 3, where the original draws heap bytes and the port nothing (Q-RACE-04).
        if (due(F_LAPS)) assets.laps.getOrNull(max(0, ds.s8(RACE_LEAD)))?.let { gfx.sprite(it, 0x86, 0xB9) }
    }

    /** `ov4:D400`, `D49A`, `D4EC`: 110 columns for [full]. The empty part starts on the last column of the filled one. */
    private fun drawBar(gfx: Gfx, left: Int, right: Int, rows: IntRange, value: Int, full: Int, colour: Int) {
        val end = left + max(0, 0x6E * value / full)
        gfx.ds.w16(FILL_COLOUR, colour)
        gfx.fill(left, rows.first, end, rows.last)
        gfx.ds.w16(FILL_COLOUR, BAR_EMPTY)
        gfx.fill(end, rows.first, right, rows.last)
    }

    /** `ov4:D453`: the player's lane on the speed bar's scale, where [RaceSim]'s turn limit for it is; a byte. */
    private fun drawSteeringMark(gfx: Gfx) {
        val lane = min(gfx.ds.raceLat(PLAYER) / 16, 15)
        val x = (((lane + 15) shl 2) and 0xFF) * 0x6E / 0x82 + 0x0D
        gfx.ds.w16(FILL_COLOUR, 4)
        gfx.line(x, 0xB7, x, 0xBA)
    }

    /**
     * `ov4:D820..D86A`, `D8BE..D91F`, `D983..D9BF`: a medics frame in the back buffer; [presentView] shows it. The clip
     * rect stays on the view, as [RaceSim.medicsInit] left it, until [RaceSim.medicsEnd].
     */
    fun drawMedicsFrame(gfx: Gfx, assets: RaceAssets, snap: MedicsFrameSnapshot) {
        gfx.targetBack()
        drawGround(gfx, snap.dust)
        for (s in snap.horsesSprites) gfx.sprite(assets.race[s.spriteIndex], s.x, s.y)
        for ((sprite, x, y) in snap.medSprites) gfx.sprite(assets.med[sprite], x, y)
    }

    /** `ov4:B1A2..B211`, `DA2E`: the view cleared, and the dust on it. Leaves the clip rect on the view. */
    private fun drawGround(gfx: Gfx, dust: List<DustDrawDot>) {
        gfx.ds.w16(FILL_COLOUR, RACE_GROUND)
        gfx.fill(0, 0x3D, 0x13F, 0xAA)
        setClip(gfx, RACE_VIEW_RECT)
        for (dot in dust) drawDustDot(gfx, dot)
    }

    private fun setClip(gfx: Gfx, rect: Int) {
        gfx.ds.bytes.copyInto(gfx.ds.bytes, CLIP_RECT, rect, rect + 8)
    }
}
