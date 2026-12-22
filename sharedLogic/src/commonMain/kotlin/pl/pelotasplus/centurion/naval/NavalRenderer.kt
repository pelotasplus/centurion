package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.numberLeft
import pl.pelotasplus.centurion.render.numberRight
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.text.FontLoader

/**
 * VGA renderer for Overlay 5 sea duels (`ov5:B23C..B375`, `B3C0..B3E8`, `B479..B48D`, `B649..B662`,
 * `B8E3..BA79`, `BC62..BD37`, `BEAE..BF4F`, `BF70..C273`, `C71B..C845`, `CCDE..CD95`,
 * `D409..D604`, `D74D..D8E5`, `DC8E..DD2D`).
 *
 * State advancement & phase-boundary contract:
 * - [drawPassFrame] executes the `ov5:B32F..B375` redraw-pass side effects (`stepBurning`, `grapple`,
 *   `clampHulls`, `updateCounts`) interleaved with drawing in exact listing order, matching
 *   [NavalSim.stepRedrawEffects].
 * - [drawStartFrame] executes `ov5:BEAE..BF4F` (`timer.markAll`, `drawHud`, `drawShipCounts`,
 *   `stepBurning`) for initial duel entry (`ov5:B239`).
 * - [drawStartFrameOnly], [drawBoardingFrame], [drawWreckTurnBothSunk], [drawWreckTurnFrame],
 *   [drawWreckTurnFinish], [drawSinkingInit], [drawSinkingStep], [drawHudOnly], and
 *   [drawShipCountsOnly] are pure draw functions that advance no simulation, timer, or RNG state
 *   (used after [NavalSim.applyTidesChoice], [NavalSim.boardingStep], [NavalSim.stepWreckTurn],
 *   [NavalSim.finishWreckTurn], and [NavalSim.stepSinking]).
 * - Fixed phase boundaries (buffer sync, target switch, font, clip) are exposed as named helpers:
 *   [finishIntro], [prepareTidesPrompt], [prepareBoardingMessage], [finishBoardingMessage],
 *   [drawPostCombatHud], [finishSinking], and [prepareResultMessage].
 */
object NavalRenderer {
    const val SEA_CLIP_Y2 = 0xB9
    const val FULL_CLIP_Y2 = 0xC7

    private const val VIDEO_MODE_DS = 0x9B26
    private const val SEA_COLOUR = 9
    private const val HULL_BAR_COLOUR = 4
    private const val PENNANT_SKY_VGA = 0x80
    private const val PENNANT_SKY_EGA = 0x0B

    /** Sets `DS:C0E0 = DS:C1EA = DS:9AC6 = y2` (`ov5:B23C`, `C71C`, `C837`, `DCD7`, `DD1B`, `B649`). */
    fun setSeaClip(ds: DsImage, y2: Int) {
        ds.w16(CLIP_RECT + 6, y2)
        ds.w16(BACK_CLIP_Y2, y2)
        ds.w16(SCREEN_CLIP + 6, y2)
    }

    // --------------------------------------------------------- Intro & water DAC cycle

    /**
     * `ov5:BF70`, `ov5:BFEF..BFFB`, `ov5:C16F`: loads `GALLEYS.LZW` (64,000 raw VGA indices) into
     * the back buffer, copies back->screen via `6973`, and presents back via `6887` (target = back).
     *
     * Intro loop ownership (`ov5:C107..C17F`): caller initializes `frame = 0`, calls `m.timer.mark0()`
     * (`C118`), loops while `DS:00B2 == 0` and no ASCII key (`03AA == 0`) calling [cycleWaterPalette]
     * (`C124..C12B`) and when `m.timer.elapsed0() > 3` (`C12E..C134`) calling `m.timer.mark0()`,
     * advancing `frame = if (frame + 1 > 3) 0 else frame + 1`, and calling [drawIntroPennant];
     * on exit calls [finishIntro].
     */
    fun drawIntroBackground(m: GameMachine, assets: NavalAssets) {
        assets.galleys.copyInto(m.display.back.pixels, 0, 0, NavalAssets.GALLEYS_SIZE)
        m.gfx.copyBack(0, 0, 0x13F, FULL_CLIP_Y2)
        m.gfx.presentBack()
    }

