package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_O_INDEX
import pl.pelotasplus.centurion.arena.ARENA_P_INDEX
import pl.pelotasplus.centurion.arena.ArenaRenderer
import pl.pelotasplus.centurion.arena.MEN
import pl.pelotasplus.centurion.arena.Offers
import pl.pelotasplus.centurion.arena.PICK_OPPONENT_TEXT
import pl.pelotasplus.centurion.arena.PICK_PLAYER_TEXT
import pl.pelotasplus.centurion.arena.REFUND_TEXT
import pl.pelotasplus.centurion.arena.ShowAssets
import pl.pelotasplus.centurion.arena.TRAINING_LABELS
import pl.pelotasplus.centurion.arena.TRAINING_LABEL_SIZE
import pl.pelotasplus.centurion.arena.TRAINING_MENU
import pl.pelotasplus.centurion.arena.TRAINING_TOO_DEAR_TEXT
import pl.pelotasplus.centurion.arena.TWO_TOO_DEAR_TEXT
import pl.pelotasplus.centurion.arena.buyGladiators
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.manLevel
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.setManStatus
import pl.pelotasplus.centurion.arena.setUpFighters
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GAMES_HELD
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.SHOW_DEMAND
import pl.pelotasplus.centurion.strategic.SHOW_ODDS
import org.junit.Rule
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `ov3:B38B..B679`: the live [buyGladiators], driven by input only, against the recordings and the listing. */
class ArenaBuyTest {
    @get:Rule
    val limit = HangLimit()

    /** The buying on one DS dump, up to its first box. */
    private class Buying(val scene: LiveScene, val a: ShowAssets) {
        val m: GameMachine = scene.m
        val ds: DsImage = m.ds
        val men = dealtMen(ds)

        /** The statuses before the cards are dealt. */
        val before = statuses()
        var bought: Boolean? = null
        val treasury get() = GameState(ds).treasury
        fun statuses() = List(MEN + 3) { ds.manStatus(it) }
        fun assertBox(text: Int) = m.assertBox(ds.cstr(text))

        fun start() = apply {
            scene.start { bought = buyGladiators(m, a) }
            scene.tickTo(1)
        }

        /** The man of [slot] is taken, and "How Much Training?" waits. */
        fun assertTaken(slot: Int, text: String = "") {
            assertEquals(1, ds.manStatus(men[slot]), "slot $slot taken $text")
            assertEquals(1, statuses().count { it == 1 }, "one man taken $text")
            assertFalse(scene.done)
        }

        fun assertNoneTaken() = assertEquals(0, statuses().count { it == 1 }, "none taken")
    }

    /** `captures/[dir]/entry.bin` after [poke]; null (SKIPPED) without the data or the RE repo. */
    private fun buying(dir: String = "slice63/up", poke: DsImage.() -> Unit = {}): Buying? {
        val ready = readyOrSkip() ?: return null
        val ds = (capture("$dir/entry.bin") ?: return null).apply(poke)
        val scene = arenaScene(ready, ds)
        return Buying(scene, loadShow(scene.m)).start()
    }

    /** RNG, games demand, treasury, roster, the two fighters and the games held. */
    private val compared = listOf(
        0xC8..0xCB, 0x0ED4..0x0ED4, 0x0ED8..0x0ED9, 0x634A..0x634B, 0x7E3E..0x7EBF, 0xAA50..0xAA77, 0xC100..0xC101,
    ).flatten()

    @Test
    fun all21BuysMatchTheRecordings() {
        TestData.reDirOrSkip() ?: return
        TestData.dataDirOrSkip() ?: return
        var shows = 0
        for (show in SHOWS) {
            val b = buying(show.dir)!!
            b.scene.buy(show)
            assertTrue(b.scene.done, "${show.dir} has ended")
            assertEquals(show.hasBout, b.bought, show.dir)
            if (show.hasBout) {
                setUpFighters(b.ds)
                // ov3:B2F3..B303
                b.ds.w16(GAMES_HELD, b.ds.u16(GAMES_HELD) + 1)
                if (b.ds.s8(SHOW_ODDS) > 10) b.ds.w8(SHOW_ODDS, 10)
                b.ds.w16(SHOW_DEMAND, 0)
            }
            assertEquals(emptyList(), b.ds.differences(capture("${show.dir}/${show.end}")!!, compared), show.dir)
            shows++
        }
        assertEquals(21, shows)
        println("$shows/21 buys, 0 differences in ${compared.size} bytes each")
    }

