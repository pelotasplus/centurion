package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.LEADER_NAMES
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NEIGHBOURS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.ROMAN_BUF
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.assignCommander
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BattleReportTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    /**
     * Synthetic DS with a 5x8 font (4px width + 1px extra, 8px height + 2px leading), Roman numeral tables,
     * Choose Tactic menu descriptor/items (`DS:737A..73D9`), 25 tactic records (`DS:76F6`), and the exact
     * OVL0 battle report string/pointer table (`DS:7AD4..7B05`).
     */
    private fun reportDs(): Pair<DsImage, Map<String, Int>> {
        val ds = DsImage()
        val addrs = mutableMapOf<String, Int>()

        // Simple 5x8 font at 0x9B56: every printable non-space glyph inks a 1x8 vertical bar at its left column.
        ds.w16(0x9B56, 0x0200)
        ds.w16(0x9B58, 0x0300)
        ds.w16(0x9B5A, 0x0400)
        ds.w8(FONT_H, 8)
        ds.w8(FONT_L, 2)
        ds.w8(0x9B5E, 1)
        ds.w8(0x9B5F, 0)
        for (ch in 0x20..0x7E) {
            val g = ch - 0x20
            ds.w8(0x0200 + g, 4)
            repeat(8) { row -> ds.w8(0x0400 + g * 8 + row, if (ch == 0x20) 0 else 0x80) }
        }
        ds.w16(0x9B24, 0xFFFF)
        ds.w16(0xC0DA, 0); ds.w16(0xC0DC, 0); ds.w16(0xC0DE, 319); ds.w16(0xC0E0, 199)
        ds.w16(PANEL_COLOUR, 7)

        var strCur = 0x2000
        fun allocStr(s: String): Int {
            val addr = strCur
            ds.strcpy(addr, s)
            strCur += s.length + 1
            return addr
        }

        // Roman numeral tables for 017f:6738.
        val ones = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX")
        val tens = listOf("", "X", "XX", "XXX", "XL", "L", "LX", "LXX", "LXXX", "XC")
        val hundreds = listOf("", "C", "CC", "CCC", "CD", "D", "DC", "DCC", "DCCC", "CM")
        ones.forEachIndexed { idx, s -> ds.w16(0x4F5A + 2 * idx, allocStr(s)) }
        tens.forEachIndexed { idx, s -> ds.w16(0x4F6E + 2 * idx, allocStr(s)) }
        hundreds.forEachIndexed { idx, s -> ds.w16(0x4F82 + 2 * idx, allocStr(s)) }
        ds.strcpy(0x4F54, "OOPS")

        // Choose Tactic menu items at 0x737A (5 items x 12B) pointed to by DS:73D2.
        val emptyPtr = allocStr("")
        val standFastPtr = allocStr("Stand Fast")
        addrs["standFast"] = standFastPtr
        ds.w16(TACTIC_ITEMS_PTR, 0x737A)
        for (i in 0 until 5) {
            val item = 0x737A + 12 * i
            ds.w16(item + 0, if (i == 4) standFastPtr else emptyPtr)
            ds.w16(item + 2, '1'.code + i)
            ds.w16(item + 4, 6)
            ds.w16(item + 6, 0x17 + 10 * i)
            ds.w16(item + 8, 0x8A)
            ds.w16(item + 10, 0x21 + 10 * i)
        }

        // 25 tactic records (5 formations x 5 tactics x 10B) at DS:76F6.
        for (f in 0 until 5) {
            for (t in 0 until 5) {
                val label = when {
                    t == 4 -> "Stand Fast"
                    f == 0 && t == 0 -> "Frontal Assault"
                    f == 1 && t == 2 -> "Massed Flanking"
                    else -> "Tactic $f-$t"
                }
                val ptr = if (t == 4) standFastPtr else allocStr(label)
                addrs["tac_${f}_$t"] = ptr
                ds.w16(TACTIC_RECORDS + 10 * (5 * f + t), ptr)
            }
        }

        // Exact OVL0 battle report string table at DS:7AD4..7B05 (centurion-listing.txt ovl0_data:79c2..7b05).
        val lossOutcome = allocStr("an\nignominious defeat for Rome\n\n")
        val winOutcome = allocStr("a\nglorious victory for Rome!\n\n")
        val winTitle = allocStr("A Glorious Victory!")
        val lossTitle = allocStr("An Ignominious Defeat")
        addrs["lossOutcome"] = lossOutcome
        addrs["winOutcome"] = winOutcome
        addrs["winTitle"] = winTitle
        addrs["lossTitle"] = lossTitle

        ds.w16(0x7AD4, lossOutcome)
        ds.w16(0x7AD6, winOutcome)
        ds.w16(0x7AD8, winTitle)
        ds.w16(0x7ADA, lossTitle)
        ds.w16(0x7ADC, 0)
        ds.w16(0x7ADE, allocStr("\n\nThe legionnaires of "))
        ds.w16(0x7AE0, ROMAN_BUF)
        ds.w16(0x7AE2, 0)
        ds.w16(0x7AE4, allocStr(" have met the army of "))
        ds.w16(0x7AE6, 0)
        ds.w16(0x7AE8, allocStr("\non the field of battle.  "))
        ds.w16(0x7AEA, 0)
        ds.w16(0x7AEC, allocStr("'s army used the\n"))
        ds.w16(0x7AEE, 0)
        ds.w16(0x7AF0, allocStr(" tactic against the "))
        ds.w16(0x7AF2, 0)
        ds.w16(0x7AF4, allocStr(" of\n"))
        ds.w16(0x7AF6, 0)
        ds.w16(0x7AF8, allocStr(" and the outcome was "))
        ds.w16(0x7AFA, 0)
        ds.w16(0x7AFC, ROMAN_BUF)
        ds.w16(0x7AFE, 0)
        ds.w16(0x7B00, allocStr("  vs  "))
        ds.w16(0x7B02, 0)
        ds.w16(0x7B04, allocStr("\nCasualties\nSurvivors"))

        // Province / nation names and leader names (Alpes = 11, Asia = 9).
        val alpesPtr = allocStr("Alpes")
        val gaulsPtr = allocStr("The Gauls")
        val asiaPtr = allocStr("Asia")
        val antiochusPtr = allocStr("Antiochus")
        addrs["alpes"] = alpesPtr
        addrs["gauls"] = gaulsPtr
        addrs["asia"] = asiaPtr
        addrs["antiochus"] = antiochusPtr
        ds.w16(PLACE_NAMES + 2 * 11, alpesPtr)
        ds.w16(LEADER_NAMES + 2 * 11, gaulsPtr)
        ds.w16(PLACE_NAMES + 2 * 9, asiaPtr)
        ds.w16(LEADER_NAMES + 2 * 9, antiochusPtr)

        // Commanders: 0..24; mark commander 3 ("Scipio Africanus") active, commander 4 ("Mark Antony") free.
        ds.strcpy(0x1F89, " is assigned\nto command ")
        for (c in 0 until GameState.COMMANDER_COUNT) {
            val base = GameState.COMMANDERS + 6 * c
            ds.w16(base, allocStr("Cmdr$c"))
            ds.w8(base + 4, 0) // busy by default
        }
        val scipioPtr = allocStr("Scipio Africanus")
        val antonyPtr = allocStr("Mark Antony")
        addrs["scipio"] = scipioPtr
        ds.w16(GameState.COMMANDERS + 6 * 3, scipioPtr)
        ds.w8(GameState.COMMANDERS + 6 * 3 + 4, 0)
        ds.w16(GameState.COMMANDERS + 6 * 4, antonyPtr)
        ds.w8(GameState.COMMANDERS + 6 * 4 + 4, 1) // free

        // Initialize all province neighbour bytes to 0xFF.
        for (i in 0 until 27 * 8) ds.w8(NEIGHBOURS + i, NONE)

        // Battle heap pointers.
        ds.w16(BATTLE_UNITS, HEAP_UNITS)
        ds.w16(BATTLE_PENDING, HEAP_PENDING)
        ds.w16(BATTLE_GRID, HEAP_GRID)
        ds.w16(BATTLE_COUNT, 1)

        return ds to addrs
    }

    @Test
    fun patchTacticMenuLabelsUpdatesFirst4AndKeepsStandFast() {
        val (ds, addrs) = reportDs()

        // Formation 0: items 0..3 get formation 0's 4 tactics; item 4 stays "Stand Fast".
        patchTacticMenuLabels(ds, playerFormation = 0)
        val items = ds.u16(TACTIC_ITEMS_PTR)
        assertEquals(addrs["tac_0_0"], ds.u16(items + 0))
        assertEquals("Frontal Assault", ds.cstr(ds.u16(items + 0)))
        assertEquals("Tactic 0-1", ds.cstr(ds.u16(items + 12)))
        assertEquals("Tactic 0-2", ds.cstr(ds.u16(items + 24)))
        assertEquals("Tactic 0-3", ds.cstr(ds.u16(items + 36)))
        assertEquals(addrs["standFast"], ds.u16(items + 48))
        assertEquals("Stand Fast", ds.cstr(ds.u16(items + 48)))
        // Hotkeys and rects of items 0..3 are untouched.
        for (i in 0 until 4) {
            assertEquals('1'.code + i, ds.u16(items + 12 * i + 2))
            assertEquals(6, ds.u16(items + 12 * i + 4))
            assertEquals(0x8A, ds.u16(items + 12 * i + 8))
        }

        // Formation 2: overwrites items 0..3 with formation 2's tactics, keeps item 4 intact.
        patchTacticMenuLabels(ds, playerFormation = 2)
        for (i in 0 until 4) {
            assertEquals(addrs["tac_2_$i"], ds.u16(items + 12 * i))
            assertEquals("Tactic 2-$i", ds.cstr(ds.u16(items + 12 * i)))
        }
        assertEquals(addrs["standFast"], ds.u16(items + 48))
        assertEquals("Stand Fast", ds.cstr(ds.u16(items + 48)))

        // Byte truncation matches `mul byte ptr [0c2aah]`.
        patchTacticMenuLabels(ds, playerFormation = 0x100)
        assertEquals("Frontal Assault", ds.cstr(ds.u16(items + 0)))
    }

    @Test
    fun buildBattleReportTextVictoryAndDefeat() {
        val (ds, addrs) = reportDs()
        val gs = GameState(ds)

        // Legion 2: "IV Ital", type 0, commander 3 ("Scipio Africanus").
        gs.setLegionName(2, " Ital")
        gs.setLegionNumber(2, 4)
        gs.setLegionType(2, 0)
        gs.setCommander(2, 3)

        ds.w16(BATTLE_ENEMY, 11) // Alpes / The Gauls
        ds.w8(ENEMY_FORMATION, 1)
        ds.w8(ENEMY_TACTIC, 2)   // "Massed Flanking"
        ds.w8(PLAYER_FORMATION, 0)
        ds.w8(PLAYER_TACTIC, 0)  // "Frontal Assault"
        ds.w8(BATTLE_COMMANDER, 3)

        val expectedWin = "A Glorious Victory!\n\n" +
            "The legionnaires of IV Ital have met the army of Alpes\n" +
            "on the field of battle.  The Gauls's army used the\n" +
            "Massed Flanking tactic against the Frontal Assault of\n" +
            "Scipio Africanus and the outcome was a\n" +
            "glorious victory for Rome!\n\n" +
            "IV Ital  vs  Alpes\n" +
            "Casualties\n" +
            "Survivors"

        val winText = buildBattleReportText(ds, legion = 2, win = true)
        assertEquals(expectedWin, winText)
        assertEquals(expectedWin, ds.cstr(MESSAGE))
        assertEquals("IV", ds.cstr(ROMAN_BUF))
        // Verify every dynamic DS:7ADC..7B02 pointer slot written by ov2:E3FA..E488.
        val legionAddr = GameState.LEGIONS + 20 * 2
        assertEquals(addrs["winTitle"], ds.u16(0x7ADC))
        assertEquals(legionAddr, ds.u16(0x7AE2))
        assertEquals(addrs["alpes"], ds.u16(0x7AE6))
        assertEquals(addrs["gauls"], ds.u16(0x7AEA))
        assertEquals(addrs["tac_1_2"], ds.u16(0x7AEE))
        assertEquals(addrs["tac_0_0"], ds.u16(0x7AF2))
        assertEquals(addrs["scipio"], ds.u16(0x7AF6))
        assertEquals(addrs["winOutcome"], ds.u16(0x7AFA))
        assertEquals(legionAddr, ds.u16(0x7AFE))
        assertEquals(addrs["alpes"], ds.u16(0x7B02))

        // Defeat with fallen battle commander (state == 2): report still names Scipio Africanus from DS:C28C,
        // and post-report replacement (`ov2:E58E..E5AA`) triggers for a surviving legion.
        ds.w8(GameState.COMMANDERS + 6 * 3 + 4, 2) // Scipio killed in battle
        val expectedLoss = "An Ignominious Defeat\n\n" +
            "The legionnaires of IV Ital have met the army of Alpes\n" +
            "on the field of battle.  The Gauls's army used the\n" +
            "Massed Flanking tactic against the Frontal Assault of\n" +
            "Scipio Africanus and the outcome was an\n" +
            "ignominious defeat for Rome\n\n" +
            "IV Ital  vs  Alpes\n" +
            "Casualties\n" +
            "Survivors"

        val lossText = buildBattleReportText(ds, legion = 2, win = false)
        assertEquals(expectedLoss, lossText)
        assertEquals(expectedLoss, ds.cstr(MESSAGE))
        assertEquals(addrs["lossTitle"], ds.u16(0x7ADC))
        assertEquals(addrs["lossOutcome"], ds.u16(0x7AFA))

        val sim = BattleSim(ds)
        assertTrue(sim.needsCommanderReplacement(2))
        assertEquals("Mark Antony is assigned\nto command IV Ital", gs.assignCommander(2, Rng(ds)))
        // Disbanded legion does not trigger replacement.
        gs.setLegionType(2, NONE)
        assertFalse(sim.needsCommanderReplacement(2))
    }

    @Test
    fun Q_LAND_05_reportOmitsElephantsFromSurvivors() {
        val (ds, _) = reportDs()
        val gs = GameState(ds)

        // Legion 0 ("I Ital"): starts with 200 inf + 50 cav = 250 men.
        gs.setLegionName(0, " Ital")
        gs.setLegionNumber(0, 1)
        gs.setLegionType(0, 0)
        gs.setInfantry(0, 200)
        gs.setCavalry(0, 50)
        gs.setLegionCourage(0, 60)
        gs.setCommander(0, 3)

        // Enemy province 9 (Asia / Antiochus): starts with 100 inf + 0 cav + 25 elephants = 125 men.
        ds.w16(BATTLE_ENEMY, 9)
        ds.w16(BATTLE_ENEMY + 2, 0)   // cav
        ds.w16(BATTLE_ENEMY + 4, 100) // inf
        ds.w16(BATTLE_ENEMY + 6, 1)   // active
        ds.w8(BATTLE_ENEMY + 8, 25)   // elephants
        ds.w16(GameState.PROVINCES + 32 * 9 + 0x0A, 500) // maxManpower
        ds.w8(ENEMY_FORMATION, 1)
        ds.w8(ENEMY_TACTIC, 2)
        ds.w8(PLAYER_FORMATION, 0)
        ds.w8(PLAYER_TACTIC, 0)
        ds.w8(BATTLE_COMMANDER, 3)

        // End-of-battle units:
        // Unit 1: Roman infantry 180 men (standing -> win = true)
        // Unit 2: Roman cavalry 40 men
        // Unit 3: Enemy infantry 85 men
        // Unit 4: Enemy elephants 20 men (omitted from Survivors: "85" vs "105", counted in Casualties!)
        fun setUnit(idx: Int, men: Int, type: Int, side: Int, state: Int) {
            val p = ds.unitAddr(idx)
            ds.w16(p + U_MEN, men)
            ds.w8(p + U_TYPE, type)
            ds.w8(p + U_SIDE, side)
            ds.w8(p + U_STATE, state)
        }
        ds.w16(BATTLE_COUNT, 5)
        setUnit(1, men = 180, type = INF, side = 0, state = STATE_ORDERS)
        setUnit(2, men = 40, type = CAV, side = 0, state = STATE_ORDERS)
        setUnit(3, men = 85, type = INF, side = 1, state = STATE_PANICKED)
        setUnit(4, men = 20, type = ELE, side = 1, state = STATE_PANICKED)

        val sim = BattleSim(ds)
        val result = sim.writeback(province = 9, legion = 0, enemy = NONE)
        assertTrue(result.win)
        assertEquals(30, result.romanCasualties)   // 250 - 220
        assertEquals(220, result.romanSurvivors)   // 180 + 40
        assertEquals(20, result.enemyCasualties)   // 125 - (85 + 0 + 20) = 20 (includes 5 lost elephants)
        assertEquals(85, result.enemySurvivors)    // Q-LAND-05: 85 + 0 (20 surviving elephants omitted -> "85", not "105")
        assertEquals(20, result.enemyElephantsLeft)

        val display = Display()
        display.screen.clear(3) // distinct background outside the bevel box
        val gfx = Gfx(ds, display, tables)
        ds.w16(TEXT_COLOUR, 0x0F) // must be reset to 0 by drawBattleReport

        drawBattleReport(gfx, ds, legion = 0, result = result)

        assertEquals(0, ds.u16(TEXT_COLOUR))

        // Verify exact box layout (ov2:E4B0..E506).
        val txt = ds.cstr(MESSAGE)
        val minW = TextLayout.measure(gfx.font(), ds.cstr(ds.u16(0x7AD4)).substringBefore('\n'))
        val r = TextLayout.rect(gfx.font(), txt, 0x9F, 0x63, 0, minW)
        val x1 = r[0] - 7
        val y1 = r[1] - 7
        val x2 = r[2] + 7
        val y2 = r[3] + 7
        assertEquals(3, display.screen.get(x1 - 1, y1))      // outside left edge untouched
        assertEquals(0x0F, display.screen.get(x1, y1))       // bevel top highlight
        assertEquals(0, display.screen.get(x1 + 2, y2))      // bevel bottom shadow
        assertEquals(7, display.screen.get(x1 + 4, y1 + 4))  // bevel panel face (PANEL_COLOUR = 7)

        // Centred title line "A Glorious Victory!" (19 chars -> width 95) starts at (x1+x2)/2 - (95 shr 1).
        val titleX = (x1 + x2) / 2 - (TextLayout.measure(gfx.font(), "A Glorious Victory!") shr 1)
        assertEquals(0, display.screen.get(titleX, y1 + 7))  // 'A' inked in colour 0

        // Exact number positions & alignments (colour 0, font advance 5 per digit):
        // Roman casualties "30" (width 10) right-aligned at x = 0x78 (120), y = 0x8A (138) -> x = 110, 115.
        assertEquals(7, display.screen.get(0x78 - 15, 0x8A))
        assertEquals(0, display.screen.get(0x78 - 10, 0x8A)) // '3'
        assertEquals(0, display.screen.get(0x78 - 5, 0x8A))  // '0'
        assertEquals(7, display.screen.get(0x78, 0x8A))

        // Enemy casualties "20" (width 10) left-aligned at x = 0xC4 (196), y = 0x8A -> x = 196, 201.
        assertEquals(7, display.screen.get(0xC4 - 5, 0x8A))
        assertEquals(0, display.screen.get(0xC4, 0x8A))      // '2'
        assertEquals(0, display.screen.get(0xC4 + 5, 0x8A))  // '0'
        assertEquals(7, display.screen.get(0xC4 + 10, 0x8A))

        // Roman survivors "220" (width 15) right-aligned at x = 0x78, y = 0x95 (149) -> x = 105, 110, 115.
        assertEquals(7, display.screen.get(0x78 - 20, 0x95))
        assertEquals(0, display.screen.get(0x78 - 15, 0x95)) // '2'
        assertEquals(0, display.screen.get(0x78 - 10, 0x95)) // '2'
        assertEquals(0, display.screen.get(0x78 - 5, 0x95))  // '0'
        assertEquals(7, display.screen.get(0x78, 0x95))

        // Enemy survivors "85" (2 digits, elephants omitted — "105" would ink a 3rd digit at 0xC4 + 10).
        assertEquals(7, display.screen.get(0xC4 - 5, 0x95))
        assertEquals(0, display.screen.get(0xC4, 0x95))      // '8'
        assertEquals(0, display.screen.get(0xC4 + 5, 0x95))  // '5'
        assertEquals(7, display.screen.get(0xC4 + 10, 0x95)) // no 3rd digit!

        // Verify minW uses DS:[7AD4]'s first line ONLY (stops at '\n', matching 017f:8C58).
        val wideFirstLineAddr = 0x3800
        ds.strcpy(wideFirstLineAddr, "W".repeat(60) + "\nshort")
        ds.w16(0x7AD4, wideFirstLineAddr)
        display.screen.clear(3)
        drawBattleReport(gfx, ds, legion = 0, result = result)
        // 60 chars * 5 = 300px -> hw = 150 -> x1 = 159 - 150 - 7 = 2, x2 = 159 + 150 + 7 = 316.
        assertEquals(3, display.screen.get(1, y1))
        assertEquals(0x0F, display.screen.get(2, y1))
        assertEquals(0x0F, display.screen.get(316, y1))
        assertEquals(3, display.screen.get(317, y1))

        // Short first line + wide second line must keep the normal narrower box width (proving .substringBefore('\n')).
        val shortFirstLineAddr = 0x3880
        ds.strcpy(shortFirstLineAddr, "short\n" + "W".repeat(60))
        ds.w16(0x7AD4, shortFirstLineAddr)
        display.screen.clear(3)
        drawBattleReport(gfx, ds, legion = 0, result = result)
        assertEquals(3, display.screen.get(2, y1))
        assertEquals(3, display.screen.get(x1 - 1, y1))
        assertEquals(0x0F, display.screen.get(x1, y1))
        assertEquals(0x0F, display.screen.get(x2, y1))
        assertEquals(3, display.screen.get(x2 + 1, y1))
    }
}
