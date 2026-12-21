package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PROMPT_ERASE
import pl.pelotasplus.centurion.strategic.QUOTE
import pl.pelotasplus.centurion.strategic.SCROLL_RECT
import pl.pelotasplus.centurion.strategic.SCROLL_Y
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.TEXT_Y
import pl.pelotasplus.centurion.strategic.blankLines
import pl.pelotasplus.centurion.strategic.continuePrompt
import pl.pelotasplus.centurion.strategic.dialogue
import pl.pelotasplus.centurion.strategic.dialogueLines
import pl.pelotasplus.centurion.strategic.dialogueText
import pl.pelotasplus.centurion.text.Font
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `5AE4` dialogue panel, `5AC2`, `7CB2` and `32E2` on the handoff DS and font. Line vectors are read off the captures named. */
class DialogueTest {
    private fun machine(): GameMachine? = mapHandoff()?.m

    private fun font(): Font? = machine()?.gfx?.font()

    @Test
    fun wrapScouts() {
        val f = font() ?: return
        // slice11/08.
        assertEquals(
            listOf(
                "Your scouts return from the rugged ",
                "mountains of Armenia to report that the ",
                "region is largely unpopulated. But ",
                "Armenian forces meet your troops soon ",
                "after penetrating the border. ",
            ),
            dialogueLines(
                f,
                "Your scouts return from the rugged mountains of Armenia to report that the region is largely " +
                    "unpopulated.  But Armenian forces meet your troops soon after penetrating the border.",
            ),
        )
        assertEquals(
            listOf("The wealth of Armenia is unremarkable, ", "the army is strong and the soldiers are ", "known for their tenacity. "),
            dialogueLines(f, "The wealth of Armenia is unremarkable, the army is strong and the soldiers are known for their tenacity."),
        )
    }

    @Test
    fun wrapQuoted() {
        val f = font() ?: return
        // slice11/09, 10; strtok drops the double space.
        assertEquals(
            listOf("\"Hail, commander. You wish to have ", "council?\" "),
            dialogueLines(f, dialogueText("Hail, commander.  You wish to have council?", '"'.code)),
        )
        assertEquals(
            listOf("\"Your courage and wisdom are ", "legendary.\" "),
            dialogueLines(f, dialogueText("Your courage and wisdom are legendary.", '"'.code)),
        )
        assertEquals(
            listOf("Bertonus, the leader of Armenia, offers ", "a greeting: "),
            dialogueLines(f, "Bertonus, the leader of Armenia, offers a greeting:"),
        )
    }

    @Test
    fun wrapAegyptus() {
        val f = font() ?: return
        // slice20/19.
        assertEquals(
            listOf(
                "You arrive in Alexandria, the fabulous ",
                "capital city of the Aegyptian Empire and ",
                "home to the beautiful and legendary ",
                "Queen Cleopatra. ",
            ),
            dialogueLines(
                f,
                "You arrive in Alexandria, the fabulous capital city of the Aegyptian Empire and home to the beautiful and " +
                    "legendary Queen Cleopatra.",
            ),
        )
        assertEquals(
            listOf("The wealth of Aegyptus is ordinary, the ", "army is strong and the soldiers are ", "known for their tenacity. "),
            dialogueLines(f, "The wealth of Aegyptus is ordinary, the army is strong and the soldiers are known for their tenacity."),
        )
    }

    @Test
    fun blankAndLongWord() {
        val m = machine() ?: return
        val f = m.gfx.font()
        assertEquals(listOf(""), dialogueLines(f, ""))
        val w = "m".repeat(60)
        assertEquals(listOf("", "$w "), dialogueLines(f, w))
        assertEquals("", m.ds.cstr(EMPTY_TEXT))
        // 3E6C / 3E6E / 3E70: strtok's separators and the appended space.
        listOf(0x3E6C, 0x3E6E, 0x3E70).forEach { assertEquals(" ", m.ds.cstr(it)) }
    }

    @Test
    fun dialogueDsWrites() {
        val m = machine() ?: return
        val ds = m.ds
        assertEquals(listOf(0x78, 0x56, 0x131, 0xBE), List(4) { ds.s16(SCROLL_RECT + 2 * it) })
        ds.w16(TEXT_Y, 0x56)
        val before = m.display.target.pixels.copyOf()
        dialogue(m, "x", 9, 0x22)
        assertEquals(9, ds.u16(TEXT_COLOUR))
        assertEquals(0x22, ds.u8(QUOTE))
        assertEquals(0x60, ds.u16(SCROLL_Y))
        assertEquals(0x60, ds.u16(TEXT_Y))
        val changed = changedPixels(before, m.display.target.pixels)
        assertTrue(changed.isNotEmpty())
        changed.forEach { (x, y) -> assertTrue(x in 120..305 && y in 86..95, "($x,$y)") }
    }

