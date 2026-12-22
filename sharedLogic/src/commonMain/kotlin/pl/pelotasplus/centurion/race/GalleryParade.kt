package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.timing.GameScheduler

private const val SONG_VICTORY = 0
private const val SONG_GALLERY = 2 // CN3A

private const val FRAME_TICKS = 7
private const val START_X = 0x14B
private const val STOP_X = 0x38
private const val PAW_X = 0x3E
private const val STEP = 6

/** Distance between two parading chariots, and the x (negated) at which one has left the screen. */
private const val SPACING = 0x5A
private const val PHASE2_LAST_FRAME = 0x4B

/** `RACE2`: 16..19 are the waving driver ("bodies" 0Bh..0Eh); 20 goes over the victor, 21..24 over the waving one. */
private const val SPR_BODY = 5
private const val SPR_LEGS = 8
private const val SPR_WHEEL = 14
private const val SPR_VICTOR = 20
private const val POSE_BODY = 0x0B
private const val POSES = 4

// Drawing: reads only.

/** `ov4:C23D`: chariot [body], horses [legs] (0..3 galloping, 4..5 standing) and wheel. */
fun drawTeam(gfx: Gfx, race2: List<Picture>, body: Int, x: Int, legs: Int) {
    gfx.sprite(race2[SPR_BODY + body], x + 0x32, 0x8E)
    gfx.sprite(race2[SPR_LEGS + legs], x, 0x82)
    gfx.sprite(race2[SPR_WHEEL + (legs and 1)], x + 0x43, 0x9E)
}

/** `ov4:C299..C2AD`, without its step of `DS:8418`. */
fun drawBrazier(gfx: Gfx, race2: List<Picture>, frame: Int) = gfx.sprite(race2[frame], 0x124, 0x23)

/** `ov4:BE7D..BE9B` (gallop) and `BEE3..BF03` ([pawing]). */
fun drawGalleryFrame(gfx: Gfx, assets: GalleryAssets, brazierFrame: Int, x: Int, legs: Int, pawing: Boolean) {
    drawArena(gfx, assets, brazierFrame)
    if (pawing) drawTeam(gfx, assets.race2, 0, x - 8, legs + 4) else drawTeam(gfx, assets.race2, 0, x, legs)
}

/** `ov4:C065..C0BD`: [xs] after this frame's step, [legs] and [alive] before theirs. */
fun drawParadePhase1Frame(
    gfx: Gfx,
    assets: GalleryAssets,
    mode: Int,
    brazierFrame: Int,
    count: Int,
    playerIdx: Int,
    body: IntArray,
    xs: IntArray,
    legs: IntArray,
    alive: BooleanArray,
) {
    drawArena(gfx, assets, brazierFrame)
    for (i in 0 until count) {
        if (!alive[i]) continue
        drawTeam(gfx, assets.race2, body[i], xs[i], legs[i])
        if (mode == 1 && i == playerIdx) gfx.sprite(assets.race2[SPR_VICTOR], xs[i] + 0x32, 0x8E)
    }
}

/** `ov4:C12E..C1A0`: the player alone, in pose [k] while it is below 4. */
fun drawParadePhase2Frame(
    gfx: Gfx,
    assets: GalleryAssets,
    mode: Int,
    brazierFrame: Int,
    k: Int,
    playerX: Int,
    playerLegs: Int,
) {
    drawArena(gfx, assets, brazierFrame)
    val posing = k < POSES
    drawTeam(gfx, assets.race2, if (posing) POSE_BODY + k else 0, playerX, playerLegs + 4)
    if (mode == 1) gfx.sprite(assets.race2[if (posing) SPR_VICTOR + 1 + k else SPR_VICTOR], playerX + 0x32, 0x8E)
}

private fun drawArena(gfx: Gfx, assets: GalleryAssets, brazierFrame: Int) {
    drawFloor(gfx, assets)
    drawBrazier(gfx, assets.race2, brazierFrame)
}

