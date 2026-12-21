package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

private const val LEGEND = 0x6A5C
private const val BOX = 0x6A6C
/** Credits pages: (title, names) pointer pairs, 11 in the attract, 18 + the ides page (`6AB6`) at the victory. */
internal const val CREDITS = 0x6A6E
private const val PAGES = 11

/**
 * `ov1:B694` (OVL0 file 0x5B4..0x7D6), VGA path: ROMULUS, legend, TITLE, credits, "400 years" box.
 * Each wait checks its threshold, then input, then waits a tick; drawing costs 0 ticks (Q-BOOT-08).
 */
suspend fun GameScheduler.attract(m: GameMachine) {
    m.context = InputContext.Attract
    val ds = m.ds
    val g = m.gfx
    val t = m.timer
    m.display.target = m.display.screen
    m.assets.world.pixels.copyInto(m.display.back.pixels) // VGA: WORLD.LZW into the back buffer
    m.music.stop()
    ds.w16(0x9AFA, 0)
    g.fill(0, 0, 319, 199)
    g.sprite(m.assets.romulus, 0, 0)
    t.mark0()
    m.music.play(0)

    fun read() = m.keyboard.read() != 0
    fun poll() = creditsPoll(m)

    var k = wait({ t.elapsed0() >= 0x1F8 }, ::read)
    if (!k) {
        ds.w16(0x9B69, 6)
        var y = 5
        for (i in 0 until 8) {
            t.mark(1)
            g.text(ds.ptrStr(LEGEND, i), 5, y)
            y += ds.u8(0x9B5C) + ds.u8(0x9B5D)
            if (!k) k = wait({ t.elapsed(1) >= 0x90 }, ::read)
        }
        if (!k) k = wait({ t.elapsed0() >= 0xA68 }, ::read)
    }
    if (!k) {
        g.copyBack(0, 0, 319, 199)
        g.sprite(m.assets.title, 0, 0x40)
        k = wait({ t.elapsed0() >= 0xBD0 }, ::poll)
    }
    if (!k) {
        g.copyBack(0, 0, 319, 199)
        credits(m, ::poll)
    }
    g.carvedFrame(0x54, 0x28, m.assets.mmenu)
    val text = ds.ptrStr(BOX, 0)
    val r = TextLayout.rect(g.font(), text, 0x9F, 0x63, 0, 0)
    ds.w16(0x9B69, 0x0F)
    g.textCentred(text, 0x9F, r[1])
    t.mark0()
    wait({ t.elapsed0() >= 0x2D0 }, ::poll)
    PaletteCycle.restore(ds, m.display.dac)
    m.music.stop()
}

/** `ov1:B970`: pages `ov1:B9D3(page, 0x120)`; a key ends the pages. */
private suspend fun GameScheduler.credits(m: GameMachine, poll: () -> Boolean) {
    m.gfx.carvedFrame(0x54, 0x28, m.assets.mmenu)
    for (n in 0 until PAGES) if (creditsPage(m, CREDITS + 4 * n, 0x120, poll)) return
}

/** `ov1:B8B7`: the VGA palette cycle (`DS:9B26 == 2`), then the key read (chani L4246–4247); true on a key. */
internal fun creditsPoll(m: GameMachine): Boolean {
    if (m.ds.u16(0x9B26) == 2) PaletteCycle.step(m.ds, m.timer, m.display.dac)
    return m.keyboard.read() != 0
}

/**
 * `ov1:B9D3(page, ticks)`: the (title, names) pair at [at], title in colour 1 at y 47, names in colour 0 centred on
 * (159, 99); [ticks] on slot 1 or [poll]; then the text area from y 47 down cleared. True on a key.
 */
internal suspend fun GameScheduler.creditsPage(m: GameMachine, at: Int, ticks: Int, poll: () -> Boolean): Boolean {
    val ds = m.ds
    val g = m.gfx
    val title = ds.ptrStr(at, 0)
    val names = ds.ptrStr(at, 1)
    val font = g.font()
    val r = TextLayout.rect(font, names, 0x9F, 0x63, 0, TextLayout.measure(font, title))
    ds.w16(0x9B69, 1)
    g.textCentred(title, 0x9F, 0x2F)
    ds.w16(0x9B69, 0)
    g.textCentred(names, 0x9F, r[1])
    ds.w16(0x9AFA, ds.u16(0x6346))
    m.timer.mark(1)
    val key = wait({ m.timer.elapsed(1) >= ticks }, poll)
    g.fill(r[0], 0x2F, r[2], r[3])
    return key
}

/** Busy wait: threshold first, then input, then one tick; true when [key] fired. */
private suspend fun GameScheduler.wait(done: () -> Boolean, key: () -> Boolean): Boolean {
    while (!done()) {
        if (key()) return true
        nextTick()
    }
    return false
}