    /**
     * `ov5:C109..C118`, `ov5:C139..C171`: erases the pennant box `(0x26, 2)-(0x44, 0x0F)` in sky
     * colour (`0x80` on VGA, `0x0B` on EGA), blits `FLAG[frame]` at `(0x26, 5)`, and calls `6887`
     * (target = back). Caller owns `mark0()` and the `elapsed0() > 3` gate (`ov5:C12E..C136`).
     */
    fun drawIntroPennant(m: GameMachine, assets: NavalAssets, frame: Int) {
        val sky = if (m.ds.u16(VIDEO_MODE_DS) == 2) PENNANT_SKY_VGA else PENNANT_SKY_EGA
        m.gfx.targetBack()
        m.ds.w16(FILL_COLOUR, sky)
        m.gfx.fill(0x26, 2, 0x44, 0x0F)
        m.gfx.sprite(assets.flag[frame], 0x26, 5)
        m.gfx.presentBack()
    }

    /** `ov5:C17C..C17F`: intro exit (`saveBackOnVga` -> `finishBack`, leaving target = screen; dead `C18C` never called). */
    fun finishIntro(m: GameMachine) {
        m.gfx.saveBackOnVga()
        m.gfx.finishBack()
    }

    /**
     * `ov5:C124..C12B`, `ov5:C1BB..C273` (`Q-NAVAL-07`): VGA-only water DAC cycle driven every
     * 5 PIT ticks (`now > ((last + 4) and 0xFFFFFFFFL)`). Writes static RGB triples from
     * `DS:9778..979B` (6) and `DS:979C..97B9` (5) to shifted indices `DS:9762..9777` using
     * persistent phase bytes `DS:9816`/`9817`. Dead `ov5:C18C` is never called on exit.
     */
    fun cycleWaterPalette(m: GameMachine): Boolean {
        val ds = m.ds
        if (ds.u16(VIDEO_MODE_DS) != 2) return false
        val last = (ds.u16(WATER_CYCLE_LAST + 2).toLong() shl 16) or ds.u16(WATER_CYCLE_LAST).toLong()
        val now = m.timer.now
        if (now <= ((last + 4L) and 0xFFFFFFFFL)) return false

        val p1 = ((ds.u8(WATER_CYCLE_PHASE1) + 1) and 0xFF).let { if (it > 5) 0 else it }
        val p2 = ((ds.u8(WATER_CYCLE_PHASE2) + 1) and 0xFF).let { if (it > 4) 0 else it }
        ds.w8(WATER_CYCLE_PHASE1, p1)
        ds.w8(WATER_CYCLE_PHASE2, p2)

        val dac = m.display.dac
        for (i in 0 until 6) {
            val dacIdx = ds.u16(WATER_DAC_INDICES + 2 * ((p1 + i) % 6))
            val rgb = WATER_DAC_RGB + 6 * i
            dac.set(dacIdx, ds.u16(rgb), ds.u16(rgb + 2), ds.u16(rgb + 4))
        }
        for (i in 0 until 5) {
            val dacIdx = ds.u16(WATER_DAC_INDICES + 12 + 2 * ((p2 + i) % 5))
            val rgb = WATER_DAC_RGB + 36 + 6 * i
            dac.set(dacIdx, ds.u16(rgb), ds.u16(rgb + 2), ds.u16(rgb + 4))
        }

        ds.w16(WATER_CYCLE_LAST, ds.u16(0x42))
        ds.w16(WATER_CYCLE_LAST + 2, ds.u16(0x44))
        return true
    }

    // --------------------------------------------------------- Draw-only primitives

    /** `ov5:B8EA..B939`, `B979..BA25`: draws oars for [side] (`OARS1` for heading `< 8`, else `OARS2`). */
    fun drawShipOars(m: GameMachine, assets: NavalAssets, side: Int) {
        val ds = m.ds
        val x = ds.navalShipX(side)
        val y = ds.navalShipY(side)
        val h = ds.s8(NAVAL_HEADING + side)
        val oarFrame = ds.s8(NAVAL_OAR_FRAME + side)
        val idx = ds.s8(NAVAL_OAR_BASE_BY_HEADING + h) + oarFrame
        val pic = if (h < 8) assets.oars[0][idx] else assets.oars[1][idx - 56]
        m.gfx.sprite(pic, x, y)
    }

