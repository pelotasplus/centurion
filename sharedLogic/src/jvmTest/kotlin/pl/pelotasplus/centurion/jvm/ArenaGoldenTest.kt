package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.ShowAssets
import pl.pelotasplus.centurion.arena.fighterState
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.fighterY
import pl.pelotasplus.centurion.arena.loadFighters
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterState
import pl.pelotasplus.centurion.arena.setFighterX
import pl.pelotasplus.centurion.arena.setFighterY
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.ROMAN_BUF
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The 11 goldens of the gladiator show, and the 3 dumps of video memory behind them, against [ArenaRenderer]'s pictures:
 * all 320x200 pixels, drawn from the DS dump of the same moment. Provenance is in `golden/README.md`;
 * `ArenaGoldenProvenanceTest` checks the files themselves.
 */
class ArenaGoldenTest {
    /** A dump's state on a machine of its own, with the show's pictures. */
    private class Scene(val m: GameMachine) {
        val ds: DsImage = m.ds
        val gfx: Gfx = m.gfx
        val a: ShowAssets = loadShow(m)

        /** The six men on the cards: the routine's stack array (`ov3:B3EB`, `[BP - 0Eh]`). */
        fun cards() = (CARDS until CARDS + 6).map(ds::u8)

        fun drawCards(mine: Boolean, men: List<Int> = cards()) {
            ArenaRenderer.drawBackground(gfx, a)
            men.forEachIndexed { slot, man -> ArenaRenderer.drawCard(gfx, a, mine, man, slot) }
        }

        fun drawBout() {
            ArenaRenderer.drawArena(gfx, a)
            ArenaRenderer.drawFighters(gfx, a, loadFighters(m))
            ArenaRenderer.drawHp(gfx, player = true)
            ArenaRenderer.drawHp(gfx, player = false)
            ArenaRenderer.drawCrowdBox(gfx)
            ArenaRenderer.drawCrowd(gfx)
        }

        fun drawVote() {
            ArenaRenderer.drawThumbs(gfx, a)
            ArenaRenderer.drawCrowd(gfx)
            box(0x800E)
        }

        /** The live box with the text at [text]; it stays up, waiting for a click. */
        fun box(text: Int) {
            m.start { messageBox(m, ds.cstr(text)) }
            m.tick()
        }

        /** The pointer where the dump has it, on top of all else. */
        fun pointer() = gfx.sprite(m.assets.init[0], ds.s16(SoftwareCursor.X), ds.s16(SoftwareCursor.Y))
    }

    /** Null without the data or the RE repo; with them, a missing dump fails. */
    private fun scene(path: String): Scene? {
        val ready = readyOrSkip() ?: return null
        val ds = capture("$path.bin") ?: return null
        // Some dumps have the pointer shown, and no picture of what is under it: hidden, nothing restores that.
        ds.w16(SoftwareCursor.VISIBLE, 0)
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        m.display.dac.loadCmap(m.assets.cmap)
        return Scene(m)
    }

    /** Draws on [path]'s state, then compares the screen with [golden] and, index by index, with the dump [vga]. */
    private fun check(golden: String, path: String, vga: String? = null, draw: Scene.() -> Unit) {
        val s = scene(path) ?: return
        s.draw()
        if (vga != null) {
            val dump = assertNotNull(vgaDump(vga))
            val drawn = s.m.display.screen.pixels
            val different = dump.indices.filter { dump[it] != drawn[it] }.map { it % 320 to it / 320 }
            assertEquals(emptyList(), different.take(20), "$golden: ${different.size} indices differ")
            println("$golden: %,d indices equal".format(dump.size))
        }
        s.m.checkGolden(golden, s.m.display.screen)
    }

    @Test
    fun title() = check("arena-title", "slice17/panels/arena-title") { ArenaRenderer.drawTitle(gfx, a) }

    @Test
    fun twoGladiators() = check("arena-two-gladiators", "slice19/amph/after-poor-buy") {
        ArenaRenderer.drawTitle(gfx, a)
        box(0x7CC2)
    }

    @Test
    fun buyCards() = check("arena-buy-cards", "slice17/panels/arena-buy-cards", "slice17/panels/arena-buy-cards") {
        drawCards(mine = true)
    }

    @Test
    fun buy() = check("arena-buy", "slice17/panels/arena-buy") {
        drawCards(mine = true)
        box(0x7CE4)
    }

