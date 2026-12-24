package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.GLADIATORS
import pl.pelotasplus.centurion.battle.BATTLE_UNITS
import pl.pelotasplus.centurion.naval.NAVAL_RATE
import pl.pelotasplus.centurion.race.RACE_CHARIOTS
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.strategic.NEGO_MENU

private const val HEX = "0123456789abcdefABCDEF"
private val WORD = 0..0xFFFF

/** A place in the memory that the inspector can jump to. */
class Place(val name: String, val at: Int)

/**
 * The game's memory byte by byte, changed through [DebugMenu.edit]. What the player types is hex.
 * [write], [setByte] and [setSeed] return why they did nothing, or null.
 */
class Inspector(private val menu: DebugMenu) {
    private val machine get() = menu.machine
    private val ds get() = machine.ds

    /** The game's records, and those of the running event. */
    fun places(): List<Place> = listOf(
        Place("Provinces", GameState.PROVINCES),
        Place("Legions", GameState.LEGIONS),
        Place("Fleets", GameState.FLEETS),
        Place("Armies", GameState.ARMIES),
        Place("Gladiators", GLADIATORS),
    ) + listOfNotNull(
        when (machine.debugPoint) {
            is DebugPoint.Battle -> Place("Battle", ds.u16(BATTLE_UNITS))
            is DebugPoint.Sea -> Place("Sea duel", NAVAL_RATE)
            DebugPoint.Race -> Place("Race", RACE_CHARIOTS)
            DebugPoint.Bout -> Place("Bout", ARENA_P)
            is DebugPoint.Talk -> Place("Talk", NEGO_MENU)
            DebugPoint.Map, null -> null
        },
    )

    /** [ROW] bytes from [at] on, fewer at the end of the memory. */
    fun row(at: Int): List<Int> = (at until minOf(at + ROW, DsImage.SIZE)).map(ds::u8)

    fun write(at: Int, value: Int): String? {
        when {
            machine.debugPoint == null -> return NOT_NOW
            at !in WORD -> return BAD_ADDRESS
            value !in 0..0xFF -> return BAD_BYTE
            ds.u8(at) == value -> return "It is ${value.hex(2)} already."
        }
        if (!SaveChunks.holds(ds, at)) machine.debugOutlives = true
        menu.edit("Byte ${at.hex(4)}", { it.u8(at).hex(2) }) { it.w8(at, value) }
        return null
    }

    /** The two words of the random numbers. */
    var seed: Pair<Int, Int>
        get() = Rng(ds).state()
        set(value) {
            val (a, b) = value
            if (a !in WORD || b !in WORD) return
            menu.edit("Random seed", { seedText(Rng(it).state()) }) { Rng(it).seed(a, b) }
        }

    /** Null: [BAD_ADDRESS]. */
    fun address(typed: String): Int? = hex(typed.trim(), 4)

    fun setByte(at: Int, typed: String): String? = write(at, hex(typed.trim(), 2) ?: return BAD_BYTE)

    fun setSeed(typed: String): String? {
        val words = typed.trim().split(' ').map { hex(it, 4) ?: return BAD_SEED }
        if (words.size != 2) return BAD_SEED
        if (machine.debugPoint == null) return NOT_NOW
        val new = words[0] to words[1]
        if (seed == new) return "It is ${seedText(new)} already."
        seed = new
        return null
    }

    companion object {
        const val ROW = 4
        const val NOT_NOW = "Not now: only on the map and in events."
        const val BAD_ADDRESS = "An address is 0000 to FFFF."
        const val BAD_BYTE = "A byte is 00 to FF."
        const val BAD_SEED = "A seed is two words, like 1234 ABCD."
    }
}

fun Int.hex(digits: Int): String = toString(16).uppercase().padStart(digits, '0')

fun seedText(seed: Pair<Int, Int>): String = "${seed.first.hex(4)} ${seed.second.hex(4)}"

/** `toInt` alone would also take a sign and the digits of other scripts. */
private fun hex(typed: String, digits: Int): Int? =
    typed.takeIf { it.length in 1..digits && it.all(HEX::contains) }?.toInt(16)