    @Test
    fun Q_ARENA_01_escapeLeavesTheManTaken() {
        val cards = buying("slice19/esc-cards") ?: return
        assertEquals(5, cards.men[0])
        cards.scene.closeBox()
        cards.scene.pickCard(0)
        cards.scene.train(null)
        assertEquals(false, cards.bought)
        assertEquals(1, cards.ds.u8(0x7E75))
        assertEquals(listOf(909, 0xFF), listOf(cards.treasury, cards.ds.u8(ARENA_P_INDEX)))
        assertEquals(0, cards.statuses().count { it == 3 })

        val opp = buying("slice19/esc-opp") ?: return
        assertEquals(listOf(4, 9), opp.men.take(2))
        opp.scene.closeBox()
        opp.scene.pickCard(0)
        opp.scene.train(0)
        opp.scene.closeBox()
        opp.scene.pickCard(1)
        opp.scene.train(null)
        assertEquals(false, opp.bought)
        assertEquals(opp.before.mapIndexed { i, s -> if (i == 9) 1 else s }, opp.statuses())
        assertEquals(listOf(899, 4, 0xFF), listOf(opp.treasury, opp.ds.u8(ARENA_P_INDEX), opp.ds.u8(ARENA_O_INDEX)))
    }

    @Test
    fun Q_ARENA_05_fewerThanSixFreeMen() {
        for ((taken, men) in listOf(5 to listOf(5, 6, 7, 8, 9, 0), 6 to listOf(6, 7, 8, 9, 9, 0), 10 to listOf(4, 5, 1, 2, 9, 0))) {
            val ds = capture("slice63/up/entry.bin") ?: return
            repeat(taken) { ds.setManStatus(it, 1) }
            val offers = Offers(ds, Rng(ds))
            assertEquals(men, List(6) { offers.roll(it) }, "$taken taken: cards drawn")
            assertEquals(men, offers.men.toList(), "$taken taken")
            assertEquals(List(MEN) { if (it < taken) 1 else 3 }, List(MEN) { ds.manStatus(it) }, "$taken taken")
            offers.reset()
            assertEquals(List(MEN) { if (it < taken) 1 else 0 }, List(MEN) { ds.manStatus(it) }, "$taken taken, reset")
        }
    }

    @Test
    fun Q_ARENA_05_aManMayFaceHimself() {
        val b = buying { repeat(6) { setManStatus(it, 1) } } ?: return
        assertEquals(listOf(9, 9), b.men.slice(3..4))
        val money = b.treasury
        b.scene.closeBox()
        b.scene.pickCard(3)
        b.scene.train(1)
        assertEquals(1, b.ds.manLevel(9))
        b.scene.closeBox()
        b.scene.pickCard(4)
        b.scene.train(2)
        assertEquals(true, b.bought)
        assertEquals(listOf(9, 9), listOf(b.ds.u8(ARENA_P_INDEX), b.ds.u8(ARENA_O_INDEX)))
        assertEquals(money - 20 - 30, b.treasury)
        setUpFighters(b.ds)
        assertEquals(listOf(2, 2), listOf(b.ds.u8(0xAA5A), b.ds.u8(0xAA72)), "both levels")
    }

    @Test
    fun Q_ARENA_03_aMissedClickIsIgnored() {
        val b = buying() ?: return
        b.scene.closeBox()
        b.scene.clickAt(0, 0)
        b.scene.tickTo(b.scene.ticks + 100)
        b.assertNoneTaken()
        b.scene.clickAt(30, 30)
        b.assertTaken(0)
    }

