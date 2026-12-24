package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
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
    internal var state: Int = 0
    internal var result: Int = 0

    private val ds = m.ds
    private val gfx = m.gfx

    /**
     * `602E..64FE`: the negotiation talk. Hides the pointer, draws [screen] (incl. [scouts]), computes the band,
     * weaker flag and opening state, then loops leader line (`6501`), menu (`4080`), player line (`4C92`), and
     * Withdraw / Go to War (`647E`) or 72-tick pause + [nextState] / [ally] (`623C`). Returns 0 (stays) or 0xFFFF
     * (entered, after [recallNavies]).
     */
    suspend fun GameScheduler.talk(): Int {
        m.cursor.push(false)
        screen()
        result = 0
        val gs = GameState(ds)
        val band = negoBand(gs.popularity, gs.unrest(p))
        val weaker = gs.weaker(legion, p)
        state = gs.opening(p)
        val d = MenuDesc(ds, NEGO_MENU)
        while (true) {
            val line = text.pick(ds, m.rng, state)
            trace += line
            dialogue(m, line, 0x0F, 0x22)
            val menu = gs.negoMenu(p, state)
            gs.writeNegoMenu(menu)
            gfx.targetBack()
            ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
            gfx.fill(0x0A, 0x97, 0x67, 0xC5)
            for (f in 4..7) gfx.sprite(tab[f], d.x1, d.y1)
            gfx.drawMenu(d, 0, m.assets)
            gfx.targetScreen()
            gfx.copyBack(8, 0x97, 0x6E, 0xC6)
            waiting = NegoWait.Menu
            var i: Int
            do {
                i = m.at(DebugPoint.Talk(p, legion, state)) { runMenu(m, d, 0) }
            } while (i == MENU_ESC)
            waiting = null
            val code = menu.codes[i]
            val a = ds.negoAction(code)
            dialogue(m, ds.cstr(ds.u16(NEGO_LINES + 2 * code)), 9, 0x22)
            if (a <= 1) {
                if (a == 0) {
                    pause(m, 72)
                    outcome = "withdraw"
                    result = 0
                } else if (with(hooks) { landBattle(m, p, legion, 0xFF) }) {
                    gs.occupy(p)
                    result = 0xFFFF
                    outcome = "war, won"
                } else {
                    result = 0
                    outcome = "war, lost"
                }
                break
            }
            pause(m, 72)
            state = gs.nextState(p, code, band, weaker)
            if (state == 2) {
                gs.ally(p, i)
                val allyLine = text.pick(ds, m.rng, 2)
                trace += allyLine
                dialogue(m, allyLine, 0x0F, 0x22)
                blankLines(m, 1)
                waiting = NegoWait.Click
                continuePrompt(m)
                waiting = null
                if (p != 2) {
                    result = 0xFFFF
                    outcome = "ally"
                    break
                }
                banquet()
            } else if (ending()) {
                break
            }
        }
        if (result != 0) gs.recallNavies(p)
        m.cursor.pop()
        return result
    }

    /** `62CC..6341`: Cleopatra's banquet (after `62C9`'s alliance prompt), then state 15. */
    internal suspend fun GameScheduler.banquet() {
        m.playSong(8)
        gfx.sprite(love2[2], 0, 0)
        ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
        gfx.fill(8, 0x97, 0x6B, 0xC6)
        dialogue(m, ds.cstr(BANQUET), 0, 0)
        blankLines(m, 1)
        dialogue(m, ds.cstr(TARRY), 0, 0)
        blankLines(m, 1)
        waiting = NegoWait.Click
        continuePrompt(m)
        waiting = null
        gfx.sprite(love2[1], 0, 0)
        gfx.sprite(love2[0], 8, 0x4F)
        state = 15
    }

    /** `6348..6366`: Cleopatra's post-banquet endings (17..19 guards, 21 barge, 22 leave); closes on any ending. */
    internal suspend fun GameScheduler.ending(): Boolean {
        if (p != 2) return false
        when (state) {
            17, 18, 19 -> guards()
            21 -> barge()
            22 -> Unit
            else -> return false
        }
        close()
        return true
    }

    /** `636C..63AD`: Cleopatra's dismissal, 144-tick pause, guards text (`4D0C`) and click prompt. */
    internal suspend fun GameScheduler.guards() {
        val line = text.pick(ds, m.rng, state)
        trace += line
        dialogue(m, line, 0x0F, 0x22)
        blankLines(m, 1)
        pause(m, 144)
        dialogue(m, ds.cstr(GUARDS), 0, 0)
        waiting = NegoWait.Click
        continuePrompt(m)
        waiting = null
    }

    /** `6458..647C`: stops song 8 and ends with the alliance intact. */
    private fun close() {
        m.stopSong()
        result = 0xFFFF
        outcome = "ally"
    }

    /** `63B0..6455` (Q-GALLERY-02): dinner animation, portrait cleared, footer `[3E40]`, then blink loop until key or click. */
    internal suspend fun GameScheduler.barge() {
        blankLines(m, 2)
        ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
        gfx.fill(8, 0x97, 0x6B, 0xC6)
        dinner()
        pause(m, 144)
        ds.w16(FILL_COLOUR, ds.u16(GROUND_COLOUR))
        gfx.fill(8, 0x4F, 0x69, 0x92)
        gfx.sprite(love2[2], 0, 0)
        ds.w16(TEXT_COLOUR, 4)
        gfx.textCentred(ds.cstr(ds.u16(FOOTER)), 0xD4, 0xB8)
        gfx.saveToBack(0, 0, 0x13F, 0xC7)
        waiting = NegoWait.Key
        m.mouse.poll()
        blink()
        while (ds.u16(MouseDriver.BUTTONS) == 0) {
            nextTick()
            if (m.keyboard.read() != 0) break
            m.mouse.poll()
            if (m.timer.elapsed0() > 72) {
                m.timer.mark0()
                if (m.rng.next(12) < 2) blink()
            }
        }
        waiting = null
        gfx.targetScreen()
    }

    /** `654B`: LOVE2 frame 3 at (0,0), 9-tick skippable pause, restore the top strip from the back buffer. */
    internal suspend fun GameScheduler.blink() {
        gfx.sprite(love2[3], 0, 0)
        pause(m, 9)
        gfx.copyBack(0, 0, 0x13F, 0x3F)
    }

    /** `4852`: the barge dinner animation — LOVE1 opening, 72-tick pause, 13 + 15 frames paced by [loveFrame]. */
    internal suspend fun GameScheduler.dinner() {
        gfx.targetBack()
        gfx.sprite(love1[0], 0, 0)
        gfx.sprite(love1[1], 0xE0, 0)
        gfx.sprite(love1[2], ds.u8(LOVE_X), 0)
        gfx.targetScreen()
        gfx.copyBack(0, 0, 0x13F, 0x3F)
        pause(m, 72)
        for (j in 0..12) {
            m.timer.mark0()
            gfx.sprite(love1[3 + j], 0x55, 3)
            loveFrame(j)
        }
        for (k in 13..27) {
            m.timer.mark0()
            loveFrame(k)
        }
    }

    /** `48EF(k)`: redraws LOVE1 frame 1 & 2 at `LOVE_X[k]` when non-zero, then waits unskippably until `elapsed0 >= 14`. */
    private suspend fun GameScheduler.loveFrame(k: Int) {
        val x = ds.u8(LOVE_X + k)
        if (x != 0) {
            gfx.targetBack()
            gfx.sprite(love1[1], 0xE0, 0)
            gfx.sprite(love1[2], x, 0)
            gfx.targetScreen()
            gfx.copyBack(0xE0, 0, 0x13F, 0x3F)
        }
        while (m.timer.elapsed0() < 14) nextTick()
    }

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