    @Test
    fun scrollKeepsInside() {
        val m = machine() ?: return
        val ds = m.ds
        val fb = m.display.target
        ds.w16(TEXT_Y, 0x56)
        val start = fb.pixels.copyOf()
        val ys = (1..12).map { i ->
            if (i == 11) {
                // The first line's rows now hold what the second line's rows held, within the panel's x 120..305.
                val second = panel(fb.pixels, 96..105)
                dialogue(m, "w$i", 0, 0)
                assertEquals(second, panel(fb.pixels, 86..95))
            } else {
                dialogue(m, "w$i", 0, 0)
            }
            ds.u16(TEXT_Y)
        }
        assertEquals((96..186 step 10).toList() + listOf(186, 186), ys)
        changedPixels(start, fb.pixels).forEach { (x, y) -> assertTrue(x in 120..305 && y in 86..190, "($x,$y)") }
        // The freshly erased bottom row uses u16(PANEL_COLOUR) (5BA3).
        val panelColour = ds.u16(PANEL_COLOUR) and 0xFF
        assertEquals(panelColour, fb.get(250, 180))

        // Poking SCROLL_RECT+4 (x2) to 0xC0 leaves columns > 0xC0 unscrolled, and PANEL_COLOUR is read from DS.
        ds.w16(SCROLL_RECT + 4, 0xC0)
        ds.w16(PANEL_COLOUR, 0x33)
        fb.set(0xC0, 86, 0x55)
        fb.set(0xC1, 86, 0x55)
        fb.set(0xC0, 96, 0x44)
        fb.set(0xC1, 96, 0x44)
        fb.set(250, 180, 0x22)
        dialogue(m, "w13", 0, 0)
        assertEquals(0x44, fb.get(0xC0, 86))
        assertEquals(0x55, fb.get(0xC1, 86))
        assertEquals(0x33, fb.get(250, 180))
    }

    @Test
    fun truncates() {
        val m = machine() ?: return
        val f = m.gfx.font()
        val long = "a ".repeat(300)
        val plain = dialogueLines(f, dialogueText(long, 0)).joinToString("")
        assertEquals(256, plain.length)
        assertEquals(128, plain.split(' ').count { it == "a" })
        val quoted = dialogueLines(f, dialogueText(long, '"'.code)).joinToString("").split(' ').filter { it.isNotEmpty() }
        assertEquals(listOf("\"a") + List(126) { "a" } + "\"", quoted)
        // The panel advances one line per wrapped line.
        val lines = dialogueLines(f, dialogueText(long, 0)).size
        m.ds.w16(TEXT_Y, 0x56)
        dialogue(m, long, 0, 0)
        assertEquals(0x56 + 10 * lines, m.ds.u16(TEXT_Y))
    }

    @Test
    fun blankLinesAdvance() {
        val m = machine() ?: return
        m.ds.w16(TEXT_Y, 0x56)
        blankLines(m, 3)
        assertEquals(0x56 + 30, m.ds.u16(TEXT_Y))
    }

    @Test
    fun continuePrompt() = prompt(noMouse = false, "Click to continue")

    @Test
    fun continuePromptNoMouse() = prompt(noMouse = true, "Hit any key to continue")

    private fun prompt(noMouse: Boolean, footer: String) {
        var before: ByteArray? = null
        var done = false
        val r = mapHandoff(noMouse) {
            before = it.m.display.screen.pixels.copyOf()
            continuePrompt(it.m)
            done = true
        } ?: return
        val m = r.m
        if (noMouse) assertEquals(footer, m.ds.cstr(0x3E16))
        val region = 170..199
        // Waiting: the pre-prompt screen with the footer in colour 4 centred at (212, 183).
        val drawn = render(m, before!!, footer, 4)
        assertFalse(rows(before, region).contentEquals(rows(drawn, region)))
        assertContentEquals(rows(drawn, region), rows(m.display.screen.pixels, region))
        assertFalse(done)
        m.post(if (noMouse) GameAction.Char(' '.code) else GameAction.PointerButton(1, true))
        if (!noMouse) m.post(GameAction.PointerButton(1, false))
        repeat(5) { m.tick() }
        assertTrue(done)
        // After the click: redrawn over itself in PROMPT_ERASE (0x10C, set by ov1:B18A).
        assertEquals(0x10C, m.ds.u16(PROMPT_ERASE))
        assertContentEquals(rows(render(m, drawn, footer, 0x10C), region), rows(m.display.screen.pixels, region))
    }

    @Test
    fun dropShadow() {
        val m = machine() ?: return
        val fb = m.display.target
        fb.fill(0, 0, 319, 199, 0x55)
        m.gfx.dropShadow(8, 79, 103, 144)
        val want = HashMap<Pair<Int, Int>, Int>()
        for (x in 9..104) want[x to 145] = 0
        for (y in 80..145) want[104 to y] = 0
        for (x in 10..105) want[x to 146] = 8
        for (y in 81..146) want[105 to y] = 8
        for (y in 0 until 200) for (x in 0 until 320) assertEquals(want[x to y] ?: 0x55, fb.get(x, y), "($x,$y)")
        assertEquals(8, m.ds.u16(0x9AFA))
    }

    /** [footer] drawn by 8BE4 at (0xD4, 0xB7) in [colour] over [base]. */
    private fun render(m: GameMachine, base: ByteArray, footer: String, colour: Int): ByteArray {
        val ds = DsImage(m.ds.bytes.copyOf()).also { it.w16(TEXT_COLOUR, colour) }
        val d = Display()
        base.copyInto(d.screen.pixels)
        Gfx(ds, d, m.tables).textCentred(footer, 0xD4, 0xB7)
        return d.screen.pixels
    }

    private fun panel(px: ByteArray, ys: IntRange) = ys.map { y -> (120..305).map { px[y * 320 + it] } }

    private fun rows(px: ByteArray, ys: IntRange) = px.copyOfRange(ys.first * 320, (ys.last + 1) * 320)

    private fun changedPixels(a: ByteArray, b: ByteArray) =
        a.indices.filter { a[it] != b[it] }.map { it % 320 to it / 320 }
}
