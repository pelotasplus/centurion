package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.Font
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

/** Widest line in the panel (`5B78`). */
private const val LINE_WIDTH = 0xBA

/** Panel text column and the rows it scrolls within (`5B8B..5BBB`). */
private const val PANEL_X1 = 0x78
private const val PANEL_X2 = 0x131
private const val PANEL_TOP = 0x56
private const val PANEL_BOTTOM = 0xBE

/**
 * `5B57..5C15`: `strtok` words (" ") packed into lines of at most [LINE_WIDTH] px, each word followed by a space. A
 * line is flushed when the next word does not fit or the words run out; a flushed line may be empty.
 */
internal fun dialogueLines(font: Font, s: String): List<String> {
    val words = s.split(' ').filter { it.isNotEmpty() }.iterator()
    val lines = mutableListOf<String>()
    var line = ""
    while (true) {
        val word = if (words.hasNext()) words.next() else null
        if (word == null || TextLayout.measure(font, word) + TextLayout.measure(font, line) > LINE_WIDTH) {
            lines += line
            line = ""
        }
        if (word == null) return lines
        line += "$word "
    }
}

/** `5B13..5B54`: [text] cut to 0xFE chars inside [quote]s, or to 0x100 chars without one. */
internal fun dialogueText(text: String, quote: Int): String =
    if (quote != 0) quote.toChar().let { q -> "$q${text.take(0xFE)}$q" } else text.take(0x100)

/**
 * `5AE4(text, colour, quote)`: wraps [text] (in [quote] when non-zero) into the tablet at x 0x78 from `TEXT_Y`,
 * scrolling the panel up one line when a line would pass y 0xBE.
 */
fun dialogue(m: GameMachine, text: String, colour: Int, quote: Int) {
    val ds = m.ds
    val gfx = m.gfx
    val lh = (ds.u16(FONT_H) and 0xFF) + ds.u8(FONT_L) - 1
    ds.w16(TEXT_COLOUR, colour)
    ds.w16(SCROLL_Y, lh + PANEL_TOP)
    if (quote != 0) ds.w8(QUOTE, quote)
    for (line in dialogueLines(gfx.font(), dialogueText(text, quote))) {
        if (ds.u16(TEXT_Y) + lh > PANEL_BOTTOM) {
            gfx.copyWithin(
                ds.s16(SCROLL_RECT), ds.u16(SCROLL_Y), ds.s16(SCROLL_RECT + 4), ds.s16(SCROLL_RECT + 6),
                PANEL_X1, PANEL_TOP,
            )
            ds.w16(TEXT_Y, ds.u16(TEXT_Y) - lh)
            ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
            gfx.fill(PANEL_X1, ds.u16(TEXT_Y), PANEL_X2, ds.u16(TEXT_Y) + lh)
        }
        gfx.text(line, PANEL_X1, ds.u16(TEXT_Y))
        ds.w16(TEXT_Y, ds.u16(TEXT_Y) + lh)
    }
}

/** `5AC2(n)`: [n] empty lines. */
fun blankLines(m: GameMachine, n: Int) = repeat(n) { dialogue(m, m.ds.cstr(EMPTY_TEXT), 0, 0) }

/** `7CB2`: the footer in colour 4 at (0xD4, 0xB7) until a click, then redrawn in `PROMPT_ERASE`. */
suspend fun GameScheduler.continuePrompt(m: GameMachine) {
    val ds = m.ds
    ds.w16(TEXT_COLOUR, 4)
    m.gfx.textCentred(ds.cstr(ds.u16(FOOTER)), 0xD4, 0xB7)
    waitClick(m)
    ds.w16(TEXT_COLOUR, ds.u16(PROMPT_ERASE))
    m.gfx.textCentred(ds.cstr(ds.u16(FOOTER)), 0xD4, 0xB7)
}
