package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.MENU_ESC
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.assignCommander
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.runMenu
import pl.pelotasplus.centurion.strategic.waitClick
import pl.pelotasplus.centurion.strategic.waitSinceMark0
import pl.pelotasplus.centurion.timing.GameScheduler

private const val FANFARE_TICKS = 0x1B0 // 432 PIT ticks (ov2:E06E)
private const val BATTLE_STEP_TICKS = 12 // ov2:E135

/**
 * Full Overlay 2 land battle coroutine (`ov2:DF24..E217`, setup `ov2:BE3C..C11B`, report `ov2:E21A..E5B5`).
 *
 * Returns `true` on Roman victory (including `Q-LAND-03` ended-army early return at `ov2:DFAA`) and
 * `false` on defeat (including `Q-LAND-04` Esc from Choose Formation or Choose Tactic, with
 * `BATTLES_FOUGHT` already incremented and no writeback).
 */
suspend fun GameScheduler.landBattle(m: GameMachine, province: Int, legion: Int, enemy: Int): Boolean {
    val prevContext = m.context
    m.context = InputContext.LandBattle
    try {
        m.stopSong()
        val sim = BattleSim(m.ds)
        m.cursor.push(false)
        if (!sim.enter(province, legion, enemy)) {
            m.cursor.pop()
            return true
        }

        m.mouse.setRangeX(0, 319)
        m.mouse.setRangeY(0, 199)
        m.mouse.setPosition(159, 99)

        sim.initGrid()
        val assets = BattleAssets.load(m.ds, m.tables, m.strategic, province)
        val tacticsRaw = assets.tactics.raw
        tacticsRaw.copyInto(m.ds.bytes, HEAP_TACTICS, 0, minOf(tacticsRaw.size, HEAP_UNITS - HEAP_TACTICS))
        m.ds.w16(TACTICS_PTR, HEAP_TACTICS)
        drawField(m.gfx, assets)
        m.gfx.saveToBack(0, 0, 319, 199)
        m.cursor.hide()

        val formMenu = MenuDesc(m.ds, FORM_MENU)
        m.gfx.drawMenu(formMenu, 2, m.assets)
        sim.buildRoster(legion)
        sim.pickEnemyFormation(m.rng)
        val playerForm = runMenu(m, formMenu, 0)
        m.ds.w8(PLAYER_FORMATION, playerForm)
        if (playerForm == MENU_ESC) {
            m.cursor.pop()
            return false
        }

        sim.deploy(playerForm, 0)
        sim.deploy(m.ds.u8(ENEMY_FORMATION), 1)
        m.gfx.copyBack(0, 0, 319, 199)
        drawAllUnitsStatic(sim, m.gfx, assets)
        m.gfx.saveToBack(0, 0, 319, 199)

        patchTacticMenuLabels(m.ds, playerForm)
        sim.pickEnemyTactic(playerForm, m.rng)
        val tacticMenu = MenuDesc(m.ds, TACTIC_MENU)
        m.gfx.drawMenu(tacticMenu, 2, m.assets)
        val playerTac = runMenu(m, tacticMenu, 0)
        m.ds.w8(PLAYER_TACTIC, playerTac)
        if (playerTac == MENU_ESC) {
            m.cursor.pop()
            return false
        }

        m.gfx.copyBack(0, 0, 319, 199)
        sim.assignOrders(playerForm, playerTac, 0, assets.tactics)
        sim.assignOrders(m.ds.u8(ENEMY_FORMATION), m.ds.u8(ENEMY_TACTIC), 1, assets.tactics)

        m.gfx.targetBack()
        sim.afterSetup(legion)
        m.mouse.pressCount(0)
        m.mouse.pressCount(1)
        if (m.soundOn) {
            m.timer.mark(2)
            m.playSong(m.ds.u8(BATTLE_SONGS))
            // Q-AUDIO-06, not in DOS: a click or a key ends the wait, and is used up by that.
            while (m.timer.elapsed(2) < FANFARE_TICKS && !pressed(m)) nextTick()
        }
        m.playSong(m.ds.u8(BATTLE_SONGS + 1))

        while (!sim.isOver()) {
            m.timer.mark0()
            m.mouse.poll()
            sim.stepUnitsAndCasualties(m.rng)
            sortDrawList(m.ds)
            drawField(m.gfx, assets)
            drawMen(m.gfx, assets)
            m.gfx.presentBack()
            m.at(DebugPoint.Battle(legion)) { waitSinceMark0(m, BATTLE_STEP_TICKS) }
            checkAndRunCommandBar(m, sim, assets)
            sim.finishTickIdleAndAggressive()
        }

        m.gfx.finishBack()
        m.stopSong()
        val result = sim.writeback(province, legion, enemy)
        m.playSong(m.ds.u8(BATTLE_SONGS))
        drawBattleReport(m.gfx, m.ds, legion, result)
        waitClick(m)
        if (sim.needsCommanderReplacement(legion)) {
            GameState(m.ds).assignCommander(legion, m.rng)?.let { messageBox(m, it) }
        }
        m.stopSong()
        m.cursor.pop()
        return result.win
    } finally {
        m.context = prevContext
    }
}

/** A click or a key since the last call. */
private fun pressed(m: GameMachine): Boolean {
    val clicks = m.mouse.pressCount(0) + m.mouse.pressCount(1)
    return clicks != 0 || m.keyboard.read() != 0
}
