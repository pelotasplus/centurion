package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_BATTLES
import pl.pelotasplus.centurion.strategic.MENU_ESC
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_KINDS
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.runMenu
import pl.pelotasplus.centurion.timing.GameScheduler

/** Pre-entry empty-fleet classification (`Q-NAVAL-05`). */
enum class EntryCheck {
    Proceed,
    PlayerEmpty,
    AiEmpty,
    BothEmpty,
}

/** Result of preparing the flagship menu (`ov5:C274..C2E5`). */
sealed interface FlagshipChoice {
    data class Auto(val kind: Int) : FlagshipChoice
    data class Menu(val kinds: List<Int>) : FlagshipChoice
}

/**
 * Guards `ov5:B12A` against zero-ship fleets (`Q-NAVAL-05`).
 * Sums all 3 ship kinds mod 65536 (matching `ov5:B4C6..B500`).
 */
fun checkZeroShipEntry(ds: DsImage, player: Int, ai: Int): EntryCheck {
    val gs = GameState(ds)
    val playerTotal = (0 until SHIP_KINDS).sumOf { gs.ships(player, it) } and 0xFFFF
    val aiTotal = (0 until SHIP_KINDS).sumOf { gs.ships(ai, it) } and 0xFFFF
    return when {
        playerTotal == 0 && aiTotal == 0 -> EntryCheck.BothEmpty
        playerTotal == 0 -> EntryCheck.PlayerEmpty
        aiTotal == 0 -> EntryCheck.AiEmpty
        else -> EntryCheck.Proceed
    }
}

/**
 * Prepares the `"Choose a flag ship:"` menu at `DS:9750` (`ov5:C274..C2E5`).
 *
 * Patches each active ship kind (`0..2` with `ships(player, t) > 0`) into `DS:972C + 12*j` (`+0` label ptr from
 * `DS:9722[2*t]`, `+2` hotkey from `DS:9728[t]`), writes `DS:975E = count`, and when `count >= 2` sets
 * `DS:9756` (`y2`) to `0x76` (118) for 2 items or `0x82` (130) for 3 items.
 */
fun prepareFlagshipMenu(ds: DsImage, player: Int): FlagshipChoice {
    val gs = GameState(ds)
    val kinds = mutableListOf<Int>()
    for (t in 0 until SHIP_KINDS) {
        if (gs.ships(player, t) != 0) {
            val itemAddr = NAVAL_FLAGSHIP_ITEMS + 12 * kinds.size
            ds.w16(itemAddr, ds.u16(NAVAL_FLAGSHIP_NAMES + 2 * t))
            ds.w8(itemAddr + 2, ds.u8(NAVAL_FLAGSHIP_HOTKEYS + t))
            kinds += t
        }
    }
    ds.w8(NAVAL_FLAGSHIP_MENU + 0x0E, kinds.size)
    require(kinds.isNotEmpty()) { "Player fleet $player has 0 ships; call checkZeroShipEntry first (Q-NAVAL-05)" }
    if (kinds.size == 1) return FlagshipChoice.Auto(kinds[0])
    ds.w16(NAVAL_FLAGSHIP_MENU + 6, if (kinds.size == 2) 0x76 else 0x82)
    return FlagshipChoice.Menu(kinds)
}

/**
 * Interactive flagship picker (`ov5:C274..C30F`).
 *
 * Does NOT save/restore the background via `saveToBack`/`copyBack` — callers redraw the map on refusal (`null`).
 */
suspend fun GameScheduler.pickFlagship(m: GameMachine, player: Int): Int? =
    when (val choice = prepareFlagshipMenu(m.ds, player)) {
        is FlagshipChoice.Auto -> choice.kind
        is FlagshipChoice.Menu -> {
            val desc = MenuDesc(m.ds, NAVAL_FLAGSHIP_MENU)
            m.gfx.drawMenu(desc, 2, m.assets)
            val idx = runMenu(m, desc, 0)
            if (idx == MENU_ESC) null else choice.kinds[idx]
        }
    }

/**
 * Initializes player/enemy flagship kinds, loss remainders, and initial hulls (`ov5:BDA0..BDF6`).
 * Must run ONLY after [pickFlagship] succeeds (never on Esc refusal).
 */
fun initEnemyAndHulls(ds: DsImage, ai: Int, playerKind: Int) {
    val gs = GameState(ds)
    ds.setNavalKind(1, playerKind)
    for (t in 0 until SHIP_KINDS) {
        ds.setNavalLossRem(t, 0)
        if (gs.ships(ai, t) != 0) {
            ds.setNavalKind(0, t)
        }
    }
    ds.setNavalHull(1, ds.u8(NAVAL_BASE_HULL + ds.navalKind(1)))
    ds.setNavalHull(0, ds.u8(NAVAL_BASE_HULL + ds.navalKind(0)))
}

/**
 * Resets positions, headings, speeds, accumulators, and transient combat flags for a round (`ov5:BE0F..BEAD`).
 * Called at `ov5:BE03` after the intro AND at `ov5:B3FA` when answering Yes to the Tides prompt.
 */