    @Test
    fun Q_ARENA_03_releaseOverACardTakesIt() {
        val b = buying() ?: return
        b.scene.closeBox()
        b.m.post(GameAction.PointerMove(0, 0))
        b.scene.act(GameAction.PointerButton(1, true))
        b.m.post(GameAction.PointerMove(30, 30))
        b.scene.tickTo(b.scene.ticks + 10)
        b.assertNoneTaken() // still held: only the release point counts
        b.scene.act(GameAction.PointerButton(1, false))
        b.assertTaken(0)
    }

    @Test
    fun Q_ARENA_09_escapeDoesNothingOnTheCards() {
        val b = buying() ?: return
        b.scene.closeBox()
        for (key in listOf(GameAction.Cancel, GameAction.Confirm, GameAction.Char('1'.code), GameAction.Char(' '.code))) {
            b.scene.act(key)
            b.scene.tickTo(b.scene.ticks + 20)
            b.assertNoneTaken()
            assertFalse(b.scene.done)
        }
        b.scene.pickCard(5)
        b.assertTaken(5)
    }

    @Test
    fun Q_ARENA_09_aRightClickTakesACard() {
        val b = buying() ?: return
        b.scene.closeBox()
        val (x, y) = cardCentre(4)
        b.scene.clickAt(x, y, button = 2)
        b.assertTaken(4)
    }

    /** `017f:359B` returns at once while a third button is down: only the yield of the card loop lets the tick end. */
    @Test
    fun aHeldMiddleButtonNeitherHangsNorTakesACard() {
        val b = buying() ?: return
        b.scene.closeBox()
        val (x, y) = cardCentre(3)
        b.m.post(GameAction.PointerMove(x, y))
        limit.stage = "the cards, middle button held"
        b.scene.act(GameAction.PointerButton(3, true))
        b.scene.tickTo(b.scene.ticks + 20)
        assertEquals(4, b.ds.u16(MouseDriver.BUTTONS))
        b.assertNoneTaken()
        b.scene.act(GameAction.PointerButton(3, false))
        b.assertNoneTaken()
        b.scene.pickCard(3)
        b.assertTaken(3)
    }

    /**
     * `ov3:B51C..B566`: six rects, both edges in; the gaps take nothing. The pointer stops at y 185 (`DS:00C2`), so the
     * lower edge of the bottom row is out of its reach.
     */
    @Test
    fun cardEdges() {
        for (slot in 0..5) {
            val x0 = 106 * (slot % 3) + 7
            val y0 = 100 * (slot / 3) + 2
            val x1 = x0 + 0x5B
            val y1 = y0 + 0x5B
            val reach = 185
            val corners = listOf(
                (x0 to y0) to listOf(x0 - 1 to y0, x0 to y0 - 1),
                (x1 to minOf(y1, reach)) to listOf(x1 + 1 to minOf(y1, reach), x1 to y1 + 1).filter { (_, y) -> y <= reach },
            )
            for ((corner, outside) in corners) {
                val b = buying() ?: return
                assertEquals(reach, b.ds.s16(MouseDriver.MAX_Y))
                b.scene.closeBox()
                for ((x, y) in outside) {
                    b.scene.clickAt(x, y)
                    b.assertNoneTaken()
                }
                b.scene.clickAt(corner.first, corner.second)
                b.assertTaken(slot, "at $corner")
            }
        }
    }

    @Test
    fun tooDearKeepsTheMenuOpen() {
        val b = buying { GameState(this).treasury = 20 } ?: return
        b.scene.closeBox()
        b.scene.pickCard(0)
        val menu = b.m.rect(0x5B, 0x4F, 0xF1, 0xC5)
        b.scene.train(3)
        b.assertBox(TRAINING_TOO_DEAR_TEXT)
        b.scene.closeBox()
        assertEquals(20, b.treasury)
        assertFalse(b.scene.done)
        assertEquals(menu, b.m.rect(0x5B, 0x4F, 0xF1, 0xC5), "nothing lit")
        b.scene.train(0)
        assertEquals(10, b.treasury)
        b.assertBox(PICK_OPPONENT_TEXT)
        assertEquals(b.men[0], b.ds.u8(ARENA_P_INDEX))
    }

