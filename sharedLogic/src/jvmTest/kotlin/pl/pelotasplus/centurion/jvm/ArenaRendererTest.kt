package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_BTM_POS
import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.BOUTS_WON_TEXT
import pl.pelotasplus.centurion.arena.CAT
import pl.pelotasplus.centurion.arena.FighterSprites
import pl.pelotasplus.centurion.arena.GLADIATORS
import pl.pelotasplus.centurion.arena.SHOW_LINES
import pl.pelotasplus.centurion.arena.SHOW_SPRITES
import pl.pelotasplus.centurion.arena.ShowAssets
import pl.pelotasplus.centurion.arena.setFighterDead
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterState
import pl.pelotasplus.centurion.arena.setFighterTable
import pl.pelotasplus.centurion.arena.setFighterX
import pl.pelotasplus.centurion.arena.setFighterY
import pl.pelotasplus.centurion.arena.setManBody
import pl.pelotasplus.centurion.arena.setManGeneration
import pl.pelotasplus.centurion.arena.setManPersonality
import pl.pelotasplus.centurion.arena.setManWon
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.ROMAN_BUF
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** [ArenaRenderer]: what the goldens of [ArenaGoldenTest] leave open, worked out from the listing on made-up pictures. */
class ArenaRendererTest {
    private fun raw(w: Int, h: Int, colour: Int) =
        Picture(w, h, 0, 0, -1, 0, ByteArray(w * h) { colour.toByte() }, usesPaletteTable = false)

    /** SHOW n is colour 60h + n, ARENA n 70h + n, P's sprites 80h + n, O's 90h + n; every glyph is one pixel, 1 wide. */
    private class Scene(val ds: DsImage, val gfx: Gfx, val a: ShowAssets, val f: FighterSprites) {
        val screen get() = gfx.display.screen
        val back get() = gfx.display.back
    }

