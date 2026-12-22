package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.romanNumeral
import kotlin.math.max

private const val RED = 4
private const val WHITE = 0x0F

/** The empty part of a hit point bar: on VGA, and otherwise. */
private const val HP_EMPTY = 0x36
private const val HP_EMPTY_EGA = 8

private const val CROWD_WIDTH = 0x91

/**
 * The gladiator show's pictures on VGA. It only reads the show's state: of DS it writes the fill colour and, for the
 * cards, the buffer of the roman numerals. Text is in the caller's `DS:9B69`. The caller has hidden the pointer.
 *
 * [drawTitle], [drawBackground], [drawArena] and [drawFighters] draw in the back buffer, copy it, and leave the screen as
 * the target; the others draw on the target, which is the screen by then.
 */
object ArenaRenderer {
    /** `ov3:B11B..B153`. */
    fun drawTitle(gfx: Gfx, a: ShowAssets) = present(gfx, colour = 0) { gfx.sprite(a.coloseum, 0, 0) }

    /** `ov3:B67C`: the hall behind the cards. */
    fun drawBackground(gfx: Gfx, a: ShowAssets) = present(gfx, colour = 1) {
        val ds = gfx.ds
        for (line in SHOW_LINES until SHOW_SPRITES step SHOW_LINE_SIZE) {
            ds.w16(FILL_COLOUR, ds.u16(line))
            gfx.hline(0, ds.u8(line + 2), 0x13F)
        }
        for (s in SHOW_SPRITES until SHOW_SPRITES_END step SHOW_SPRITE_SIZE) {
            gfx.sprite(a.arena[ds.u8(s + 4)], ds.s16(s), ds.s16(s + 2))
        }
    }

    /** `ov3:B6EC`: roster index [man] in [slot] 0..5, as a man to fight for the player ([mine]) or against him. */
    fun drawCard(gfx: Gfx, a: ShowAssets, mine: Boolean, man: Int, slot: Int) {
        val ds = gfx.ds
        val x = 0x38 + 0x6A * (slot % 3)
        val y = 0x57 + 100 * (slot / 3)
        val cat = ds.manPersonality(man) == CAT
        val generation = ds.manGeneration(man)
        val numeral = if (cat || generation == 1) "" else romanNumeral(ds, generation)
        gfx.textCentred(ds.cstr(ds.manName(man)) + numeral, x, y - 0x50)
        val won = ds.manWon(man)
        if (won != 0) {
            gfx.textCentred(ds.cstr(BOUTS_WON_TEXT), x, y - 0x46)
            gfx.textCentred(romanNumeral(ds, won), x, y - 0x3C)
        }
        val body = ds.manBody(man)
        if (mine) gfx.sprite(a.show[body], x - 0x0A, y)
        else gfx.sprite(a.show[body + 2], x + 0x0A + (if (cat) 0x0F else 0), y)
    }

    /** `ov3:B20B..B23B`: the two bought men. */
    fun drawVersus(gfx: Gfx, a: ShowAssets) {
        val ds = gfx.ds
        drawBackground(gfx, a)
        gfx.textCentred(ds.cstr(VERSUS_TEXT), 0xA0, 0x7D)
        drawCard(gfx, a, mine = true, ds.u8(ARENA_P_INDEX), slot = 5)
        drawCard(gfx, a, mine = false, ds.u8(ARENA_O_INDEX), slot = 3)
    }

    /** `ov3:B29B..B2DC`: the empty arena. */
    fun drawArena(gfx: Gfx, a: ShowAssets) = present(gfx, colour = 0) {
        gfx.sprite(a.arena[0], 0, 0)
        drawFloor(gfx, a)
    }