fun resetRound(ds: DsImage) {
    ds.setNavalHeading(1, 12)
    ds.setNavalHeading(0, 4)
    ds.setNavalOarFrame(0, 6)
    ds.setNavalOarFrame(1, 6)
    ds.setNavalShipX(1, ds.s16(NAVAL_START_POS))
    ds.setNavalShipY(1, ds.s16(NAVAL_START_POS + 2))
    ds.setNavalShipX(0, ds.s16(NAVAL_START_POS + 4))
    ds.setNavalShipY(0, ds.s16(NAVAL_START_POS + 6))

    val accX = ds.u16(NAVAL_ACC_INIT)
    val accY = ds.u16(NAVAL_ACC_INIT + 2)
    ds.setNavalAccX(0, accX)
    ds.setNavalAccY(0, accY)
    ds.setNavalAccX(1, accX)
    ds.setNavalAccY(1, accY)

    ds.setNavalOar(0, 1)
    ds.setNavalOar(1, 1)
    ds.setNavalSpeed(1, ds.u8(NAVAL_SPEED_TABLE + 5 * ds.navalKind(1) + 1))
    ds.setNavalSpeed(0, ds.u8(NAVAL_SPEED_TABLE + 5 * ds.navalKind(0) + 1))

    ds.setNavalBurning(0, 0)
    ds.setNavalBurning(1, 0)
    ds.setNavalGrappleReq(0, 0)
    ds.setNavalGrappleReq(1, 0)
    ds.w8(NAVAL_HUDMSG, 0)
    ds.setNavalPoar(0, 0)
    ds.setNavalPoar(1, 0)
    ds.setNavalPturn(0, 0)
    ds.setNavalPturn(1, 0)
    ds.setNavalPot(0, 0)
    ds.setNavalPot(1, 0)
    ds.setNavalArrow(0, 0)
    ds.setNavalArrow(1, 0)

    ds.w16(NAVAL_RAMMER, 1)
    ds.w16(NAVAL_ROLLT, 0x00D8)
}

/**
 * Increments `CAREER_FLEET_BATTLES`, pulls both flagships out of their fleets, and initializes crews and
 * boarding quality rates (`ov5:B152..B230`).
 */
fun initDuelCounters(ds: DsImage, player: Int, ai: Int) {
    val gs = GameState(ds)
    ds.w16(CAREER_FLEET_BATTLES, ds.u16(CAREER_FLEET_BATTLES) + 1)

    val diff = ds.u8(NAVAL_DIFFICULTY)

    // Enemy flagship (ov5:B159..B1BF)
    val aiKind = ds.navalKind(0)
    gs.setShips(ai, aiKind, (gs.ships(ai, aiKind) - 1) and 0xFFFF)
    ds.setNavalCrew(0, ds.u8(SHIP_MEN + aiKind))
    val army = gs.fleetLegion(ai)
    val enemyBaseRate = if (army != NONE) gs.armyCourage(army) else gs.courage(gs.fleetHome(ai))
    ds.setNavalRate(0, (enemyBaseRate + ds.s8(NAVAL_RATE_MOD_ENEMY + diff)) and 0xFF)

    // Roman flagship (ov5:B1C3..B22D; ov5:B1DE decrements player fleet ship count)
    val playerKind = ds.navalKind(1)
    gs.setShips(player, playerKind, (gs.ships(player, playerKind) - 1) and 0xFFFF)
    ds.setNavalCrew(1, ds.u8(SHIP_MEN + playerKind))
    val legion = gs.fleetLegion(player)
    val romeBaseRate = if (legion != NONE) {
        gs.legionCourage(legion)
    } else {
        // ov5:B20E: no legion aboard halves Roman flagship crew via unsigned shr 1.
        ds.setNavalCrew(1, ds.navalCrew(1) ushr 1)
        gs.courage(gs.fleetHome(player))
    }
    ds.setNavalRate(1, (romeBaseRate + ds.s8(NAVAL_RATE_MOD_ROME + diff)) and 0xFF)
}

/**
 * Pure DS side-effects of `ov5:C71B` (HUD draw): clamps non-positive signed hull (`<= 0`) to zero along with crew
 * (`ov5:C728..C785`), and decrements `NAVAL_HUDMSG` when non-zero (`ov5:C7E0..C81F`).
 */
fun clampHullsAndTickHud(ds: DsImage) {
    for (side in 0..1) {
        if (ds.navalHullSigned(side) <= 0) {
            ds.setNavalHull(side, 0)
            ds.setNavalCrew(side, 0)
        }
    }
    val hudMsg = ds.u8(NAVAL_HUDMSG)
    if (hudMsg != 0) {
        ds.w8(NAVAL_HUDMSG, hudMsg - 1)
    }
}

/**
 * Pure DS side-effects of `ov5:DC8E` (HUD ship counts): writes `SHIPS_PL` (`C404`) and `SHIPS_AI` (`C406`).
 */
fun updateShipCounts(ds: DsImage, player: Int, ai: Int) {
    val gs = GameState(ds)
    val plShips = (0 until SHIP_KINDS).sumOf { gs.ships(player, it) } and 0xFFFF
    val aiShips = (0 until SHIP_KINDS).sumOf { gs.ships(ai, it) } and 0xFFFF
    ds.w16(SHIPS_PL, plShips)
    ds.w16(SHIPS_AI, aiShips)
}

/**
 * Headless `ov5:CF7F` (`shipRect`): computes `DS:C3F0 + 8*side` from `NavalAssets.hullBounds`.
 * Called inside the pass loop (`ov5:B2BC`, `B2C2`), never during `ov5:BEAE` setup.
 */
fun updateShipRect(ds: DsImage, side: Int, hullBounds: List<List<HullBounds>>) {
    val bounds = hullBounds[ds.navalKind(side)][ds.navalHeading(side)]
    val x0 = (ds.navalShipX(side) - bounds.hotspotX).toShort().toInt()
    val x1 = (x0 + bounds.width).toShort().toInt()
    val y0 = (ds.navalShipY(side) - bounds.hotspotY).toShort().toInt()
    val y1 = (y0 + bounds.height).toShort().toInt()
    ds.setNavalShipRect(side, x0, y0, x1, y1)
}
