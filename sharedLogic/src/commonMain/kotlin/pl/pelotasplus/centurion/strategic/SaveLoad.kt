package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage

/**
 * `017f:7996` + `017f:7A54` (with Q-SAVE-02 / Q-SAVE-03 fixes):
 * clears `DS:SLOT_FILES` (`A87A..A8EE`) and `DS:SLOT_DESCS` (`A6C0..A878`), lists canonical save slots
 * `0..8` sorted ascending, populates `DS:SLOT_FILES` (`"$slot.CSV"`), checks the 4-byte version header
 * (`DS:SAVE_VER_BUF` `A922..A925` vs `DS:SAVE_VERSION` `5B0E..5B11`, never touching `DS:A926`), and copies
 * each valid slot's 48-byte description into `DS:SLOT_DESCS + 0x31 * slot` with byte `+0x30 = 0`.
 */
internal fun scanSlots(m: GameMachine): Int {
    val ds = m.ds
    ds.bytes.fill(0, SLOT_FILES, SLOT_FILES + SaveStorage.SLOTS * SLOT_FILE_STRIDE)
    ds.bytes.fill(0, SLOT_DESCS, SLOT_DESCS + SaveStorage.SLOTS * SLOT_DESC_STRIDE)

    val slots = m.saves.listSlots().filter { it in 0 until SaveStorage.SLOTS }.sorted().distinct()
    if (slots.isEmpty()) return 0

    for ((idx, slot) in slots.withIndex()) {
        ds.strcpy(SLOT_FILES + SLOT_FILE_STRIDE * idx, "$slot.CSV")
        val r = m.saves.read(slot)
        if (r !is SaveReadResult.Ok || r.bytes.size < 4) continue

        r.bytes.copyInto(ds.bytes, SAVE_VER_BUF, 0, 4)
        val versionOk = (0 until 4).all { ds.u8(SAVE_VER_BUF + it) == ds.u8(SAVE_VERSION + it) }
        if (!versionOk) continue
        if (r.bytes.size < 4 + SAVE_DESC_LEN) continue

        r.bytes.copyInto(ds.bytes, SLOT_DESCS + SLOT_DESC_STRIDE * slot, 4, 4 + SAVE_DESC_LEN)
    }
    return slots.size
}
