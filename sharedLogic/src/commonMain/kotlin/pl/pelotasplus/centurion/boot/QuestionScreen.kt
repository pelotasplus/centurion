package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * `ov1:B466` (OVL0 file 0x386..0x5B3) with Q-BOOT-02 fixed: one read, Enter or Escape both accept, no compare,
 * no retry; the ritual runs and the result is always true. Prompt in the current DS:9B69, field in colour 8.
 */
suspend fun GameScheduler.question(m: GameMachine, answer: StringBuilder = StringBuilder()): Boolean {
    m.context = InputContext.CopyProtection
    val ds = m.ds
    val g = m.gfx
    val rec = Places.parse(m.assets.places)[CopyProtection.pick(m.rng)]
    g.bevel(70, 70, 240, 130, ds.u16(0x6346))
    g.textCentred(CopyProtection.prompt(ds, rec), 155, 80)
    ds.w16(0x9B69, 0x0F)
    ds.w16(0x9AFA, 8)
    g.fill(95, 110, 215, ds.u8(0x9B5C) + 0x72)
    answer.clear() // the original always reads into an empty field (retry at file 0x4A6)
    readLine(m, answer, 97, 112, 20, 120)
    CopyProtection.ritual(ds)
    return true
}