    /**
     * `ov5:B93C..B960`, `BA28..BA71`, `CD4B..CD95`: draws hull for [side] and, when [burnFrame] is
     * non-null, overlays `BOMBS[0x30 + burnFrame]` at `(shipX, shipY)`. Pure drawing.
     */
    fun drawShipHull(m: GameMachine, assets: NavalAssets, side: Int, burnFrame: Int? = null) {
        val ds = m.ds
        val x = ds.navalShipX(side)
        val y = ds.navalShipY(side)
        val h = ds.s8(NAVAL_HEADING + side)
        val kind = ds.navalKind(side)
        m.gfx.sprite(assets.hulls[kind][h], x, y)
        if (burnFrame != null) {
            m.gfx.sprite(assets.bombs[0x30 + burnFrame], x, y)
        }
    }

    /** `ov5:B8E3` (draw-only): draws oars, hull, and optional [burnFrame] fire for [side]. */
    fun drawShip(m: GameMachine, assets: NavalAssets, side: Int, burnFrame: Int? = null) {
        drawShipOars(m, assets, side)
        drawShipHull(m, assets, side, burnFrame)
    }

    /** `ov5:CCDE..CD48`: draws active fire-pot/splash and arrow volley sprites for [side]. */
    fun drawShots(m: GameMachine, assets: NavalAssets, side: Int) {
        val ds = m.ds
        val potState = ds.navalPot(side)
        if (potState != 0) {
            var frame = ds.u8(NAVAL_POT_FRAME + side)
            if (potState != 1) {
                frame = (frame + ds.u8(NAVAL_PHEAD + side)) and 0xFF
            }
            m.gfx.sprite(assets.bombs[frame.toByte().toInt()], ds.s16(NAVAL_PX + 4 * side), ds.s16(NAVAL_PY + 4 * side))
        }
        if (ds.navalArrow(side) != 0) {
            val frame = ((ds.u8(NAVAL_AHEAD + side) + 0x20) and 0xFF).toByte().toInt()
            m.gfx.sprite(assets.bombs[frame], ds.s16(NAVAL_AX + 4 * side), ds.s16(NAVAL_AY + 4 * side))
        }
    }

    /**
     * `ov5:BEB6..BF18`: draws the sea fill `(0, 0)-(319, 0xB9)`, black divider at `y = 0xBA`,
     * HUD strip `(0, 0xBB)-(319, 0xC7)`, selects Font 1, and draws centred `"SHIPS"` at `(0x9F, 0xBB)`.
     */
    fun drawStartStatic(m: GameMachine) {
        val ds = m.ds
        val gfx = m.gfx
        ds.w16(FILL_COLOUR, SEA_COLOUR)
        gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
        ds.w16(FILL_COLOUR, 0)
        gfx.hline(0, 0xBA, 0x13F)
        ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
        gfx.fill(0, 0xBB, 0x13F, FULL_CLIP_Y2)
        ds.w16(TEXT_COLOUR, 0)
        gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        gfx.textCentred(ds.cstr(NAVAL_HUD_SHIPS_LABEL), 0x9F, 0xBB)
    }

    // --------------------------------------------------------- HUD & ship counts

