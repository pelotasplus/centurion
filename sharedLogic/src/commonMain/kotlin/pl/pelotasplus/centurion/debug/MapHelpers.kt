package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.state.GameState

private const val MOST_MONEY = 9999

/** The helpers at [DebugPoint.Map]. */
internal val MAP_HELPERS: List<Helper> = listOf(
    Helper(
        id = "money", label = "Money +100", group = "Rome", pick = Pick.None,
        value = { ds, _, _ -> "${GameState(ds).treasury}" },
        why = { ds, _, _ -> if (GameState(ds).treasury >= MOST_MONEY) "$MOST_MONEY is the most." else null },
        apply = { ds, _, _ -> GameState(ds).run { treasury = minOf(treasury + 100, MOST_MONEY) } },
    ),
)
