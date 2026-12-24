package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.strategic.waitSinceMark0
import pl.pelotasplus.centurion.strategic.yesNo
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.timing.GameScheduler

private const val SONG_CRUISING = 13 // 0x0D = CN9A (intro, tides, post-combat)
private const val SONG_BOARDING = 16 // 0x10 = CN9D (boarding)
private const val BOARDING_LEAD_IN_TICKS = 0x24 // 36 PIT ticks (ov5:BB92)
private const val WRECK_AND_SINK_FRAME_TICKS = 0x0E // 14 PIT ticks (ov5:D5D4, D863)

/**
 * Live Overlay 5 sea duel coroutine (`ov5:B12A..B59C`, setup `BD8A..C30F`, boarding `BB7E..BD86`,
 * wreck turn `D3F2..D60B`, sinking & sharks `D60C..D893`, result box `B59F..B695`, cleanup `C34F..C365`).
 *
 * Parameter order matches [pl.pelotasplus.centurion.strategic.StrategicHooks.seaDuel]: [player] first, [ai] second.
 * Returns `0` (refused at flagship menu), `1` (Rome emptied), `2` (enemy emptied), `3` (both emptied),
 * or `4` (retreat / tides No / neither fleet emptied).
 */
suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
    val prevContext = m.context
    val entryCursorDepth = m.ds.u8(SoftwareCursor.DEPTH)
    var navalMusicActive = false
    m.cursor.push(false) // ov5:B13C (1D55)
    m.context = InputContext.SeaDuel
    try {
        // 1. Zero-ship entry guard (Q-NAVAL-05): short-circuits menu, intro, combat, and result box.
        if (checkZeroShipEntry(m.ds, player, ai) != EntryCheck.Proceed) {
            return resolveZeroShipOutcome(m.ds, player, ai)
        }

        // 2. Stop map music (ov5:BD90 -> 5D20; 5E1A(1) no-op).
        m.stopSong()

        // 3. Player flagship menu FIRST (ov5:BD9D -> C274..C30F).
        val playerKind = pickFlagship(m, player)
        if (playerKind == null) {
            // ov5:BDA0 writes DS:C37B = 0xFF before the 0xFF test at BDA3 (DS:C37A & C3BE..C3C3 untouched).
            m.ds.setNavalKind(1, NONE)
            return 0
        }

        // Enemy flagship scan & initial hulls (ov5:BDAB..BDF6).
        initEnemyAndHulls(m.ds, ai, playerKind)

        // 4. Load assets & start intro song (ov5:BF50..C104, Q-NAVAL-09; 5D73(13..16) no-op).
        val assets = NavalAssets.load(m.strategic)
        navalMusicActive = true
        m.playSong(SONG_CRUISING) // ov5:C0FA (13 = CN9A)

        // 5. Intro loop (ov5:C105..C18B, Q-NAVAL-07, Q-NAVAL-10): mouse click (00B2 != 0) or ASCII key (03AA != 0)
        // exits; dead ov5:C18C is never called so modified water DAC persists. Poll & waitRelease first so a held
        // attack click does not skip the intro under 0-tick asset loading (0 ticks added when no button is held).
        NavalRenderer.drawIntroBackground(m, assets) // ov5:BF70, BFFB, C16F
        m.mouse.poll() // Q-NAVAL-10: refresh DS:00B2 before waitRelease
        waitRelease(m) // Q-NAVAL-10 (017f:35DB)
        m.timer.mark0() // ov5:C118
        var pennantFrame = 0
        while (true) {
            m.mouse.poll() // ov5:C172 (0644)
            if (m.keyboard.read() != 0) break // ov5:C175..C17A (03AA)
            if (m.ds.u16(MouseDriver.BUTTONS) != 0) break // ov5:C11D..C122
            NavalRenderer.cycleWaterPalette(m) // ov5:C124..C12B (VGA only, every 5 ticks)
            if (m.timer.elapsed0() > 3) { // ov5:C12E..C134 (every 4 ticks)
                m.timer.mark0() // ov5:C136
                pennantFrame = if (pennantFrame + 1 > 3) 0 else pennantFrame + 1 // ov5:C150..C156 (first drawn is 1)
                NavalRenderer.drawIntroPennant(m, assets, pennantFrame) // ov5:C139..C16F
            }
            nextTick()
        }
        NavalRenderer.finishIntro(m) // ov5:C17C..C17F (67B6 -> 6837)

        // 6. Reset round, setup counters, first frame (ov5:BE03 -> BE0F, B152..B245).
        resetRound(m.ds)
        initDuelCounters(m.ds, player, ai)
        val sim = NavalSim(
            ds = m.ds,
            rng = m.rng,
            timer = m.timer,
            collide = assets.collide,
            hullBounds = assets.hullBounds,
            arrowBounds = assets.arrowBounds,
            player = player,
            ai = ai,
            onPlaySong = m::playSong,
            onStopSong = m::stopSong,
            oarBounds = assets.oarBounds,
        )
        NavalRenderer.drawStartFrame(m, assets, sim) // ov5:B239..B245 (BEAE + clip 0xB9)

        // 7. Main combat pass loop (ov5:B248..B418, Q-NAVAL-02 = 1 pass per PIT tick).
        var edge = 0
        while (true) {
            val pass = sim.stepPass(
                held = m.ds.u8(HELD),
                key = m.keyboard.read(),
                edge = edge,
                runRedraw = false,
            )
            var bits = pass.boardBits
            if (m.timer.elapsed0() > 2) { // ov5:B324..B375 (every 3 PIT ticks)
                m.timer.mark0() // ov5:B32C
                bits = NavalRenderer.drawPassFrame(m, assets, sim, bits)
            }

            when (val decision = sim.classifyPassEnd(pass.keyResult, pass.edge, bits)) {
                is PassDecision.Continue -> {
                    edge = decision.edge
                    m.at(DebugPoint.Sea(player)) { nextTick() }
                }
                is PassDecision.Board -> {
                    edge = decision.edge
                    // Boarding (ov5:B388..B39A, BB7E..BD86)
                    m.playSong(SONG_BOARDING) // ov5:B388 (16 = CN9D)
                    m.keyboard.flush() // ov5:BB8A (04ED)
                    val boardState = sim.initBoarding(decision.boardBits) // ov5:BB86..BBD9
                    waitSinceMark0(m, BOARDING_LEAD_IN_TICKS) // ov5:BB92..BB96 (0x24 = 36 ticks)
                    while (!sim.isBoardingOver()) {
                        if (m.timer.elapsed(2) > 8) { // ov5:BBF3..BC03 (9 PIT ticks/step)
                            m.timer.mark(2)
                            val step = sim.boardingStep()
                            NavalRenderer.drawBoardingFrame(m, assets, boardState, step)
                            if (step.over) break
                        }
                        nextTick()
                    }
                    sim.finishBoarding() // ov5:BCA9..BCD9 (zeroes loser hull, sets DS:96D2)
                    NavalRenderer.prepareBoardingMessage(m) // ov5:BCD9..BCEC (67B6 -> 6837 -> Font 0)
                    val boardText = sim.buildBoardingResultText(decision.boardBits) // ov5:BCEE..BD24
                    messageBox(m, boardText) // ov5:BD25..BD29 (59D4)
                    NavalRenderer.finishBoardingMessage(m) // ov5:BD2C..BD37 (Font 1)
                    break // ov5:B39A (di = 0xFFFF -> B419)
                }
                is PassDecision.Tides -> {
                    edge = decision.edge
                    // Tides prompt (ov5:B3B4..B40B)
                    m.playSong(SONG_CRUISING) // ov5:B3BA (13 = CN9A)
                    NavalRenderer.prepareTidesPrompt(m) // ov5:B3C0..B3E8 (67B6 -> 6837 -> clear sea -> Font 0)
                    val reengage = yesNo(m, m.ds.cstr(NAVAL_TIDES_PROMPT)) // ov5:B3EA..B3EE (5C20)
                    val tides = sim.applyTidesChoice(reengage = reengage, edgeBits = edge)
                    edge = tides.edgeBits
                    if (tides.end) {
                        break // ov5:B3F3 -> B39A (Font 0 kept, edge preserved incl. edge == 12)
                    }
                    NavalRenderer.drawStartFrameOnly(m, assets) // ov5:B405 (BEAE draw-only; target = back, clip 0xB9, Font 1)
                    // ov5:B40B jumps directly back to B248 so the new round's Pass 0 runs at elapsed == 0 (matching B239..B248).
                    // Strictly yielding: resetRound places ships at (280,160)/(40,40) with edge == 0 and non-zero hulls, so Pass 0
                    // cannot re-enter Tides or Board and either exits on 'r' or yields via PassDecision.Continue -> nextTick().
                }
                is PassDecision.End -> {
                    edge = decision.edge
                    break // ov5:B37B, B382, B3A8..B3B1, B417 -> B419
                }
            }
        }

        // 8. THE END (ov5:B419..B59C)
        m.playSong(SONG_CRUISING) // ov5:B41C (13 = CN9A)
        val duelBits = sim.finishDuelShips() // ov5:B422..B474 (+ C71B DS side effects)
        NavalRenderer.drawPostCombatHud(m) // ov5:B479..B47C (C71B draw-only + 67B6)

        if (duelBits != 0) {
            // Wreck turns (ov5:B47F..B480 -> D3F2..D60B)
            when (val turn = sim.initWreckTurn(duelBits)) {
                WreckTurnState.BothSunk -> NavalRenderer.drawWreckTurnBothSunk(m) // ov5:D409..D426
                is WreckTurnState.Turning -> {
                    while (!turn.done) {
                        val step = sim.stepWreckTurn(turn) // ov5:D507 (owns mark0()) .. D5B9
                        NavalRenderer.drawWreckTurnFrame(m, assets, turn, step) // ov5:D50A..D5CE
                        while (m.timer.elapsed0() < WRECK_AND_SINK_FRAME_TICKS) nextTick() // ov5:D5D1..D5DC (14 ticks, incl. last)
                    }
                    val survBurnFrame = sim.finishWreckTurn(turn) // ov5:D5DE..D601
                    NavalRenderer.drawWreckTurnFinish(m, assets, turn, survBurnFrame)
                }
                null -> {}
            }

            // Sinking & sharks (ov5:B486..B487 -> D60C..D893, Q-NAVAL-06)
            val sink = sim.initSinking(duelBits)
            NavalRenderer.drawSinkingInit(m, assets, sink) // ov5:D74D..D792
            while (!sink.done) {
                val step = sim.stepSinking(sink) // ov5:D7A5 (owns mark0()) .. D85D
                NavalRenderer.drawSinkingStep(m, assets, sink, step) // ov5:D7A8..D859
                while (m.timer.elapsed0() < WRECK_AND_SINK_FRAME_TICKS) nextTick() // ov5:D860..D86B (14 ticks, incl. last)
            }
        }
        NavalRenderer.finishSinking(m) // ov5:B48A..B48D (67B6 -> 6837; target = screen)

        // Post-duel enemy flight & fleet rolls (ov5:B493..B4C5, Q-NAVAL-08)
        sim.applyEnemyFlight(edge) // ov5:B493..B49D (zeroes hull[0] iff edge == 8)
        if (sim.shouldRunPostDuelFleetRolls()) {
            while (true) {
                val done = sim.fleetRoll() // ov5:B4AC..B4B9 (do..while >= 1 roll)
                nextTick()
                if (done) break
            }
            NavalRenderer.drawShipCounts(m, player, ai) // ov5:B4C3 (DC8E, once after loop)
        }

        // Writeback & result box (ov5:B4C6..B695)
        val outcome = sim.resolveOutcome(duelBits = duelBits, edgeBits = edge)
        m.keyboard.flush() // ov5:B5AA (04ED)
        NavalRenderer.prepareResultMessage(m) // ov5:B649..B662 (clip 0xC7 -> Font 0)
        messageBox(m, m.ds.cstr(MESSAGE)) // ov5:B691..B695 (59D4)

        // Cleanup (ov5:B58F -> C34F..C365; 5E1A(13..16) no-op)
        navalMusicActive = false
        m.stopSong() // ov5:C350 (5D20)
        return outcome
    } finally {
        if (navalMusicActive) {
            m.stopSong()
        }
        m.gfx.targetScreen()
        NavalRenderer.setSeaClip(m.ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        while (m.ds.u8(SoftwareCursor.DEPTH) > entryCursorDepth) {
            m.cursor.pop() // ov5:B592 (1D8A)
        }
        m.context = prevContext
    }
}