    /** Slot 0 of the dump is already the cat of the next screen; this one still shows man 4. */
    @Test
    fun training() = check("arena-training", "slice18/panels/arena-training") {
        assertEquals(12, cards()[0])
        drawCards(mine = true, listOf(4) + cards().drop(1))
        gfx.drawMenu(MenuDesc(ds, 0x7CB0), 1, m.assets)
        pointer()
    }

    @Test
    fun pickCards() = check("arena-pick-cards", "slice17/panels/arena-pick-cards", "slice17/panels/arena-pick-cards") {
        drawCards(mine = false)
        pointer()
    }

    @Test
    fun pick() = check("arena-pick", "slice17/panels/arena-pick") {
        drawCards(mine = false)
        box(0x7D59)
    }

    @Test
    fun versus() = check("arena-versus", "slice16/panels/versus") {
        ArenaRenderer.drawVersus(gfx, a)
        assertEquals("", ds.cstr(0x7BC6))
        box(0x7BC6)
    }

    @Test
    fun bout() = check("arena-bout", "slice16/panels/bout", "slice16/panels/bout") { drawBout() }

    /** The dump's states are past the last drawn frame, which was 12 and 11. */
    @Test
    fun thumbs() = check("arena-thumbs", "slice16/panels/thumbs") {
        ds.setFighterState(ARENA_P, 12)
        ds.setFighterState(ARENA_O, 11)
        drawBout()
        drawVote()
    }

    /** Here `thumbs-last.bin` holds the last drawn frame (`ov3:C25A`): O is in its dead state, on top of P. */
    @Test
    fun thumbsCrowd() = check("arena-thumbs-crowd", "slice17/panels/thumbs") {
        val last = assertNotNull(capture("slice17/panels/thumbs-last.bin"))
        for (f in listOf(ARENA_P, ARENA_O)) {
            ds.setFighterState(f, last.fighterState(f))
            ds.setFighterX(f, last.fighterX(f))
            ds.setFighterY(f, last.fighterY(f))
        }
        drawBout()
        drawVote()
    }

    /** The text colour, `DS:9B69`, is only read; the caller sets it. */
    @Test
    fun drawingWritesOnlyColoursAndTheRomanBuffer() {
        val s = scene("slice16/panels/bout") ?: return
        val fighters = loadFighters(s.m)
        // Values that a write of the usual colour, or of a clamped bar, would change; each is drawn as it is.
        s.ds.w16(TEXT_COLOUR, 7)
        for (f in listOf(ARENA_P, ARENA_O)) s.ds.setFighterHp(f, -1)
        s.ds.w16(ARENA_CROWD, 31)
        val scratch = setOf(FILL_COLOUR, FILL_COLOUR + 1)
        val roman = (ROMAN_BUF..0xC07E).toSet()
        fun writes(name: String, allowed: Set<Int>, draw: ArenaRenderer.() -> Unit) {
            s.ds.w16(FILL_COLOUR, 0x7777)
            val before = s.ds.bytes.copyOf()
            ArenaRenderer.draw()
            val changed = before.indices.filter { before[it] != s.ds.bytes[it] }
            assertEquals(emptyList(), changed.filter { it !in allowed }.map { "%04X".format(it) }, name)
        }
        writes("title", scratch) { drawTitle(s.gfx, s.a) }
        writes("background", scratch) { drawBackground(s.gfx, s.a) }
        for (man in 0..12) for (mine in listOf(true, false)) {
            if (man < 10 || !mine) writes("card $man", roman) { drawCard(s.gfx, s.a, mine, man, man % 6) }
        }
        writes("versus", scratch + roman) { drawVersus(s.gfx, s.a) }
        writes("arena", scratch) { drawArena(s.gfx, s.a) }
        writes("fighters", scratch) { drawFighters(s.gfx, s.a, fighters) }
        for (player in listOf(true, false)) writes("hp", scratch) { drawHp(s.gfx, player) }
        writes("crowd box", scratch) { drawCrowdBox(s.gfx) }
        writes("crowd", scratch) { drawCrowd(s.gfx) }
        writes("thumbs", scratch) { drawThumbs(s.gfx, s.a) }
    }

    /** `golden/arena-*.png` are the ones above. */
    @Test
    fun everyArenaGoldenIsCompared() {
        val files = File(System.getProperty("centurion.golden.dir") ?: "golden").list().orEmpty().filter { it.startsWith("arena-") }
        val compared = listOf(
            "title", "two-gladiators", "buy-cards", "buy", "training", "pick-cards", "pick", "versus", "bout", "thumbs", "thumbs-crowd",
        )
        assertEquals(compared.map { "arena-$it.png" }.sorted(), files.sorted())
    }

    private companion object {
        const val CARDS = 0xCB9A
    }
}
