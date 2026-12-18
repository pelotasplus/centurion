package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage

/**
 * Data-free boot fixtures: a DS with the shipped layout words (video/mouse/keypad/clip), font 0,
 * palette tables, the attract colour tables and every boot string slot filled with invented text.
 */
object SyntheticBoot {
    const val PROMPT_HEAD = "Name the "
    const val PROMPT_MID = " of\nland "
    const val PROMPT_TAIL = "?"
    val DIRECTIONS = listOf("North ", "South ", "East ", "West ", "Hill ", "Sea ", "")
    val KINDS = listOf("Fort", "Burg", "Hamlet", "Field")
    val PROVINCES = List(27) { "Terra$it" }
    val SEAS = List(10) { "Mare$it" }
    val LEGEND = List(8) { "Legend line $it" }
    const val BOX = "Box line one\nBox line two"
    /** 18 (title, names) credit pages; slot 36 is the empty terminator. */
    val CREDITS = List(18) { listOf("Role $it", "Person ${it}a\nPerson ${it}b") }.flatten()
    const val KEY = "qwert"
    /** Lengths 5,5,5,4,6,5,4 as shipped; the 6th byte of a 6-byte name is never XORed. */
    val NAMES = listOf("xalfa", "xbeta", "xgamm", "xdel", "xepsil", "xzeta", "omeg")
    val ATTRACT_RGB = listOf(32, 56, 56, 28, 56, 56, 28, 56, 52, 28, 52, 52, 28, 52, 48)
    val ATTRACT_INDICES = listOf(162, 163, 164, 165, 166)

    const val PROMPT_HEAD_DS = 0x63CA
    const val PROMPT_MID_DS = 0x63D7
    const val PROMPT_TAIL_DS = 0x63EC
    const val NAMES_DS = 0x6420
    const val KEY_DS = 0x6444
    const val LENGTHS_DS = 0x644A
    const val DIRECTIONS_DS = 0x642E
    const val KINDS_DS = 0x643C
    const val PROVINCES_DS = 0x5222
    const val LEGEND_DS = 0x6A5C
    const val BOX_DS = 0x6A6C
    const val CREDITS_DS = 0x6A6E
    const val ATTRACT_RGB_DS = 0x6ABA
    const val ATTRACT_INDICES_DS = 0x6AD8
    const val FONT0_DS = 0xA05C

    private const val POOL = 0x3000

    fun ds(): DsImage = DsImage().apply {
        // Shipped layout words: keypad table, mouse driver/range, VGA display copy source, clip, panel colour.
        listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x01, 0x06, 0x04, 0x05).forEachIndexed { i, b -> w8(0xA6 + i, b) }
        w16(0xB6, 0x9F); w16(0xB8, 0x63); w16(0xBA, 0xFFFF); w16(0xC0, 0x13F); w16(0xC2, 0xC7)
        listOf(0xAAD0, 0, 0xA000, 0x140, 0xC8, 0, 0, 0x13F, 0xC7).forEachIndexed { i, v -> w16(0x9AB6 + 2 * i, v) }
        w16(0x9B24, 0xFFFF)
        w16(0x6346, 7)

        // Palette tables: table t nibble i -> (16t + i) mod 250.
        repeat(33 * 16) { w8(0x60C0 + it, it % 250) }

        // Font 0: every glyph 4 wide, height 6, leading 2, extra 1; rows 0xF0 (a 4x6 block).
        w16(FONT0_DS, 0x2000); w16(FONT0_DS + 2, 0x2060); w16(FONT0_DS + 4, 0x2100)
        w8(FONT0_DS + 6, 6); w8(FONT0_DS + 7, 2); w8(FONT0_DS + 8, 1); w8(FONT0_DS + 9, 0)
        repeat(96) { w8(0x2000 + it, 4) }
        repeat(96 * 6) { w8(0x2100 + it, 0xF0) }

        ATTRACT_RGB.forEachIndexed { i, v -> w16(ATTRACT_RGB_DS + 2 * i, v) }
        ATTRACT_INDICES.forEachIndexed { i, v -> w16(ATTRACT_INDICES_DS + 2 * i, v) }

        cstr(PROMPT_HEAD_DS, PROMPT_HEAD); cstr(PROMPT_MID_DS, PROMPT_MID); cstr(PROMPT_TAIL_DS, PROMPT_TAIL)

        var pool = POOL
        fun put(s: String): Int = pool.also { cstr(it, s); pool += s.length + 1 }
        fun table(at: Int, items: List<String>) = items.forEachIndexed { i, s -> w16(at + 2 * i, put(s)) }
        table(DIRECTIONS_DS, DIRECTIONS)
        table(KINDS_DS, KINDS)
        table(PROVINCES_DS, PROVINCES + SEAS)
        table(LEGEND_DS, LEGEND)
        table(BOX_DS, listOf(BOX))
        table(CREDITS_DS, CREDITS + "")

        KEY.forEachIndexed { j, c -> w8(KEY_DS + j, c.code xor 0x47) }
        w8(KEY_DS + KEY.length, 0)
        NAMES.forEachIndexed { i, name ->
            w8(LENGTHS_DS + i, name.length)
            val p = pool
            name.forEachIndexed { j, c -> w8(p + j, if (j < KEY.length) c.code xor KEY[j].code else c.code) }
            w8(p + name.length, 0)
            pool += name.length + 1
            w16(NAMES_DS + 2 * i, p)
        }
    }

    fun assets(): BootAssets = object : BootAssets {
        override val cmap = ByteArray(750) { (it % 64).toByte() }
        override val places = placeRecords()
        override val romulus = mapped(8, 4, 1)
        override val title = mapped(6, 3, 2)
        override val world = Picture(320, 200, 0, 0, -1, 0, ByteArray(64000) { (it % 250).toByte() }, false)
        override val mmenu = List(4) { mapped(2, 2, 3 + it) }
        override val init = List(14) { mapped(3, 2, it) }
        override val init2 = List(4) { mapped(2, 3, it) }
    }

    /** 66 records: province `n mod 25`, flags `(n mod 7) shl 4 | n mod 4`, name "Place<n>" NUL-padded to 18. */
    fun placeRecords(): ByteArray = ByteArray(66 * 20).also { b ->
        repeat(66) { n ->
            b[n * 20] = (n % 25).toByte()
            b[n * 20 + 1] = (((n % 7) shl 4) or (n % 4)).toByte()
            "Place$n".forEachIndexed { j, c -> b[n * 20 + 2 + j] = c.code.toByte() }
        }
    }

    private fun mapped(w: Int, h: Int, seed: Int) =
        Picture(w, h, 0, 0, 0, 0, ByteArray(w * h) { ((it + seed) % 15 + 1).toByte() }, true)

    private fun DsImage.cstr(at: Int, s: String) {
        s.forEachIndexed { i, c -> w8(at + i, c.code) }
        w8(at + s.length, 0)
    }
}
