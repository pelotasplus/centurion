package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.at
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.SHOW_DEMAND
import pl.pelotasplus.centurion.strategic.SHOW_ODDS
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.inRect
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.pollAndMove
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.text.FontLoader
import pl.pelotasplus.centurion.timing.GameScheduler

// CN4A..D; the crowd picks from them too (ARENA_SONGS).
private const val SONG_WAIT = 4
private const val SONG_FIGHT = 5
private const val SONG_BUYING = 7
private val SONGS = SONG_WAIT..SONG_BUYING

private const val TITLE_TICKS = 0x1B0
private const val PASS_TICKS = 4
private const val MAX_ODDS = 10

private const val VOTE_UP = 8
private const val VOTE_DOWN = 4

/**
 * `ov3:B0E0..B38A`, the gladiator show from its title to the last box. The caller (`017f:3457`) has checked the turn and
 * the amphitheatre, and hidden the pointer.
 *
 * The context goes back whichever way it ends; the song, target, font and pointer stack only when it is cancelled or
 * fails, as the original's own way out takes care of them otherwise. The men's statuses stay as they are.
 */
suspend fun GameScheduler.gladiatorShow(m: GameMachine) {
    val prevContext = m.context
    val entryCursorDepth = m.ds.u8(SoftwareCursor.DEPTH)
    var finished = false
    m.context = InputContext.Arena
    try {
        play(m)
        finished = true
    } finally { // no waits here
        m.live = false
        m.context = prevContext
        if (!finished) {
            if (m.ds.u8(GameMachine.CURRENT_SONG_DS) in SONGS) m.stopSong()
            m.gfx.targetScreen()
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            // Popping redraws the pointer, so after the target is back.
            while (m.ds.u8(SoftwareCursor.DEPTH) > entryCursorDepth) m.cursor.pop()
        }
    }
}

private suspend fun GameScheduler.play(m: GameMachine) {
    val ds = m.ds
    val assets = loadShow(m)
    ArenaRenderer.drawTitle(m.gfx, assets)
    m.cursor.push(false)
    ds.w16(TEXT_COLOUR, 0x0F)
    m.playSong(SONG_WAIT)
    waitTitle(m)

    m.playSong(SONG_BUYING)
    if (!buyGladiators(m, assets)) {
        m.cursor.pop() // the refund has left the pointer shown (B1FC)
        m.stopSong()
        return
    }

    m.playSong(SONG_FIGHT)
    ArenaRenderer.drawVersus(m.gfx, assets)
    val fighters = loadFighters(m)
    m.playSong(SONG_WAIT)
    messageBox(m, ds.cstr(VERSUS_BOX_TEXT))

    ArenaRenderer.drawArena(m.gfx, assets)
    setUpFighters(ds)
    ArenaRenderer.drawFighters(m.gfx, assets, fighters)
    m.playSong(SONG_FIGHT)
    ds.w16(GAMES_HELD, ds.u16(GAMES_HELD) + 1)
    if (ds.s8(SHOW_ODDS) > MAX_ODDS) ds.w8(SHOW_ODDS, MAX_ODDS)
    ds.w16(SHOW_DEMAND, 0)

    val sim = ArenaSim(ds, m.rng, m.timer, m::playSong)
    fight(m, sim, assets, fighters)
    val end = ShowEnd(sim)
    if (end.settle()) judge(m, end, assets, fighters)
    end.bury()
    m.stopSong() // B327: the vote may have started one
    messageBox(m, ds.cstr(END_BOX_TEXT))
    end.release()
    m.cursor.pop()
}

/** `ov3:B1A9..B1C0`. The port polls the mouse, after the click of the menu has been let go (Q-ARENA-04). */
private suspend fun GameScheduler.waitTitle(m: GameMachine) {
    m.mouse.poll() // Q-NAVAL-10
    waitRelease(m)
    m.timer.mark0()
    while (m.timer.elapsed0() < TITLE_TICKS) {
        if (m.keyboard.read() != 0) return
        m.mouse.poll()
        if (m.ds.u16(MouseDriver.BUTTONS) != 0) return
        nextTick()
    }
}

