package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.timing.GameScheduler

/** What the parley waits on: a menu, a click (`7CB2`), any key (the blink loop). */
enum class NegoWait { Menu, Click, Key }

/** The parley `602E` of [legion] with province [p]. */
class Parley(val m: GameMachine, val p: Int, val legion: Int, val hooks: StrategicHooks) {
    /** The leader lines picked (`6501`), in order. */
    val trace: MutableList<String> = mutableListOf()

    /** "withdraw" | "war, won" | "war, lost" | "ally". */
    var outcome: String? = null

    /** Test seam: set just before each wait, null after. */
    var waiting: NegoWait? = null

    internal lateinit var text: NegoText
    internal var tab: List<Picture> = emptyList()
    internal var love1: List<Picture> = emptyList()
    internal var love2: List<Picture> = emptyList()

    private val ds = m.ds
    private val gfx = m.gfx

    /**
     * `6570`: the scenery and the portrait's backdrop (`950E`) and portrait in the back buffer, the text and sprite
     * sets loaded; on screen the strip, the province name, the tablet and the scouts' report; then the portrait with
     * its shadow and the pointer confined under it.
     */
    internal suspend fun GameScheduler.screen() {
        gfx.targetBack()
        ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
        gfx.fill(0, 0x41, 0x13F, 0xC7)
        scenery(m, p)
        gfx.copyWithin(0x9F, 0, 0xFE, 0x41, 9, 0x50)
        ds.w8(LEADER_NAME + 6, '@'.code + p)
        gfx.sprite(CbmDecoder.decode(m.strategic.mnego(ds.cstr(LEADER_NAME)), m.tables), 8, 0x4F)
        ds.w8(TEXT_NAME + 4, '@'.code + p)
        text = NegoText(m.strategic.mnegoBlock(ds.cstr(TEXT_NAME)))
        if (p == 2) {
            love1 = m.strategic.mnegoSprites(ds.cstr(LOVE1_NAME))
            love2 = m.strategic.mnegoSprites(ds.cstr(LOVE2_NAME))
        }
        tab = m.strategic.mnegoSprites(ds.cstr(TAB_NAME))
        gfx.targetScreen()
        gfx.copyBack(0, 0, 0x13F, 0x40)
        ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
        gfx.fill(0, 0x41, 0x13F, 0xC7)
        bannerEdge(m)
        ds.w16(TEXT_COLOUR, 0)
        gfx.textCentred(GameState(ds).provinceName(p), 0xA0, 0x41)
        ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
        gfx.fill(0x75, 0x52, 0x133, 0xC0)
        for (i in 0 until 4) gfx.sprite(tab[i], 0x71, 0x4F)
        scouts()
        gfx.copyBack(8, 0x4F, 0x67, 0x90)
        gfx.dropShadow(8, 0x4F, 0x67, 0x90)
        m.mouse.setPosition(0x58, 0xAB)
        m.mouse.setRangeX(8, 0x67)
        m.mouse.setRangeY(0x97, 0xC5)
    }

    /**
     * `7B56`: `SCOUT.LZW` string [p], a blank line, the scouts' words (Q-NEGO-01: 8-bit `div`s of `+18` and `+0E`,
     * unsigned 16-bit `div` of `3·[+06] + [+04]`, indexes unchecked), the prompt, two blank lines, the greeting.
     */
    internal suspend fun GameScheduler.scouts() {
        val gs = GameState(ds)
        val place = gs.provinceName(p)
        ds.w16(TEXT_Y, 0x56)
        val scout = NegoText(m.strategic.mnegoBlock(ds.cstr(SCOUT_NAME)))
        dialogue(m, scout.copy(ds, p), 0, 0)
        blankLines(m, 1)
        val army = ((3 * gs.nativeCavalry(p) + gs.nativeInfantry(p)) and 0xFFFF) / 2500
        say(
            ds.cstr(SCOUT_WEALTH) + place + ds.cstr(SCOUT_IS) + ds.ptrStr(WEALTH_WORDS, gs.plunder(p) / 40) +
                ds.cstr(SCOUT_ARMY) + ds.ptrStr(ARMY_WORDS, army) + ds.cstr(SCOUT_COURAGE) +
                ds.ptrStr(COURAGE_WORDS, gs.courage(p) / 25),
        )
        waiting = NegoWait.Click
        continuePrompt(m)
        waiting = null
        blankLines(m, 2)
        say(ds.ptrStr(LEADER_NAMES, p) + ds.cstr(LEADER_OF) + place + ds.cstr(GREETING))
    }

    /** The `strcpy` / `strcat` chain into `AC60`, then `5AE4(AC60, 0, 0)`. */
    private fun say(s: String) {
        ds.strcpy(MESSAGE, s)
        dialogue(m, ds.cstr(MESSAGE), 0, 0)
    }
}