    /**
     * `ov5:C71B..C845` (draw-only, no hull clamp or `HUDMSG` decrement): widens clip to `0xC7`,
     * draws enemy (left) & Roman (right) hull bars, clears `(0x77, 0xC1)-(0xC7, 0xC7)`, draws
     * `"MEN"` + crew counts or Roman oar-speed label when [showOarLabel] is true, and restores `0xB9`.
     */
    fun drawHudOnly(m: GameMachine, showOarLabel: Boolean = m.ds.u8(NAVAL_HUDMSG) != 0) {
        val ds = m.ds
        val gfx = m.gfx
        setSeaClip(ds, FULL_CLIP_Y2)
        val panelColour = ds.u16(PANEL_COLOUR)

        // Enemy hull bar (side 0, left: 0..0x73, ov5:C73A..C770)
        val enemyW = (0x73 * maxOf(ds.navalHullSigned(0), 0)) / 0x3C
        ds.w16(FILL_COLOUR, HULL_BAR_COLOUR)
        gfx.fill(0, 0xBE, enemyW, 0xC4)
        ds.w16(FILL_COLOUR, panelColour)
        gfx.fill(enemyW, 0xBE, 0x73, 0xC4)

        // Roman hull bar (side 1, right: 0x13F..0xCC, ov5:C785..C7C7)
        val romeW = (0x73 * maxOf(ds.navalHullSigned(1), 0)) / 0x3C
        val romeEdge = 0x13F - romeW
        ds.w16(FILL_COLOUR, HULL_BAR_COLOUR)
        gfx.fill(minOf(romeEdge, 0x13F), 0xBE, maxOf(romeEdge, 0x13F), 0xC4)
        ds.w16(FILL_COLOUR, panelColour)
        gfx.fill(minOf(0xCC, romeEdge), 0xBE, maxOf(0xCC, romeEdge), 0xC4)

        // Clear centre text box (ov5:C7CA..C7D7; DS:9AFA is already PANEL_COLOUR)
        gfx.fill(0x77, 0xC1, 0xC7, 0xC7)
        ds.w16(TEXT_COLOUR, 0)

        if (!showOarLabel) {
            gfx.textCentred(ds.cstr(NAVAL_HUD_MEN_LABEL), 0x9F, 0xC1)
            gfx.numberLeft(ds.navalCrew(1).toLong(), 0xAE, 0xC1)
            gfx.numberRight(ds.navalCrew(0).toLong(), 0x90, 0xC1)
        } else {
            val oarTextPtr = ds.u16(NAVAL_OAR_TEXTS + 2 * ds.s8(NAVAL_OAR + 1))
            gfx.textCentred(ds.cstr(oarTextPtr), 0x9F, 0xC1)
        }

        setSeaClip(ds, SEA_CLIP_Y2)
    }

    /**
     * `ov5:C71B..C845` (step + draw): reads `HUDMSG != 0` BEFORE [NavalSim.clampHulls] so the last
     * oar-speed label is still drawn, clamps hulls/crews and decrements `HUDMSG`, then draws HUD.
     */
    fun drawHud(m: GameMachine, sim: NavalSim) {
        val showOarLabel = m.ds.u8(NAVAL_HUDMSG) != 0
        sim.clampHulls()
        drawHudOnly(m, showOarLabel = showOarLabel)
    }

    /**
     * `ov5:DCD7..DD2B` (draw-only): widens clip to `0xC7`, draws already-computed `SHIPS_PL` (`C404`)
     * left at `(0xAE, 0xBB)` and `SHIPS_AI` (`C406`) right at `(0x90, 0xBB)`, and restores `0xB9`.
     */
    fun drawShipCountsOnly(m: GameMachine) {
        val ds = m.ds
        val gfx = m.gfx
        setSeaClip(ds, FULL_CLIP_Y2)
        ds.w16(FILL_COLOUR, ds.u16(PANEL_COLOUR))
        ds.w16(TEXT_COLOUR, 0)
        gfx.numberLeftBox(ds.u16(SHIPS_PL).toLong(), 0xAE, 0xBB, 0x19)
        gfx.numberRightBox(ds.u16(SHIPS_AI).toLong(), 0x90, 0xBB, 0x19)
        setSeaClip(ds, SEA_CLIP_Y2)
    }

    /** `ov5:DC8E..DD2D` (step + draw): recomputes `SHIPS_PL`/`SHIPS_AI` via [updateShipCounts], then draws. */
    fun drawShipCounts(m: GameMachine, player: Int, ai: Int) {
        updateShipCounts(m.ds, player, ai)
        drawShipCountsOnly(m)
    }

    // --------------------------------------------------------- Duel start & tides re-engage

    /**
     * `ov5:BEAE..BF4F` + `ov5:B23C..B245` (initial duel entry): marks all 16 timer slots, draws
     * the initial frame on screen (with `drawHud`, `drawShipCounts`, and `B8E3(1)`/`B8E3(0)`
     * burning ticks), saves to back (`691B`), presents back (`6887`), and clips to `0xB9`.
     */
    fun drawStartFrame(m: GameMachine, assets: NavalAssets, sim: NavalSim) {
        m.timer.markAll()
        m.gfx.targetScreen()
        drawStartStatic(m)
        drawHud(m, sim)
        drawShipCounts(m, sim.player, sim.ai)
        drawShip(m, assets, 1, sim.stepBurning(1))
        drawShip(m, assets, 0, sim.stepBurning(0))
        m.gfx.saveToBack(0, 0, 0x13F, FULL_CLIP_Y2)
        m.gfx.presentBack()
        setSeaClip(m.ds, SEA_CLIP_Y2)
    }