/** `ov3:B7FE..BB38`. */
private suspend fun GameScheduler.fight(m: GameMachine, sim: ArenaSim, assets: ShowAssets, fighters: FighterSprites) {
    val gfx = m.gfx
    sim.start()
    drawHpBars(m)
    ArenaRenderer.drawCrowdBox(gfx)
    ArenaRenderer.drawCrowd(gfx)
    val taps = OrderTaps(m.ds.u8(HELD))
    m.live = true
    do {
        m.keyboard.flush() // B8B9: no key ends the bout
        if (!sim.beginPass(taps::read)) break
        ArenaRenderer.drawFighters(gfx, assets, fighters)
        sim.endPass()
        drawHpBars(m)
        ArenaRenderer.drawCrowd(gfx)
        m.at(DebugPoint.Bout) { waitPass(m) { taps.tick(m.ds.u8(HELD)) } }
        val goesOn = sim.cool()
        ArenaRenderer.drawCrowd(gfx)
    } while (goesOn)
    m.live = false
    m.keyboard.flush()
    m.stopSong()
}

private fun drawHpBars(m: GameMachine) {
    ArenaRenderer.drawHp(m.gfx, player = true)
    ArenaRenderer.drawHp(m.gfx, player = false)
}

/** `ov3:BAD3`, `BF91`: 4 ticks from the pass's mark. */
private suspend inline fun GameScheduler.waitPass(m: GameMachine, eachTick: () -> Unit = {}) {
    while (m.timer.elapsed0() < PASS_TICKS) {
        nextTick()
        eachTick()
    }
}

/** `ov3:BF17..C0D0`: the winner walks past the loser, the player votes, the crowd answers. */
private suspend fun GameScheduler.judge(m: GameMachine, end: ShowEnd, assets: ShowAssets, fighters: FighterSprites) {
    do {
        end.walkBegin()
        ArenaRenderer.drawFighters(m.gfx, assets, fighters)
        waitPass(m)
    } while (!end.walkEnd())
    ArenaRenderer.drawThumbs(m.gfx, assets)
    ArenaRenderer.drawCrowd(m.gfx)
    val down = askThumbs(m)
    end.vote(down)
    // Only now is the loser back in a state that has a picture.
    if (down) ArenaRenderer.drawFighters(m.gfx, assets, fighters)
    end.reward()
    ArenaRenderer.drawCrowd(m.gfx)
}

/** `ov3:BFF1..C073`: true for thumbs down. Nothing held when the box closes counts (Q-ARENA-06). */
private suspend fun GameScheduler.askThumbs(m: GameMachine): Boolean {
    val ds = m.ds
    if (ds.u16(MouseDriver.PRESENT) != 0) m.cursor.show()
    messageBox(m, ds.cstr(THUMBS_TEXT))
    m.endHolds()
    m.live = true
    // The host's releases come from the next tick on.
    var stale = ds.u8(HELD)
    var before = stale
    var up = false
    var down = false
    while (true) {
        if (ds.u16(MouseDriver.PRESENT) != 0) {
            pollAndMove(m)
            if (ds.u16(MouseDriver.BUTTONS) != 0) {
                val x = ds.s16(MouseDriver.POS_X)
                val y = ds.s16(MouseDriver.POS_Y)
                up = inRect(ds, THUMB_UP_RECT, x, y)
                down = inRect(ds, THUMB_DOWN_RECT, x, y)
            }
        }
        val held = ds.u8(HELD)
        // Let go is clear for two ticks: a release that shares bits with a held key clears them for one.
        stale = stale and (held or before)
        before = held
        if (stale == 0) {
            if (held == VOTE_UP) up = true
            if (held == VOTE_DOWN) down = true
        }
        if (up || down) break
        nextTick()
    }
    m.live = false
    m.keyboard.flush()
    return down
}

/**
 * The player's orders with short presses kept (Q-ARENA-07): the last press since the previous order counts once if it has
 * been let go by then, else what is held. [tick] sees `DS:00A2` after every tick; [held] is its value at the start.
 */
internal class OrderTaps(held: Int) {
    private var last = held
    private var before = held

    /** `DS:00A2` at the last press, the bits it added, and whether one of them has been let go since. */
    private var press = 0
    private var added = 0
    private var letGo = false

    fun tick(held: Int) {
        // A release that shares bits with a held key clears them for one tick; their coming back is no press.
        val new = held and (last or before).inv()
        if (new != 0) {
            press = held
            added = new
            letGo = false
        } else if (added and held.inv() != 0) {
            letGo = true
        }
        before = last
        last = held
    }

    /** An order is due (`ov3:B909`). */
    fun read(): Int {
        val order = if (letGo) press else last
        added = 0
        letGo = false
        return order
    }
}
