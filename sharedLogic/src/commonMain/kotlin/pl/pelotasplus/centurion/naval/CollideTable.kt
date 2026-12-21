package pl.pelotasplus.centurion.naval

/**
 * Unpacked `MNAVAL/COLLIDE.LZW` (816 bytes; loaded at `ov5:C08C..C0C5` via `DS:970A` `[C3B0, C3B2, C3B4, C3B6, C3B8]`
 * and increments `DS:9714` `[240, 240, 240, 48, 48]`):
 * - `0..239`: `circleDx[240]` (s8, `DS:[C3B0]`)
 * - `240..479`: `circleDy[240]` (s8, `DS:[C3B2]`)
 * - `480..719`: `circleR[240]` (s8, `DS:[C3B4]`)
 * - `720..767`: `bowDx[48]` (s8, `DS:[C3B6]`)
 * - `768..815`: `bowDy[48]` (s8, `DS:[C3B8]`)
 *
 * All five tables are read as signed 8-bit values (`mov al, [bx+si]; cbw` at `ov5:CEFD..CF4E`, `D003..D05A`, `D0D6..D0F2`).
 */
class CollideTable(private val raw: ByteArray) {
    init {
        require(raw.size == EXPECTED_SIZE) { "COLLIDE.LZW must be $EXPECTED_SIZE bytes, got ${raw.size}" }
    }

    /** `ov5:CEAF..CEEB`, `D0AA..D0C5`: `DS:98E2[heading] + DS:98F2[kind] + c` = `5 * heading + 80 * kind + c`. */
    private fun circleIndex(kind: Int, heading: Int, c: Int): Int {
        require(kind in 0 until KINDS) { "kind $kind outside 0..${KINDS - 1}" }
        require(heading in 0 until HEADINGS) { "heading $heading outside 0..${HEADINGS - 1}" }
        require(c in 0 until CIRCLES) { "circle $c outside 0..${CIRCLES - 1}" }
        return kind * KIND_STRIDE + heading * CIRCLES + c
    }

    /** `ov5:CFEE..D00C`, `D02B..D03C`: `(kind shl 4) + heading` = `16 * kind + heading`. */
    private fun bowIndex(kind: Int, heading: Int): Int {
        require(kind in 0 until KINDS) { "kind $kind outside 0..${KINDS - 1}" }
        require(heading in 0 until HEADINGS) { "heading $heading outside 0..${HEADINGS - 1}" }
        return kind * HEADINGS + heading
    }

    fun circleDx(kind: Int, heading: Int, c: Int): Int = raw[CIRCLE_DX_OFFSET + circleIndex(kind, heading, c)].toInt()

    fun circleDy(kind: Int, heading: Int, c: Int): Int = raw[CIRCLE_DY_OFFSET + circleIndex(kind, heading, c)].toInt()

    fun circleR(kind: Int, heading: Int, c: Int): Int = raw[CIRCLE_R_OFFSET + circleIndex(kind, heading, c)].toInt()

    fun bowDx(kind: Int, heading: Int): Int = raw[BOW_DX_OFFSET + bowIndex(kind, heading)].toInt()

    fun bowDy(kind: Int, heading: Int): Int = raw[BOW_DY_OFFSET + bowIndex(kind, heading)].toInt()

    companion object {
        const val KINDS = 3
        const val HEADINGS = 16
        const val CIRCLES = 5
        const val KIND_STRIDE = HEADINGS * CIRCLES
        const val CIRCLE_TABLE_SIZE = KINDS * KIND_STRIDE
        const val BOW_TABLE_SIZE = KINDS * HEADINGS
        const val CIRCLE_DX_OFFSET = 0
        const val CIRCLE_DY_OFFSET = CIRCLE_TABLE_SIZE
        const val CIRCLE_R_OFFSET = CIRCLE_TABLE_SIZE * 2
        const val BOW_DX_OFFSET = CIRCLE_TABLE_SIZE * 3
        const val BOW_DY_OFFSET = BOW_DX_OFFSET + BOW_TABLE_SIZE
        const val EXPECTED_SIZE = BOW_DY_OFFSET + BOW_TABLE_SIZE
    }
}
