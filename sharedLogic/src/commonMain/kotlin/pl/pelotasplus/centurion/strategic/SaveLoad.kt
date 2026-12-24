package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.readLine
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.timing.GameScheduler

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

/**
 * Shared prefix of `017f:7784` (`778C..781B`) and `017f:78F0` (`78F8..7987`):
 * scans slots, draws `SLOT_MENU` onto the back buffer with [titleAddr], clips slot descriptions to
 * `DS:SLOT_CLIP` (`5C42`), restores `DS:CLIP_RECT` from `DS:SCREEN_CLIP` (`680F`), copies to screen,
 * and runs the slot menu.
 */
internal suspend fun GameScheduler.drawSlotMenu(m: GameMachine, titleAddr: Int): Int {
    val ds = m.ds
    val gfx = m.gfx
    scanSlots(m)
    m.cursor.push(false)
    gfx.saveToBack(0, 0, 319, 199)
    gfx.targetBack()
    ds.w16(SLOT_MENU + 0x0C, titleAddr)
    val d = MenuDesc(ds, SLOT_MENU)
    gfx.drawMenu(d, 2, m.assets)
    ds.bytes.copyInto(ds.bytes, CLIP_RECT, SLOT_CLIP, SLOT_CLIP + 8)
    ds.w16(TEXT_COLOUR, 0)
    for (k in 0 until SaveStorage.SLOTS) {
        gfx.text(ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * k), 0x41, 0x3F + 10 * k)
    }
    ds.bytes.copyInto(ds.bytes, CLIP_RECT, SCREEN_CLIP, SCREEN_CLIP + 8)
    gfx.targetScreen()
    gfx.copyBack(0, 0, 319, 199)
    return runMenu(m, d, 0)
}

/**
 * `017f:7784` (`778C..7851`): save slot picker, erasing `SAVE_TITLE` in `DS:PROMPT_ERASE` before
 * entering description (`7852`) unless Esc was pressed.
 */
internal suspend fun GameScheduler.saveSlotMenu(m: GameMachine): Int {
    val ds = m.ds
    val gfx = m.gfx
    val slot = drawSlotMenu(m, SAVE_TITLE)
    m.cursor.hide()
    ds.w16(TEXT_COLOUR, ds.u16(PROMPT_ERASE))
    gfx.textCentred(ds.cstr(SAVE_TITLE), 0xA0, 0x2E)
    val chosen = if (slot != MENU_ESC) enterDescription(m, slot) else MENU_ESC
    m.cursor.pop()
    return chosen
}

/**
 * `017f:7852` (`7852..78ED`): zeroes `DS:SAVE_DESC` (`A8F0..A91F`), pre-fills from `SLOT_DESCS[slot]`,
 * draws `SAVE_DESC_TITLE`, runs `36ED` (`readLine`) live into `SAVE_DESC` under [InputContext.SaveDescription],
 * stores `"Untitled"` on empty Enter without redrawing (Q-SAVE-05), and leaves Escape edits in `SAVE_DESC`.
 */
internal suspend fun GameScheduler.enterDescription(m: GameMachine, slot: Int): Int {
    val ds = m.ds
    val gfx = m.gfx
    ds.bytes.fill(0, SAVE_DESC, SAVE_DESC + SAVE_DESC_LEN)
    val existing = ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * slot).take(SAVE_DESC_LEN)
    existing.forEachIndexed { i, c -> ds.w8(SAVE_DESC + i, c.code) }
    ds.w16(TEXT_COLOUR, 0x0F)
    gfx.textCentred(ds.cstr(SAVE_DESC_TITLE), 0xA0, 0x2E)
    ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
    ds.w16(TEXT_COLOUR, 0)
    val buf = StringBuilder(existing)
    val prev = m.context
    m.context = InputContext.SaveDescription
    val ok = try {
        readLine(m, buf, 0x41, 0x3F + 10 * slot, SAVE_DESC_LEN, 0xD5, dsAddr = SAVE_DESC)
    } finally {
        m.context = prev
    }
    if (ok == 0) return MENU_ESC
    if (ds.u8(SAVE_DESC) == 0) ds.strcpy(SAVE_DESC, ds.cstr(UNTITLED))
    return slot
}

