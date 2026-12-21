package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.LOAD_EMPTY_ERR
import pl.pelotasplus.centurion.strategic.LOAD_TITLE
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.SAVE_DESC
import pl.pelotasplus.centurion.strategic.SAVE_DESC_LEN
import pl.pelotasplus.centurion.strategic.SAVE_TITLE
import pl.pelotasplus.centurion.strategic.SAVE_VER_BUF
import pl.pelotasplus.centurion.strategic.SLOT_DESCS
import pl.pelotasplus.centurion.strategic.SLOT_DESC_STRIDE
import pl.pelotasplus.centurion.strategic.SLOT_FILES
import pl.pelotasplus.centurion.strategic.SLOT_FILE_STRIDE
import pl.pelotasplus.centurion.strategic.SLOT_MENU
import pl.pelotasplus.centurion.strategic.redrawMap
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Plan 3f Save / Load golden pixel tests (all 6 raw captures in `golden/README.md`), `slice4` `.csv` byte-exact
 * parity, real OVL0 font 0 width caps & `DS:5C42` clip, and no-mouse Save/Load end-to-end data test.
 */
class SaveLoadGoldenTest {
    private fun shippedSaves(dir: File): MemorySaveStorage =
        MemorySaveStorage().also { importShippedSaves(TestData.source(dir), it) }

    private fun makeSave(desc: String): ByteArray = ByteArray(SaveChunks.SIZE).apply {
        SaveStorage.VERSION_MAGIC.forEachIndexed { i, c -> this[i] = c.code.toByte() }
        desc.take(SAVE_DESC_LEN).forEachIndexed { i, c -> this[4 + i] = c.code.toByte() }
    }

    /** One step per tap: press (A5 = 1 on the first), release next tick, then 11 ticks (`5901` step period). */
    private fun GameMachine.tap(bits: Int) {
        post(GameAction.Direction(bits, true))
        tick()
        post(GameAction.Direction(bits, false))
        repeat(11) { tick() }
    }

    private fun GameMachine.type(text: String) {
        for (c in text) {
            post(GameAction.Char(c.code))
            tick()
        }
    }

    /** `slice16/screens/19-save-slots-raw.png` + `slice16/panels/save-slots.bin`. */
    @Test
    fun saveSlotsGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = mapLoop(saves = shippedSaves(dir)) { run ->
            run.loadSave("2.CSV")
            redrawMap(run.m, 0xFF)
        } ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('s')

