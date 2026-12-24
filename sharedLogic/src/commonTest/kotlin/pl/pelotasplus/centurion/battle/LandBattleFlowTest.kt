package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLES_WON
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.COURAGE_NAMES
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.LEADER_NAMES
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEIGHBOURS
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.strcpy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LandBattleFlowTest {

    private class RecordingMusic : MusicSink {
        val events = mutableListOf<String>()
        override fun play(song: Int) { events += "play:$song" }
        override fun stop() { events += "stop" }
    }

    /** Minimal valid 2×2 CBM block (14-byte header + 1 LZSS literal flag byte `0xFF` + 2 pixel bytes). */
    private fun tinyCbm(fillNibble: Int = 2): ByteArray {
        val px = ((fillNibble and 0xF) shl 4) or (fillNibble and 0xF)
        return byteArrayOf(
            2, 0,       // width = 2
            0, 0,       // x = 0
            0, 0,       // y = 0
            1,          // bpr = 1
            2,          // height = 2
            15,         // key = 15
            0,          // palette = 0
            2, 0, 0, 0, // size = 2
            0xFF.toByte(),
            px.toByte(),
            px.toByte(),
        )
    }

    private fun syntheticBattleAssets(tacticsRaw: ByteArray = ByteArray(TacticsTable.EXPECTED_SIZE) { 0x80.toByte() }): StrategicAssets {
        val cbm = tinyCbm()
        val dummySprite = Picture(1, 1, 0, 0, 15, 0, byteArrayOf(1), usesPaletteTable = true)
        return object : StrategicAssets {
            override val mapCbm: ByteArray = cbm
            override val newGame: ByteArray = ByteArray(1780)
            override fun batl(name: String): ByteArray = cbm
            override fun batlBlock(name: String): ByteArray = tacticsRaw
            override fun batlSprites(prefix: String, remap: ByteArray?): List<Picture> = List(80) { dummySprite }
        }
    }

    private fun setupFlowMachine(
        soundEnabled: Boolean = false,
        tacticsRaw: ByteArray = ByteArray(TacticsTable.EXPECTED_SIZE) { 0x80.toByte() },
        noMouse: Boolean = false,
    ): Pair<GameMachine, RecordingMusic> {
        val ds = SyntheticBoot.ds().also {
            MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse))
        }
        setupSyntheticBattleDs(ds, soundEnabled, noMouse)
        val music = RecordingMusic()
        val m = GameMachine(ds, SyntheticBoot.assets(), music, syntheticBattleAssets(tacticsRaw))
        m.context = InputContext.StrategicMap
        m.cursor.setSprite(m.assets.init[0], 0)
        m.cursor.show()
        return m to music
    }

    private fun setupSyntheticBattleDs(ds: DsImage, soundEnabled: Boolean, noMouse: Boolean) {
        // Simple 5x8 font at DS:9B56, stored at 0x8000..0x84FF (clear of 0x0680 cursor state).
        ds.w16(0x9B56, 0x8000)
        ds.w16(0x9B58, 0x8100)
        ds.w16(0x9B5A, 0x8200)
        ds.w8(FONT_H, 8)
        ds.w8(FONT_L, 2)
        ds.w8(0x9B5E, 1)
        ds.w8(0x9B5F, 0)
        for (ch in 0x20..0x7E) {
            val g = ch - 0x20
            ds.w8(0x8000 + g, 4)
            repeat(8) { row -> ds.w8(0x8200 + g * 8 + row, if (ch == 0x20) 0 else 0x80) }
        }
        ds.w16(0x9B24, 0xFFFF)
        ds.w16(0xC0DA, 0); ds.w16(0xC0DC, 0); ds.w16(0xC0DE, 319); ds.w16(0xC0E0, 199)
        ds.w16(0x9ABA, 0xFFFF)
        ds.w16(0x9AC0, 0); ds.w16(0x9AC2, 0); ds.w16(0x9AC4, 319); ds.w16(0x9AC6, 199)
        ds.w16(PANEL_COLOUR, 7)
        ds.w8(0x3EE9, if (soundEnabled) 0xFF else 0x00)
        ds.w8(LEVELS, 0)

        var pool = 0x2400
        fun alloc(s: String): Int {
            val addr = pool
            ds.strcpy(addr, s)
            pool += s.length + 1
            return addr
        }

        // Footer for messageBox (DS:3E40) & commander assignment string (DS:1F89).
        ds.w16(FOOTER, alloc(if (noMouse) "Hit any key to continue" else "Click to continue"))
        ds.strcpy(0x1F89, " is assigned\nto command ")

        // Roman numeral tables (017f:6738).
        val ones = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX")
        val tens = listOf("", "X", "XX", "XXX", "XL", "L", "LX", "LXX", "LXXX", "XC")
        val hundreds = listOf("", "C", "CC", "CCC", "CD", "D", "DC", "DCC", "DCCC", "CM")
        ones.forEachIndexed { idx, s -> ds.w16(0x4F5A + 2 * idx, alloc(s)) }
        tens.forEachIndexed { idx, s -> ds.w16(0x4F6E + 2 * idx, alloc(s)) }
        hundreds.forEachIndexed { idx, s -> ds.w16(0x4F82 + 2 * idx, alloc(s)) }
        ds.strcpy(0x4F54, "OOPS")

        // Unit geometry, combat & animation tables.
        listOf(2, 2, 2, 1).forEachIndexed { i, v -> ds.w8(UNIT_WIDTH + i, v) }
        listOf(2, 3, 2, 2).forEachIndexed { i, v -> ds.w8(UNIT_DEPTH + i, v) }
        for (i in 0 until 36) ds.w8(DAMAGE_DIV + i, 4)
        listOf(15, 2, 50).forEachIndexed { i, v -> ds.w8(HIT_DIV + i, v) }
        for (i in 0 until 16) ds.w8(RELEASE_THRESH + i, 50)
        listOf(500, 400, 300, 200).forEachIndexed { i, v -> ds.w16(COHORT_MIN + 2 * i, v) }

        val seqPtr = pool
        ds.w8(seqPtr, 0xFF) // identity sequence
        pool += 2
        val posePtr = pool
        repeat(8) { ds.w8(posePtr + 2 * it, 0); ds.w8(posePtr + 2 * it + 1, 0) }
        pool += 16
        for (a in 0 until 84) {
            ds.w16(ANIM_BASE_PIC + 2 * a, 0)
            ds.w8(ANIM_FRAMES + a, 4)
            ds.w16(ANIM_SEQ_PTR + 2 * a, seqPtr)
            ds.w16(POSE_OFFSET_PTR + 2 * a, posePtr)
        }
        for (i in 0 until 80) ds.w8(CMD_ANIM + i, 0)
        for (i in 0 until 8) ds.w8(INIT_ANIM + i, 0)
        for (i in 0 until 16) ds.w8(NEXT_CMD_AFTER + i, 0)
        for (i in 0 until 16) ds.w8(REMAP_TABLE + i, i)
        for (n in 0 until 27) ds.w8(ENEMY_COLOURS + n, 1)

        // Choose Formation menu (DS:73B6) with 4 formations: B, W, R, L.
        val formTitle = alloc("Choose Formation")
        val formItems = pool
        val formEntries = listOf("Balanced Army" to 'B', "Wedge" to 'W', "Reserve" to 'R', "Line" to 'L')
        pool += formEntries.size * 12
        formEntries.forEachIndexed { idx, (label, hk) ->
            val it = formItems + 12 * idx
            ds.w16(it + 0, alloc(label))
            ds.w8(it + 2, hk.code)
            ds.w8(it + 3, 0)
            ds.w16(it + 4, 6); ds.w16(it + 6, 20 + 10 * idx)
            ds.w16(it + 8, 120); ds.w16(it + 10, 29 + 10 * idx)
        }
        ds.w16(FORM_MENU + 0, 80); ds.w16(FORM_MENU + 2, 40)
        ds.w16(FORM_MENU + 4, 230); ds.w16(FORM_MENU + 6, 120)
        ds.w16(FORM_MENU + 8, 0)
        ds.w16(FORM_MENU + 0x0A, formItems)
        ds.w16(FORM_MENU + 0x0C, formTitle)
        ds.w8(FORM_MENU + 0x0E, formEntries.size)
        ds.w8(FORM_MENU + 0x0F, 0)
        ds.w16(FORM_MENU + 0x10, 0xFFFF)

        // Choose Tactic menu (DS:73C8) with 5 items: 1..5.
        val tacTitle = alloc("Choose Tactic")
        val tacItems = pool
        val standFast = alloc("Stand Fast")
        pool += 5 * 12
        for (i in 0 until 5) {
            val it = tacItems + 12 * i
            ds.w16(it + 0, if (i == 4) standFast else alloc("Tactic $i"))
            ds.w8(it + 2, '1'.code + i)
            ds.w8(it + 3, 0)
            ds.w16(it + 4, 6); ds.w16(it + 6, 20 + 10 * i)
            ds.w16(it + 8, 120); ds.w16(it + 10, 29 + 10 * i)
        }
        ds.w16(TACTIC_MENU + 0, 80); ds.w16(TACTIC_MENU + 2, 40)
        ds.w16(TACTIC_MENU + 4, 230); ds.w16(TACTIC_MENU + 6, 130)
        ds.w16(TACTIC_MENU + 8, 0)
        ds.w16(TACTIC_MENU + 0x0A, tacItems)
        ds.w16(TACTIC_MENU + 0x0C, tacTitle)
        ds.w8(TACTIC_MENU + 0x0E, 5)
        ds.w8(TACTIC_MENU + 0x0F, 0)
        ds.w16(TACTIC_MENU + 0x10, 0xFFFF)

        // Formation records (5 × 44 bytes): non-overlapping slots around center of the 48×48 diamond.
        for (f in 0 until 5) {
            val rec = pool
            pool += 44
            ds.w16(FORMATION_PTRS + 2 * f, rec)
            // 17 slots at rec+2..rec+35: well-spaced (dx, dy) offsets.
            for (s in 0 until 17) {
                val col = s % 5
                val row = s / 5
                ds.w8(rec + 2 + 2 * s, col * 3)
                ds.w8(rec + 3 + 2 * s, row * 3)
            }
            // Base positions: Rome (side 0) at (16, 26), Enemy (side 1) at (30, 18).
            ds.w8(rec + 0x24, 16); ds.w8(rec + 0x25, 26)
            ds.w8(rec + 0x26, 30); ds.w8(rec + 0x27, 18)
            // 4 cavalry flank slots at rec+0x28..0x2B.
            for (j in 0 until 4) ds.w8(rec + 0x28 + j, j)
        }

        // 25 tactic records at DS:76F6 (10B each: namePtr, off0, off1, off2, aggressive, pad).
        for (f in 0 until 5) {
            for (t in 0 until 5) {
                val rec = TACTIC_RECORDS + 10 * (5 * f + t)
                ds.w16(rec + 0, if (t == 4) standFast else alloc("Tactic $f-$t"))
                ds.w16(rec + 2, 0)      // row 0 of tactics table
                ds.w16(rec + 4, 0xFFFF)
                ds.w16(rec + 6, 0xFFFF)
                ds.w8(rec + 8, 0)       // non-aggressive
                ds.w8(rec + 9, 0)
            }
        }

        // Enemy formation odds: 100% formation 0 for all styles/buckets.
        for (row in 0 until 20) {
            ds.w8(ENEMY_FORM_ODDS + row * 5 + 0, 100)
        }
        // Enemy tactic odds: null pointer -> rng.next(4).
        for (k in 0 until 25) ds.w16(ENEMY_TACTIC_ODDS + 2 * k, 0)

        // Command bar rects & labels & strings.
        val barRects = listOf(
            intArrayOf(124, 2, 209, 20),
            intArrayOf(289, 2, 317, 20),
            intArrayOf(211, 2, 244, 20),
            intArrayOf(246, 2, 287, 20),
        )
        val barLabels = listOf("Select Roman Unit", "Done", "Melee", "Retreat")
        barRects.forEachIndexed { k, r ->
            for (j in 0 until 4) ds.w16(BAR_RECTS + 8 * k + 2 * j, r[j])
            ds.w16(BAR_LABELS + 2 * k, alloc(barLabels[k]))
        }
        ds.w16(0x74B6, alloc("Release"))
        ds.w16(0x74B8, alloc(" The Legion!"))
        ds.w16(0x74BA, alloc(" Cohort"))
        ds.strcpy(0x74D4, "Run Away!\nRun Away!")
        ds.strcpy(0x74E8, "Run Away!")
        ds.strcpy(0x74F2, " ")
        listOf("Panicky", "Weak", "Good", "Fierce").forEachIndexed { k, s ->
            ds.w16(COURAGE_NAMES + 2 * k, alloc(s))
            ds.w16(0x7544 + 2 * k, 0x0F)
        }

        // Battle report strings at DS:7AD4..7B05.
        val lossOutcome = alloc("an\nignominious defeat for Rome\n\n")
        val winOutcome = alloc("a\nglorious victory for Rome!\n\n")
        val winTitle = alloc("A Glorious Victory!")
        val lossTitle = alloc("An Ignominious Defeat")
        ds.w16(0x7AD4, lossOutcome)
        ds.w16(0x7AD6, winOutcome)
        ds.w16(0x7AD8, winTitle)
        ds.w16(0x7ADA, lossTitle)
        val pieces = listOf(
            "\n\nIn a fierce battle, ", // 7ADE
            " ",                        // 7AE0
            "",                         // 7AE2 (legion name)
            " fought ",                 // 7AE4
            "",                         // 7AE6 (place name)
            " under ",                  // 7AE8
            "",                         // 7AEA (leader)
            " (",                       // 7AEC
            "",                         // 7AEE (enemy tactic)
            ") vs ",                    // 7AF0
            "",                         // 7AF2 (player tactic)
            " led by ",                 // 7AF4
            "",                         // 7AF6 (commander)
            " resulting in ",           // 7AF8
            "",                         // 7AFA (outcome)
            "Casualties: ",             // 7AFC
            "",                         // 7AFE (legion name 2)
            " / ",                      // 7B00
            "",                         // 7B02 (place name 2)
            "\nSurvivors",              // 7B04
        )
        pieces.forEachIndexed { idx, s -> ds.w16(0x7ADE + 2 * idx, alloc(s)) }

        // Place & leader names.
        for (p in 0 until GameState.PROVINCE_COUNT) {
            ds.w16(PLACE_NAMES + 2 * p, alloc("Prov$p"))
            ds.w16(LEADER_NAMES + 2 * p, alloc("Leader$p"))
            for (nb in 0 until 8) ds.w8(NEIGHBOURS + 8 * p + nb, 0xFF)
        }

        // Commanders: 0 = active on legion 0, 1 = free replacement, others dead/used.
        for (c in 0 until GameState.COMMANDER_COUNT) {
            val base = GameState.COMMANDERS + 6 * c
            ds.w16(base, alloc(if (c == 1) "Mark Antony" else "Cmd$c"))
            ds.w8(base + 2, 10) // charisma
            ds.w8(base + 3, 12) // voice
            ds.w8(base + 4, if (c == 0) 0 else if (c == 1) 1 else 2)
        }

        // Province 11 (Alpes): terrain = 0 (grass), native inf = 500, cav = 0, ele = 0, disc = 50, courage = 60.
        val prov = GameState.PROVINCES + 32 * 11
        ds.w16(prov + 0x04, 500)  // native inf
        ds.w16(prov + 0x06, 0)    // native cav
        ds.w16(prov + 0x08, 3000) // manpower
        ds.w16(prov + 0x0A, 5000) // max manpower
        ds.w8(prov + 0x0D, 0)     // terrain
        ds.w8(prov + 0x0E, 60)    // courage
        ds.w8(prov + 0x0F, 50)    // discipline
        ds.w8(prov + 0x10, 0)     // elephants
        ds.w8(prov + 0x1A, 0)     // style

        // Legion 0: alive, type 0, 500 inf, 0 cav, num 1, courage 75, commander 0.
        val leg = GameState.LEGIONS
        ds.strcpy(leg, " Ital")
        ds.w16(leg + 0x06, 500) // inf
        ds.w16(leg + 0x08, 0)   // cav
        ds.w8(leg + 0x0A, 1)    // numeral I
        ds.w8(leg + 0x0B, 75)   // courage
        ds.w8(leg + 0x0C, 0)    // loc
        ds.w8(leg + 0x0D, 0)    // type (legion)
        ds.w8(leg + 0x0E, 0)    // status
        ds.w8(leg + 0x0F, 0)    // afterBattle
        ds.w8(leg + 0x10, 0)    // commander 0
    }

    private fun postEsc(m: GameMachine) {
        m.post(GameAction.Key(ScanCodes.ESC, 0x1B, pressed = true))
        m.post(GameAction.Key(ScanCodes.ESC, 0x1B, pressed = false))
    }

    private fun postChar(m: GameMachine, ch: Char) {
        m.post(GameAction.Char(ch.code))
    }

    private fun postClick(m: GameMachine, x: Int = 160, y: Int = 100) {
        m.post(GameAction.PointerMove(x, y))
        m.post(GameAction.PointerButton(1, pressed = true))
        m.post(GameAction.PointerButton(1, pressed = false))
    }

    @Test
    fun Q_LAND_03_endedArmyEarlyWin() {
        val (m, music) = setupFlowMachine()
        val ds = m.ds
        ds.w16(BATTLES_FOUGHT, 4)
        ds.w16(BATTLES_WON, 2)

        // Army 0 with active flag (+08) == 0 (ended ghost army).
        val army = GameState.ARMIES
        ds.w16(army + 2, 11) // nation
        ds.w16(army + 4, 150) // cav
        ds.w16(army + 6, 500) // inf
        ds.w16(army + 8, 0)   // active = 0!
        ds.w8(army + 10, 0)   // ele
        ds.w8(army + 11, 50)  // disc
        ds.w8(army + 12, 60)  // courage

        var outcome: Boolean? = null
        val startTicks = m.ticks
        m.start { outcome = landBattle(m, province = 11, legion = 0, enemy = 0) }
        m.tick()

        assertEquals(true, outcome)
        assertEquals(startTicks + 1, m.ticks) // finishes immediately without waiting any battle ticks
        assertEquals(listOf("stop"), music.events)
        assertEquals(0, ds.u8(BATTLE_COMMANDER))
        assertEquals(5, ds.u16(BATTLES_FOUGHT))
        assertEquals(2, ds.u16(BATTLES_WON))
        assertEquals(11, ds.u16(BATTLE_ENEMY))
        assertEquals(0, ds.u16(BATTLE_ENEMY + 6))
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
    }

    @Test
    fun Q_LAND_04_escFormationCountsBattleAndReturnsFalse() {
        val (m, music) = setupFlowMachine()
        val ds = m.ds
        ds.w16(BATTLES_FOUGHT, 5)
        ds.w16(BATTLES_WON, 0)

        var outcome: Boolean? = null
        var seenBattleContext = false
        m.start { outcome = landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        seenBattleContext = m.context == InputContext.LandBattle

        // TACTICS.LZW should already be copied to HEAP_TACTICS with DS:76EA pointing to it.
        assertEquals(HEAP_TACTICS, ds.u16(TACTICS_PTR))

        postEsc(m)
        repeat(10) { if (outcome == null) m.tick() }

        assertTrue(seenBattleContext)
        assertEquals(false, outcome)
        assertEquals(6, ds.u16(BATTLES_FOUGHT))
        assertEquals(0, ds.u16(BATTLES_WON))
        assertEquals(500, ds.u16(GameState.LEGIONS + 0x06))
        assertEquals(75, ds.u8(GameState.LEGIONS + 0x0B))
        assertEquals(500, ds.u16(GameState.PROVINCES + 32 * 11 + 0x04))
        assertEquals(listOf("stop"), music.events)
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
    }

    @Test
    fun Q_LAND_04_escTacticCountsBattleAndReturnsFalse() {
        val (m, _) = setupFlowMachine()
        val ds = m.ds
        ds.w16(BATTLES_FOUGHT, 5)
        ds.w16(BATTLES_WON, 0)

        var outcome: Boolean? = null
        m.start { outcome = landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        // Pick formation 0 ('b'), then Esc in Choose Tactic.
        postChar(m, 'b')
        repeat(5) { m.tick() }
        postEsc(m)
        repeat(10) { if (outcome == null) m.tick() }

        assertEquals(false, outcome)
        assertEquals(6, ds.u16(BATTLES_FOUGHT))
        assertEquals(0, ds.u16(BATTLES_WON))
        assertEquals(500, ds.u16(GameState.LEGIONS + 0x06))
        assertEquals(75, ds.u8(GameState.LEGIONS + 0x0B))
        assertEquals(500, ds.u16(GameState.PROVINCES + 32 * 11 + 0x04))
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
    }

    @Test
    fun fanfareWaits432TicksWhenSoundEnabled() {
        // Sound enabled (DS:3EE9 = 0xFF): plays intro song C2A6 (9 for barbarian 11), waits 432 ticks, then plays C2A7 (10).
        val (mOn, musicOn) = setupFlowMachine(soundEnabled = true)
        mOn.start { landBattle(mOn, province = 11, legion = 0, enemy = 0xFF) }
        mOn.tick()
        postChar(mOn, 'b')
        repeat(5) { mOn.tick() }
        postChar(mOn, '1')
        // Advance until intro song starts.
        var guard = 0
        while ("play:9" !in musicOn.events && guard++ < 20) mOn.tick()
        assertEquals(listOf("stop", "play:9"), musicOn.events)
        val fanfareStart = mOn.ticks

        // After 431 ticks, main battle song (10) must NOT have started yet.
        repeat(431) { mOn.tick() }
        assertEquals(listOf("stop", "play:9"), musicOn.events)

        // On the 432nd tick, elapsed(2) == 0x1B0 (432) -> plays song 10 and enters tick 0.
        mOn.tick()
        assertEquals(432L, mOn.ticks - fanfareStart)
        assertEquals(listOf("stop", "play:9", "play:10"), musicOn.events)

        // Sound disabled (DS:3EE9 = 0): skips fanfare and plays C2A7 (10) immediately.
        val (mOff, musicOff) = setupFlowMachine(soundEnabled = false)
        mOff.start { landBattle(mOff, province = 11, legion = 0, enemy = 0xFF) }
        mOff.tick()
        postChar(mOff, 'b')
        repeat(5) { mOff.tick() }
        postChar(mOff, '1')
        guard = 0
        while ("play:10" !in musicOff.events && guard++ < 20) mOff.tick()
        assertEquals(listOf("stop", "play:10"), musicOff.events)
    }

    /** A battle in the first tick of its fanfare; [tactic] picks the tactic. */
    private fun startFanfare(tactic: (GameMachine) -> Unit = { postChar(it, '1') }): Pair<GameMachine, RecordingMusic> {
        val (m, music) = setupFlowMachine(soundEnabled = true)
        m.start { landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        postChar(m, 'b')
        repeat(5) { m.tick() }
        tactic(m)
        var guard = 0
        while ("play:9" !in music.events && guard++ < 20) m.tick()
        assertEquals(listOf("stop", "play:9"), music.events)
        return m to music
    }

    /** Ticks from the first battle song to the open command bar, or null when it stays shut for 60 ticks. */
    private fun ticksToCommandBar(m: GameMachine, music: RecordingMusic): Int? {
        var guard = 0
        while ("play:10" !in music.events && guard++ < 440) {
            assertFalse(m.cursor.visible, "no bar during the fanfare")
            m.tick()
        }
        assertEquals(listOf("stop", "play:9", "play:10"), music.events)
        for (t in 0..60) {
            if (m.cursor.visible) return t
            m.tick()
        }
        return null
    }

    /** Not in DOS, where the wait reads no input. The press is used up: no command bar. */
    @Test
    fun Q_AUDIO_06_aPressEndsTheFanfare() {
        fun click(button: Int) = listOf<GameAction>(GameAction.PointerButton(button, true), GameAction.PointerButton(button, false))
        for (input in listOf(click(1), click(2), listOf(GameAction.Char(' '.code)), listOf(GameAction.Confirm), listOf(GameAction.Char('r'.code)))) {
            val (m, music) = startFanfare()
            val from = m.ticks
            repeat(100) { m.tick() }
            input.forEach(m::post)
            repeat(3) { m.tick() }
            assertEquals(listOf("stop", "play:9", "play:10"), music.events, "$input")
            assertTrue(m.ticks - from <= 103)
            assertNull(ticksToCommandBar(m, music), "$input: no bar")
        }
        val (m, music) = startFanfare()
        assertNull(ticksToCommandBar(m, music), "no press, no bar")
    }

    /** The moves of the mouse, and what is still held from the menu, are no press. */
    @Test
    fun Q_AUDIO_06_onlyAPressEndsTheFanfare() {
        val (m, music) = startFanfare()
        repeat(100) { m.tick() }
        m.post(GameAction.PointerMove(200, 50))
        repeat(331) { m.tick() }
        assertEquals(listOf("stop", "play:9"), music.events)
        m.tick()
        assertEquals(listOf("stop", "play:9", "play:10"), music.events)
    }

    /** Over Retreat, a button held since the fanfare opened its box at once. */
    @Test
    fun Q_INPUT_06_aButtonHeldSinceTheFanfareDoesNothingInTheBar() {
        for (button in listOf(1, 2)) {
            val (m, music) = startFanfare()
            repeat(100) { m.tick() }
            m.post(GameAction.PointerMove(266, 10))
            m.post(GameAction.PointerButton(button, true)) // ends the fanfare
            repeat(3) { m.tick() }
            postChar(m, ' ')
            assertNotNull(ticksToCommandBar(m, music), "button $button: Space opens the bar")
            val depth = m.ds.u8(SoftwareCursor.DEPTH)
            fun assertWaits(label: String) = repeat(60) {
                assertTrue(m.cursor.visible, "button $button, $label: the bar is open")
                assertEquals(depth, m.ds.u8(SoftwareCursor.DEPTH), "button $button, $label: no box")
                m.tick()
            }
            assertWaits("held")
            m.post(GameAction.PointerButton(button, false))
            assertWaits("let go")
            m.post(GameAction.PointerButton(button, true))
            repeat(3) { m.tick() }
            assertEquals(depth + 1, m.ds.u8(SoftwareCursor.DEPTH), "button $button, pressed anew: the retreat box")
        }
    }

    /** The menu waits for the release (`35DB`), so no button is held into the fanfare. */
    @Test
    fun Q_AUDIO_06_theTacticMenuClickDoesNotCount() {
        val (m, music) = startFanfare { m ->
            val d = MenuDesc(m.ds, TACTIC_MENU)
            m.post(GameAction.PointerMove(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1))
            m.post(GameAction.PointerButton(1, true))
            repeat(30) { m.tick() }
            m.post(GameAction.PointerButton(1, false))
        }
        assertNull(ticksToCommandBar(m, music))
    }

    /** `ov2:E052` reads the switch once: Ctrl+S mutes, but the wait and the second song stay. */
    @Test
    fun Q_AUDIO_06_ctrlSDuringTheFanfareKeepsTheWait() {
        val (m, music) = startFanfare()
        repeat(100) { m.tick() }
        m.post(GameAction.ToggleSound)
        repeat(331) { m.tick() }
        assertFalse(m.soundOn)
        assertEquals(listOf("stop", "play:9"), music.events)
        m.tick()
        assertEquals(listOf("stop", "play:9", "play:10"), music.events)
        assertNull(ticksToCommandBar(m, music), "Ctrl+S is not a key press")
    }

    @Test
    fun battleLoopFreezesTicksWhileCommandBarOpen() {
        // Give unit 1 (Roman inf) a long 20-step order in direction 3 (north, -y) so it moves every 4 battle ticks.
        val tactics = ByteArray(TacticsTable.EXPECTED_SIZE) { 0x80.toByte() }
        for (slot in 0 until 17) tactics[slot] = ((3 shl 6) or 20).toByte()

        val (m, _) = setupFlowMachine(soundEnabled = false, tacticsRaw = tactics)
        val ds = m.ds
        m.start { landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        postChar(m, 'b')
        repeat(5) { m.tick() }
        postChar(m, '1')
        // Advance into tick 0 (wait for unit 1 to be deployed and battle loop started).
        var guard = 0
        while (ds.u16(BATTLE_COUNT) == 0 || ds.unitState(1) != STATE_ORDERS) {
            m.tick()
            if (++guard > 30) break
        }
        assertEquals(STATE_ORDERS, ds.unitState(1))

        // Post Space during tick 0's 12-tick wait to open the command bar.
        postChar(m, ' ')
        // Advance until command bar opens (cursor becomes visible inside commandBarTurn).
        guard = 0
        while (!m.cursor.visible && guard++ < 20) m.tick()
        assertTrue(m.cursor.visible, "command bar should open and show cursor")

        val unitYAtOpen = ds.unitY(1)
        val unitFrameAtOpen = ds.unitFrame(1)
        val idleAtOpen = ds.u8(IDLE_TICKS)

        // Wait 100 virtual ticks while command bar is open: simulation must stay completely frozen.
        repeat(100) { m.tick() }
        assertTrue(m.cursor.visible, "command bar should still be open")
        assertEquals(unitYAtOpen, ds.unitY(1))
        assertEquals(unitFrameAtOpen, ds.unitFrame(1))
        assertEquals(idleAtOpen, ds.u8(IDLE_TICKS))

        // Press 'd' (Done) to resume battle; after resuming and advancing ticks, unit frame/position advances.
        postChar(m, 'd')
        repeat(2) { m.tick() }
        assertFalse(m.cursor.visible, "command bar should close and hide cursor")
        val frameRightAfterResume = ds.unitFrame(1)

        // Advance 12 ticks: next battle step runs and advances frame.
        repeat(12) { m.tick() }
        assertEquals((frameRightAfterResume + 1) % 4, ds.unitFrame(1))
    }

    /** The wait counts battle ticks: an open command bar holds it up. */
    @Test
    fun Q_LAND_08_stuckRetreatEndsTheBattle() {
        val (m, _) = setupFlowMachine()
        val ds = m.ds
        var win: Boolean? = null
        m.start { win = landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        postChar(m, 'b')
        repeat(5) { m.tick() }
        postChar(m, '1')
        repeat(5) { m.tick() }
        assertEquals(STATE_ORDERS, ds.unitState(1))
        BattleSim(ds).plantDeadlock()
        GameState(ds).setInfantry(0, 600)

        fun openBar() {
            postChar(m, ' ')
            var guard = 0
            while (!m.cursor.visible && guard++ < 20) m.tick()
            assertTrue(m.cursor.visible)
        }
        openBar()
        postChar(m, 'r')
        repeat(5) { m.tick() }
        postClick(m) // "Run Away!"
        repeat(40 * 12) { m.tick() }
        assertFalse(m.cursor.visible)

        openBar()
        repeat(100 * 12) { m.tick() }
        postChar(m, 'd')
        repeat(15 * 12) { m.tick() }
        assertTrue(STATE_GONE !in ds.romanStates())
        repeat(10 * 12) { m.tick() }
        assertEquals(List(3) { STATE_GONE }, ds.romanStates())

        repeat(35 * 12) { m.tick() }
        postClick(m) // the report
        repeat(5) { m.tick() }
        assertEquals(false, win)
        assertEquals(500, GameState(ds).infantry(0))
    }

    @Test
    fun commanderKilledTriggersReplacementBox() {
        val (m, music) = setupFlowMachine(soundEnabled = false)
        val ds = m.ds

        var outcome: Boolean? = null
        m.start { outcome = landBattle(m, province = 11, legion = 0, enemy = 0xFF) }
        m.tick()
        postChar(m, 'b')
        repeat(5) { m.tick() }
        postChar(m, '1')

        // Wait until battle enters tick 0 (song 10 playing).
        var guard = 0
        while ("play:10" !in music.events && guard++ < 20) m.tick()
        assertTrue("play:10" in music.events)

        // Kill all enemy non-general units so Rome wins, kill Roman commander (state = 2), keep Roman cohort alive.
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            if (ds.unitSide(i) == 1) {
                ds.setUnitMen(i, 0)
                ds.setUnitState(i, STATE_GONE)
            }
        }
        val romanGen = ds.u8(ROMAN_GENERAL)
        ds.setUnitMen(romanGen, 0)
        ds.setUnitState(romanGen, STATE_GONE)
        ds.w8(GameState.COMMANDERS + 6 * 0 + 4, 2) // commander 0 fallen

        // Tick until battle report is shown (31 end-counter passes * 12 ticks = 372 ticks + margin).
        guard = 0
        while (!ds.cstr(MESSAGE).startsWith("A Glorious Victory!") && guard++ < 600) m.tick()
        assertTrue(ds.cstr(MESSAGE).startsWith("A Glorious Victory!"), "expected victory report, got: ${ds.cstr(MESSAGE)}")

        // Dismiss battle report with a click -> commander replacement box should appear.
        postClick(m)
        guard = 0
        while (!ds.cstr(MESSAGE).contains("is assigned") && guard++ < 30) m.tick()
        assertEquals("Mark Antony is assigned\nto command I Ital", ds.cstr(MESSAGE))
        assertEquals(1, GameState(ds).commander(0))
        assertEquals(0, GameState(ds).commanderState(1))
        assertEquals(null, outcome) // still waiting on commander replacement messageBox click

        // Dismiss replacement messageBox -> landBattle finishes and returns true.
        postClick(m)
        guard = 0
        while (outcome == null && guard++ < 30) m.tick()
        assertEquals(true, outcome)
        assertEquals(1, ds.u16(BATTLES_WON))
        assertEquals(InputContext.StrategicMap, m.context)
        assertTrue(m.cursor.visible)
    }

    @Test
    fun gameHooksWiringBindingsAndNoExtraDrawFieldOnReport() {
        // Verify Bindings.forContext(InputContext.LandBattle) covers menus, command bar, and no-mouse arrows.
        val bindings = Bindings.forContext(InputContext.LandBattle)
        assertTrue(bindings.isNotEmpty())
        assertTrue(bindings.any { "S" in it.keys })
        assertTrue(bindings.any { "M" in it.keys })
        assertTrue(bindings.any { "R" in it.keys })
        assertTrue(bindings.any { "D" in it.keys })
        assertTrue(bindings.any { "arrows" in it.keys })

        // Verify GameHooks.landBattle is wired to the real landBattle coroutine and does not redraw bare field before report.
        val (m, music) = setupFlowMachine(soundEnabled = false)
        val ds = m.ds
        var outcome: Boolean? = null
        val hooks = GameHooks()
        m.start { outcome = with(hooks) { landBattle(m, province = 11, legion = 0, enemy = 0xFF) } }
        m.tick()
        postChar(m, 'b')
        repeat(5) { m.tick() }
        postChar(m, '1')

        var guard = 0
        while ("play:10" !in music.events && guard++ < 20) m.tick()
        assertTrue("play:10" in music.events)

        // Place surviving Roman cohort 1 at (10, 10) -> screen (164, 6) which is above the report box (y ~ 22..177).
        val count = ds.battleUnitCount()
        for (i in 1 until count) {
            if (ds.unitSide(i) == 1) {
                ds.setUnitMen(i, 0)
                ds.setUnitState(i, STATE_GONE)
            }
        }
        ds.setUnitX(1, 10)
        ds.setUnitY(1, 10)
        val (ux, uy) = battleScreenXY(10, 10)

        guard = 0
        while (!ds.cstr(MESSAGE).startsWith("A Glorious Victory!") && guard++ < 600) m.tick()
        assertTrue(ds.cstr(MESSAGE).startsWith("A Glorious Victory!"))
        // Dummy unit sprite draws colour index 1 at (ux, uy - 4); if Step 12 had called drawField, that pixel would be 0.
        assertEquals(1, m.display.screen.get(ux, uy - 4), "final battle frame unit sprite must remain behind report")
        assertFalse(m.cursor.visible, "cursor stays hidden during battle report")

        postClick(m)
        guard = 0
        while (outcome == null && guard++ < 30) m.tick()
        assertEquals(true, outcome)
        assertTrue(m.cursor.visible)
        assertEquals(InputContext.StrategicMap, m.context)
    }
}