    /** `ov3:B652..B664`: the refused item stays current, which shows without a mouse. */
    @Test
    fun theRefusedLevelStaysCurrent() {
        val b = buying { GameState(this).treasury = 20; w16(MouseDriver.PRESENT, 0) } ?: return
        takeWithoutAMouse(b)
        b.scene.train(3)
        b.assertBox(TRAINING_TOO_DEAR_TEXT)
        b.scene.act(GameAction.Char(' '.code))
        b.scene.act(GameAction.Confirm)
        b.assertBox(TRAINING_TOO_DEAR_TEXT)
        assertEquals(20, b.treasury)
    }

    /** `ov3:B393` 20 for two, `B44B` 10 for the second, `B632` the price: all unsigned. */
    @Test
    fun moneyLimits() {
        for (money in listOf(0, 19)) {
            val b = buying { GameState(this).treasury = money } ?: return
            val rng = b.m.rng.state()
            b.assertBox(TWO_TOO_DEAR_TEXT)
            b.scene.closeBox()
            assertEquals(false, b.bought)
            assertEquals(listOf(money, rng), listOf(b.treasury, b.m.rng.state()))
            b.assertNoneTaken()
        }
        for ((money, level, left) in listOf(Triple(20, 0, 10), Triple(30, 1, 10), Triple(0x8000, 3, 0x7FD8), Triple(0xFFFF, 0, 0xFFF5))) {
            val b = buying { GameState(this).treasury = money } ?: return
            b.assertBox(PICK_PLAYER_TEXT)
            b.scene.closeBox()
            b.scene.pickCard(0)
            b.scene.train(level)
            b.assertBox(PICK_OPPONENT_TEXT)
            assertEquals(left, b.treasury, "$money")
        }
        for ((money, level) in listOf(29 to 1, 20 to 1, 49 to 3)) {
            val b = buying { GameState(this).treasury = money } ?: return
            b.scene.closeBox()
            b.scene.pickCard(0)
            b.scene.train(level)
            b.assertBox(REFUND_TEXT)
            b.scene.closeBox()
            assertEquals(false, b.bought)
            assertEquals(money, b.treasury)
            assertEquals(b.before, b.statuses())
        }
    }

    @Test
    fun trainingLabels() {
        val b = buying() ?: return
        val menu = MenuDesc(b.ds, TRAINING_MENU)
        fun labels() = List(4) { menu.label(it) }
        b.scene.closeBox()
        b.scene.pickCard(0)
        assertEquals(listOf("Trainee (10 Talents)", "Slave (20 Talents)", "Veteran (30 Talents)", "Master (40 Talents)"), labels())
        assertEquals(List(4) { TRAINING_LABELS + TRAINING_LABEL_SIZE * it }, List(4) { b.ds.u16(menu.items + 12 * it) })
        b.scene.train(0)
        b.scene.closeBox()
        b.scene.pickCard(0) // now the cat
        assertEquals(listOf("Fat (10 Talents)", "Well-Fed (20 Talents)", "Hungry (30 Talents)", "Ravenous (40 Talents)"), labels())
        b.scene.train(3)
        assertEquals(true, b.bought)
        assertTrue(b.ds.u8(ARENA_O_INDEX) in 10..12)
    }

    @Test
    fun aTapOnACardIsNeverLost() {
        val (x, y) = cardCentre(2)
        fun tap(b: Buying) {
            b.m.post(GameAction.PointerMove(x, y))
            b.scene.act(GameAction.PointerButton(1, true), GameAction.PointerButton(1, false))
        }
        for (wait in 0..3) {
            val b = buying() ?: return
            b.scene.postAt(b.scene.ticks + 1, GameAction.Char('x'.code)) // closes the box
            b.scene.tickTo(b.scene.ticks + wait)
            tap(b)
            b.assertTaken(2, "$wait ticks after the box")
        }
        for (wait in 0..3) {
            val b = buying() ?: return
            b.scene.closeBox()
            b.m.post(GameAction.PointerMove(0, 0))
            for (down in listOf(true, false)) b.scene.postAt(b.scene.ticks + 1, GameAction.PointerButton(1, down))
            b.scene.tickTo(b.scene.ticks + wait)
            tap(b)
            b.assertTaken(2, "$wait ticks after a miss")
        }
        for (wait in 0..3) {
            val b = buying() ?: return
            b.scene.closeBox()
            b.scene.postAt(b.scene.ticks + 1, GameAction.Cancel)
            b.scene.tickTo(b.scene.ticks + wait)
            tap(b)
            b.assertTaken(2, "$wait ticks after a key")
        }
    }