    /**
     * `ov5:B3C0..B3E8`: prepares the screen for `yesNo(NAVAL_TIDES_PROMPT)` (`saveBackOnVga` ->
     * `finishBack` -> clear sea `(0, 0)-(319, 0xB9)` on screen in `9` -> Font 0; target = screen,
     * clip = `0xB9`; on `No`, DOS does not re-select Font 1 before `B479`).
     */
    fun prepareTidesPrompt(m: GameMachine) {
        m.gfx.saveBackOnVga()
        m.gfx.finishBack()
        m.ds.w16(FILL_COLOUR, SEA_COLOUR)
        m.gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
    }

    /**
     * `ov5:BEAE..BF4F` (draw-only, for after [NavalSim.applyTidesChoice] which already ran
     * `resetRound`, `markAll`, `clampHulls`, `updateCounts`, and `stepBurning`; leaves target = back,
     * clip = `0xB9`, Font 1).
     */
    fun drawStartFrameOnly(
        m: GameMachine,
        assets: NavalAssets,
        burnFrame1: Int? = null,
        burnFrame0: Int? = null,
        showOarLabel: Boolean = false,
    ) {
        m.gfx.targetScreen()
        drawStartStatic(m)
        drawHudOnly(m, showOarLabel = showOarLabel)
        drawShipCountsOnly(m)
        drawShip(m, assets, 1, burnFrame1)
        drawShip(m, assets, 0, burnFrame0)
        m.gfx.saveToBack(0, 0, 0x13F, FULL_CLIP_Y2)
        m.gfx.presentBack()
        setSeaClip(m.ds, SEA_CLIP_Y2)
    }

    // --------------------------------------------------------- Combat pass frame

    /**
     * `ov5:B32F..B375` (redraw pass after caller's `elapsed0() > 2` / `mark0()` gate):
     * clears sea on back buffer, draws ships in `ov5:B96A` order (both oars first: `other` then
     * `rammer`; then `other` hull + `stepBurning`, then `rammer` hull + `stepBurning`), runs
     * `grapple(1)` & `grapple(0)` with hook sprites, draws shots (`1` then `0`), updates HUD
     * (`C71B`) and ship counts (`DC8E`), presents back (`6887`), and returns `boardBits or grappleBits`.
     *
     * Leaves the exact same simulation DS & RNG state as [NavalSim.stepRedrawEffects].
     */
    fun drawPassFrame(
        m: GameMachine,
        assets: NavalAssets,
        sim: NavalSim,
        boardBits: Int = 0,
    ): Int {
        val ds = m.ds
        val gfx = m.gfx
        gfx.targetBack()
        ds.w16(FILL_COLOUR, SEA_COLOUR)
        gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)

        // ov5:B96A: oars(other), oars(rammer), hull+fire(other), hull+fire(rammer)
        val rammer = ds.u16(NAVAL_RAMMER)
        val other = rammer xor 1
        drawShipOars(m, assets, other)
        drawShipOars(m, assets, rammer)
        drawShipHull(m, assets, other, sim.stepBurning(other))
        drawShipHull(m, assets, rammer, sim.stepBurning(rammer))

        // ov5:B347..B356: grapple(1) then grapple(0), ORing hit bits
        val g1 = sim.grapple(1) { spr, x, y -> gfx.sprite(assets.bombs[spr], x, y) }
        val g0 = sim.grapple(0) { spr, x, y -> gfx.sprite(assets.bombs[spr], x, y) }

        // ov5:B358..B362: shots(1) then shots(0)
        drawShots(m, assets, 1)
        drawShots(m, assets, 0)

