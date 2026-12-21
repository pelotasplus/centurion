package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.BattleCommand
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.battle.END_COUNTER
import pl.pelotasplus.centurion.battle.GRID_SIZE
import pl.pelotasplus.centurion.battle.IDLE_TICKS
import pl.pelotasplus.centurion.battle.SIDE_MOVED
import pl.pelotasplus.centurion.battle.UNIT_SIZE
import pl.pelotasplus.centurion.battle.battleGridBase
import pl.pelotasplus.centurion.battle.battlePendingBase
import pl.pelotasplus.centurion.battle.battleUnitsBase
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.assignCommander
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BattleReplayTest {
    private data class BattleCase(
        val relDir: String,
        val expectedTicks: Int,
    )

    private data class TickRecord(
        val tick: Int,
        val count: Int,
        val units: ByteArray,
        val pending: ByteArray,
        val grid: ByteArray,
        val rng: ByteArray,
        val over: ByteArray,
        val idle: ByteArray,
        val moved: ByteArray,
        val dsFile: String?,
    )

    private data class CmdRecord(
        val cmd: String,
        val unit: Int?,
        val x: Int?,
        val y: Int?,
        val moved: Int?,
        val byte: Int?,
    )

    private data class ParsedLog(
        val ticks: List<TickRecord>,
        val cmdsByTickIndex: Map<Int, List<CmdRecord>>,
    )

    private data class ReplayOutcome(
        val sim: BattleSim,
        val ds: DsImage,
        val rng: Rng,
        val over: Boolean,
        val diffsByTick: Map<Int, List<String>>,
        val commandNotes: List<String>,
        val ticksCompared: Int,
    )

    private val cleanBattles = listOf(
        BattleCase("slice5/alpes", 164),
        BattleCase("slice14/asia1", 160),
        BattleCase("slice14/asia2", 124),
        BattleCase("slice14/asia3", 115),
        BattleCase("slice20/war", 151),
        BattleCase("slice20/revolt", 84),
        BattleCase("slice22/revolt/t037-battle1", 366),
        BattleCase("slice22/legion/t037-battle1", 498),
        BattleCase("slice22/garrison/t037-battle1", 565),
        BattleCase("slice23/revolt-lost/t037-battle1", 638),
        BattleCase("slice23/two-legions/t037-battle1", 267),
        BattleCase("slice23/two-legions/t037-battle2", 126),
        BattleCase("slice24/ghost/t037-battle1", 139),
        BattleCase("slice24/revolt-two/t037-battle1", 534),
        BattleCase("slice24/revolt-two/t037-battle2", 402),
        BattleCase("slice25/revolt-won/battle", 155),
        BattleCase("slice25/war-lost/battle", 113),
        BattleCase("slice26/cmds/battle", 235),
        BattleCase("slice26/cmds2/battle", 187),
        BattleCase("slice27/m1/battle", 140),
        BattleCase("slice27/k1/battle", 176),
        BattleCase("slice28/k2/battle", 151),
        BattleCase("slice28/k3/battle", 168),
        BattleCase("slice28/k4/battle", 163),
        BattleCase("slice29/e1/battle", 222),
        BattleCase("slice71/wiped/t037-battle1", 174),
    )

    private fun jsonString(line: String, key: String): String? {
        val m = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(line) ?: return null
        return m.groupValues[1]
    }

    private fun jsonInt(line: String, key: String): Int? {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(line) ?: return null
        return m.groupValues[1].toInt()
    }

    private fun hexBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(2 * i, 2 * i + 2).toInt(16).toByte()
        }
        return out
    }

    private fun parseLog(file: File): ParsedLog {
        val ticks = mutableListOf<TickRecord>()
        val cmdsByTickIndex = mutableMapOf<Int, List<CmdRecord>>()
        val pendingCmds = mutableListOf<CmdRecord>()
        file.forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachLine
            val cmd = jsonString(line, "cmd")
            if (cmd != null) {
                pendingCmds += CmdRecord(
                    cmd = cmd,
                    unit = jsonInt(line, "unit"),
                    x = jsonInt(line, "x"),
                    y = jsonInt(line, "y"),
                    moved = jsonInt(line, "moved"),
                    byte = jsonInt(line, "byte"),
                )
            } else {
                if (pendingCmds.isNotEmpty()) {
                    cmdsByTickIndex[ticks.size] = pendingCmds.toList()
                    pendingCmds.clear()
                }
                ticks += TickRecord(
                    tick = jsonInt(line, "tick") ?: error("Missing tick"),
                    count = jsonInt(line, "count") ?: error("Missing count"),
                    units = hexBytes(jsonString(line, "units") ?: error("Missing units")),
                    pending = hexBytes(jsonString(line, "pending") ?: error("Missing pending")),
                    grid = hexBytes(jsonString(line, "grid") ?: error("Missing grid")),
                    rng = hexBytes(jsonString(line, "rng") ?: error("Missing rng")),
                    over = hexBytes(jsonString(line, "over") ?: error("Missing over")),
                    idle = hexBytes(jsonString(line, "idle") ?: error("Missing idle")),
                    moved = hexBytes(jsonString(line, "moved") ?: error("Missing moved")),
                    dsFile = jsonString(line, "ds"),
                )
            }
        }
        return ParsedLog(ticks, cmdsByTickIndex)
    }

    private fun writeBytes(ds: DsImage, addr: Int, bytes: ByteArray) {
        for (i in bytes.indices) ds.w8(addr + i, bytes[i].toInt())
    }

    private fun loadRecord(sim: BattleSim, rec: TickRecord) {
        val ds = sim.ds
        writeBytes(ds, ds.battleUnitsBase(), rec.units)
        writeBytes(ds, ds.battlePendingBase(), rec.pending)
        writeBytes(ds, ds.battleGridBase(), rec.grid)
        writeBytes(ds, 0x00C8, rec.rng)
        writeBytes(ds, END_COUNTER, rec.over)
        writeBytes(ds, IDLE_TICKS, rec.idle)
        writeBytes(ds, SIDE_MOVED, rec.moved)
        sim.tick = rec.tick
    }

    private val unitFieldNames = arrayOf(
        "men", "men", "x", "y", "turning", "turning",
        "order1", "order2", "order3", "anim", "type",
        "side", "morale", "state", "facing", "frame",
        "cmd", "next",
    )

    private fun compareRecord(sim: BattleSim, rec: TickRecord): List<String> {
        val ds = sim.ds
        val out = mutableListOf<String>()
        val uBase = ds.battleUnitsBase()
        for (i in 0 until rec.count) {
            for (k in 0 until UNIT_SIZE) {
                val model = ds.u8(uBase + i * UNIT_SIZE + k)
                val game = rec.units[i * UNIT_SIZE + k].toInt() and 0xFF
                if (model != game) {
                    out += "unit $i ${unitFieldNames[k]}(+${k.toString(16)}): model=$model game=$game"
                }
            }
        }
        val pBase = ds.battlePendingBase()
        for (i in 0 until rec.count) {
            val m = ds.u16(pBase + 2 * i)
            val g = (rec.pending[2 * i].toInt() and 0xFF) or ((rec.pending[2 * i + 1].toInt() and 0xFF) shl 8)
            if (m != g) out += "pending $i: model=$m game=$g"
        }
        val gBase = ds.battleGridBase()
        for (k in 0 until GRID_SIZE) {
            val m = ds.u8(gBase + k)
            val g = rec.grid[k].toInt() and 0xFF
            if (m != g) out += "grid (${k / 48},${k % 48}): model=$m game=$g"
        }
        fun cmpSlice(name: String, addr: Int, expected: ByteArray) {
            for (k in expected.indices) {
                val m = ds.u8(addr + k)
                val g = expected[k].toInt() and 0xFF
                if (m != g) out += "$name+$k: model=$m game=$g"
            }
        }
        cmpSlice("rng", 0x00C8, rec.rng)
        cmpSlice("over", END_COUNTER, rec.over)
        cmpSlice("idle", IDLE_TICKS, rec.idle)
        cmpSlice("moved", SIDE_MOVED, rec.moved)
        if (sim.tick != rec.tick) out += "tick: model=${sim.tick} game=${rec.tick}"
        return out
    }

    private fun applyLogCommand(
        sim: BattleSim,
        ev: CmdRecord,
        picked: MutableMap<Int, Int>,
        notes: MutableList<String>,
    ) {
        when (ev.cmd) {
            "melee" -> sim.applyCommand(BattleCommand.Melee)
            "retreat" -> sim.applyCommand(BattleCommand.Retreat)
            "move" -> {
                val unit = ev.unit ?: error("move without unit")
                val x = ev.x ?: error("move without x")
                val y = ev.y ?: error("move without y")
                picked.putIfAbsent(unit, sim.orderByte(unit))
                sim.applyCommand(BattleCommand.MoveTarget(unit, x, y))
            }
            "clear" -> {
                val unit = ev.unit ?: error("clear without unit")
                picked.putIfAbsent(unit, sim.orderByte(unit))
                sim.applyCommand(BattleCommand.ClearOrders(unit))
            }
            "order" -> {
                val unit = ev.unit ?: error("order without unit")
                val moved = (ev.moved ?: 0) != 0
                if (moved && ev.x != null && ev.y != null) {
                    sim.applyCommand(BattleCommand.MoveTarget(unit, ev.x, ev.y))
                }
                picked.remove(unit)
                sim.applyCommand(BattleCommand.CommitOrder(unit, moved))
            }
            "release", "runaway" -> {
                val unit = ev.unit ?: error("${ev.cmd} without unit")
                val expectedByte = ev.byte ?: error("${ev.cmd} without byte")
                val modelByte = picked[unit] ?: sim.orderByte(unit)
                if (modelByte != expectedByte) {
                    notes += "${ev.cmd} unit $unit: byte model=0x${modelByte.toString(16)} game=0x${expectedByte.toString(16)}"
                }
                val cmd = if (ev.cmd == "release") {
                    BattleCommand.ReleaseCohort(unit, modelByte)
                } else {
                    BattleCommand.RunAway(unit, modelByte)
                }
                sim.applyCommand(cmd)
            }
            else -> error("Unknown command ${ev.cmd}")
        }
    }

    private fun stepOneTick(
        sim: BattleSim,
        rng: Rng,
        cmds: List<CmdRecord>,
        picked: MutableMap<Int, Int>,
        notes: MutableList<String>,
        beforeStep: (BattleSim) -> Unit = {},
        afterStep: (BattleSim) -> Unit = {},
    ): Boolean {
        if (sim.isOver()) return true
        beforeStep(sim)
        sim.stepUnitsAndCasualties(rng)
        afterStep(sim)
        for (ev in cmds) {
            applyLogCommand(sim, ev, picked, notes)
        }
        sim.finishTickIdleAndAggressive()
        return false
    }

    private fun replayBattle(
        dir: File,
        beforeStep: (BattleSim) -> Unit = {},
        afterStep: (BattleSim) -> Unit = {},
    ): ReplayOutcome {
        val log = parseLog(File(dir, "log.jsonl"))
        val head = log.ticks.first()
        val dsFile = head.dsFile ?: error("First tick record missing ds file in $dir")
        val ds = DsImage(File(dir, dsFile).readBytes())
        val sim = BattleSim(ds, head.tick)
        val rng = Rng(ds)
        loadRecord(sim, head)

        val picked = mutableMapOf<Int, Int>()
        val notes = mutableListOf<String>()
        val diffsByTick = linkedMapOf<Int, List<String>>()
        var over = false

        for (n in 1 until log.ticks.size) {
            val rec = log.ticks[n]
            val tickCmds = log.cmdsByTickIndex[n].orEmpty()
            while (true) {
                val last = sim.tick + 1 >= rec.tick
                over = stepOneTick(
                    sim = sim,
                    rng = rng,
                    cmds = if (last) tickCmds else emptyList(),
                    picked = picked,
                    notes = notes,
                    beforeStep = beforeStep,
                    afterStep = afterStep,
                )
                if (over || sim.tick >= rec.tick) break
            }
            assertTrue(!over, "$dir: model ended battle before record tick ${rec.tick}")
            val diffs = compareRecord(sim, rec)
            if (diffs.isNotEmpty()) {
                diffsByTick[sim.tick] = diffs
                loadRecord(sim, rec)
            }
        }
        over = stepOneTick(sim, rng, emptyList(), picked, notes, beforeStep, afterStep)
        return ReplayOutcome(
            sim = sim,
            ds = ds,
            rng = rng,
            over = over,
            diffsByTick = diffsByTick,
            commandNotes = notes,
            ticksCompared = log.ticks.size - 1,
        )
    }

    private fun verifyWriteback(dir: File, sim: BattleSim, ds: DsImage, rng: Rng) {
        val argsJson = File(dir, "args.json").readText()
        val province = jsonInt(argsJson, "province") ?: error("Missing province in $dir")
        val legion = jsonInt(argsJson, "legion") ?: error("Missing legion in $dir")
        val enemy = jsonInt(argsJson, "enemy") ?: error("Missing enemy in $dir")

        sim.writeback(province, legion, enemy)
        if (sim.needsCommanderReplacement(legion)) {
            GameState(ds).assignCommander(legion, rng)
        }

        val after = DsImage(File(dir, "after.bin").readBytes())
        val diffs = mutableListOf<String>()
        fun diffRange(label: String, addr: Int, size: Int) {
            for (k in 0 until size) {
                val m = ds.u8(addr + k)
                val g = after.u8(addr + k)
                if (m != g) {
                    diffs += "$label+0x${k.toString(16)}: model=0x${m.toString(16)} game=0x${g.toString(16)}"
                }
            }
        }
        diffRange("legion", GameState.LEGIONS + 20 * legion, 20)
        diffRange("provinces", GameState.PROVINCES, 864)
        diffRange("enemyRecord", BATTLE_ENEMY, 12)
        diffRange("careerU32", CAREER_ENEMY_LOST, 8)
        diffRange("battlesFoughtWon", BATTLES_FOUGHT, 4)
        diffRange("armies", GameState.ARMIES, 196)
        diffRange("commanders", GameState.COMMANDERS, 144)

        assertEquals(emptyList(), diffs, "$dir writeback had ${diffs.size} diffs (first 10: ${diffs.take(10)})")
    }

    @Test
    fun replaysAll26CleanBattlesAndWritebackExact() {
        TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return
        assertEquals(26, cleanBattles.size)

        for (case in cleanBattles) {
            val dir = File(reDir, "captures/${case.relDir}")
            val out = replayBattle(dir)
            assertEquals(case.expectedTicks, out.ticksCompared, "${case.relDir}: tick count mismatch")
            assertEquals(
                emptyMap(),
                out.diffsByTick,
                "${case.relDir}: diffs on ticks ${out.diffsByTick.keys} (first: ${out.diffsByTick.entries.firstOrNull()?.value?.take(10)})",
            )
            assertEquals(emptyList(), out.commandNotes, "${case.relDir}: command byte mismatches")
            assertTrue(out.over, "${case.relDir}: battle must end on exact final pass")
            verifyWriteback(dir, out.sim, out.ds, out.rng)
        }
    }

    @Test
    fun Q_LAND_02_garrisonLostTick158() {
        TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return
        val dir = File(reDir, "captures/slice23/garrison-lost/t037-battle1")

        // Pass 1: deterministic-default (staleFrontCell = 0) -> tick 158 is the sole differing tick (unit 20 order1 0x86 vs 0x43)
        val defaultOut = replayBattle(dir)
        assertEquals(265, defaultOut.ticksCompared)
        assertEquals(setOf(158), defaultOut.diffsByTick.keys, "tick 158 must be the sole differing tick")
        assertEquals(
            listOf("unit 20 order1(+6): model=${0x86} game=${0x43}"),
            defaultOut.diffsByTick[158],
        )
        assertTrue(defaultOut.over)
        verifyWriteback(dir, defaultOut.sim, defaultOut.ds, defaultOut.rng)

        // Pass 2: seam supplies staleFrontCell = 20 on tick 157 (advancing to tick 158) -> all 265/265 ticks exact
        val seamOut = replayBattle(
            dir,
            beforeStep = { sim -> if (sim.tick == 157) sim.staleFrontCell = 20 },
            afterStep = { sim -> if (sim.tick == 157) sim.staleFrontCell = 0 },
        )
        assertEquals(265, seamOut.ticksCompared)
        assertEquals(emptyMap(), seamOut.diffsByTick)
        assertTrue(seamOut.over)
        verifyWriteback(dir, seamOut.sim, seamOut.ds, seamOut.rng)
    }

    @Test
    fun elephantsSlice14And29() {
        TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return

        // slice14/asia1..3: Q-LAND-01 elephant shock never runs; all ticks & writeback exact
        for (asia in listOf("slice14/asia1", "slice14/asia2", "slice14/asia3")) {
            val dir = File(reDir, "captures/$asia")
            val out = replayBattle(dir)
            assertEquals(emptyMap(), out.diffsByTick, "$asia: expected 0 diffs")
            assertTrue(out.over, "$asia: battle must end on final pass")
            verifyWriteback(dir, out.sim, out.ds, out.rng)
        }

        // slice29/e1: exact elephant-only panic tests and rampages (tools/proofs.py:363-364)
        val e1Dir = File(reDir, "captures/slice29/e1/battle")
        val e1Out = replayBattle(e1Dir)
        assertEquals(emptyMap(), e1Out.diffsByTick)
        assertTrue(e1Out.over)
        assertEquals(
            listOf(Triple(37, 5, true), Triple(41, 7, false)),
            e1Out.sim.elephantOnlyTests,
        )
        assertEquals(34, e1Out.sim.rampages.size)
        assertEquals(
            listOf(76 to 5, 108 to 4, 119 to 4, 175 to 5, 202 to 4),
            e1Out.sim.rampages.filter { it.third }.map { it.first to it.second },
        )
        verifyWriteback(e1Dir, e1Out.sim, e1Out.ds, e1Out.rng)
    }
}