    /** Space beside the cards takes nothing; then the arrows move to card 0 and Space takes it. */
    private fun takeWithoutAMouse(b: Buying) {
        b.scene.act(GameAction.Char(' '.code)) // closes the box
        b.m.hold(2, 60, repeat = true) { ds.s16(MouseDriver.POS_X) == 0 }
        b.m.hold(8, 60, repeat = true) { ds.s16(MouseDriver.POS_Y) == 0 }
        b.scene.act(GameAction.Char(' '.code))
        b.scene.tickTo(b.scene.ticks + 20)
        b.assertNoneTaken()
        b.m.hold(1, 60, repeat = true) { ds.s16(MouseDriver.POS_X) >= 30 }
        b.m.hold(4, 60, repeat = true) { ds.s16(MouseDriver.POS_Y) >= 30 }
        b.scene.act(GameAction.Char(' '.code))
        b.assertTaken(0)
    }

    @Test
    fun noMousePicksWithArrowsAndSpace() {
        val b = buying { w16(MouseDriver.PRESENT, 0) } ?: return
        val money = b.treasury
        takeWithoutAMouse(b)
        b.scene.act(GameAction.Confirm)
        b.assertBox(PICK_OPPONENT_TEXT)
        assertEquals(listOf(money - 10, b.men[0], 0), listOf(b.treasury, b.ds.u8(ARENA_P_INDEX), b.ds.manLevel(b.men[0])))
    }

    /** `ov3:B3F7`, `B435`: the men for the player, then the same against him, with the cat; the pointer as in the listing. */
    @Test
    fun theCardsOnTheScreen() {
        val b = buying() ?: return
        fun picture(mine: Boolean, men: List<Int>): ByteArray {
            val c = GameMachine(DsImage(b.ds.bytes.copyOf()), b.m.assets, strategic = b.m.strategic)
            ArenaRenderer.drawBackground(c.gfx, b.a)
            men.forEachIndexed { slot, man -> ArenaRenderer.drawCard(c.gfx, b.a, mine, man, slot) }
            return c.display.screen.pixels
        }
        fun assertCards(mine: Boolean, men: List<Int>) = assertContentEquals(picture(mine, men), b.m.display.screen.pixels)
        b.assertBox(PICK_PLAYER_TEXT)
        assertFalse(b.m.cursor.visible)
        b.scene.closeBox()
        assertTrue(b.m.cursor.visible)
        assertCards(mine = true, b.men)
        val rng = Rng(DsImage()).apply { seed(b.m.rng.state().first, b.m.rng.state().second) }
        b.scene.pickCard(3)
        b.scene.train(0)
        b.scene.closeBox()
        assertTrue(b.m.cursor.visible)
        assertCards(mine = false, b.men.mapIndexed { slot, man -> if (slot == 3) 10 + rng.next(3) else man })
        assertEquals(rng.state(), b.m.rng.state())
        b.scene.pickCard(1)
        b.scene.train(0)
        assertEquals(true, b.bought)
        assertFalse(b.m.cursor.visible)
    }

    /** The recordings are named in full, and every file they need is there. */
    @Test
    fun theRecordingsAreThere() {
        assertEquals(listOf(17, 4), listOf(SHOWS.count { it.hasBout }, SHOWS.count { !it.hasBout }))
        assertEquals(21, SHOWS.map { it.dir }.distinct().size)
        val re = TestData.reDirOrSkip() ?: return
        assertNull(SHOWS.flatMap { listOf("${it.dir}/entry.bin", "${it.dir}/${it.end}") }.firstOrNull { !File(re, "captures/$it").isFile })
    }
}
