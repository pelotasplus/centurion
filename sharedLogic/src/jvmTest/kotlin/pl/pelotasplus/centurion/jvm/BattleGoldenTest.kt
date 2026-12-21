package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.BattleAssets
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.DRAW_COUNT
import pl.pelotasplus.centurion.battle.DRAW_ORDER
import pl.pelotasplus.centurion.battle.DRAW_RECORDS
import pl.pelotasplus.centurion.battle.TACTIC_MENU
import pl.pelotasplus.centurion.battle.drawAllRomanOrders
import pl.pelotasplus.centurion.battle.drawAllUnitsStatic
import pl.pelotasplus.centurion.battle.drawBattleReport
import pl.pelotasplus.centurion.battle.drawCommandBar
import pl.pelotasplus.centurion.battle.drawField
import pl.pelotasplus.centurion.battle.drawMen
import pl.pelotasplus.centurion.battle.drawUnitOrders
import pl.pelotasplus.centurion.battle.drawUnitPanel
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.romanNumeral
import pl.pelotasplus.centurion.strategic.strategic
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/**
 * Pixel-exact verification of all 13 verified raw 320×200 battle goldens (`slice15`/`16`/`17`,
 * provenance in `golden/README.md` and `tools/proofs.py:119-140, 191, 195`).
 */