    private fun scene(): Scene {
        val ds = DsImage()
        fun words(at: Int, vararg v: Int) = v.forEachIndexed { i, w -> ds.w16(at + 2 * i, w) }
        words(CLIP_RECT, 0, 0, 319, 199)
        ds.w16(0x9B24, 0xFFFF)
        ds.w16(0x9B26, 2)
        ds.w16(PANEL_COLOUR, 0x1A)
        ds.w16(TEXT_COLOUR, 0x0F)
        words(ARENA_BTM_POS, 0, 126)
        words(FontLoader.FONT0_DESCRIPTOR_DS, 0x200, 0x280, 0x1000)
        ds.w8(FontLoader.FONT0_DESCRIPTOR_DS + 6, 1)
        for (c in 0 until 96) { ds.w8(0x200 + c, 1); ds.w8(0x1000 + c, 0x80) }
        // 6738's tables: hundreds, tens, units.
        for ((table, digits) in listOf(0x4F82 to "CDM", 0x4F6E to "XLC", 0x4F5A to "IVX")) {
            val (one, five, ten) = digits.toList()
            for (n in 0..9) {
                val text = when (n) { 4 -> "$one$five"; 9 -> "$one$ten"; else -> (if (n > 4) "$five" else "") + "$one".repeat(n % 5) }
                val at = 0x3000 + (table and 0xFF) * 8 + 8 * n
                ds.w16(table + 2 * n, at)
                ds.strcpy(at, text)
            }
        }
        val gfx = Gfx(ds, Display(), PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } }))
        gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        return Scene(
            ds, gfx,
            ShowAssets(raw(320, 200, 0x50), raw(320, 74, 0x51), List(7) { raw(2, 2, 0x60 + it) }, List(4) { raw(3, 3, 0x70 + it) }),
            FighterSprites(List(12) { raw(4, 4, 0x80 + it) }, List(12) { raw(4, 4, 0x90 + it) }),
        )
    }

    private fun Framebuffer.row(y: Int, xs: IntRange) = xs.map { get(it, y) }

    private fun Framebuffer.inked(colour: Int) =
        pixels.indices.filter { pixels[it] == colour.toByte() }.map { it % 320 to it / 320 }

    /** The original never draws a fallen man: `B8BF` and `B9E0` end the bout first. Nothing is drawn, not even the floor. */
    @Test
    fun aFallenManCannotBeDrawn() {
        for (fallen in listOf(ARENA_P, ARENA_O)) {
            val s = scene()
            for (f in listOf(ARENA_P, ARENA_O)) {
                s.ds.setFighterTable(f, 0x2000) // the entry of FFh is sprite 0 here
                s.ds.setFighterState(f, if (f == fallen) 0xFF else 0)
            }
            assertFailsWith<IllegalStateException> { ArenaRenderer.drawFighters(s.gfx, s.a, s.f) }
            assertEquals(0, s.back.pixels.count { it != 0.toByte() })
            assertSame(s.screen, s.gfx.display.target)
        }
    }

    // ------------------------------------------------------------------ bars

    /** Rows BC..C1 only. The empty part starts on the last column of the red one. */
    private fun Scene.hp(player: Boolean, hp: Int, width: Int = 0x81): Int {
        screen.pixels.fill(0)
        ds.setFighterHp(if (player) ARENA_P else ARENA_O, hp)
        // The other man's points do not matter.
        ds.setFighterHp(if (player) ARENA_O else ARENA_P, 77)
        ArenaRenderer.drawHp(gfx, player)
        val all = screen.pixels.indices.filter { screen.pixels[it] != 0.toByte() }
        assertEquals(6 * width, all.size, "hp $hp: pixels")
        assertEquals(listOf(0xBC, 0xC1), listOf(all.first() / 320, all.last() / 320))
        for (y in 0xBD..0xC1) assertEquals(screen.row(0xBC, 0..319), screen.row(y, 0..319))
        return screen.row(0xBC, 0..319).count { it == 4 }
    }

    /** `ov3:C317..C328`: signed, never below 0, a quotient cut off: 10 is 25.6, 49 is 125.4. */
    @Test
    fun hpIsSignedAndCutOff() {
        val s = scene()
        for (player in listOf(true, false)) {
            for ((hp, red) in listOf(0 to 0, -1 to 0, -128 to 0, 1 to 2, 10 to 25, 49 to 125, 50 to 128)) {
                assertEquals(red, s.hp(player, hp), "player $player, hp $hp")
            }
        }
    }

    /** `ov3:C338..C372`. */
    @Test
    fun hpBarsGrowFromTheOuterEdges() {
        val s = scene()
        s.hp(player = false, 10)
        assertEquals(List(25) { 4 } + List(0x81 - 25) { 0x36 } + 0, s.screen.row(0xBC, 0..0x81))
        s.hp(player = true, 10)
        assertEquals(listOf(0) + List(0x81 - 25) { 0x36 } + List(25) { 4 }, s.screen.row(0xBC, 0xBE..0x13F))
    }

    /** Past 50 the corners are swapped (`017f:7E74`): the empty part goes over the end of the red one. */
    @Test
    fun hpAboveFiftyTurnsTheEmptyPartRound() {
        val s = scene()
        assertEquals(128, s.hp(player = false, 60, width = 154))
        assertEquals(List(128) { 4 } + List(26) { 0x36 } + 0, s.screen.row(0xBC, 0..154))
        assertEquals(128, s.hp(player = true, 60, width = 154))
        assertEquals(listOf(0) + List(26) { 0x36 } + List(128) { 4 }, s.screen.row(0xBC, 165..319))
    }

    /** `ov3:C307..C311`: `DS:9B26` picks the colour of the empty part. */
    @Test
    fun hpIsGreyWithoutVga() {
        val s = scene()
        s.ds.w16(0x9B26, 4)
        s.hp(player = false, 0)
        assertEquals(List(0x81) { 8 }, s.screen.row(0xBC, 0..0x80))
    }

    /** `ov3:C14D..C169`: 0..91h, cut off: 1 is 4.8. The panel colour starts on the white part's last column. */
    @Test
    fun crowdBarStaysInItsBox() {
        val s = scene()
        for ((crowd, white) in listOf(-1 to 0, -30 to 0, 0 to 0, 1 to 4, 15 to 72, 29 to 140, 30 to 0x91, 31 to 0x91, 60 to 0x91)) {
            s.screen.pixels.fill(0)
            s.ds.w16(ARENA_CROWD, crowd)
            ArenaRenderer.drawCrowd(s.gfx)
            // At its widest the bar ends at E3h, right of DDh, where the panel colour then starts and runs back.
            val end = 0x52 + white
            val columns = (0x52..319).map { x ->
                when {
                    x in minOf(end, 0xDD)..maxOf(end, 0xDD) -> 0x1A
                    x < end -> 0x0F
                    else -> 0
                }
            }
            for (y in 0x0D..0x11) assertEquals(columns, s.screen.row(y, 0x52..319), "crowd $crowd, row $y")
            assertEquals(5 * columns.count { it != 0 }, s.screen.pixels.count { it != 0.toByte() }, "crowd $crowd")
        }
    }

    // ------------------------------------------------------------------ fighters

    private fun Scene.fighters(oState: Int, oDead: Int, pState: Int = 2, pDead: Int = 9) {
        for ((f, table) in listOf(ARENA_P to 0x7ED8, ARENA_O to 0x7F50)) {
            ds.setFighterTable(f, table)
            // Byte 2 of an entry; the other three would pick another sprite.
            for (n in 0..11) { ds.w16(table + 4 * n, 0x0B0B); ds.w8(table + 4 * n + 2, 11 - n); ds.w8(table + 4 * n + 3, 10) }
        }
        ds.setFighterState(ARENA_P, pState); ds.setFighterDead(ARENA_P, pDead)
        ds.setFighterState(ARENA_O, oState); ds.setFighterDead(ARENA_O, oDead)
        ds.setFighterX(ARENA_P, 100); ds.setFighterY(ARENA_P, 150)
        ds.setFighterX(ARENA_O, 102); ds.setFighterY(ARENA_O, 150)
        ArenaRenderer.drawFighters(gfx, a, f)
    }

    /** `ov3:C1E9..C242`: P is on top, but not of a dead O; that P is dead changes nothing. */
    @Test
    fun aDeadOpponentLiesOnTop() {
        val p = 0x80 + 9
        val s = scene()
        s.fighters(oState = 5, oDead = 7)
        assertEquals(listOf(p, p, p, p, 0x96, 0x96), s.screen.row(150, 100..105))
        s.fighters(oState = 7, oDead = 7)
        assertEquals(listOf(p, p, 0x94, 0x94, 0x94, 0x94), s.screen.row(150, 100..105))
        s.fighters(oState = 5, oDead = 7, pDead = 2)
        assertEquals(listOf(p, p, p, p, 0x96, 0x96), s.screen.row(150, 100..105))
    }

    /** `ov3:C200`, `C211`: x is signed. `C248..C257`: only rows 7E..B9 reach the screen, which is then the target. */
    @Test
    fun fightersAreCopiedInTheirRowsOnly() {
        val s = scene()
        s.ds.setFighterX(ARENA_P, 0)
        s.fighters(oState = 5, oDead = 7)
        s.ds.setFighterX(ARENA_O, -2)
        s.ds.setFighterY(ARENA_P, 0xB8)
        ArenaRenderer.drawFighters(s.gfx, s.a, s.f)
        assertSame(s.screen, s.gfx.display.target)
        assertEquals(listOf(0x96, 0x96, 0x51), s.screen.row(150, 0..2))
        // The men of the frame before are gone.
        assertEquals(List(10) { 0x51 }, s.screen.row(150, 98..107))
        assertEquals(listOf(0, 0x51, 0x89, 0x89, 0), listOf(0x7D, 0x7E, 0xB8, 0xB9, 0xBA).map { s.screen.get(100, it) })
        assertEquals(listOf(0x89, 0x89, 0x51), listOf(0xBA, 0xBB, 0xBC).map { s.back.get(100, it) })
    }

    // ------------------------------------------------------------------ cards

    private val man = 4

    /** One card on an empty screen: [won] 0 and generation 1 unless given. */
    private fun Scene.card(mine: Boolean, slot: Int = 0, body: Int = 0, personality: Int = 0, generation: Int = 1, won: Int = 0) {
        ds.w16(GLADIATORS + 10 * man, 0x2000)
        ds.strcpy(0x2000, "Abcd ")
        ds.strcpy(BOUTS_WON_TEXT, "Bouts Won")
        ds.strcpy(ROMAN_BUF, "-")
        ds.setManBody(man, body); ds.setManPersonality(man, personality)
        ds.setManGeneration(man, generation); ds.setManWon(man, won)
        screen.pixels.fill(0)
        ArenaRenderer.drawCard(gfx, a, mine, man, slot)
    }

    /** Rows of text, with the first column and the number of letters (spaces have a pixel here too). */
    private fun Scene.lines() = screen.inked(0x0F).groupBy({ it.second }, { it.first }).map { (y, xs) -> Triple(y, xs.min(), xs.size) }

    /** `ov3:B771`: neither line without a win. The name keeps its last space. */
    @Test
    fun aCardWithoutWinsHasOnlyTheName() {
        val s = scene()
        s.card(mine = true)
        assertEquals(listOf(Triple(7, 0x38 - 2, 5)), s.lines())
        assertEquals("-", s.ds.cstr(ROMAN_BUF))
        s.card(mine = true, won = 3)
        assertEquals(listOf(Triple(7, 0x38 - 2, 5), Triple(17, 0x38 - 4, 9), Triple(27, 0x38 - 1, 3)), s.lines())
        assertEquals("III", s.ds.cstr(ROMAN_BUF))
        // B78C: a byte.
        s.card(mine = true, won = 255)
        assertEquals("CCLV", s.ds.cstr(ROMAN_BUF))
    }

    /** `ov3:B73B..B758`: a roman numeral for all but 1 (so for 0 too, an empty one) and the cats. */
    @Test
    fun theFirstOfHisNameHasNoNumeral() {
        val s = scene()
        fun name(generation: Int, personality: Int = 0): Pair<Int, String> {
            s.card(mine = false, generation = generation, personality = personality)
            return s.lines().single().third to s.ds.cstr(ROMAN_BUF)
        }
        assertEquals(5 to "-", name(1))
        assertEquals(7 to "II", name(2))
        assertEquals(9 to "VIII", name(8))
        assertEquals(5 to "", name(0))
        assertEquals(5 to "-", name(2, CAT))
    }

    /** `ov3:B6F6..B71C`, `B7A4..B7F4`: SHOW by body, 2 further on and 20 to the right for the opponent, a cat 15 more. */
    @Test
    fun figuresStandInTheirSlots() {
        val s = scene()
        fun figure(colour: Int) = s.screen.inked(colour).first()
        for (slot in 0..5) {
            val x = listOf(56, 162, 268)[slot % 3]
            val y = if (slot < 3) 87 else 187
            s.card(mine = true, slot, body = 1)
            assertEquals(x - 10 to y, figure(0x61), "slot $slot, mine")
            s.card(mine = false, slot, body = 1)
            assertEquals(x + 10 to y, figure(0x63), "slot $slot")
            s.card(mine = false, slot, body = 4, personality = CAT)
            assertEquals(x + 25 to y, figure(0x66), "slot $slot, cat")
            assertEquals(y - 0x50, s.lines().single().first)
        }
    }

    // ------------------------------------------------------------------ background

    /** `ov3:B6A2`, `B6BD`: a line's y and a sprite's number are bytes, whatever follows them; x and y of a sprite are signed. */
    @Test
    fun backgroundTableWidths() {
        val s = scene()
        for (i in 0..15) { s.ds.w16(SHOW_LINES + 4 * i, 0x20 + i); s.ds.w16(SHOW_LINES + 4 * i + 2, 0xAA00 + 180 + i) }
        for (i in 0..13) {
            s.ds.w16(SHOW_SPRITES + 6 * i, 10 * i - 1)
            s.ds.w16(SHOW_SPRITES + 6 * i + 2, if (i == 5) -1 else 20)
            s.ds.w16(SHOW_SPRITES + 6 * i + 4, 0xBB00 + i % 4)
        }
        ArenaRenderer.drawBackground(s.gfx, s.a)
        assertSame(s.screen, s.gfx.display.target)
        assertEquals((0..15).map { 0x20 + it } + listOf(1, 1, 1, 1), (180..199).map { s.screen.get(319, it) })
        assertEquals(listOf(0x70, 0x70, 1), s.screen.row(20, 0..2))
        assertEquals(listOf(1, 0x71, 0x71, 0x71, 1), s.screen.row(20, 8..12))
        assertEquals(listOf(0x71, 0x71, 1), (0..2).map { s.screen.get(50, it) })
        assertEquals(0x71, s.screen.get(130, 20))
        assertEquals(s.back.pixels.toList(), s.screen.pixels.toList())
    }
}