/** `017f:8790` at `DS:840E` = (0, 130). */
private fun drawFloor(gfx: Gfx, assets: GalleryAssets) =
    gfx.sprite(assets.raceEst, gfx.ds.s16(RACE_EST_POS), gfx.ds.s16(RACE_EST_POS + 2))

// Live scenes. Callers have hidden the pointer.

/**
 * `ov4:BE10` (Q-GALLERY-01): the player's team gallops in, then paws the ground until a key or click; either also
 * ends the gallop, and then there is no pawing. Always stops the music.
 */
suspend fun GameScheduler.runGallery(m: GameMachine, assets: GalleryAssets) {
    var playing = false
    try {
        playing = true
        m.playSong(SONG_GALLERY)
        m.keyboard.flush()
        clearScreen(m)
        showGallery(m, assets)

        val taps = ShortTaps()
        var cut = false
        var x = START_X
        var legs = 0
        while (!cut) {
            val brazier = beginFrame(m)
            x -= STEP
            drawGalleryFrame(m.gfx, assets, brazier, x, legs, pawing = false)
            if (x <= STOP_X) break // BEA2: this frame is neither waited for nor shown
            legs = (legs + 1) % 4
            endFrame(m, taps)
            cut = m.keyOrButton(taps)
        }

        x = PAW_X
        legs = 0
        while (!cut) {
            val brazier = beginFrame(m)
            drawGalleryFrame(m.gfx, assets, brazier, x, legs, pawing = true)
            endFrame(m, taps)
            if (m.rng.next(25) == 0) { // BF14, before the input is read
                legs = legs xor 1
                if (x <= PAW_X) x++ else x--
            }
            cut = m.keyOrButton(taps)
        }

        m.gfx.finishBack()
        playing = false
        m.stopSong()
        m.keyboard.flush()
        waitRelease(m)
    } finally { // no waits here: the button may still be down when the scene is cancelled
        if (playing) m.stopSong()
        m.gfx.finishBack()
    }
}

/**
 * `ov4:BF6A` (Q-GALLERY-03): the chariots gallop past until the player's reaches the middle, then the player poses
 * for 76 frames; a key or click ends either part and the scene. [mode] 0 is a won race: the four racers, song 2,
 * stopped at the end. [mode] 1 is the victory: ten chariots, the victor in the last, song 0, which plays on into the
 * end credits (`C216`) and is stopped here only on cancellation.
 */
suspend fun GameScheduler.runParade(m: GameMachine, assets: GalleryAssets, mode: Int) {
    val ds = m.ds
    var playing = false
    try {
        clearScreen(m)
        val count = if (mode == 1) 10 else 4
        val p = count - 1
        playing = true
        m.playSong(if (mode == 1) SONG_VICTORY else SONG_GALLERY)
        val body = IntArray(count) { if (mode == 1) m.rng.next(3) else ds.raceType(it) }
        body[p] = 0 // C01C, after the tenth roll (Q-RACE-04)
        val xs = IntArray(count) { START_X + SPACING * it }
        xs[p] += SPACING / 2
        val legs = IntArray(count)
        val alive = BooleanArray(count) { true }
        m.keyboard.flush()
        showGallery(m, assets)

        val taps = ShortTaps()
        var cut = false
        while (!cut) {
            val brazier = beginFrame(m)
            for (i in 0 until count) if (alive[i]) xs[i] -= STEP
            drawParadePhase1Frame(m.gfx, assets, mode, brazier, count, p, body, xs, legs, alive)
            for (i in 0 until count) {
                if (!alive[i]) continue
                if (xs[i] <= -SPACING) alive[i] = false
                legs[i] = (legs[i] + 1) % 4
            }
            endFrame(m, taps)
            cut = m.keyOrButton(taps)
            if (xs[p] <= STOP_X) break
        }

        legs[p] = 0
        var n = 0
        var k = 0
        while (!cut) {
            val brazier = beginFrame(m)
            drawParadePhase2Frame(m.gfx, assets, mode, brazier, k, xs[p], legs[p])
            endFrame(m, taps)
            n++
            // k runs to 8, past the table's 5 entries: over DS:8418 and the text after it.
            if (ds.s8(PARADE_THRESH + k) < n) k++
            if (k <= POSES && m.rng.next(15) == 0) {
                legs[p] = legs[p] xor 1
                if (xs[p] <= STOP_X) xs[p]++ else xs[p]--
            }
            cut = m.keyOrButton(taps) || n > PHASE2_LAST_FRAME
        }

        if (mode != 1) {
            playing = false
            m.stopSong()
        }
        m.keyboard.flush()
        waitRelease(m)
        playing = false
    } finally { // no waits here, as in runGallery
        if (playing) m.stopSong()
        m.gfx.finishBack()
    }
}

