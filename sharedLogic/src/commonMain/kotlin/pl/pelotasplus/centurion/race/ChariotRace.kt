package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.waitSinceMark0
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.timing.GameScheduler

private const val SONG_RACE = 3 // CN3B
private const val START_TICKS = 0x12
private const val FRAME_TICKS = 7
private const val ESC = 0x1B

/**
 * `ov4:D08A..D179`, the chariot race from the opponents' cards to the results. The caller (`017f:3457`) has checked
 * the turn and the treasury, and hidden the pointer.
 *
 * What it changes for the machine it puts back whichever way it ends; the song, font, clip rects, pictures and pointer
 * stack only when it is cancelled or fails, as the original's own way out takes care of them otherwise.
 */
suspend fun GameScheduler.race(m: GameMachine) {
    val prevContext = m.context
    val entryCursorDepth = m.ds.u8(SoftwareCursor.DEPTH)
    val sim = RaceSim(m.ds, m.rng, m.mouse, m.keyboard)
    var finished = false
    m.context = InputContext.ChariotRace
    try {
        play(m, sim)
        finished = true
    } finally { // no waits here
        m.relativePointer = false
        m.context = prevContext
        if (!finished) {
            // The gallery and the parades stop their own song, and the medics have stopped this one.
            if (m.ds.u8(GameMachine.CURRENT_SONG_DS) == SONG_RACE) m.stopSong()
            m.gfx.targetScreen()
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            sim.medicsEnd()
            freeGallery(m.ds)
            // An open menu or box has pushed the pointer; popping redraws, so after the target and clips are back.
            while (m.ds.u8(SoftwareCursor.DEPTH) > entryCursorDepth) m.cursor.pop()
        }
    }
}

private suspend fun GameScheduler.play(m: GameMachine, sim: RaceSim) {
    val ds = m.ds
    ds.w8(RACE_LEAD, 0xFF)
    sim.dustInit()
    val assets = RaceAssets.load(m)
    // Backing out: no race this turn yet, and the prep has freed the gallery (D099). It stays silent: entering Italia
    // stopped the map's song (`0866`).
    val track = racePrep(m, assets, assets.gallery) { RaceRenderer.drawStaticRaceScreen(m.gfx, assets) } ?: return

    ds.w16(LAST_RACE, GameState(ds).turn)
    for (at in listOf(F_SPD, F_CDMG, F_HORSE, F_LAPS, RACE_OVER)) ds.w16(at, 0)
    m.playSong(SONG_RACE)
    m.timer.mark0()
    waitSinceMark0(m, START_TICKS)

    m.relativePointer = true // Q-RACE-06
    while (ds.u16(RACE_OVER) == 0) raceFrame(m, sim, assets, track)
    m.relativePointer = false

    // D14E..D16E free the pictures, the track and the songs: nothing to do here.
    m.stopSong()
    // C9B6 shows the text before it writes the results; nothing in between reads them.
    val out = sim.applyResults(sim.sortOrder())
    messageBox(m, ds.cstr(out.resultMessagePtr))
    if (out.wonParade) runParade(m, assets.gallery, mode = 0)
    freeGallery(ds)
}

/** `ov4:D0C7..D141`. */
private suspend fun GameScheduler.raceFrame(m: GameMachine, sim: RaceSim, assets: RaceAssets, track: TrackTable) {
    m.timer.mark0()
    val frame = sim.stepFrame()
    if (frame.medicsSeq == null) {
        RaceRenderer.drawTrackFrame(m.gfx, assets, track, frame)
        m.at(DebugPoint.Race) { waitFrame(m) }
    } else {
        // Everyone is out: this is the last frame, so the pointer stays free from here on.
        m.relativePointer = false
        RaceRenderer.drawTrackBack(m.gfx, assets, frame)
        runMedics(m, sim, assets, frame.medicsSeq)
        RaceRenderer.presentTrack(m.gfx, track)
        waitFrame(m) // from the mark of the medics' last frame
    }
    RaceRenderer.drawPanel(m.gfx, assets, drawAll = false)
    sim.updatePanelStackWord()
}

/**
 * `ov4:D738..DA2D` (Q-GALLERY-04), with the ending [seq] the frame has rolled. One key a frame is read, after the drawing
 * and before the wait, and only Esc counts: in phases 1 and 2 it ends the scene at once, in phase 3 after the frame is
 * shown.
 */
private suspend fun GameScheduler.runMedics(m: GameMachine, sim: RaceSim, assets: RaceAssets, seq: Int) {
    m.stopSong()
    val state = sim.medicsInit(seq)
    m.keyboard.flush()
    while (!state.done) {
        m.timer.mark0()
        val snap = sim.stepMedicsFrame(state)
        RaceRenderer.drawMedicsFrame(m.gfx, assets, snap)
        val cut = m.keyboard.read() == ESC
        if (cut && snap.phase != 3) break
        waitFrame(m)
        RaceRenderer.presentView(m.gfx)
        if (cut) break
    }
    sim.medicsEnd()
    m.keyboard.flush()
}

/** `ov4:D12B`, `D87C`, `D929`, `D9D4`. */
private suspend fun GameScheduler.waitFrame(m: GameMachine) {
    while (m.timer.elapsed0() < FRAME_TICKS) nextTick()
}
