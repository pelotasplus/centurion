package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.assertEquals

/**
 * The preparation of a recorded race, played again by [playPrep].
 *
 * [paw] frames of the pawing loop before the key, or 0 when the key fell in the gallop, at frame [gallop].
 *
 * [gallop] is fitted to the brazier (`DS:8418`), so it is known only mod 5; the RNG agrees that no pawing frame
 * ran. The shots of the gallery put slice61 and slice62 at 36 or 41 and slice59 near 27. `tools/race.py prep`
 * writes slice61/62 as `--paw 0`, which cannot be literal: the last gallop frame reads no key (`ov4:BEA2`), so a
 * pawing frame and its rand(25) always follow it.
 */
internal class PrepCapture(
    val path: String, val chariot: Char, val bet: Int, val skulduggery: List<String>, val paw: Int = 0, val gallop: Int = 0,
)

/** The arguments `tools/race.py prep` was proven with, but for the gallop of slice61/62. */
internal val PREP_CAPTURES = listOf(
    PrepCapture("slice7/race1", 'm', 30, listOf("bribe"), paw = 372),
    PrepCapture("slice7/race2", 'h', 20, listOf("gods"), paw = 68),
    PrepCapture("slice19/race4", 'h', 0, listOf("physician", "physician"), paw = 16),
    PrepCapture("slice19/race5", 'l', 100, listOf(), gallop = 45),
    PrepCapture("slice19/race6", 'm', 0, listOf(), paw = 67),
    PrepCapture("slice19/race7", 'm', 0, listOf(), paw = 67),
    PrepCapture("slice55/second", 'm', 0, listOf(), paw = 14),
    PrepCapture("slice58/lash", 'm', 0, listOf(), paw = 14),
    PrepCapture("slice59/third", 'm', 0, listOf(), gallop = 2),
    PrepCapture("slice60/second", 'm', 0, listOf(), paw = 1310),
    PrepCapture("slice61/legion", 'm', 0, listOf(), gallop = 41),
    PrepCapture("slice62/senator", 'm', 0, listOf(), gallop = 41),
)

/**
 * What the port does not keep in DS, or what [playPrep] stops short of:
 * - 0042..0043, 0046..0047: low words of the tick clock and of mark 0, wall time.
 * - 008A: sound ISR divider (`017f:0019`).
 * - 008C..0090, 0092: block codec, output far pointer, read index, bytes read (`017f:01E8..02D6`).
 * - 0252 + 8k, slots 0..3: picture cache age (`017f:1413/1420`); the load flag at 0254 + 8k is compared.
 * - 9B4F: height of the last glyph (`017f:8D81`), scratch of the text routine; 6, the dashboard's small font.
 * - A088: plot routine of the line drawer (`017f:97C1`), scratch too; 82DE, the dashboard's lines. The port draws
 *   both ([RaceRenderer.drawStaticRaceScreen]), but its text and lines keep neither.
 * - A3C9, A3CC..A3CD, A3CF: C heap size, rover and end (record A3C4, `017f:A58F..A5B6`).
 * - A6B4..A6B7, A6BB: song cache, segment/used/number of slots 1..2 (`017f:5D73`); slot 0 and the current song 3EEE are compared.
 * - AC9B..C05F: codec read buffer AC60 (400h) and ring B060 (1000h), past the longest text at AC60.
 * - C0B8..C0BC: decoded picture header of cache slot 3 (`RACEEST`).
 * - C0CE: file loader's byte count (`017f:167D`).
 * - C306..C309, C352..C357, C35C..C35D, C35F..C360, C362..C363: far pointers of the race's pictures and track, and the gallery's picture header.
 * - CA3C..CBC3: the stack, as deep as the captures differ (SP = CBC0 at the frame head).
 * - CC0A..FFFF: C heap (A3CA = CC0A).
 *
 * The gaps in these fields are bytes that are equal in all 12 captures, so they are compared.
 *
 * Compared, but only with themselves, as the tests take them from `frame0.bin`: C2BC..C2BD, the
 * `RACE` sheet's heap address (the sprite pointers built on it are tested by their offsets only), and 0680..0683,
 * where the pointer was drawn.
 */
internal val PREP_NOT_MODELLED: Set<Int> = listOf(
    0x42..0x43, 0x46..0x47, 0x8A..0x8A, 0x8C..0x90, 0x92..0x92, 0x9B4F..0x9B4F, 0xA088..0xA089, 0xA3C9..0xA3C9, 0xA3CC..0xA3CD, 0xA3CF..0xA3CF,
    0xA6B4..0xA6B7, 0xA6BB..0xA6BB, 0xAC9B..0xC05F, 0xC0B8..0xC0BC, 0xC0CE..0xC0CE, 0xC306..0xC309, 0xC352..0xC357,
    0xC35C..0xC35D, 0xC35F..0xC360, 0xC362..0xC363, 0xCA3C..0xCBC3, 0xCC0A..0xFFFF,
).flatten().toSet() + (0..3).map { 0x252 + 8 * it }

/**
 * Plays [c] from the chariot menu to the tick before the gallery's last: a key on the next one starts the race. The
 * pointer goes where [frame0] has it.
 */
internal fun GameMachine.playPrep(c: PrepCapture, frame0: DsImage) {
    fun tapTick(ch: Char) { post(GameAction.Char(ch.code)); tick() }
    char(c.chariot); char('x')
    if (c.bet != 0) { char('b'); repeat(c.bet / 10) { char('+') }; char('d') }
    for (s in c.skulduggery) {
        char('s'); char(when (s) { "bribe" -> 'b'; "gods" -> 'i'; else -> 'h' }); char('x'); char('d')
    }
    // Where the player's mouse last was: its drawn position stays in DS:0680.
    moveTo(frame0.s16(0x680), frame0.s16(0x682))
    tapTick('r')
    if (c.bet == 0) tapTick('y')
    assertEquals(2, ds.u8(GameMachine.CURRENT_SONG_DS), "${c.path}: gallery")
    val frames = if (c.paw == 0) c.gallop else 45 + c.paw
    repeat(7 * frames - 1) { tick() }
}
