package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.strategic.addPrestige
import pl.pelotasplus.centurion.strategic.collect
import pl.pelotasplus.centurion.strategic.provinceEconomy
import pl.pelotasplus.centurion.strategic.provinceIncome
import pl.pelotasplus.centurion.strategic.rankUp
import pl.pelotasplus.centurion.strategic.revoltDue
import pl.pelotasplus.centurion.strategic.turnStart
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

/** The slice 4 End Turn (listing THE TURN PROOF): save before (turn 0, 275 BC) in, save after (turn 1) out, byte for byte. */
class TurnRulesDataTest {
    @Test
    fun slice4FirstTurn() {
        val re = TestData.reDirOrSkip() ?: return
        val ds = mapHandoff()?.m?.ds ?: return
        SaveChunks.scatter(ds, File(re, "captures/slice4/turn0-275bc.csv").readBytes())
        val s = GameState(ds)
        s.turnStart()
        var income = 0
        for (p in 0 until GameState.PROVINCE_COUNT) {
            s.provinceEconomy(p)
            assertFalse(s.revoltDue(p), "province $p")
            income += s.provinceIncome(p)
        }
        if (s.popularity > 75) s.addPrestige(1)
        s.rankUp()
        s.turn += 1
        s.collect(income)
        assertContentEquals(File(re, "captures/slice4/turn1-274bc.csv").readBytes(), SaveChunks.gather(ds))
    }
}
