package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveMeta
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.SaveWriteResult
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class SaveLoadTest {
    @Test
    fun syntheticFixtureChunkTableAndClip() {
        val ds = saveLoadDs()
        val chunks = SaveChunks.table(ds)
        assertEquals(24, chunks.size)
        assertEquals(SaveChunks.SIZE, SaveChunks.gather(ds).size)
        // F7: 0/0 terminator sits at 5C3E..5C41 without overlapping SLOT_CLIP at 5C42..5C49.
        assertEquals(0, ds.u16(0x5C3E))
        assertEquals(0, ds.u16(0x5C40))
        assertEquals(listOf(36, 46, 284, 153), List(4) { ds.s16(SLOT_CLIP + 2 * it) })
        assertEquals(listOf(0, 0, 319, 199), List(4) { ds.s16(SCREEN_CLIP + 2 * it) })
        assertEquals(0, ds.u16(FLOPPY_FLAG))
    }

    @Test
    fun Q_SAVE_02_zeroFilesClearsStale() {
        val ds = saveLoadDs()
        ds.strcpy(SLOT_DESCS, "Old")
        ds.strcpy(SLOT_DESCS + SLOT_DESC_STRIDE * 8, "Stale8")
        ds.strcpy(SLOT_FILES, "0.CSV")
        ds.strcpy(SLOT_FILES + SLOT_FILE_STRIDE, "1.CSV")
        ds.w8(0xA926, 0x5A) // F1: live Overlay 2 variable must not be cleared

        var reads = 0
        val emptyThrowing = object : SaveStorage {
            override fun listSlots(): List<Int> = emptyList()
            override fun read(slot: Int): SaveReadResult {
                reads++
                fail("read($slot) must not be called when listSlots() is empty")
            }
            override fun write(slot: Int, bytes: ByteArray): SaveWriteResult = SaveWriteResult.Ok
        }

        val m = saveLoadMachine(ds = ds, saves = emptyThrowing)
        assertEquals(0, scanSlots(m))
        assertEquals(0, reads)
        for (slot in 0 until SaveStorage.SLOTS) {
            assertEquals("", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * slot), "slot $slot desc")
            assertEquals("", ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * slot), "slot $slot file")
        }
        for (a in SLOT_DESCS until SLOT_DESCS + SaveStorage.SLOTS * SLOT_DESC_STRIDE) {
            assertEquals(0, ds.u8(a), "desc byte 0x${a.toString(16)}")
        }
        for (a in SLOT_FILES until SLOT_FILES + SaveStorage.SLOTS * SLOT_FILE_STRIDE) {
            assertEquals(0, ds.u8(a), "file byte 0x${a.toString(16)}")
        }
        assertEquals(0x5A, ds.u8(0xA926))
    }

    @Test
    fun Q_SAVE_02_deletedSlotCleared() {
        val storage = MemorySaveStorage(
            mapOf(
                0 to makeSave(desc = "Alpha"),
                1 to makeSave(desc = "Beta"),
                2 to makeSave(desc = "Gamma"),
            ),
        )
        val m = saveLoadMachine(saves = storage)

        assertEquals(3, scanSlots(m))
        assertEquals("Alpha", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 0))
        assertEquals("Beta", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 1))
        assertEquals("Gamma", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 2))
        assertEquals("0.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 0))
        assertEquals("1.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 1))
        assertEquals("2.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 2))

        storage.delete(1)
        assertEquals(2, scanSlots(m))
        assertEquals("Alpha", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 0))
        assertEquals("", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 1))
        assertEquals("Gamma", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 2))
        assertEquals("0.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 0))
        assertEquals("2.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 1))
        assertEquals("", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 2))
    }

    @Test
    fun Q_SAVE_02_shortAndBadVersionSkipped() {
        val storage = MemorySaveStorage(
            mapOf(
                0 to makeSave(desc = "Good"),
                1 to ByteArray(0),
                2 to byteArrayOf('1'.code.toByte(), '0'.code.toByte(), 'A'.code.toByte()),
                3 to makeSave(desc = "Short", size = 40),
                4 to makeSave(magic = "10B\u0000", desc = "Wrong"),
                5 to makeSave(desc = "HeaderOnly", size = 4 + SAVE_DESC_LEN),
                6 to makeSave(magic = "10A!", desc = "NoNulInMagic"),
                7 to makeSave(desc = "Unreadable"),
                8 to makeSave(desc = "Almost52", size = 4 + SAVE_DESC_LEN - 1),
            ),
        )
        storage.readFailureSlots = setOf(7)

        val ds = saveLoadDs().apply { w8(0xA926, 0x7E) }
        val m = saveLoadMachine(ds = ds, saves = storage)

        assertEquals(9, scanSlots(m))
        assertEquals("Good", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 0))
        for (slot in 1..4) {
            assertEquals("", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * slot), "slot $slot")
        }
        assertEquals("HeaderOnly", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 5))
        assertEquals("", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 6))
        assertEquals("", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 7))
        assertEquals("", ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 8))
        assertEquals(0x7E, ds.u8(0xA926))
    }

    @Test
    fun Q_SAVE_03_onlyCanonicalSlots() {
        val payloads = mapOf(
            0 to makeSave(desc = "Zero"),
            2 to makeSave(desc = "Two"),
            8 to makeSave(desc = "Eight"),
        )
        val weirdStorage = object : SaveStorage {
            override fun listSlots(): List<Int> = listOf(-1, 8, 0, 9, 2, 2)
            override fun read(slot: Int): SaveReadResult {
                if (slot !in 0 until SaveStorage.SLOTS) fail("out-of-range slot $slot must not be read")
                return payloads[slot]?.let { SaveReadResult.Ok(it.copyOf()) } ?: SaveReadResult.OpenFailed
            }
            override fun write(slot: Int, bytes: ByteArray): SaveWriteResult = SaveWriteResult.Ok
        }

        val m = saveLoadMachine(saves = weirdStorage)
        assertEquals(3, scanSlots(m))
        assertEquals("Zero", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 0))
        assertEquals("Two", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 2))
        assertEquals("Eight", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * 8))
        for (slot in listOf(1, 3, 4, 5, 6, 7)) {
            assertEquals("", m.ds.cstr(SLOT_DESCS + SLOT_DESC_STRIDE * slot), "slot $slot")
        }
        assertEquals("0.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 0))
        assertEquals("2.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 1))
        assertEquals("8.CSV", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 2))
        assertEquals("", m.ds.cstr(SLOT_FILES + SLOT_FILE_STRIDE * 3))
    }

    @Test
    fun Q_SAVE_05_full48CharDescription() {
        val full48 = "i".repeat(SAVE_DESC_LEN)
        val bytes = makeSave(desc = full48).apply {
            // Non-zero bytes immediately after chunk 1 to catch over-reads or missing NUL.
            for (i in 4 + SAVE_DESC_LEN until 4 + SAVE_DESC_LEN + 4) this[i] = 'X'.code.toByte()
        }
        val m = saveLoadMachine(saves = MemorySaveStorage(mapOf(0 to bytes)))
        // Pre-fill the trailing NUL slot with non-zero to verify scanSlots zeroes it.
        m.ds.w8(SLOT_DESCS + SAVE_DESC_LEN, 'Z'.code)

        assertEquals(1, scanSlots(m))
        assertEquals(full48, m.ds.cstr(SLOT_DESCS))
        assertEquals(0, m.ds.u8(SLOT_DESCS + SAVE_DESC_LEN))
    }

    @Test
    fun slotMenuClippedAndRestored() {
        val storage = MemorySaveStorage(mapOf(0 to makeSave(desc = "M".repeat(SAVE_DESC_LEN))))
        val m = saveLoadMachine(saves = storage)
        var picked: Int? = null
        m.start { picked = loadSlotMenu(m) }

        // 48 'M's (width 4, extra 1 -> 240 px from x=65 -> x=305) must clip at SLOT_CLIP x2=284.
        assertEquals(0, m.display.screen.get(280, 0x3F), "text drawn inside clip up to x=284")
        for (y in 0x3F..0x46) {
            for (x in 285..289) {
                val px = m.display.screen.get(x, y)
                assertTrue(px == 7 || px == 8, "($x,$y) expected panel/bevel (7 or 8), got $px")
            }
        }
        // 680F clip restore: DS:C0DA..C0E0 must be restored to SCREEN_CLIP (0, 0, 319, 199).
        assertEquals(listOf(0, 0, 319, 199), List(4) { m.ds.s16(CLIP_RECT + 2 * it) })

        m.post(GameAction.Cancel); m.tick()
        assertEquals(MENU_ESC, picked)
    }

    @Test
    fun saveSlotMenuTitleEraseAndContext() {
        val storage = MemorySaveStorage(mapOf(0 to makeSave(desc = "Old")))
        val m = saveLoadMachine(saves = storage)
        m.context = InputContext.StrategicMap
        var picked: Int? = null
        m.start { picked = saveSlotMenu(m) }

        m.post(GameAction.Char('1'.code)); m.tick()
        assertEquals(InputContext.SaveDescription, m.context)
        assertEquals("Old", m.lineInput)
        assertEquals(SAVE_DESC_LEN, m.lineMaxChars)
        // Index 4 'c' of "Select a Save Position" (x=125..128) overlaps index 5 blank ' ' of "Enter a Game Description".
        for (y in 0x2E..0x33) {
            for (x in 125..128) {
                assertEquals(7, m.display.screen.get(x, y), "old title not erased at ($x,$y)")
            }
        }
        assertEquals(0x0F, m.display.screen.get(100, 0x2E), "'E' of Enter a Game Description")

        m.post(GameAction.Confirm); m.tick()
        assertEquals(0, picked)
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(m.lineInput)
        assertEquals(0, m.lineMaxChars)
        assertEquals("Old", m.ds.cstr(SAVE_DESC))
    }

    @Test
    fun Q_SAVE_05_enterDescriptionEdges() {
        // 1. Empty slot 3 + Enter -> returns 3, "Untitled".
        run {
            val m = saveLoadMachine()
            var picked: Int? = null
            m.start { picked = enterDescription(m, 3) }
            m.post(GameAction.Confirm); m.tick()
            assertEquals(3, picked)
            assertEquals("Untitled", m.ds.cstr(SAVE_DESC))
        }

        // 2. Pre-filled "Old" + 3x Backspace + Enter -> "Untitled".
        run {
            val m = saveLoadMachine()
            m.ds.strcpy(SLOT_DESCS + SLOT_DESC_STRIDE * 1, "Old")
            var picked: Int? = null
            m.start { picked = enterDescription(m, 1) }
            repeat(3) { m.post(GameAction.Backspace); m.tick() }
            m.post(GameAction.Confirm); m.tick()
            assertEquals(1, picked)
            assertEquals("Untitled", m.ds.cstr(SAVE_DESC))
        }

        // 3. Pre-filled "Old" + '2' + Enter -> "Old2".
        run {
            val m = saveLoadMachine()
            m.ds.strcpy(SLOT_DESCS + SLOT_DESC_STRIDE * 2, "Old")
            var picked: Int? = null
            m.start { picked = enterDescription(m, 2) }
            m.post(GameAction.Char('2'.code)); m.tick()
            m.post(GameAction.Confirm); m.tick()
            assertEquals(2, picked)
            assertEquals("Old2", m.ds.cstr(SAVE_DESC))
        }

        // 4. Empty slot + "abc" + Esc -> MENU_ESC, edits remain in DS:A8F0.
        run {
            val m = saveLoadMachine()
            var picked: Int? = null
            m.start { picked = enterDescription(m, 4) }
            for (c in "abc") { m.post(GameAction.Char(c.code)); m.tick() }
            m.post(GameAction.Cancel); m.tick()
            assertEquals(MENU_ESC, picked)
            assertEquals("abc", m.ds.cstr(SAVE_DESC))
        }

        // 5. Narrow synthetic font (width 1, extra 1, mW = 7 -> limit = 205 px): 50 'i's -> stops at 48, DS:A920 == 0.
        run {
            val ds = saveLoadDs().apply {
                repeat(96) { w8(0x2000 + it, 1) }
                w8(0x2000 + 'M'.code - 32, 7)
                w8(SAVE_DESC + SAVE_DESC_LEN, 0)
            }
            val m = saveLoadMachine(ds = ds)
            var picked: Int? = null
            m.start { picked = enterDescription(m, 0) }
            repeat(50) { m.post(GameAction.Char('i'.code)); m.tick() }
            m.post(GameAction.Confirm); m.tick()
            assertEquals(0, picked)
            for (i in 0 until SAVE_DESC_LEN) {
                assertEquals('i'.code, ds.u8(SAVE_DESC + i), "byte $i")
            }
            assertEquals(0, ds.u8(SAVE_DESC + SAVE_DESC_LEN), "DS:A920 stays 0")
        }

        // 6. Wide synthetic font (width 7, extra 1, mW = 7 -> limit = 205 px): 30 'M's -> stops at 26.
        run {
            val ds = saveLoadDs().apply {
                repeat(96) { w8(0x2000 + it, 7) }
            }
            val m = saveLoadMachine(ds = ds)
            var picked: Int? = null
            m.start { picked = enterDescription(m, 0) }
            repeat(30) { m.post(GameAction.Char('M'.code)); m.tick() }
            m.post(GameAction.Confirm); m.tick()
            assertEquals(0, picked)
            assertEquals("M".repeat(26), ds.cstr(SAVE_DESC))
            assertEquals(0, ds.u8(SAVE_DESC + 26))
        }
    }

    @Test
    fun loadSlotMenuReturnsPickOrEsc() {
        run {
            val m = saveLoadMachine()
            var picked: Int? = null
            m.start { picked = loadSlotMenu(m) }
            assertEquals(LOAD_TITLE, m.ds.u16(SLOT_MENU + 0x0C))
            m.post(GameAction.Char('3'.code)); m.tick()
            assertEquals(2, picked)
        }
        run {
            val m = saveLoadMachine()
            var picked: Int? = null
            m.start { picked = loadSlotMenu(m) }
            assertEquals(LOAD_TITLE, m.ds.u16(SLOT_MENU + 0x0C))
            m.post(GameAction.Cancel); m.tick()
            assertEquals(MENU_ESC, picked)
        }
    }

    @Test
    fun noMouseSlotMenu() {
        // Down tap moves lit item from 0 to 1, Enter returns 1.
        run {
            val m = saveLoadMachine(ds = saveLoadDs(noMouse = true))
            var picked: Int? = null
            m.start { picked = loadSlotMenu(m) }
            repeat(10) { m.tick() }
            assertEquals(8, m.display.screen.get(38, 66), "item 0 initially lit")
            assertEquals(7, m.display.screen.get(38, 76), "item 1 initially unlit")

            m.post(GameAction.Direction(4, true))
            m.post(GameAction.Direction(4, false))
            m.tick(); m.tick()
            assertEquals(7, m.display.screen.get(38, 66), "item 0 unlit after Down tap")
            assertEquals(8, m.display.screen.get(38, 76), "item 1 lit after Down tap")

            m.post(GameAction.Confirm); m.tick()
            assertEquals(1, picked)
        }
        // Esc returns MENU_ESC.
        run {
            val m = saveLoadMachine(ds = saveLoadDs(noMouse = true))
            var picked: Int? = null
            m.start { picked = loadSlotMenu(m) }
            m.post(GameAction.Cancel); m.tick()
            assertEquals(MENU_ESC, picked)
        }
    }

    @Test
    fun saveAndLoadRoundTrip() {
        val storage = MemorySaveStorage()
        val m = saveLoadMachine(saves = storage)
        val s = GameState(m.ds)
        s.turn = 42
        s.treasury = 999
        s.rank = 3
        s.setProvinceStatus(4, 2)

        var step = 0
        m.start {
            saveGame(m); step = 1
            nextTick()
            loadGame(m); step = 2
        }
        m.post(GameAction.Char('4'.code)); m.tick() // slot 3
        for (c in "Campaign") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Confirm); m.tick()
        assertEquals(1, step)

        assertEquals("3.csv", m.ds.cstr(SAVE_FILENAME))
        val stored = (storage.read(3) as? SaveReadResult.Ok)?.bytes ?: fail("slot 3 must exist")
        assertEquals(SaveChunks.SIZE, stored.size)
        assertContentEquals(stored, m.ds.bytes.copyOfRange(MESSAGE, MESSAGE + SaveChunks.SIZE))

        // Overwrite live state + AC60 scratch before loading slot 3 back.
        s.turn = 7
        s.treasury = 123
        s.rank = 1
        s.setProvinceStatus(4, 0)
        m.ds.strcpy(SAVE_DESC, "Other")
        m.ds.strcpy(SAVE_FILENAME, "0.csv")
        m.ds.bytes.fill(0, MESSAGE, MESSAGE + SaveChunks.SIZE)

        m.tick() // advance past nextTick() into loadGame
        m.post(GameAction.Char('4'.code)); m.tick() // slot 3
        assertEquals(2, step)

        assertEquals("3.csv", m.ds.cstr(SAVE_FILENAME))
        assertContentEquals(stored, m.ds.bytes.copyOfRange(MESSAGE, MESSAGE + SaveChunks.SIZE))
        assertContentEquals(stored, SaveChunks.gather(m.ds))
        assertEquals(42, s.turn)
        assertEquals(999, s.treasury)
        assertEquals(3, s.rank)
        assertEquals(2, s.provinceStatus(4))
        assertEquals("Campaign", m.ds.cstr(SAVE_DESC))
    }

    @Test
    fun Q_SAVE_01_unsavedFieldsKeptOnLoad() {
        val storage = MemorySaveStorage()
        val m = saveLoadMachine(saves = storage)
        val s = GameState(m.ds)
        s.turn = 18
        s.treasury = 750
        s.rank = 4

        var step = 0
        m.start {
            saveGame(m); step = 1
            nextTick()
            loadGame(m); step = 2
        }
        m.post(GameAction.Char('1'.code)); m.tick() // slot 0
        for (c in "Session") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Confirm); m.tick()
        assertEquals(1, step)
        val savedBytes = (storage.read(0) as? SaveReadResult.Ok)?.bytes ?: fail("slot 0 must exist")

        // Mutate saved chunks so Load visibly restores all 24 chunks, and poke all 7 unsaved DS locations.
        s.turn = 99
        s.treasury = 1
        s.rank = 0
        m.ds.w8(INVASION_ODDS, 40)
        m.ds.w16(0x00C8, 0x1234)
        m.ds.w16(0x00CA, 0x5678)
        m.ds.w8(0x800D, 25)
        m.ds.w8(0x7EA2, 0x42)
        m.ds.w16(0x1156, 7)
        m.ds.w8(0x1A08 + 0x10, 5)
        m.ds.w8(0x892E, 3)

        m.tick() // advance past nextTick() into loadGame
        m.post(GameAction.Char('1'.code)); m.tick() // slot 0
        assertEquals(2, step)

        assertContentEquals(savedBytes, SaveChunks.gather(m.ds))
        assertEquals(40, m.ds.u8(INVASION_ODDS))
        assertEquals(0x1234, m.ds.u16(0x00C8))
        assertEquals(0x5678, m.ds.u16(0x00CA))
        assertEquals(25, m.ds.u8(0x800D))
        assertEquals(0x42, m.ds.u8(0x7EA2))
        assertEquals(7, m.ds.u16(0x1156))
        assertEquals(5, m.ds.u8(0x1A08 + 0x10))
        assertEquals(3, m.ds.u8(0x892E))
    }

    @Test
    fun Q_SAVE_03_shortFileRejectedOnLoad() {
        // 100-byte truncated save (>= 52 bytes so scanSlots lists "Trunc", != 1,780 so loadFile rejects it).
        run {
            val storage = MemorySaveStorage(mapOf(0 to makeSave(desc = "Trunc", size = 100)))
            val m = saveLoadMachine(saves = storage)
            val s = GameState(m.ds)
            s.turn = 77
            m.ds.strcpy(MESSAGE, "KEEP")
            m.debugModified = true

            var done = false
            m.start { loadGame(m); done = true }
            assertEquals("Trunc", m.ds.cstr(SLOT_DESCS))
            m.post(GameAction.Char('1'.code)); m.tick()
            assertFalse(done, "LOAD_OPEN_ERR box must wait for dismissal")
            assertMessageBox(m, "Load Failed\nCould not open file")

            dismissBox(m)
            assertTrue(done)
            assertEquals(77, s.turn)
            assertEquals("KEEP", m.ds.cstr(MESSAGE))
            assertTrue(m.debugModified)
        }

        // Oversized (1,781-byte) save is also rejected by the exact 1,780-byte check.
        run {
            val storage = MemorySaveStorage(mapOf(0 to makeSave(desc = "TooBig", size = SaveChunks.SIZE + 1)))
            val m = saveLoadMachine(saves = storage)
            GameState(m.ds).turn = 88

            var done = false
            m.start { loadGame(m); done = true }
            m.post(GameAction.Char('1'.code)); m.tick()
            assertFalse(done)
            assertMessageBox(m, "Load Failed\nCould not open file")
            dismissBox(m)
            assertTrue(done)
            assertEquals(88, GameState(m.ds).turn)
        }
    }

    @Test
    fun Q_SAVE_04_floppyPromptsDisabled() {
        val ds = saveLoadDs().apply {
            w16(FLOPPY_FLAG, 1)
            strcpy(0x5AAF, "Insert Save Disk")
            strcpy(0x5ADF, "Insert Game Disk")
        }
        val m = saveLoadMachine(ds = ds)

        var step = 0
        m.start {
            saveGame(m); step = 1
            nextTick()
            loadGame(m); step = 2
        }
        assertEquals(SAVE_TITLE, m.ds.u16(SLOT_MENU + 0x0C))
        assertEquals(0, step)
        m.post(GameAction.Cancel); m.tick()
        assertEquals(1, step, "saveGame must skip floppy prompts and exit immediately on Esc")

        m.tick() // advance past nextTick() into loadGame
        assertEquals(LOAD_TITLE, m.ds.u16(SLOT_MENU + 0x0C))
        assertEquals(1, step)
        m.post(GameAction.Cancel); m.tick()
        assertEquals(2, step, "loadGame must skip floppy prompts and exit immediately on Esc")
    }

    @Test
    fun errorBoxes() {
        // 1. CreateFailed: DS:AC60 untouched ("KEEP"), shows SAVE_CREATE_ERR.
        run {
            val storage = MemorySaveStorage().apply { writeFailure = SaveWriteResult.CreateFailed }
            val m = saveLoadMachine(saves = storage)
            m.ds.strcpy(MESSAGE, "KEEP")

            var done = false
            m.start { saveGame(m); done = true }
            m.post(GameAction.Char('5'.code)); m.tick() // slot 4
            m.post(GameAction.Confirm); m.tick()
            assertFalse(done)
            assertMessageBox(m, "Save Failed\nCould not create file")
            assertEquals("KEEP", m.ds.cstr(MESSAGE))
            assertEquals("4.csv", m.ds.cstr(SAVE_FILENAME))
            dismissBox(m)
            assertTrue(done)
        }

        // 2. WriteFailed: DS:AC60 gathered before write failed, shows SAVE_WRITE_ERR.
        run {
            val storage = MemorySaveStorage().apply { writeFailure = SaveWriteResult.WriteFailed }
            val m = saveLoadMachine(saves = storage)

            var done = false
            m.start { saveGame(m); done = true }
            m.post(GameAction.Char('5'.code)); m.tick() // slot 4
            for (c in "test") { m.post(GameAction.Char(c.code)); m.tick() }
            m.post(GameAction.Confirm); m.tick()
            assertFalse(done)
            assertMessageBox(m, "Save Failed\nCould not write file")
            assertEquals("10A", m.ds.cstr(MESSAGE))
            assertEquals("test", m.ds.cstr(MESSAGE + 4))
            assertEquals("4.csv", m.ds.cstr(SAVE_FILENAME))
            dismissBox(m)
            assertTrue(done)
        }

        // 3. Load empty slot 4: shows LOAD_EMPTY_ERR.
        run {
            val m = saveLoadMachine()

            var done = false
            m.start { loadGame(m); done = true }
            m.post(GameAction.Char('5'.code)); m.tick() // slot 4
            assertFalse(done)
            assertMessageBox(m, "No saved game\nat that position")
            dismissBox(m)
            assertTrue(done)
            assertEquals("0.csv", m.ds.cstr(SAVE_FILENAME))
        }

        // 4. Load OpenFailed on slot 0 (scan's first read succeeds, loadFile's second read returns OpenFailed).
        run {
            var reads = 0
            val flakyStorage = object : SaveStorage {
                override fun listSlots(): List<Int> = listOf(0)
                override fun read(slot: Int): SaveReadResult {
                    reads++
                    return if (slot == 0 && reads == 1) {
                        SaveReadResult.Ok(makeSave(desc = "Vanished"))
                    } else {
                        SaveReadResult.OpenFailed
                    }
                }
                override fun write(slot: Int, bytes: ByteArray): SaveWriteResult = SaveWriteResult.Ok
            }
            val m = saveLoadMachine(saves = flakyStorage)

            var done = false
            m.start { loadGame(m); done = true }
            assertEquals("Vanished", m.ds.cstr(SLOT_DESCS))
            m.post(GameAction.Char('1'.code)); m.tick() // slot 0
            assertEquals(2, reads)
            assertFalse(done)
            assertMessageBox(m, "Load Failed\nCould not open file")
            dismissBox(m)
            assertTrue(done)
        }
    }

    @Test
    fun debugModifiedSidecarRoundTrip() {
        val storage = MemorySaveStorage()
        val m = saveLoadMachine(saves = storage)

        var step = 0
        m.debugModified = true
        m.start {
            saveGame(m); step = 1
            nextTick()
            loadGame(m); step = 2
            nextTick()
            saveGame(m); step = 3
            nextTick()
            loadGame(m); step = 4
        }

        m.post(GameAction.Char('3'.code)); m.tick() // slot 2
        for (c in "Mod") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Confirm); m.tick()
        assertEquals(1, step)

        val modBytes = (storage.read(2) as? SaveReadResult.Ok)?.bytes ?: fail("slot 2 must exist")
        assertEquals(SaveChunks.SIZE, modBytes.size)
        assertContentEquals(SaveChunks.gather(m.ds), modBytes)
        assertEquals(SaveMeta(debugModified = true), storage.readMeta(2))

        m.debugModified = false
        m.tick() // enter loadGame
        m.post(GameAction.Char('3'.code)); m.tick() // slot 2
        assertEquals(2, step)
        assertTrue(m.debugModified)

        m.debugModified = false
        m.tick() // enter saveGame
        m.post(GameAction.Char('3'.code)); m.tick() // slot 2
        repeat(3) { m.post(GameAction.Backspace); m.tick() }
        for (c in "Clean") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Confirm); m.tick()
        assertEquals(3, step)
        assertNull(storage.readMeta(2))

        m.debugModified = true
        m.tick() // enter loadGame
        m.post(GameAction.Char('3'.code)); m.tick() // slot 2
        assertEquals(4, step)
        assertFalse(m.debugModified)
    }

    @Test
    fun saveEscapeDoesNotWrite() {
        val storage = MemorySaveStorage()
        val m = saveLoadMachine(saves = storage)

        var done = false
        m.start { saveGame(m); done = true }
        m.post(GameAction.Char('5'.code)); m.tick() // slot 4
        for (c in "nope") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Cancel); m.tick()
        assertTrue(done)
        assertFalse(4 in storage.listSlots())
        assertEquals("nope", m.ds.cstr(SAVE_DESC))
    }

    @Test
    fun gameHooksWiredToSaveAndLoad() {
        val storage = MemorySaveStorage()
        val m = saveLoadMachine(saves = storage)
        val hooks = GameHooks()
        GameState(m.ds).turn = 55

        var step = 0
        m.start {
            with(hooks) { save(m) }; step = 1
            nextTick()
            with(hooks) { load(m) }; step = 2
        }
        m.post(GameAction.Char('2'.code)); m.tick() // slot 1
        for (c in "Hooked") { m.post(GameAction.Char(c.code)); m.tick() }
        m.post(GameAction.Confirm); m.tick()
        assertEquals(1, step)
        assertTrue(1 in storage.listSlots())

        GameState(m.ds).turn = 9
        m.tick() // enter load
        m.post(GameAction.Char('2'.code)); m.tick() // slot 1
        assertEquals(2, step)
        assertEquals(55, GameState(m.ds).turn)
        assertEquals("Hooked", m.ds.cstr(SAVE_DESC))
    }

    private fun assertMessageBox(m: GameMachine, expectedText: String) {
        val twin = saveLoadMachine()
        twin.start { messageBox(twin, expectedText) }
        val font = twin.gfx.font()
        val footer = twin.ds.cstr(twin.ds.u16(FOOTER))
        val r = TextLayout.rect(font, expectedText, 0x9F, 0x63, 1, TextLayout.measure(font, footer))
        val x1 = r[0] - 7
        val y1 = r[1] - 7
        val x2 = r[2] + 7
        val y2 = r[3] + 7
        for (y in y1..y2) {
            for (x in x1..x2) {
                assertEquals(
                    twin.display.screen.get(x, y),
                    m.display.screen.get(x, y),
                    "messageBox mismatch for '$expectedText' at ($x,$y)",
                )
            }
        }
    }

    private fun dismissBox(m: GameMachine) {
        m.post(GameAction.PointerButton(1, true))
        m.tick(); m.tick()
        m.post(GameAction.PointerButton(1, false))
        m.tick(); m.tick()
    }

    companion object {
        /** Full 24-chunk `(ptr, len)` table from `tools/save.py layout` (`DS:5BDE..5C3D` + 0/0 at `5C3E..5C41`). */
        internal val SAVE_CHUNKS = listOf(
            0x5B0E to 4,
            0xA8F0 to 48,
            0x048E to 4,
            0x526C to 864,
            0x1918 to 240,
            0x110E to 72,
            0xC112 to 196,
            0x7E3E to 100,
            0x5971 to 1,
            0x634E to 1,
            0x634A to 2,
            0x594A to 2,
            0x634C to 2,
            0x8BA6 to 1,
            0x154C to 4,
            0x154A to 2,
            0x1A1C to 144,
            0x87EE to 3,
            0xC082 to 28,
            0xC0F8 to 16,
            0x0ED4 to 3,
            0x0ED8 to 4,
            0x5FC0 to 1,
            0x0EDC to 38,
        )

        internal fun makeSave(
            magic: String = SaveStorage.VERSION_MAGIC,
            desc: String = "",
            size: Int = SaveChunks.SIZE,
        ): ByteArray = ByteArray(size).apply {
            magic.forEachIndexed { i, c -> if (i < size) this[i] = c.code.toByte() }
            desc.take(SAVE_DESC_LEN).forEachIndexed { i, c -> if (4 + i < size) this[4 + i] = c.code.toByte() }
        }

        /**
         * Shared synthetic DS fixture for Save/Load tests (Tasks 4–6):
         * `SyntheticBoot.ds()` + `MainStartup.apply`, font 0 copied to `0x9B56` with blank space glyph,
         * `PROMPT_ERASE`, `FOOTER`, `SLOT_CLIP`, `SLOT_MENU` + 9 items `"1 -"`..`"9 -"`,
         * all Save/Load DS strings, and the full 24-chunk table summing to `SaveChunks.SIZE` (1,780 bytes).
         */
        internal fun saveLoadDs(noMouse: Boolean = false): DsImage = SyntheticBoot.ds().also { ds ->
            MainStartup.apply(ds, BootOptions(biosTicks = 4, noMouse = noMouse))
            // Active font 0 (`ov1:B18A` copies 10-byte descriptor A05C -> 9B56) and blank space glyph (char 32).
            ds.bytes.copyInto(ds.bytes, 0x9B56, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
            ds.bytes.fill(0, 0x2100, 0x2106)
            ds.w16(PROMPT_ERASE, 0x0007)

            ds.strcpy(0x3E16, "Hit any key to continue")
            ds.strcpy(0x3E2E, "Click to continue")
            ds.w16(FOOTER, if (noMouse) 0x3E16 else 0x3E2E)

            // Save/Load DS strings at their shipped OVL0 DGROUP offsets.
            ds.strcpy(SAVE_VERSION, "10A")
            ds.strcpy(SAVE_FILENAME, "0.csv")
            ds.strcpy(SAVE_TITLE, "Select a Save Position")
            ds.strcpy(SAVE_DESC_TITLE, "Enter a Game Description")
            ds.strcpy(LOAD_TITLE, "Select a Game to Load")
            ds.strcpy(SAVE_WRITE_ERR, "Save Failed\nCould not write file")
            ds.strcpy(SAVE_CREATE_ERR, "Save Failed\nCould not create file")
            ds.strcpy(LOAD_EMPTY_ERR, "No saved game\nat that position")
            ds.strcpy(LOAD_OPEN_ERR, "Load Failed\nCould not open file")
            ds.strcpy(UNTITLED, "Untitled")

            // Slot menu items ("1 -".."9 -" at 0x5A8A..0x5AAD, 9 × 12-byte descriptors at 0x5B60..0x5BCB).
            val itemsBase = 0x5B60
            val labelsBase = 0x5A8A
            val emptyTitle = 0x5AAE
            ds.w8(emptyTitle, 0)
            for (i in 0 until SaveStorage.SLOTS) {
                val labelAddr = labelsBase + 4 * i
                ds.strcpy(labelAddr, "${i + 1} -")
                val itemAddr = itemsBase + 12 * i
                ds.w16(itemAddr, labelAddr)
                ds.w8(itemAddr + 2, '1'.code + i)
                ds.w8(itemAddr + 3, 0)
                listOf(6, 23 + 10 * i, 254, 33 + 10 * i).forEachIndexed { j, v ->
                    ds.w16(itemAddr + 4 + 2 * j, v)
                }
            }
            // 18-byte SLOT_MENU descriptor at 0x5BCC (x1=30, y1=40, x2=290, y2=159, colour=0, count=9, flag=0xFF, active=0xFFFF).
            listOf(30, 40, 290, 159, 0, itemsBase, emptyTitle).forEachIndexed { j, v ->
                ds.w16(SLOT_MENU + 2 * j, v)
            }
            ds.w8(SLOT_MENU + 0x0E, SaveStorage.SLOTS)
            ds.w8(SLOT_MENU + 0x0F, 0xFF)
            ds.w16(SLOT_MENU + 0x10, 0xFFFF)

            // Full 24-chunk gather/scatter table at DS:5BDE..5C3D + (0, 0) terminator at 5C3E..5C41.
            SAVE_CHUNKS.forEachIndexed { i, (ptr, len) ->
                ds.w16(SaveChunks.TABLE + 4 * i, ptr)
                ds.w16(SaveChunks.TABLE + 4 * i + 2, len)
            }
            ds.w16(SaveChunks.TABLE + 4 * SAVE_CHUNKS.size, 0)
            ds.w16(SaveChunks.TABLE + 4 * SAVE_CHUNKS.size + 2, 0)

            // SLOT_CLIP at DS:5C42..5C49 (36, 46, 284, 153).
            listOf(36, 46, 284, 153).forEachIndexed { i, v -> ds.w16(SLOT_CLIP + 2 * i, v) }
        }

        internal fun saveLoadMachine(
            ds: DsImage = saveLoadDs(),
            saves: SaveStorage = MemorySaveStorage(),
        ): GameMachine = GameMachine(ds, SyntheticBoot.assets(), saves = saves)
    }
}
