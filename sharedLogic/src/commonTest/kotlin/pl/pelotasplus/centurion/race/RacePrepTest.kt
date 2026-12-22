package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import kotlin.test.Test
import kotlin.test.assertEquals

class RacePrepTest {
    /** `ov4:DA5A` with seed 22/0 and skill base 2, by hand from `017f:076B`: a shared home, temper 3 -> 1, skill below 0. */
    @Test
    fun opponentRollOrderAndWrap() {
        val ds = DsImage()
        val rng = Rng(ds).apply { seed(0x22, 0) }
        ds.w8(RACE_SKILL_BASE, 2)
        for (i in 0..3) rollOpponent(ds, rng, i)
        assertEquals(
            listOf(listOf(1, 0, 1, 7), listOf(1, 1, 1, 1), listOf(19, 2, 1, 0xFE), listOf(11, 0, 1, 5)),
            (0..3).map { listOf(ds.raceProv(it), ds.raceType(it), ds.u8(RACE_TEMPER + it), ds.u8(RACE_SKILL + it)) },
        )
        assertEquals(0xFD72 to 0x3E80, rng.state())
    }
}