class BattleGoldenTest {
    private fun renderCapturedBattle(
        dsPath: String,
        goldenName: String,
        drawMen: Boolean = true,
        layers: (GameMachine, BattleAssets) -> Unit = { _, _ -> },
    ) {
        val dir = TestData.dataDirOrSkip() ?: return
        val ds = capture(dsPath) ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))

        // Pre-flight cursor save-under fix: captured DS dumps have DS:0686 == 0xFFFF without a live save-under buffer.
        // Record cursor state and clear DS:0686 = 0 before drawing so push(false) inside drawMenu/bar/orders/messageBox
        // does not restore an uninitialised all-zero 24x16 save-under; blit cursor last when curVis != 0.
        val curX = ds.s16(SoftwareCursor.X)
        val curY = ds.s16(SoftwareCursor.Y)
        val curHandle = ds.u16(SoftwareCursor.HANDLE)
        val curVis = ds.u16(SoftwareCursor.VISIBLE)
        ds.w16(SoftwareCursor.VISIBLE, 0)

        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        m.display.dac.loadCmap(m.assets.cmap)
        m.cursor.setSprite(m.assets.init[0], curHandle)

        val assets = BattleAssets.load(ds, m.tables, m.strategic, province = 9)
        drawField(m.gfx, assets)
        if (drawMen) {
            drawMen(m.gfx, assets)
        }
        layers(m, assets)
        if (curVis != 0) {
            m.gfx.sprite(m.assets.init[0], curX, curY)
        }
        m.checkGolden(goldenName)
    }

    private fun renderStaticMessageBox(m: GameMachine, text: String) {
        m.start { messageBox(m, text) }
        m.tick()
    }

    @Test
    fun battleTacticGolden() = renderCapturedBattle("slice15/panels/battle-tactic.bin", "battle-tactic") { m, _ ->
        m.gfx.drawMenu(MenuDesc(m.ds, TACTIC_MENU), 2, m.assets)
    }

    @Test
    fun battleBarGolden() = renderCapturedBattle("slice16/panels/battle-bar.bin", "battle-bar") { m, _ ->
        drawCommandBar(m.gfx)
    }

    @Test
    fun battleOrdersGolden() = renderCapturedBattle("slice16/panels/battle-orders.bin", "battle-orders") { m, _ ->
        drawCommandBar(m.gfx)
        drawAllRomanOrders(m.gfx)
    }

    @Test
    fun battleCohortGolden() = renderCapturedBattle("slice16/panels/battle-cohort.bin", "battle-cohort") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 4)
        drawUnitOrders(m.gfx, 4)
    }

    @Test
    fun battleAfterDragGolden() = renderCapturedBattle("slice16/panels/after-drag.bin", "battle-after-drag") { m, _ ->
        drawCommandBar(m.gfx)
    }

    @Test
    fun battleReleaseCohortGolden() = renderCapturedBattle("slice16/panels/release-cohort.bin", "battle-release-cohort") { m, _ ->
        drawCommandBar(m.gfx)
        val text = m.ds.cstr(m.ds.u16(0x74B6)) +
            m.ds.cstr(m.ds.u16(0x74BA)) +
            m.ds.cstr(0x74F2) +
            romanNumeral(m.ds, 4)
        assertEquals("Release Cohort IV", text)
        renderStaticMessageBox(m, text)
    }

    @Test
    fun battleCohort3Golden() = renderCapturedBattle("slice16/panels/cohort3.bin", "battle-cohort3") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 3)
        drawUnitOrders(m.gfx, 3)
    }

    @Test
    fun battleRunAwayGolden() = renderCapturedBattle("slice16/panels/run-away.bin", "battle-run-away") { m, _ ->
        drawCommandBar(m.gfx)
        val text = m.ds.cstr(0x74E8)
        assertEquals("Run Away!", text)
        renderStaticMessageBox(m, text)
    }

    @Test
    fun battleRomanGeneralGolden() = renderCapturedBattle("slice16/panels/roman-general.bin", "battle-roman-general") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 12)
        drawUnitOrders(m.gfx, 12)
    }

    @Test
    fun battleEnemyUnitGolden() = renderCapturedBattle("slice16/panels/enemy-unit.bin", "battle-enemy-unit") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 21)
    }

    @Test
    fun battleEnemyGeneralGolden() = renderCapturedBattle("slice16/panels/enemy-general.bin", "battle-enemy-general") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 29)
    }

    @Test
    fun battlePanickedGolden() = renderCapturedBattle("slice16/panels/panicked.bin", "battle-panicked") { m, _ ->
        drawCommandBar(m.gfx)
        drawUnitPanel(m.gfx, 5)
        drawUnitOrders(m.gfx, 5)
    }

    @Test
    fun battleReportGolden() {
        TestData.dataDirOrSkip() ?: return
        val before = capture("slice17/panels/report-before.bin") ?: return
        renderCapturedBattle("slice17/panels/report.bin", "battle-report", drawMen = false) { m, _ ->
            // report.bin was captured after ov2:E21A updated legion0 and enemy counts; restore pre-battle counts
            // from report-before.bin so BattleSim.writeback computes the exact casualties and survivors.
            for (k in 6..9) m.ds.w8(GameState.LEGIONS + k, before.u8(GameState.LEGIONS + k))
            for (k in 2..8) m.ds.w8(BATTLE_ENEMY + k, before.u8(0xC114 + k))

            val result = BattleSim(m.ds).writeback(province = 9, legion = 0, enemy = 0)
            assertFalse(result.win)
            assertEquals(4295, result.romanCasualties)
            assertEquals(2541, result.enemyCasualties)
            assertEquals(155, result.romanSurvivors)
            assertEquals(2139, result.enemySurvivors)
            drawBattleReport(m.gfx, m.ds, legion = 0, result = result)
        }
    }

    @Test
    fun drawListMatchesCapturedBattleTactic() {
        val dir = TestData.dataDirOrSkip() ?: return
        val expected = capture("slice15/panels/battle-tactic.bin") ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))

        val ds = DsImage(expected.bytes.copyOf())
        ds.w16(SoftwareCursor.VISIBLE, 0)
        // Clear DS:A928..AA49 so drawAllUnitsStatic rebuilds the entire draw list and sorted order from scratch.
        for (addr in DRAW_COUNT until DRAW_ORDER + 72) ds.w8(addr, 0)

        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val assets = BattleAssets.load(ds, m.tables, m.strategic, province = 9)
        drawAllUnitsStatic(BattleSim(ds), m.gfx, assets)

        assertEquals(expected.u16(DRAW_COUNT), ds.u16(DRAW_COUNT), "DS:A928 draw count")
        assertContentEquals(
            expected.bytes.copyOfRange(DRAW_RECORDS, DRAW_RECORDS + 36 * 6),
            ds.bytes.copyOfRange(DRAW_RECORDS, DRAW_RECORDS + 36 * 6),
            "DS:A92A..AA01 draw records",
        )
        assertContentEquals(
            expected.bytes.copyOfRange(DRAW_ORDER, DRAW_ORDER + 36 * 2),
            ds.bytes.copyOfRange(DRAW_ORDER, DRAW_ORDER + 36 * 2),
            "DS:AA02..AA49 sorted draw order",
        )
    }
}