/** `017f:78F0` (`78F8..7995`): load slot picker. */
internal suspend fun GameScheduler.loadSlotMenu(m: GameMachine): Int {
    val slot = drawSlotMenu(m, LOAD_TITLE)
    m.cursor.pop()
    return slot
}

/**
 * `017f:762D` (`762D..76C1`, floppy prompts `7B1E` / drive switches omitted per Q-SAVE-04):
 * picks a save slot and description (`7784`/`7852`), updates `DS:SAVE_FILENAME`, gathers the 24 chunks
 * (`75A3`), writes to [GameMachine.saves], and handles `CreateFailed` (`DS:5C72`, leaving `DS:AC60`
 * untouched) vs `WriteFailed` (`DS:5C51`, with gathered bytes in `DS:AC60`) vs `Ok` (updates `DS:AC60`
 * and writes/clears the debug-modified sidecar).
 */
suspend fun GameScheduler.saveGame(m: GameMachine) {
    val slot = saveSlotMenu(m)
    if (slot == MENU_ESC) return
    m.ds.w8(SAVE_FILENAME, '0'.code + slot)
    val data = SaveChunks.gather(m.ds)
    when (m.saves.write(slot, data)) {
        SaveWriteResult.Ok -> {
            data.copyInto(m.ds.bytes, MESSAGE)
            m.saves.writeMeta(slot, if (m.debugModified) SaveMeta(debugModified = true) else null)
        }
        SaveWriteResult.WriteFailed -> {
            data.copyInto(m.ds.bytes, MESSAGE)
            messageBox(m, m.ds.cstr(SAVE_WRITE_ERR))
        }
        SaveWriteResult.CreateFailed -> messageBox(m, m.ds.cstr(SAVE_CREATE_ERR))
    }
}

/**
 * `017f:76C2` (`76C2..7736`, floppy prompts `7B1E` / drive switches omitted per Q-SAVE-04):
 * picks a load slot (`78F0`), shows `DS:LOAD_EMPTY_ERR` (`5C95`) if `SLOT_DESCS[slot]` is empty,
 * updates `DS:SAVE_FILENAME`, and loads via [loadFile] (`7737`).
 */
suspend fun GameScheduler.loadGame(m: GameMachine) {
    val slot = loadSlotMenu(m)
    if (slot == MENU_ESC) return
    if (m.ds.u8(SLOT_DESCS + SLOT_DESC_STRIDE * slot) == 0) {
        messageBox(m, m.ds.cstr(LOAD_EMPTY_ERR))
        return
    }
    m.ds.w8(SAVE_FILENAME, '0'.code + slot)
    loadFile(m, slot)
}

/**
 * `017f:7737` (`7737..7781`, with Q-SAVE-01 / Q-SAVE-03):
 * reads [slot] and requires `SaveReadResult.Ok` of exact length [SaveChunks.SIZE] (1,780) before
 * updating `DS:MESSAGE` (`AC60`), scattering only the 24 chunks (`75E8`, keeping unsaved DS fields),
 * and restoring [GameMachine.debugModified] from sidecar metadata.
 */
internal suspend fun GameScheduler.loadFile(m: GameMachine, slot: Int) {
    val r = m.saves.read(slot)
    if (r !is SaveReadResult.Ok || r.bytes.size != SaveChunks.SIZE) {
        messageBox(m, m.ds.cstr(LOAD_OPEN_ERR))
        return
    }
    r.bytes.copyInto(m.ds.bytes, MESSAGE)
    SaveChunks.scatter(m.ds, r.bytes)
    m.gamesReplaced++
    m.debugModified = m.debugOutlives || m.saves.readMeta(slot)?.debugModified == true
}
