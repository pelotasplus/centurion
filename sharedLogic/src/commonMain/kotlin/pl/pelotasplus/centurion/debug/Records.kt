package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.FLEET_NAMES
import pl.pelotasplus.centurion.strategic.LEGION_SLOTS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.ROME_FLEETS

private val NUMERALS = listOf(
    100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I",
)

/** Those a helper with [pick] can be used on. */
internal fun GameState.records(pick: Pick): List<Int> = when (pick) {
    Pick.None -> listOf(0)
    Pick.Province -> (0 until GameState.PROVINCE_COUNT).toList()
    Pick.Legion -> (0 until LEGION_SLOTS).filter(::legionActive)
    Pick.Fleet -> (0 until ROME_FLEETS).filter(::fleetActive)
}

/** As the game's lists name it. */
internal fun GameState.recordName(pick: Pick, i: Int): String = when (pick) {
    Pick.None -> ""
    Pick.Province -> provinceName(i)
    Pick.Legion -> "${numeral(legionNumber(i))} ${legionName(i).trim()}"
    Pick.Fleet -> ds.ptrStr(FLEET_NAMES, i)
}

/** [recordName] and where it is. */
fun GameState.recordTitle(pick: Pick, i: Int): String = recordName(pick, i) + when (pick) {
    Pick.None, Pick.Province -> ""
    Pick.Legion -> legionFleet(i).let { if (it == NONE) " in ${place(legionLoc(i))}" else " on ${ds.ptrStr(FLEET_NAMES, it)}" }
    Pick.Fleet -> " in ${place(fleetLoc(i))}"
}

private fun GameState.place(loc: Int) = ds.ptrStr(PLACE_NAMES, loc)

/** The game's own `romanNumeral` writes to its memory. */
internal fun numeral(n: Int): String {
    var rest = n
    return buildString {
        for ((value, text) in NUMERALS) while (rest >= value) {
            append(text)
            rest -= value
        }
    }
}
