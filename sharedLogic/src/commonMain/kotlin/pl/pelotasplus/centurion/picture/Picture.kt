package pl.pelotasplus.centurion.picture

/**
 * Row-major, one byte per pixel. Table-mapped pictures (CBM/sprites) hold nibbles 0..15 and
 * [key] is the transparent nibble (CBM b8); raw pictures hold CMAP indices and key = -1.
 */
class Picture(
    val width: Int,
    val height: Int,
    val hotX: Int,
    val hotY: Int,
    val key: Int,
    val tableIndex: Int,
    val pixels: ByteArray,
    val usesPaletteTable: Boolean,
) {
    override fun equals(other: Any?): Boolean = this === other || other is Picture &&
        width == other.width && height == other.height && hotX == other.hotX && hotY == other.hotY &&
        key == other.key && tableIndex == other.tableIndex && usesPaletteTable == other.usesPaletteTable &&
        pixels.contentEquals(other.pixels)

    override fun hashCode(): Int =
        listOf(width, height, hotX, hotY, key, tableIndex, usesPaletteTable, pixels.contentHashCode()).hashCode()

    override fun toString(): String =
        "Picture(${width}x$height hot=$hotX,$hotY key=$key table=$tableIndex mapped=$usesPaletteTable)"
}
