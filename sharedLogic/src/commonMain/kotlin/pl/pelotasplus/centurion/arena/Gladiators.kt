package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MENU_ESC
import pl.pelotasplus.centurion.strategic.MapEvent
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.drawMenu
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.runMenu
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.strategic.unlightItem
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.strategic.waitRelease
import pl.pelotasplus.centurion.timing.GameScheduler

private const val CARDS = 6
private const val CATS = 3
private const val TRAINING_LEVELS = 4
private const val TWO_MEN_COST = 20
private const val CHEAPEST_MAN = 10

/** [MAN_STATUS]. */
private const val FREE = 0
private const val TAKEN = 1
private const val OFFERED = 3

/** The roster indices on the six cards: the stack array at `ov3:B38B`'s `[bp-0Eh]`. */
class Offers(private val ds: DsImage, private val rng: Rng) {
    val men = IntArray(CARDS)

    /**
     * `ov3:B3B4..B3F2`: a free man for [slot], the first from a random one on. With no free man left DOS leaves the
     * slot unwritten; the port keeps the man whose card is drawn (Q-ARENA-05).
     */
    fun roll(slot: Int): Int {
        val drawn = rng.next(MEN)
        val free = (0 until MEN).map { (drawn + it) % MEN }.firstOrNull { ds.manStatus(it) == FREE }
        if (free != null) ds.setManStatus(free, OFFERED)
        men[slot] = free ?: drawn
        return men[slot]
    }

    /** `ov3:B56B..B58A`: takes the man in [slot] and puts a cat there. */
    fun take(slot: Int): Int {
        val man = men[slot]
        ds.setManStatus(man, TAKEN)
        men[slot] = MEN + rng.next(CATS)
        return man
    }

    /** `ov3:B4A3`: whoever is still only offered is free again. */
    fun reset() {
        for (man in men) if (ds.manStatus(man) == OFFERED) ds.setManStatus(man, FREE)
    }
}

/**
 * `ov3:B38B`: the player buys his man, then the opponent; roster indices to [ARENA_P_INDEX] and [ARENA_O_INDEX].
 * False when no bout follows. The first man is refunded only when the money does not reach for a second; after an
 * Escape the man just picked stays taken (Q-ARENA-01).
 *
 * The caller has hidden the pointer and set the text colour; the refund leaves the pointer shown, as DOS does.
 */
suspend fun GameScheduler.buyGladiators(m: GameMachine, a: ShowAssets): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    val treasury = s.treasury
    if (treasury < TWO_MEN_COST) {
        messageBox(m, ds.cstr(TWO_TOO_DEAR_TEXT))
        return false
    }
    val offers = Offers(ds, m.rng)
    ArenaRenderer.drawBackground(m.gfx, a)
    for (slot in 0 until CARDS) ArenaRenderer.drawCard(m.gfx, a, mine = true, offers.roll(slot), slot)
    messageBox(m, ds.cstr(PICK_PLAYER_TEXT))
    val player = pickAndTrain(m, offers)
    ds.w8(ARENA_P_INDEX, player)
    if (player == NONE) {
        offers.reset()
        m.cursor.hide()
        return false
    }
    m.cursor.hide()

    ArenaRenderer.drawBackground(m.gfx, a)
    offers.men.forEachIndexed { slot, man -> ArenaRenderer.drawCard(m.gfx, a, mine = false, man, slot) }
    m.cursor.show()
    if (s.treasury < CHEAPEST_MAN) {
        messageBox(m, ds.cstr(REFUND_TEXT))
        s.treasury = treasury
        ds.setManStatus(player, FREE)
        offers.reset()
        return false
    }
    messageBox(m, ds.cstr(PICK_OPPONENT_TEXT))
    val opponent = pickAndTrain(m, offers)
    ds.w8(ARENA_O_INDEX, opponent)
    if (opponent == NONE) {
        m.cursor.hide()
        ds.setManStatus(player, FREE)
        offers.reset()
        return false
    }
    offers.reset()
    m.cursor.hide()
    return true
}

/** `ov3:B4DA`: the man, or [NONE] after an Escape in the training menu. */
private suspend fun GameScheduler.pickAndTrain(m: GameMachine, offers: Offers): Int {
    m.cursor.show()
    val man = offers.take(pickCard(m))
    waitRelease(m)
    m.cursor.hide()
    return if (train(m, man)) man else NONE
}

/**
 * `ov3:B4F3..B594`: the slot clicked, with either button; keys, Escape too, do nothing (Q-ARENA-09). After a miss the
 * point where the button is let go counts as well; then DOS hangs, and the port waits for the next click (Q-ARENA-03).
 */
private suspend fun GameScheduler.pickCard(m: GameMachine): Int {
    while (true) {
        if (waitInput(m) == MapEvent.Key) {
            nextTick()
            continue
        }
        cardAtPointer(m.ds)?.let { return it }
        waitRelease(m) // a button is down, so this takes at least a tick
        cardAtPointer(m.ds)?.let { return it }
    }
}

/** `ov3:B51C..B566`. */
private fun cardAtPointer(ds: DsImage): Int? {
    val x = ds.s16(MouseDriver.POS_X)
    val y = ds.s16(MouseDriver.POS_Y)
    return (0 until CARDS).firstOrNull { slot ->
        val left = 106 * (slot % 3) + 7
        val top = 100 * (slot / 3) + 2
        x in left..left + 0x5B && y in top..top + 0x5B
    }
}

/** `ov3:B5A2..B66F`: "How Much Training?", 10 to 40 talents; false after an Escape. */
private suspend fun GameScheduler.train(m: GameMachine, man: Int): Boolean {
    val ds = m.ds
    val s = GameState(ds)
    writeTrainingLabels(ds, man)
    val menu = MenuDesc(ds, TRAINING_MENU)
    m.gfx.drawMenu(menu, 1, m.assets)
    m.cursor.show()
    var level = 0
    while (true) {
        level = runMenu(m, menu, level)
        if (level == MENU_ESC) return false
        val cost = (level + 1) * 10
        if (cost <= s.treasury) {
            ds.setManLevel(man, level)
            s.treasury -= cost
            return true
        }
        m.gfx.unlightItem(menu, level)
        messageBox(m, ds.cstr(TRAINING_TOO_DEAR_TEXT))
    }
}

/** `ov3:B5A2..B5FF`: "Trainee (10 Talents)" and so on; a cat is hungrier, not better trained. */
private fun writeTrainingLabels(ds: DsImage, man: Int) {
    val names = if (ds.manPersonality(man) == CAT) CAT_LEVEL_NAMES else MAN_LEVEL_NAMES
    val price = ds.u16(PRICE_TEXT)
    for (level in 0 until TRAINING_LEVELS) {
        val label = TRAINING_LABELS + TRAINING_LABEL_SIZE * level
        ds.w8(price + 2, '1'.code + level)
        ds.strcpy(label, ds.cstr(ds.u16(names + 2 * level)) + ds.cstr(price))
        ds.w16(TRAINING_ITEMS + 12 * level, label)
    }
}