/** `ov4:DF64..DF6D`: the parade before the end credits. The preload `5D73(0)` has no counterpart in the port. */
suspend fun GameScheduler.victoryParade(m: GameMachine) {
    try {
        runParade(m, loadGallery(m), mode = 1)
    } finally {
        freeGallery(m.ds)
    }
}

private fun clearScreen(m: GameMachine) {
    m.ds.w16(FILL_COLOUR, 0)
    m.gfx.fill(0, 0, 0x13F, 0xC7)
}

/**
 * `ov4:BE46..BE72`, `C023..C04F`: the empty gallery on both buffers, then the release of the click that led here.
 * The poll is the port's (Q-NAVAL-10): loading takes no time, so `DS:00B2` can still be 0 under a held button.
 */
private suspend fun GameScheduler.showGallery(m: GameMachine, assets: GalleryAssets) {
    m.gfx.sprite(assets.gallery1, 0, 0)
    drawFloor(m.gfx, assets)
    m.gfx.saveToBack(0, 0, 0x13F, 0xC7)
    m.gfx.presentBack()
    m.mouse.poll()
    waitRelease(m)
}

/** Marks the frame's start, polls the mouse and steps `DS:8418` (`ov4:C2B0`); returns the brazier frame to draw. */
private fun beginFrame(m: GameMachine): Int {
    m.timer.mark0()
    m.mouse.poll()
    return stepBrazier(m.ds)
}

private fun stepBrazier(ds: DsImage): Int {
    val frame = ds.u16(RACE_BRAZIER)
    ds.w16(RACE_BRAZIER, (frame + 1) % 5)
    return frame
}

/**
 * Buttons seen down during a frame's wait, for the check of the next frame that has one (Q-INPUT-04): that is the frame
 * whose poll sees a button still held. DOS misses a press that ends before that poll.
 */
private class ShortTaps {
    private var earlier = false
    private var now = false

    fun look(m: GameMachine) {
        // As 0644: no buttons without a driver.
        if (m.ds.u16(MouseDriver.PRESENT) != 0 && m.mouse.buttons != 0) now = true
    }

    /** Whether there was one before this frame's wait; what this wait saw is kept for the next check. */
    fun take(): Boolean = earlier.also { earlier = now; now = false }
}

/** Waits out the frame's 7 ticks, noting [taps], then presents it. */
private suspend fun GameScheduler.endFrame(m: GameMachine, taps: ShortTaps) {
    while (m.timer.elapsed0() < FRAME_TICKS) {
        nextTick()
        taps.look(m)
    }
    m.gfx.presentBack()
}

/** A key (`03AA`, consumed), else the buttons as [beginFrame] polled them, else a short tap in the frame before. */
private fun GameMachine.keyOrButton(taps: ShortTaps): Boolean {
    val tapped = taps.take()
    return keyboard.read() != 0 || ds.u16(MouseDriver.BUTTONS) != 0 || tapped
}