    /**
     * `ov3:C1A4`: a frame of the bout, the player's man on top, unless the opponent is in his dead state. State FFh,
     * fallen, has no picture and is refused, as its table entry would only sometimes be out of range: the bout ends before
     * it is drawn (`B8BF`, `B9E0`), the walk and the vote put the dead state back.
     */
    fun drawFighters(gfx: Gfx, a: ShowAssets, f: FighterSprites) {
        val ds = gfx.ds
        for (fighter in intArrayOf(ARENA_P, ARENA_O)) check(ds.fighterState(fighter) != FALLEN) { "a fallen man has no picture" }
        fun draw(fighter: Int, set: List<Picture>) {
            val sprite = ds.u8(ds.fighterTable(fighter) + 4 * ds.fighterState(fighter) + 2)
            gfx.sprite(set[sprite], ds.fighterX(fighter), ds.fighterY(fighter))
        }
        gfx.targetBack()
        drawFloor(gfx, a)
        if (ds.fighterState(ARENA_O) == ds.fighterDead(ARENA_O)) {
            draw(ARENA_P, f.p)
            draw(ARENA_O, f.o)
        } else {
            draw(ARENA_O, f.o)
            draw(ARENA_P, f.p)
        }
        gfx.targetScreen()
        gfx.copyBack(0, 0x7E, 0x13F, 0xB9)
    }

    /** `ov3:C25F`, `C302`: 128 columns for 50 points, from the outer edge in: the [player]'s right, the opponent's left. */
    fun drawHp(gfx: Gfx, player: Boolean) {
        val ds = gfx.ds
        val width = max(ds.fighterHp(if (player) ARENA_P else ARENA_O), 0) * 128 / 50
        val empty = if (ds.u16(0x9B26) == 2) HP_EMPTY else HP_EMPTY_EGA
        if (player) drawBar(gfx, 0x13F, 0x13F - width, 0xBF, 0xBC..0xC1, RED, empty)
        else drawBar(gfx, 0, width, 0x80, 0xBC..0xC1, RED, empty)
    }

    /** `ov3:B898..B8AC`. */
    fun drawCrowdBox(gfx: Gfx) = gfx.insetBox(0x4F, 0x0A, 0xEA, 0x14, gfx.ds.u16(PANEL_COLOUR))

    /** `ov3:C149`: what the crowd thinks, 0..30. */
    fun drawCrowd(gfx: Gfx) {
        val ds = gfx.ds
        val width = (CROWD_WIDTH * ds.s16(ARENA_CROWD) / 30).coerceIn(0, CROWD_WIDTH)
        drawBar(gfx, 0x52, 0x52 + width, 0xDD, 0x0D..0x11, WHITE, ds.u16(PANEL_COLOUR))
    }

    /** `ov3:BFD8..BFE7`: the two thumbs of the vote. The crowd's bar and the box follow. */
    fun drawThumbs(gfx: Gfx, a: ShowAssets) = gfx.sprite(a.arena[3], 0x4F, 0x14)

    /** `ov3:B2BE`, `C1AE`: `017f:8790`, a plain copy. */
    private fun drawFloor(gfx: Gfx, a: ShowAssets) =
        gfx.sprite(a.arenaBtm, gfx.ds.s16(ARENA_BTM_POS), gfx.ds.s16(ARENA_BTM_POS + 2))

    /** The empty part starts on the last column of the filled one, and runs back when that is past [end]. */
    private fun drawBar(gfx: Gfx, start: Int, split: Int, end: Int, rows: IntRange, colour: Int, empty: Int) {
        gfx.ds.w16(FILL_COLOUR, colour)
        gfx.fill(start, rows.first, split, rows.last)
        gfx.ds.w16(FILL_COLOUR, empty)
        gfx.fill(split, rows.first, end, rows.last)
    }

    /** A whole picture on [colour], by way of the back buffer. */
    private inline fun present(gfx: Gfx, colour: Int, draw: () -> Unit) {
        gfx.targetBack()
        gfx.ds.w16(FILL_COLOUR, colour)
        gfx.fill(0, 0, 0x13F, 0xC7)
        draw()
        gfx.targetScreen()
        gfx.copyBack(0, 0, 0x13F, 0xC7)
    }
}
