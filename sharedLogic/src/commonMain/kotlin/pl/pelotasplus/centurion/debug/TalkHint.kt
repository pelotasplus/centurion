package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.NEGO_LABELS
import pl.pelotasplus.centurion.strategic.negoAction
import pl.pelotasplus.centurion.strategic.negoBand
import pl.pelotasplus.centurion.strategic.negoMenu
import pl.pelotasplus.centurion.strategic.nextState
import pl.pelotasplus.centurion.strategic.weaker

private const val AEGYPTUS = 2

/** Cleopatra sends the guards, her barge or just a farewell: `Parley.ending`. */
private val QUEEN_ENDS = setOf(17, 18, 19, 21, 22)

/** The helper at [DebugPoint.Talk]: only to read. */
internal val TALK_HELPERS: List<Helper> = listOf(
    Helper(
        "hint", "What will they say?", "Talk", Pick.None,
        value = { ds, point, _ -> GameState(ds).answers(point as DebugPoint.Talk) },
        why = { _, _, _ -> null },
        apply = null,
    ),
)

/**
 * A line for each answer the menu shows. Popularity, unrest and men stay as they were when the talk
 * began; if the inspector changes them, the hint is wrong.
 */
private fun GameState.answers(talk: DebugPoint.Talk): String {
    val p = talk.province
    val menu = negoMenu(p, talk.state)
    val band = negoBand(popularity, unrest(p))
    return menu.codes.take(menu.count).joinToString("\n") { code ->
        val action = ds.negoAction(code)
        val then = when (action) {
            0 -> "leave"
            1 -> "war"
            else -> outcome(p, nextState(p, code, band, weaker(talk.legion, p)))
        }
        "${ds.ptrStr(NEGO_LABELS, action)}: $then"
    }
}

private fun outcome(p: Int, state: Int) = when {
    state == 2 -> if (p == AEGYPTUS) "alliance, and a banquet" else "alliance"
    p == AEGYPTUS && state in QUEEN_ENDS -> "the talk ends, the alliance stays"
    else -> "they go on talking"
}
