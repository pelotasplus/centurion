package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Data-free strategic map on top of [SyntheticBoot]: the shipped End Turn / date rects (`DS:3C42`, `3C4A`,
 * map-new.bin), the shipped "Really Quit?" (`DS:0172`) and loss (`DS:017F`) strings (map-new.bin), a yes/no
 * descriptor at `DS:3E5A`, every location row the same [ROW], every province Rome's but [UNOWNED], no fleet,
 * no legion, and a 2x1 MAP.CBM and MNEGO picture.
 */
object SyntheticMap {
    const val REALLY_QUIT = "Really Quit?"
    const val FALLEN = "Sic Transit Gloria Mundi\nThe Roman Empire Has Fallen"
    const val UNOWNED = 5
    const val SEA = 30

    /** (location, run) pairs: x 0..99 Italia, 100..149 loc 4, 150..174 loc 5, 175..189 border, 190..219 sea 30, 220.. 31. */
    val ROW = listOf(0 to 100, 4 to 50, UNOWNED to 25, 0xFF to 15, SEA to 30, 31 to 100)

    private const val ROW_DS = 0x2400
    private const val LABELS_DS = 0x2480

    fun apply(ds: DsImage) {
        listOf(227, 2, 275, 18, 277, 2, 317, 18).forEachIndexed { i, v -> ds.w16(0x3C42 + 2 * i, v) }
        ds.cstr(0x0172, REALLY_QUIT)
        ds.cstr(0x017F, FALLEN)
        ROW.forEachIndexed { i, (loc, run) -> ds.w8(ROW_DS + 2 * i, loc); ds.w8(ROW_DS + 2 * i + 1, run) }
        repeat(200) { ds.w16(0x3A96 + 2 * it, ROW_DS) }
        for (p in 0 until GameState.PROVINCE_COUNT) ds.w8(GameState.PROVINCES + 32 * p + 0x19, if (p == UNOWNED) 0 else 1)
        repeat(6) { ds.w8(GameState.FLEETS + 12 * it + 8, 0xFF) }
        repeat(12) { ds.w8(GameState.LEGIONS + 20 * it + 0x0D, 0xFF) }
        // Yes/no: items Yes 3E42 / No 3E4E, two of them, colour 0x0F.
        ds.cstr(LABELS_DS, "Yes")
        ds.cstr(LABELS_DS + 4, "No")
        ds.w16(0x3E5A + 8, 0x0F)
        ds.w16(0x3E5A + 0x0A, 0x3E42)
        ds.w8(0x3E5A + 0x0E, 2)
        for ((item, label, key) in listOf(Triple(0x3E42, LABELS_DS, 'Y'), Triple(0x3E4E, LABELS_DS + 4, 'N'))) {
            ds.w16(item, label)
            ds.w8(item + 2, key.code)
        }
    }

    fun fleet(ds: DsImage, slot: Int, loc: Int) {
        ds.w8(GameState.FLEETS + 12 * slot + 6, loc)
        ds.w8(GameState.FLEETS + 12 * slot + 8, 0)
    }

    val assets: StrategicAssets = object : StrategicAssets {
        override val mapCbm = PictureCacheTest.CBM_2X1
        override val newGame: ByteArray get() = error("unused")
        override fun mnego(name: String) = PictureCacheTest.CBM_2X1
    }

    fun ds(): DsImage = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)); apply(it) }

    fun machine(music: MusicSink = MusicSink.None, ds: DsImage = ds()) = GameMachine(ds, SyntheticBoot.assets(), music, assets)

    private fun DsImage.cstr(at: Int, s: String) {
        s.forEachIndexed { i, c -> w8(at + i, c.code) }
        w8(at + s.length, 0)
    }
}

/** Runs [block] to its end, dismissing each `59D4` box with a key (else a click); exactly [clicks] boxes. */
fun GameMachine.drive(clicks: Int, key: Boolean = false, block: suspend GameScheduler.() -> Unit) {
    var done = false
    start {
        block()
        done = true
    }
    tick()
    var n = 0
    while (!done) {
        assertTrue(n++ < 10, "stalled after ${n - 1} boxes")
        if (key) {
            post(GameAction.Char('x'.code))
            repeat(3) { tick() }
        } else {
            post(GameAction.PointerMove(160, 100))
            post(GameAction.PointerButton(1, true))
            tick()
            post(GameAction.PointerButton(1, false))
            repeat(3) { tick() }
        }
    }
    assertEquals(clicks, n, "boxes")
}

/** Every hook call as "name(args)". */
class RecordingHooks(
    val calls: MutableList<String> = mutableListOf(),
    private val legionCommandResult: Boolean = false,
) : StrategicHooks {
    override suspend fun GameScheduler.italia(m: GameMachine) { calls += "italia" }
    override suspend fun GameScheduler.province(m: GameMachine, loc: Int) { calls += "province($loc)" }
    override suspend fun GameScheduler.localLegions(m: GameMachine, loc: Int) { calls += "localLegions($loc)" }
    override suspend fun GameScheduler.fleet(m: GameMachine, loc: Int, slot: Int) { calls += "fleet($loc,$slot)" }
    override suspend fun GameScheduler.endTurn(m: GameMachine) { calls += "endTurn" }
    override suspend fun GameScheduler.fleetList(m: GameMachine) { calls += "fleetList" }
    override suspend fun GameScheduler.legionList(m: GameMachine) { calls += "legionList" }
    override suspend fun GameScheduler.provinceList(m: GameMachine) { calls += "provinceList" }
    override suspend fun GameScheduler.save(m: GameMachine) { calls += "save" }
    override suspend fun GameScheduler.load(m: GameMachine) { calls += "load" }
    override suspend fun GameScheduler.victory(m: GameMachine) { calls += "victory" }
    override suspend fun GameScheduler.parade(m: GameMachine) { calls += "parade" }
    override suspend fun GameScheduler.legionCommand(m: GameMachine): Boolean {
        calls += "legionCommand"
        return legionCommandResult
    }
    override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) { calls += "buildFleet($loc)" }
    override suspend fun GameScheduler.race(m: GameMachine) { calls += "race" }
    override suspend fun GameScheduler.gladiatorShow(m: GameMachine) { calls += "gladiatorShow" }
    override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean {
        calls += "landBattle($p,$legion,$enemy)"
        return false
    }
    override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
        calls += "seaDuel($player,$ai)"
        return 0
    }
    override suspend fun GameScheduler.parley(m: GameMachine, p: Int, legion: Int): Int {
        calls += "parley($p,$legion)"
        return 0
    }
}
