package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.Offers
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.strategic

/** Shared by the arena tests: the recorded shows and the input that buys two gladiators. */

/**
 * A recorded show, `captures/[dir]`: (card slot 0..5, level 0..3) of the [player]'s man and of the [opponent]; level
 * null = Escape in the training menu, [opponent] null = the buying ends before him. [end] is the DS dump after the
 * buying: `setup.bin`, taken at `ov3:B30D`, or one from the map when no bout follows.
 */
internal class ShowSpec(
    val dir: String, val player: Pair<Int, Int?>, val opponent: Pair<Int, Int?>?, val end: String = "setup.bin",
) {
    val hasBout get() = end == "setup.bin"
}

/** Appendix A of plan 4d: 17 shows, then 4 that end in the buying. */
internal val SHOWS = listOf(
    ShowSpec("slice8/show1", 0 to 1, 1 to 2),
    ShowSpec("slice8/show2", 0 to 0, 0 to 3),
    ShowSpec("slice14/show4", 0 to 2, 2 to 0),
    ShowSpec("slice19/show5", 2 to 3, 0 to 0),
    ShowSpec("slice50/show", 0 to 1, 4 to 0),
    ShowSpec("slice51/up", 0 to 1, 4 to 0),
    ShowSpec("slice51/cat", 0 to 3, 0 to 0),
    ShowSpec("slice52/wall", 0 to 3, 0 to 0),
    ShowSpec("slice53/close", 0 to 3, 0 to 0),
    ShowSpec("slice53/crowd", 0 to 3, 0 to 0),
    ShowSpec("slice54/lost", 0 to 1, 4 to 0),
    ShowSpec("slice63/up", 0 to 1, 4 to 0),
    ShowSpec("slice63/gap", 0 to 2, 4 to 1),
    ShowSpec("slice64/upset", 0 to 1, 4 to 2),
    ShowSpec("slice65/nowin", 0 to 3, 4 to 3),
    ShowSpec("slice65/move", 0 to 3, 4 to 3),
    ShowSpec("slice72/clamp", 2 to 3, 0 to 3),
    ShowSpec("slice14/refund", 0 to 3, null, "after-refund.bin"),
    // Too poor for two: no card is ever shown, so [player] is not used.
    ShowSpec("slice19/amph", 0 to null, null, "after-poor-buy.bin"),
    ShowSpec("slice19/esc-cards", 0 to null, null, "after-esc.bin"),
    ShowSpec("slice19/esc-opp", 0 to 0, 1 to null, "after-esc.bin"),
)

/** A scene on a captured [ds], with its mouse. */
internal fun arenaScene(ready: LoadResult.Ready, ds: DsImage): LiveScene {
    val music = SceneMusic()
    val m = GameMachine(ds, GameAssets.boot(ready), music, GameAssets.strategic(ready))
    m.context = InputContext.StrategicMap
    m.mouse.hostMove(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
    return LiveScene(m, music)
}

/** The six men that the cards of a show on [ds] will hold; [ds] is not changed. */
internal fun dealtMen(ds: DsImage): List<Int> {
    val copy = DsImage(ds.bytes.copyOf())
    return Offers(copy, Rng(copy)).apply { repeat(6) { roll(it) } }.men.toList()
}

/** One action a tick, then 3 ticks. */
internal fun LiveScene.act(vararg actions: GameAction) {
    for (a in actions) postAt(ticks + 1, a)
    tickTo(ticks + 3)
}

/** Closes a box with a key. */
internal fun LiveScene.closeBox() = act(GameAction.Char('x'.code))

/** Presses and lets go at (x, y), on consecutive ticks. */
internal fun LiveScene.clickAt(x: Int, y: Int, button: Int = 1) {
    m.post(GameAction.PointerMove(x, y))
    act(GameAction.PointerButton(button, true), GameAction.PointerButton(button, false))
}

/** The middle of the card in [slot]. */
internal fun cardCentre(slot: Int): Pair<Int, Int> = 106 * (slot % 3) + 7 + 45 to 100 * (slot / 3) + 2 + 45

/** Clicks the card in [slot]; no box may be open. */
internal fun LiveScene.pickCard(slot: Int) = cardCentre(slot).let { (x, y) -> clickAt(x, y) }

/** Answers "How Much Training?" with the key of [level] 0..3; null = Escape. */
internal fun LiveScene.train(level: Int?) = act(if (level == null) GameAction.Cancel else GameAction.Char('1'.code + level))

/** The recorded choices of [show], from its first box to the end of the buying. */
internal fun LiveScene.buy(show: ShowSpec) {
    tickTo(ticks + 1)
    for ((slot, level) in listOfNotNull(show.player, show.opponent)) {
        closeBox()
        if (done) return // too poor for two
        pickCard(slot)
        train(level)
    }
    if (show.opponent == null && !done) closeBox() // the refund
}
