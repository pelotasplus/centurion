package pl.pelotasplus.centurion.state

/** Latin-1 C string at [off], NUL-terminated, offsets wrap at 16 bits. */
fun DsImage.cstr(off: Int): String = buildString {
    var i = 0
    while (i < 0xFFFF) {
        val b = u8(off + i)
        if (b == 0) break
        append(b.toChar())
        i++
    }
}

fun DsImage.ptrStr(table: Int, i: Int): String = cstr(u16(table + 2 * i))