        // ov5:B365..B373: HUD, ship counts, present
        drawHud(m, sim)
        drawShipCounts(m, sim.player, sim.ai)
        gfx.presentBack()
        return boardBits or g1 or g0
    }

    // --------------------------------------------------------- Boarding (draw-only)

    /**
     * `ov5:BC62..BCA5` (draw-only after [NavalSim.boardingStep]): clears sea on back, draws ship 1
     * then ship 0 with pre-stepped fire frames (NO grapple hooks), blits `SMOK[step.smokeFrame]` at
     * `(state.midX, state.midY)`, draws HUD (showing pre-zeroed hull before `finishBoarding`), and
     * presents back (target = back).
     */
    fun drawBoardingFrame(
        m: GameMachine,
        assets: NavalAssets,
        state: BoardingState,
        step: BoardingStepResult,
    ) {
        val gfx = m.gfx
        gfx.targetBack()
        m.ds.w16(FILL_COLOUR, SEA_COLOUR)
        gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
        drawShip(m, assets, 1, step.burnFrame1)
        drawShip(m, assets, 0, step.burnFrame0)
        gfx.sprite(assets.smoke[step.smokeFrame], state.midX, state.midY)
        drawHudOnly(m, showOarLabel = false)
        gfx.presentBack()
    }

    /** `ov5:BCD9..BCEC`: boarding exit before `messageBox` (`saveBackOnVga` -> `finishBack` -> Font 0; target = screen, clip = `0xB9`). */
    fun prepareBoardingMessage(m: GameMachine) {
        m.gfx.saveBackOnVga()
        m.gfx.finishBack()
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
    }

    /** `ov5:BD2C..BD37`: boarding exit after `messageBox` (restores Font 1; leaves target = screen, clip = `0xB9`). */
    fun finishBoardingMessage(m: GameMachine) {
        m.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
    }

    // --------------------------------------------------------- Post-combat HUD & wreck turn

    /**
     * `ov5:B479..B47C`: post-combat HUD after [NavalSim.finishDuelShips] (`drawHudOnly(false)` ->
     * `saveBackOnVga`; preserves incoming target — screen after boarding/tides-No, back after
     * combat pass — and restores clip `0xB9`).
     */
    fun drawPostCombatHud(m: GameMachine) {
        drawHudOnly(m, showOarLabel = false)
        m.gfx.saveBackOnVga()
    }

    /** `ov5:D409..D426` (`WreckTurnState.BothSunk`, draw-only): clears sea on back buffer only (no present; target = back). */
    fun drawWreckTurnBothSunk(m: GameMachine) {
        m.ds.w16(FILL_COLOUR, SEA_COLOUR)
        m.gfx.targetBack()
        m.gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
    }

    /**
     * `ov5:D50A..D5CE` (draw-only after [NavalSim.stepWreckTurn]): clears sea on the current target,
     * draws survivor then wreck with pre-stepped fire frames, blits `SMOK[step.smokeFrame]` at
     * `(state.smokeX, state.smokeY)` (`ov5:D4AD..D4FD`), and calls `presentBack()` (`6887`, leaving
     * target = back).
     *
     * Target fidelity (`ov5:BCDC`, `B47C`, `D429..D5CE`, `6887`): intentionally omits `targetBack()`,
     * matching DOS where single-ship wreck turn never calls `67E4`; after boarding (target = screen),
     * frame 1 draws to screen and `presentBack()` overwrites it with the pre-turn back buffer while
     * switching target to back for frames 2+; after ramming/shots/fire (target = back), frame 1
     * draws to back and presents directly.
     *
     * Timer ownership (`ov5:D507..D5DC`): [NavalSim.stepWreckTurn] owns `timer.mark0()` (`D507`);
     * caller owns the 14-tick wait (`elapsed0() >= 14`, `D5D1..D5DC`) after every draw, including
     * the final `step.done == true` frame.
     */
    fun drawWreckTurnFrame(
        m: GameMachine,
        assets: NavalAssets,
        state: WreckTurnState.Turning,
        step: WreckTurnStepResult,
    ) {
        val gfx = m.gfx
        m.ds.w16(FILL_COLOUR, SEA_COLOUR)
        gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
        drawShip(m, assets, state.surv, step.survBurnFrame)
        drawShip(m, assets, state.wreck, step.wreckBurnFrame)
        gfx.sprite(assets.smoke[step.smokeFrame], state.smokeX, state.smokeY)
        gfx.presentBack()
    }

    /**
     * `ov5:D5E6..D601` (draw-only after [NavalSim.finishWreckTurn]): `saveBackOnVga`, `finishBack`,
     * `targetBack`, clears sea in `9`, draws survivor ONLY (no `presentBack` — [drawSinkingInit]
     * copies back->screen; target = back).
     */
    fun drawWreckTurnFinish(
        m: GameMachine,
        assets: NavalAssets,
        state: WreckTurnState.Turning,
        survBurnFrame: Int?,
    ) {
        val gfx = m.gfx
        gfx.saveBackOnVga()
        gfx.finishBack()
        gfx.targetBack()
        m.ds.w16(FILL_COLOUR, SEA_COLOUR)
        gfx.fill(0, 0, 0x13F, SEA_CLIP_Y2)
        drawShip(m, assets, state.surv, survBurnFrame)
    }

    // --------------------------------------------------------- Sinking, sharks & result box

    /**
     * `ov5:D74D..D792` (draw-only after [NavalSim.initSinking]): blits sinking frame `0` of each
     * sunk ship onto the back buffer, switches to screen, copies back->screen (`6973`), targets
     * back, and sets `DS:9AFA = 9` (target = back; no-op when neither ship sinks).
     */
    fun drawSinkingInit(m: GameMachine, assets: NavalAssets, state: SinkingState) {
        if (!state.sinksRome && !state.sinksEnemy) return
        val ds = m.ds
        val gfx = m.gfx
        gfx.targetBack()
        if (state.sinksRome) {
            gfx.sprite(assets.sink[ds.navalKind(1)][0], ds.navalShipX(1), ds.navalShipY(1))
        }
        if (state.sinksEnemy) {
            gfx.sprite(assets.sink[ds.navalKind(0)][0], ds.navalShipX(0), ds.navalShipY(0))
        }
        gfx.targetScreen()
        gfx.copyBack(0, 0, 0x13F, FULL_CLIP_Y2)
        gfx.targetBack()
        ds.w16(FILL_COLOUR, SEA_COLOUR)
    }

    /**
     * `ov5:D7A5..D859`, `ov5:D89B..D8E5` (draw-only after [NavalSim.stepSinking]): incrementally
     * erases/draws each active shark and sinking frame directly over the back buffer (preserving
     * any surviving ship), then presents back (`6887`, target = back).
     *
     * Timer ownership (`ov5:D7A5..D86B`): [NavalSim.stepSinking] owns `timer.mark0()` (`D7A5`);
     * caller owns the 14-tick wait (`elapsed0() >= 14`, `D860..D86B`) after every draw, including
     * the final `step.done == true` frame.
     */
    fun drawSinkingStep(
        m: GameMachine,
        assets: NavalAssets,
        state: SinkingState,
        step: SinkingStepResult,
    ) {
        val ds = m.ds
        val gfx = m.gfx
        gfx.targetBack()
        ds.w16(FILL_COLOUR, SEA_COLOUR)

        step.shark0?.let { drawShark(m, assets, it) }
        step.drawRomeFrame?.let { frame ->
            val r = state.romeRect
            gfx.fill(r.x1, r.y1, r.x2, r.y2)
            gfx.sprite(assets.sink[ds.navalKind(1)][frame], ds.navalShipX(1), ds.navalShipY(1))
        }

        step.shark1?.let { drawShark(m, assets, it) }
        step.drawEnemyFrame?.let { frame ->
            val r = state.enemyRect
            gfx.fill(r.x1, r.y1, r.x2, r.y2)
            gfx.sprite(assets.sink[ds.navalKind(0)][frame], ds.navalShipX(0), ds.navalShipY(0))
        }

        gfx.presentBack()
    }

    /** `ov5:B48A..B48D`: post-sinking exit before `ov5:B4C3` [drawShipCounts] (`saveBackOnVga` -> `finishBack`; target = screen, clip = `0xB9`). */
    fun finishSinking(m: GameMachine) {
        m.gfx.saveBackOnVga()
        m.gfx.finishBack()
    }

    /** `ov5:B649..B662`: widens clip to `0xC7` (`FULL_CLIP_Y2`) and selects Font 0 before the duel result `messageBox` (target = screen). */
    fun prepareResultMessage(m: GameMachine) {
        setSeaClip(m.ds, FULL_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
    }

    /** `ov5:D8AE..D8E5` (draw-only): erases `(oldX-5, y-3)-(oldX+4, y+2)` in `9`, blits `SHARK[frameDrawn]` at `(newX, y)`. */
    private fun drawShark(m: GameMachine, assets: NavalAssets, shark: SharkDrawInfo) {
        m.gfx.fill(shark.oldX - 5, shark.y - 3, shark.oldX + 4, shark.y + 2)
        m.gfx.sprite(assets.shark[shark.frameDrawn], shark.newX, shark.y)
    }
}
