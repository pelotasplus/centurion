package pl.pelotasplus.centurion.state

/** Original dual-LCG RNG (017F:076B), state at DS:00C8/DS:00CA. Every call advances state, even next(0). */
class Rng(private val ds: DsImage) {
    fun next(n: Int): Int {
        val a = (ds.u16(A) * 0x7ABD + 0x1B0F) and 0xFFFF
        val b = (ds.u16(B) * 0x1B0F + 0x7ABD) and 0xFFFF
        seed(a, b)
        return (((a xor b).toLong() * (n and 0xFFFF)) ushr 16).toInt()
    }

    fun seed(a: Int, b: Int) {
        ds.w16(A, a)
        ds.w16(B, b)
    }

    fun state(): Pair<Int, Int> = ds.u16(A) to ds.u16(B)

    private companion object {
        const val A = 0x00C8
        const val B = 0x00CA
    }
}