        m.checkGolden("save-slots")
        assertEquals(SAVE_TITLE, ds.u16(SLOT_MENU + 0x0C))
        assertEquals(listOf(0, 0, 319, 199), List(4) { ds.s16(CLIP_RECT + 2 * it) })
        assertEquals(listOf("Falcon2", "Falcon", "Sky"), (0..2).map { ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * it) })
        assertEquals(listOf("0.CSV", "1.CSV", "2.CSV"), (0..2).map { ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * it) })
        assertEquals("10A", ds.cstr(SAVE_VER_BUF))
        assertEquals(0xFFFF, ds.u16(0x0686))
        assertEquals(3, ds.u16(0x068A))

        capture("slice16/panels/save-slots.bin")?.let { cap ->
            assertEquals(cap.u16(0x5BD8), ds.u16(0x5BD8), "DS:5BD8")
            assertEquals(List(4) { cap.s16(CLIP_RECT + 2 * it) }, List(4) { ds.s16(CLIP_RECT + 2 * it) }, "DS:C0DA..C0E0")
            for (k in 0 until SaveStorage.SLOTS) {
                assertEquals(
                    cap.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * k),
                    ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * k),
                    "DS:A6C0[$k]",
                )
            }
            for (k in 0..2) {
                assertEquals(
                    cap.cstr(SLOT_FILES + SLOT_FILE_STRIDE * k),
                    ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * k),
                    "DS:A87A[$k]",
                )
            }
            assertEquals((0 until 4).map { cap.u8(SAVE_VER_BUF + it) }, (0 until 4).map { ds.u8(SAVE_VER_BUF + it) }, "DS:A922")
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** `slice17/screens/01-load-slots-raw.png` + `slice17/panels/load-slots.bin`. */
    @Test
    fun loadSlotsGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = mapLoop(saves = shippedSaves(dir)) ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('l')

        m.checkGolden("load-slots")
        assertEquals(LOAD_TITLE, ds.u16(SLOT_MENU + 0x0C))
        assertEquals(listOf(0, 0, 319, 199), List(4) { ds.s16(CLIP_RECT + 2 * it) })
        assertEquals(listOf("Falcon2", "Falcon", "Sky"), (0..2).map { ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * it) })
        assertEquals(listOf("0.CSV", "1.CSV", "2.CSV"), (0..2).map { ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * it) })
        assertEquals("10A", ds.cstr(SAVE_VER_BUF))
        assertEquals(0xFFFF, ds.u16(0x0686))
        assertEquals(3, ds.u16(0x068A))

        capture("slice17/panels/load-slots.bin")?.let { cap ->
            assertEquals(cap.u16(0x5BD8), ds.u16(0x5BD8), "DS:5BD8")
            assertEquals(List(4) { cap.s16(CLIP_RECT + 2 * it) }, List(4) { ds.s16(CLIP_RECT + 2 * it) }, "DS:C0DA..C0E0")
            for (k in 0 until SaveStorage.SLOTS) {
                assertEquals(
                    cap.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * k),
                    ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * k),
                    "DS:A6C0[$k]",
                )
            }
            for (k in 0..2) {
                assertEquals(
                    cap.cstr(SLOT_FILES + SLOT_FILE_STRIDE * k),
                    ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * k),
                    "DS:A87A[$k]",
                )
            }
            assertEquals((0 until 4).map { cap.u8(SAVE_VER_BUF + it) }, (0 until 4).map { ds.u8(SAVE_VER_BUF + it) }, "DS:A922")
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** `slice74/save-failed.png` + `slice74/save-failed.bin` (CreateFailed before gather). */
    @Test
    fun saveFailedGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val saves = shippedSaves(dir).apply { writeFailure = SaveWriteResult.CreateFailed }
        val r = mapLoop(saves = saves) ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('s')
        m.char('4')
        m.key(GameAction.Confirm)

        m.checkGolden("save-failed")
        assertEquals("Untitled", ds.cstr(SAVE_DESC))
        assertNotEquals("10A", ds.cstr(MESSAGE))
        assertEquals(0, ds.u16(0x0686))
        assertEquals(2, ds.u16(0x068A))

        capture("slice74/save-failed.bin")?.let { cap ->
            assertEquals(cap.cstr(SAVE_DESC), ds.cstr(SAVE_DESC), "DS:A8F0")
            assertNotEquals("10A", cap.cstr(MESSAGE), "capture DS:AC60 not gathered")
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** `slice78/save-write-error.png` + `slice78/save-write-error.bin` (WriteFailed after gather). */
    @Test
    fun saveWriteErrorGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val saves = shippedSaves(dir)
        assertEquals(SaveWriteResult.Ok, saves.write(3, makeSave("test")))
        saves.writeFailure = SaveWriteResult.WriteFailed
        val r = mapLoop(saves = saves) ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('s')
        m.char('4')
        m.type("test")
        m.key(GameAction.Confirm)

        m.checkGolden("save-write-error")
        assertEquals("testtest", ds.cstr(SAVE_DESC))
        assertEquals("10A", ds.cstr(MESSAGE))
        assertEquals("testtest", ds.cstr(MESSAGE + 4))
        assertEquals("test", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 3))
        assertEquals(0, ds.u16(0x0686))
        assertEquals(2, ds.u16(0x068A))

        capture("slice78/save-write-error.bin")?.let { cap ->
            assertEquals(cap.cstr(SAVE_DESC), ds.cstr(SAVE_DESC), "DS:A8F0")
            assertEquals(
                (MESSAGE..0xAC70).map { cap.u8(it) },
                (MESSAGE..0xAC70).map { ds.u8(it) },
                "DS:AC60..AC70",
            )
            assertEquals(cap.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 3), ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 3), "DS:A6C0[3]")
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** `slice83/load-no-saved.png` + `slice83/load-no-saved.bin`. */
    @Test
    fun loadNoSavedGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = mapLoop(saves = shippedSaves(dir)) ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('l')
        m.char('4')

        m.checkGolden("load-no-saved")
        assertEquals(0, ds.u16(0x0686))
        assertEquals(2, ds.u16(0x068A))

        capture("slice83/load-no-saved.bin")?.let { cap ->
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** `slice83/load-failed.png` + `slice83/load-failed.bin` (OpenFailed on 2nd read of slot 0). */
    @Test
    fun loadFailedGolden() {
        val dir = TestData.dataDirOrSkip() ?: return
        val delegate = shippedSaves(dir)
        var slot0Reads = 0
        val failing = object : SaveStorage by delegate {
            override fun read(slot: Int): SaveReadResult {
                if (slot == 0) {
                    slot0Reads++
                    if (slot0Reads == 2) return SaveReadResult.OpenFailed
                }
                return delegate.read(slot)
            }
        }
        val r = mapLoop(saves = failing) ?: return
        val m = r.m
        val ds = m.ds

        m.esc()
        m.char('l')
        m.char('1')

        assertEquals(2, slot0Reads)
        assertEquals("Falcon2", ds.cstr(SLOT_DESCS))
        m.checkGolden("load-failed")
        assertEquals(0, ds.u16(0x0686))
        assertEquals(2, ds.u16(0x068A))

        capture("slice83/load-failed.bin")?.let { cap ->
            assertEquals(cap.u16(0x0686), ds.u16(0x0686), "DS:0686")
            assertEquals(cap.u16(0x068A), ds.u16(0x068A), "DS:068A")
        }
    }

    /** Saved slot 3 matches `captures/slice4/turn0-275bc.csv` and `turn1-274bc.csv` 1,780/1,780 bytes. */
    @Test
    fun saveMatchesSlice4Turn0AndTurn1() {
        val dir = TestData.dataDirOrSkip() ?: return
        val saves = shippedSaves(dir)
        val r = mapLoop(saves = saves) ?: return
        val m = r.m

        m.esc()
        m.char('s')
        m.char('4')
        m.char('t')
        m.key(GameAction.Confirm)

        assertEquals("t", m.ds.cstr(SAVE_DESC))
        assertEquals(0, GameState(m.ds).turn)
        val turn0Bytes = assertIs<SaveReadResult.Ok>(saves.read(3)).bytes
        assertEquals(SaveChunks.SIZE, turn0Bytes.size)
        TestData.reDirOrSkip()?.let { re ->
            val expected0 = File(re, "captures/slice4/turn0-275bc.csv").readBytes()
            assertEquals(SaveChunks.SIZE, expected0.size)
            assertContentEquals(expected0, turn0Bytes)
        }

        m.char('E')
        assertEquals(1, GameState(m.ds).turn)
        m.esc()
        m.char('s')
        m.char('4')
        m.key(GameAction.Confirm) // keeps pre-filled "t"

        assertEquals("t", m.ds.cstr(SAVE_DESC))
        val turn1Bytes = assertIs<SaveReadResult.Ok>(saves.read(3)).bytes
        assertEquals(SaveChunks.SIZE, turn1Bytes.size)
        TestData.reDirOrSkip()?.let { re ->
            val expected1 = File(re, "captures/slice4/turn1-274bc.csv").readBytes()
            assertEquals(SaveChunks.SIZE, expected1.size)
            assertContentEquals(expected1, turn1Bytes)
        }
    }

    /**
     * Real OVL0 font 0 width caps (`36ED`: 26 `'M'`s / 41 `'a'`s / 48 `'i'`s with `DS:A920 == 0`)
     * and `DS:5C42` `(36,46)-(284,153)` slot menu clip + `680F` clip restoration to `(0,0,319,199)`.
     */
    @Test
    fun Q_SAVE_05_realFontWidthCapsAndClip() {
        val dir = TestData.dataDirOrSkip() ?: return
        val saves = shippedSaves(dir)
        val r = mapLoop(saves = saves) ?: return
        val m = r.m
        val ds = m.ds

        // 30 'M's -> caps at 26 (208 px, cx = 273 >= 270).
        m.esc(); m.char('s'); m.char('4')
        assertEquals(InputContext.SaveDescription, m.context)
        m.type("M".repeat(30))
        m.key(GameAction.Confirm)
        assertEquals("M".repeat(26), ds.cstr(SAVE_DESC))

        // 45 'a's -> caps at 41 (205 px).
        m.esc(); m.char('s'); m.char('5')
        assertEquals(InputContext.SaveDescription, m.context)
        m.type("a".repeat(45))
        m.key(GameAction.Confirm)
        assertEquals("a".repeat(41), ds.cstr(SAVE_DESC))

        // 50 'i's -> caps at 48 (96 px, DS:A920 == 0).
        m.esc(); m.char('s'); m.char('6')
        assertEquals(InputContext.SaveDescription, m.context)
        m.type("i".repeat(50))
        m.key(GameAction.Confirm)
        assertEquals("i".repeat(48), ds.cstr(SAVE_DESC))
        assertEquals(0, ds.u8(SAVE_DESC + SAVE_DESC_LEN))

        // Capture clean Load slot menu right margin (x = 285..319, y = 0x3F..0x46) when slot 0 is short ("Falcon2").
        m.esc(); m.char('l')
        val cleanMargin = m.rect(285, 0x3F, 319, 0x46)
        m.esc()

        // Pre-seed slot 0 with 48 'M's (384 px from x=65 -> far past x=284) and reopen Load slots.
        assertEquals(SaveWriteResult.Ok, saves.write(0, makeSave("M".repeat(SAVE_DESC_LEN))))
        m.esc(); m.char('l')

        assertEquals("M".repeat(SAVE_DESC_LEN), ds.cstr(SLOT_DESCS))
        assertTrue((275..284).any { x -> (0x3F..0x46).any { y -> m.display.screen.get(x, y) == 0 } }, "text must draw inside clip up to x=284")
        assertEquals(cleanMargin, m.rect(285, 0x3F, 319, 0x46), "glyphs must clip at x=284 (DS:5C42)")
        assertEquals(listOf(0, 0, 319, 199), List(4) { ds.s16(CLIP_RECT + 2 * it) }, "DS:C0DA..C0E0 restored")
    }

    /** No-mouse Save/Load end-to-end with real data, including "Hit any key to continue" error box. */
    @Test
    fun noMouseSaveLoadData() {
        val dir = TestData.dataDirOrSkip() ?: return
        val saves = shippedSaves(dir)
        val r = mapLoop(noMouse = true, saves = saves) ?: return
        val m = r.m
        val ds = m.ds

        // 1. Load empty slot 4 -> "Hit any key to continue" + LOAD_EMPTY_ERR box; any key dismisses.
        m.esc()
        m.tap(4) // Control Menu: Load Game (item 1)
        m.key(GameAction.Confirm)
        repeat(3) { m.tap(4) } // Slot 4 (index 3)
        m.key(GameAction.Confirm)
        assertEquals("Hit any key to continue", ds.cstr(ds.u16(FOOTER)))
        m.assertBox(ds.cstr(LOAD_EMPTY_ERR))
        m.char(' ')
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals("275 BC", ds.cstr(MESSAGE))

        // 2. Save to slot 4 as "nm".
        m.esc()
        m.key(GameAction.Confirm) // Control Menu: Save Game (item 0)
        repeat(3) { m.tap(4) } // Slot 4 (index 3)
        m.key(GameAction.Confirm)
        assertEquals(InputContext.SaveDescription, m.context)
        m.type("nm")
        m.key(GameAction.Confirm)
        assertEquals("nm", ds.cstr(SAVE_DESC))
        assertEquals(SaveChunks.SIZE, assertIs<SaveReadResult.Ok>(saves.read(3)).bytes.size)
        assertEquals(InputContext.StrategicMap, m.context)

        // 3. End Turn (0 -> 1).
        m.char('E')
        assertEquals(1, GameState(ds).turn)

        // 4. Load slot 4 -> turn restored to 0, description "nm", back on map.
        m.esc()
        m.tap(4) // Load Game
        m.key(GameAction.Confirm)
        repeat(3) { m.tap(4) } // Slot 4
        m.key(GameAction.Confirm)
        assertEquals(0, GameState(ds).turn)
        assertEquals("nm", ds.cstr(SAVE_DESC))
        assertEquals(InputContext.StrategicMap, m.context)
    }
}
