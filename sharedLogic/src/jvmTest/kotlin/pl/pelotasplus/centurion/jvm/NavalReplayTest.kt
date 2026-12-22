package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.naval.NAVAL_RESULT_PTRS
import pl.pelotasplus.centurion.naval.NavalAssets
import pl.pelotasplus.centurion.naval.NavalRamEvent
import pl.pelotasplus.centurion.naval.NavalSim
import pl.pelotasplus.centurion.naval.PassDecision
import pl.pelotasplus.centurion.naval.SHARK_FRAME
import pl.pelotasplus.centurion.naval.WreckTurnState
import pl.pelotasplus.centurion.naval.navalHull
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NavalReplayTest {

    private data class ReplaySpec(
        val dir: String,
        val executedPasses: Int,
        val boardCount: Int,
        val resolveCount: Int,
        val duelBits: Int?,
        val outcome: Int?,
        val comparedRecords: Int,
        val unseenPassStops: Int,
        val missedReads: Int,
        val refilledPasses: Int,
        val skippedNoOpRedraws: Int = 0,
        val refilledSlot0Passes: Int = 0,
        val fleetChunkBytes: Int = 7 * 12,
        val legacyTidesAnswers: List<Boolean> = emptyList(),
    )

    private data class ReplayResult(
        val comparedRecords: Int,
        val executedPasses: Int,
        val boardCount: Int,
        val resolveCount: Int,
        val duelBits: Int?,
        val outcome: Int?,
        val rams: List<NavalRamEvent>,
        val unseenPassStops: Int,
        val missedReads: Int,
        val refilledPasses: Int,
        val skippedNoOpRedraws: Int,
        val refilledSlot0Passes: Int,
    )

    private data class MarkAllowanceCounts(
        var skippedNoOpRedraws: Int = 0,
        var refilledSlot0Passes: Int = 0,
    )

    /**
     * All 34 runnable recordings in the RE repo (Appendix A: 29 proofs.py + Appendix B: 4 clean slice42..44
     * + Appendix C: 1 slice42/duel-army10 from pass0.bin).
     */
    private val replaySpecs = listOf(
        // Appendix A: 29 proofs.py duels (slice6..slice21 log 6 fleets = 72 B; slice22+ log 7 fleets = 84 B)
        ReplaySpec("slice6/duel1", executedPasses = 1298, boardCount = 0, resolveCount = 0, duelBits = null, outcome = null, comparedRecords = 1295, unseenPassStops = 2, missedReads = 339, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice6/duel2", executedPasses = 1283, boardCount = 47, resolveCount = 1, duelBits = 1, outcome = 1, comparedRecords = 1326, unseenPassStops = 8, missedReads = 318, refilledPasses = 1, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice6/duel3", executedPasses = 4589, boardCount = 20, resolveCount = 1, duelBits = 1, outcome = 1, comparedRecords = 4584, unseenPassStops = 29, missedReads = 1023, refilledPasses = 2, skippedNoOpRedraws = 3, refilledSlot0Passes = 1, fleetChunkBytes = 6 * 12, legacyTidesAnswers = listOf(true)),
        ReplaySpec("slice14/duel4", executedPasses = 1093, boardCount = 20, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 1114, unseenPassStops = 3, missedReads = 230, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice14/duel5", executedPasses = 4752, boardCount = 20, resolveCount = 1, duelBits = 1, outcome = 1, comparedRecords = 4741, unseenPassStops = 35, missedReads = 942, refilledPasses = 1, skippedNoOpRedraws = 1, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice14/duel6", executedPasses = 317, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 316, unseenPassStops = 3, missedReads = 72, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice21/tides-no", executedPasses = 1, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 3, unseenPassStops = 0, missedReads = 0, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice21/flight", executedPasses = 1, boardCount = 0, resolveCount = 7, duelBits = 0, outcome = 1, comparedRecords = 10, unseenPassStops = 0, missedReads = 0, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice21/both-sunk", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 3, outcome = 3, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice21/cross/t037-duel1", executedPasses = 296, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 297, unseenPassStops = 1, missedReads = 55, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice21/cross2/t037-duel1", executedPasses = 246, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 248, unseenPassStops = 0, missedReads = 47, refilledPasses = 0, fleetChunkBytes = 6 * 12),
        ReplaySpec("slice22/cross-won/t037-duel1", executedPasses = 1, boardCount = 0, resolveCount = 3, duelBits = 2, outcome = 2, comparedRecords = 6, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice22/cross-lost/t037-duel1", executedPasses = 1, boardCount = 0, resolveCount = 4, duelBits = 1, outcome = 1, comparedRecords = 7, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice30/two/t037-duel1", executedPasses = 160, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 162, unseenPassStops = 0, missedReads = 21, refilledPasses = 0, skippedNoOpRedraws = 1),
        ReplaySpec("slice30/two/t037-duel2", executedPasses = 136, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 136, unseenPassStops = 2, missedReads = 17, refilledPasses = 0),
        ReplaySpec("slice30/onto/m-duel1", executedPasses = 1, boardCount = 0, resolveCount = 4, duelBits = 2, outcome = 1, comparedRecords = 7, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice30/onto2/m-duel1", executedPasses = 1, boardCount = 0, resolveCount = 2, duelBits = 2, outcome = 2, comparedRecords = 5, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice30/onto2/m-duel2", executedPasses = 171, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 173, unseenPassStops = 0, missedReads = 22, refilledPasses = 0, skippedNoOpRedraws = 1),
        ReplaySpec("slice31/won/m-duel1", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice31/won/m-duel2", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice31/won/m-duel3", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice31/won/m-duel4", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice32/sunk/m-duel1", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 3, outcome = 3, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice35/drive", executedPasses = 1853, boardCount = 0, resolveCount = 1, duelBits = 1, outcome = 1, comparedRecords = 1849, unseenPassStops = 7, missedReads = 441, refilledPasses = 1),
        ReplaySpec("slice35/oar0", executedPasses = 1, boardCount = 20, resolveCount = 6, duelBits = 2, outcome = 1, comparedRecords = 30, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice37/ghost/t037-duel1", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice37/ghost/t037-duel2", executedPasses = 1, boardCount = 0, resolveCount = 1, duelBits = 2, outcome = 2, comparedRecords = 4, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice70/tides-natural", executedPasses = 1856, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 1838, unseenPassStops = 20, missedReads = 294, refilledPasses = 0, skippedNoOpRedraws = 2),
        ReplaySpec("slice73/flight-natural", executedPasses = 2201, boardCount = 0, resolveCount = 1, duelBits = 0, outcome = 1, comparedRecords = 2190, unseenPassStops = 14, missedReads = 466, refilledPasses = 0, skippedNoOpRedraws = 2),
        // Appendix B: 4 clean slice42..44 End Turn sea duels
        ReplaySpec("slice42/duel-stale/t037-duel1", executedPasses = 1, boardCount = 0, resolveCount = 6, duelBits = 1, outcome = 1, comparedRecords = 9, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
        ReplaySpec("slice43/nowhere/t037-duel1", executedPasses = 148, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 150, unseenPassStops = 0, missedReads = 31, refilledPasses = 0),
        ReplaySpec("slice43/retreat/t037-duel1", executedPasses = 134, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 134, unseenPassStops = 2, missedReads = 22, refilledPasses = 0),
        ReplaySpec("slice44/disband/t037-duel1", executedPasses = 110, boardCount = 0, resolveCount = 0, duelBits = 0, outcome = 4, comparedRecords = 111, unseenPassStops = 1, missedReads = 19, refilledPasses = 0),
        // Appendix C: slice42/duel-army10 from pass0.bin
        ReplaySpec("slice42/duel-army10/t037-duel1", executedPasses = 1, boardCount = 0, resolveCount = 6, duelBits = 1, outcome = 1, comparedRecords = 9, unseenPassStops = 0, missedReads = 0, refilledPasses = 0),
    )

    /**
     * Strictest ignored byte sets (matching NavalSetupParityTest; C3AA..C3AB NAVAL_GRAPPLE_REQ
     * and C3BA..C3BB NAVAL_ARROW ARE compared!):
     * - C3A2..C3A9: DOS heap sprite-sheet ptrs (hulls[0..1], OARS1, OARS2)
     * - C3AC..C3AF: DOS heap sprite-sheet ptrs (SMOK, BOMBS)
     * - C3B0..C3B9: DOS heap ptrs to COLLIDE.LZW sub-tables
     * - C3BC..C3BD: DOS heap sprite-sheet ptr (FLAG)
     * - C0CC..C0E1: DOS file loader state (017f:163B) & DOS graphics port / clip rect
     */
    private val ignoredDuelBytes: Set<Int> = buildSet {
        addAll(0xC3A2..0xC3A9)
        addAll(0xC3AC..0xC3AF)
        addAll(0xC3B0..0xC3B9)
        addAll(0xC3BC..0xC3BD)
    }

    private val ignoredCareerBytes: Set<Int> = (0xC0CC..0xC0E1).toSet()

    private sealed interface LogRecord {
        val kind: String
    }

    private data class SnapshotRecord(
        override val kind: String,
        val t: Long,
        val a2: Int,
        val chunks: List<Pair<Int, ByteArray>>,
    ) : LogRecord

    private data class ReadRecord(
        val slot: Int,
        val now: Long,
        val ret: Int,
    ) : LogRecord {
        override val kind: String = "read"
    }

    private data class KeyRecord(
        val key: String,
    ) : LogRecord {
        override val kind: String = "key"
    }

    private data class TidesRecord(
        val yes: Boolean,
    ) : LogRecord {
        override val kind: String = "tides"
    }

    private fun parseHex(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = ((hexDigit(hex[2 * i]) shl 4) or hexDigit(hex[2 * i + 1])).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> error("Invalid hex char: $c")
    }

    private val strFieldRe = Regex("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"")
    private val numFieldRe = Regex("\"([^\"]+)\"\\s*:\\s*(-?\\d+)")
    private val boolFieldRe = Regex("\"([^\"]+)\"\\s*:\\s*(true|false)")

    private fun parseLogLine(line: String): LogRecord {
        val strings = HashMap<String, String>()
        for (m in strFieldRe.findAll(line)) {
            strings[m.groupValues[1]] = m.groupValues[2]
        }
        val kind = strings["k"] ?: error("Missing k in $line")
        return when (kind) {
            "read" -> {
                var slot = 0
                var now = 0L
                var ret = 0
                for (m in numFieldRe.findAll(line)) {
                    when (m.groupValues[1]) {
                        "slot" -> slot = m.groupValues[2].toInt()
                        "now" -> now = m.groupValues[2].toLong()
                        "ret" -> ret = m.groupValues[2].toInt()
                    }
                }
                ReadRecord(slot = slot, now = now, ret = ret)
            }
            "key" -> KeyRecord(strings["key"] ?: error("Missing key in $line"))
            "tides" -> {
                val m = boolFieldRe.find(line) ?: error("Missing yes in $line")
                TidesRecord(yes = m.groupValues[2] == "true")
            }
            else -> {
                var t = 0L
                var a2 = 0
                for (m in numFieldRe.findAll(line)) {
                    when (m.groupValues[1]) {
                        "t" -> t = m.groupValues[2].toLong()
                        "a2" -> a2 = m.groupValues[2].toInt()
                    }
                }
                val chunks = ArrayList<Pair<Int, ByteArray>>(8)
                for ((k, v) in strings) {
                    if (k.length == 4 && k.all { it in '0'..'9' || it in 'A'..'F' }) {
                        chunks += k.toInt(16) to parseHex(v)
                    }
                }
                SnapshotRecord(kind = kind, t = t, a2 = a2, chunks = chunks)
            }
        }
    }

    private fun parseArg(json: String, key: String): Int {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json)
            ?: error("Missing $key in $json")
        return m.groupValues[1].toInt()
    }

    private class ReplayClock(
        ds: DsImage,
        private val log: List<LogRecord>,
    ) : PcTimer(ds) {
        var cur: Int = 0
        var nowTick: Long = 0L
        var missedReads: Int = 0
        var missedSlot0: Boolean = false
        var refilledSlot0: Boolean = false
        var guessedCount: Int = 0
        var fills: IntArray = IntArray(0)
        var inBoarding: Boolean = false

        fun resetForBoarding() {
            fills = IntArray(0)
            guessedCount = 0
            missedSlot0 = false
            refilledSlot0 = false
            inBoarding = true
        }

        fun setNow(tick: Long) {
            nowTick = tick
            ds.w16(0x42, (tick and 0xFFFFL).toInt())
            ds.w16(0x44, ((tick ushr 16) and 0xFFFFL).toInt())
        }

        override fun elapsed(slot: Int): Int {
            if (inBoarding) {
                return super.elapsed(slot)
            }
            val rec = log.getOrNull(cur)
            if (rec is ReadRecord && rec.slot == slot) {
                setNow(rec.now)
                cur++
            } else {
                missedReads++
                if (slot == 0) missedSlot0 = true
                val nextTick = findNextTick()
                if (nextTick != nowTick) {
                    val pick = if (guessedCount < fills.size) fills[guessedCount] else 0
                    guessedCount++
                    if (pick != 0) {
                        if (slot == 0) refilledSlot0 = true
                        setNow(nextTick)
                    }
                }
            }
            return super.elapsed(slot)
        }

        private fun findNextTick(): Long {
            val end = minOf(cur + 40, log.size)
            for (i in cur until end) {
                when (val r = log[i]) {
                    is ReadRecord -> return r.now
                    is SnapshotRecord -> if (r.kind == "pass") return r.t
                    else -> {}
                }
            }
            return nowTick
        }
    }

    /**
     * Feeds ONLY host inputs from a logged stop into DS: PIT timer & mark slots (`DS:0042..0085`)
     * and keyboard directional bitmask (`DS:00A2`). Never touches simulation state or RNG.
     */
    private enum class HostApplyKind {
        PASS0,
        PASS,
        PASS_AFTER_TIDES_YES,
        BOARD,
        LAST_PASS,
    }

    private fun readU32(bytes: ByteArray, off: Int): Long =
        (bytes[off].toLong() and 0xFFL) or
            ((bytes[off + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[off + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[off + 3].toLong() and 0xFFL) shl 24)

    private fun dsU32(ds: DsImage, addr: Int): Long =
        ds.u16(addr).toLong() or (ds.u16(addr + 2).toLong() shl 16)

    /**
     * Verifies the 16 timer mark slots (`DS:0046..0085`) before overwriting them with host inputs:
     * - `PASS0`: exact `0`-tick match against `pass0.bin`.
     * - `PASS` / `LAST_PASS`: all 16 slots match within `0..1` ticks (PIT may tick +1 between `elapsed` and `mark`),
     *   with two tightly bounded slot-0 exceptions whose exact per-capture counts are asserted (10 and 1 total):
     *   1. Skipped no-op redraw (`s == 0 && missedSlot0 && !refilled && !modelRedrew && rec.t > clock.nowTick`):
     *      only `0` (DOS also skipped) or `3..4` with `gameMark <= rec.t` (DOS redrew at `elapsed(0) > 2` with
     *      0..1 tick PIT jitter before `mark0()`); `delta` of 1 or 2 fails.
     *   2. Refilled slot-0 read (`s == 0 && refilledSlot0`): explicitly pinned to `slice6/duel3` rec `26118`
     *      (`modelMark == rec.t`, `gameMark == prevHostSlot0 + 3`), since the 2-tick redraw duration is unlogged.
     * - `PASS_AFTER_TIDES_YES`: `yesNo` prompt wall-clock wait is unlogged, so absolute ticks are incomparable;
     *   instead verifies all 16 model slots equal `clock.nowTick` (proving `markAll()`) and all 16 game slots are
     *   identical (`gameSpread == 0`, since `exe_code:00ff` reads `[42h]/[44h]` once before the loop).
     * - `BOARD`: slot 2 is marked by the outer boarding UI wait loop (`ov5:BBF3..BC03`, outside `boardingStep()`),
     *   so slot 2 is checked against `rec.t` (`0..1`), while all other 15 slots (including slot 8 `ov5:BC20`) match
     *   the model within `0..1` tick.
     */
    private fun applyHost(
        ds: DsImage,
        clock: ReplayClock,
        rec: SnapshotRecord,
        kind: HostApplyKind,
        capDir: String,
        allowances: MarkAllowanceCounts,
        missedSlot0: Boolean = false,
        refilled: Boolean = false,
        refilledSlot0: Boolean = false,
        modelRedrew: Boolean = false,
        prevHostSlot0: Long = -1L,
    ) {
        val chunk0040 = rec.chunks.firstOrNull { it.first == 0x0040 }?.second
            ?: error("$capDir rec ${clock.cur}: missing 0040 chunk in ${rec.kind}")
        assertTrue(
            chunk0040.size >= 0x46,
            "$capDir rec ${clock.cur}: truncated 0040 chunk (${chunk0040.size} bytes)",
        )

        when (kind) {
            HostApplyKind.PASS0 -> {
                for (s in 0 until 16) {
                    val modelMark = dsU32(ds, 0x46 + 4 * s)
                    val gameMark = readU32(chunk0040, 0x06 + 4 * s)
                    assertEquals(gameMark, modelMark, "$capDir pass0 mark slot $s")
                }
            }
            HostApplyKind.PASS_AFTER_TIDES_YES -> {
                val game0 = readU32(chunk0040, 0x06)
                for (s in 0 until 16) {
                    val modelMark = dsU32(ds, 0x46 + 4 * s)
                    val gameMark = readU32(chunk0040, 0x06 + 4 * s)
                    assertEquals(
                        clock.nowTick,
                        modelMark,
                        "$capDir rec ${clock.cur} after Tides Yes: slot $s not marked by markAll()",
                    )
                    assertEquals(
                        0L,
                        gameMark - game0,
                        "$capDir rec ${clock.cur} after Tides Yes: game slot $s ($gameMark) vs slot 0 ($game0)",
                    )
                }
            }
            HostApplyKind.BOARD -> {
                val gameSlot2 = readU32(chunk0040, 0x06 + 4 * 2)
                val slot2Lag = rec.t - gameSlot2
                assertTrue(
                    slot2Lag in 0L..1L,
                    "$capDir rec ${clock.cur} board: game slot 2 ($gameSlot2) vs rec.t (${rec.t})",
                )
                for (s in 0 until 16) {
                    if (s == 2) continue
                    val modelMark = dsU32(ds, 0x46 + 4 * s)
                    val gameMark = readU32(chunk0040, 0x06 + 4 * s)
                    val delta = gameMark - modelMark
                    assertTrue(
                        delta in 0L..1L,
                        "$capDir rec ${clock.cur} board mark slot $s: model=$modelMark game=$gameMark delta=$delta",
                    )
                }
            }
            HostApplyKind.PASS, HostApplyKind.LAST_PASS -> {
                for (s in 0 until 16) {
                    val modelMark = dsU32(ds, 0x46 + 4 * s)
                    val gameMark = readU32(chunk0040, 0x06 + 4 * s)
                    val delta = gameMark - modelMark
                    when {
                        s == 0 && refilledSlot0 -> {
                            // Only slice6/duel3 rec 26118 both misses and refills slot 0:
                            // prev pass rec 26110 had slot0=98767, last read rec 26117 (slot 8) had now=98769
                            // (elapsed(0)==2), the slot 0 read was dropped, and rec 26118 (pass) has t=98772
                            // with BURN[1] 25->24 proving DOS redrew. ReplayClock refilled slot 0 with
                            // findNextTick()==rec.t (98772), so modelMark==rec.t. From recorded read/pass
                            // ticks alone DOS's mark0() is only bounded to (prevHostSlot0+3)..rec.t
                            // (98770..98772) because the redraw duration (2 ticks here, up to 3 on other
                            // passes) is unlogged; pin this single record explicitly instead of a range.
                            assertTrue(
                                capDir == "slice6/duel3" && clock.cur == 26118,
                                "$capDir rec ${clock.cur} $kind: unexpected refilled slot-0 pass (model=$modelMark game=$gameMark delta=$delta)",
                            )
                            assertEquals(
                                rec.t,
                                modelMark,
                                "$capDir rec ${clock.cur} $kind refilled slot 0: modelMark must equal rec.t",
                            )
                            assertEquals(
                                prevHostSlot0 + 3L,
                                gameMark,
                                "$capDir rec ${clock.cur} $kind refilled slot 0: expected gameMark=prevHostSlot0+3 (${prevHostSlot0 + 3L})",
                            )
                            allowances.refilledSlot0Passes++
                        }
                        s == 0 && missedSlot0 && !refilled && !modelRedrew && rec.t > clock.nowTick -> {
                            // Slot-0 read was dropped, model did not redraw (modelMark == prevHostSlot0),
                            // and recorded time moved on. DOS either also skipped redraw (delta == 0)
                            // or redrew at elapsed(0) > 2 with 0..1 tick PIT jitter before mark0()
                            // (delta in 3..4, gameMark <= rec.t). Delta 1 or 2 is impossible under ov5:B327.
                            assertEquals(
                                prevHostSlot0,
                                modelMark,
                                "$capDir rec ${clock.cur} $kind skipped-redraw slot 0: modelMark drifted without redraw",
                            )
                            if (delta != 0L) {
                                assertTrue(
                                    delta in 3L..4L && gameMark <= rec.t,
                                    "$capDir rec ${clock.cur} $kind skipped-redraw slot 0: model=$modelMark game=$gameMark rec.t=${rec.t} delta=$delta (allowed 0 or 3..4)",
                                )
                                allowances.skippedNoOpRedraws++
                            }
                        }
                        else -> {
                            assertTrue(
                                delta in 0L..1L,
                                "$capDir rec ${clock.cur} $kind mark slot $s: model=$modelMark game=$gameMark delta=$delta (allowed 0..1)",
                            )
                        }
                    }
                }
            }
        }

        for (addr in 0x42..0x85) {
            ds.w8(addr, chunk0040[addr - 0x40].toInt() and 0xFF)
        }
        ds.w8(HELD, rec.a2)
        clock.setNow(rec.t)
    }

    private fun compareSnapshot(
        ds: DsImage,
        rec: SnapshotRecord,
        fleetChunkBytes: Int,
        includeSharks: Boolean = false,
    ): List<String> {
        val diffs = mutableListOf<String>()
        val byBase = HashMap<Int, ByteArray>(rec.chunks.size * 2)
        for ((base, bytes) in rec.chunks) {
            byBase[base] = bytes
        }

        fun requireChunk(label: String, base: Int, expectedLen: Int): ByteArray {
            val bytes = byBase[base]
                ?: error("Missing required $label chunk ${base.toString(16).uppercase().padStart(4, '0')} in ${rec.kind} (t=${rec.t})")
            assertTrue(
                bytes.size >= expectedLen,
                "Truncated $label chunk ${base.toString(16).uppercase().padStart(4, '0')} in ${rec.kind}: got ${bytes.size}, expected >= $expectedLen",
            )
            return bytes
        }

        fun checkField(label: String, base: Int, expectedLen: Int, ignore: Set<Int> = emptySet()) {
            val expected = requireChunk(label, base, expectedLen)
            for (i in 0 until expectedLen) {
                val addr = base + i
                if (addr in ignore) continue
                val actual = ds.u8(addr)
                val want = expected[i].toInt() and 0xFF
                if (actual != want) {
                    diffs += "$label DS:${addr.toString(16).uppercase().padStart(4, '0')}: " +
                        "model=${actual.toString(16).padStart(2, '0')} game=${want.toString(16).padStart(2, '0')}"
                }
            }
        }

        checkField("duel", 0xC36E, 0xA2, ignoredDuelBytes)
        checkField("fleets", GameState.FLEETS, fleetChunkBytes)
        checkField("legions", GameState.LEGIONS, 12 * 20)
        checkField("career", 0xC080, 0x80, ignoredCareerBytes)
        checkField("armies", GameState.ARMIES, 14 * 14)

        val chunk0040 = requireChunk("rng", 0x0040, 0x8C)
        for (addr in 0x00C8..0x00CB) {
            val idx = addr - 0x0040
            val actual = ds.u8(addr)
            val want = chunk0040[idx].toInt() and 0xFF
            if (actual != want) {
                diffs += "rng DS:${addr.toString(16).uppercase().padStart(4, '0')}: " +
                    "model=${actual.toString(16).padStart(2, '0')} game=${want.toString(16).padStart(2, '0')}"
            }
        }

        if (includeSharks) {
            val chunkAAC0 = requireChunk("sharks", 0xAAC0, 0x10)
            for (addr in SHARK_FRAME..0xAACF) {
                val idx = addr - 0xAAC0
                val actual = ds.u8(addr)
                val want = chunkAAC0[idx].toInt() and 0xFF
                if (actual != want) {
                    diffs += "sharks DS:${addr.toString(16).uppercase().padStart(4, '0')}: " +
                        "model=${actual.toString(16).padStart(2, '0')} game=${want.toString(16).padStart(2, '0')}"
                }
            }
        }
        return diffs
    }

    private fun compareAfterBin(ds: DsImage, after: DsImage): List<String> {
        val diffs = mutableListOf<String>()
        fun diffRange(label: String, range: IntRange, ignore: Set<Int> = emptySet()) {
            for (addr in range) {
                if (addr in ignore) continue
                val a = ds.u8(addr)
                val b = after.u8(addr)
                if (a != b) {
                    diffs += "$label DS:${addr.toString(16).uppercase().padStart(4, '0')}: " +
                        "model=${a.toString(16).padStart(2, '0')} game=${b.toString(16).padStart(2, '0')}"
                }
            }
        }
        diffRange("duel", 0xC36E..0xC40F, ignoredDuelBytes)
        diffRange("fleets", GameState.FLEETS..(GameState.FLEETS + 7 * 12 - 1))
        diffRange("legions", GameState.LEGIONS..(GameState.LEGIONS + 13 * 20 - 1))
        diffRange("commanders", GameState.COMMANDERS..(GameState.COMMANDERS + GameState.COMMANDER_COUNT * 6 - 1))
        diffRange("career", 0xC080..0xC111, ignoredCareerBytes)
        diffRange("armies", GameState.ARMIES..(GameState.ARMIES + GameState.ARMY_COUNT * 14 - 1))
        diffRange("rng", 0x00C8..0x00CB)
        diffRange("sharks", SHARK_FRAME..0xAACF)
        diffRange("resultPtrs", NAVAL_RESULT_PTRS..(NAVAL_RESULT_PTRS + 15))
        return diffs
    }

    private fun keyCodeFromLog(log: List<LogRecord>, clock: ReplayClock): Int {
        val rec = log.getOrNull(clock.cur)
        if (rec is KeyRecord) {
            clock.cur++
            return when (rec.key) {
                "retreat" -> 0x72
                "grapple" -> 0x0D
                "pot" -> 0x20
                else -> error("Unknown key record: ${rec.key}")
            }
        }
        // Legacy slice6/duel2 recorded firePot(1)'s timer read (ov5:C86C, slot 13) instead of a key record
        if (rec is ReadRecord && rec.ret == 0xC86C && rec.slot == 13) {
            return 0x20
        }
        return 0
    }

    private fun replayOne(
        reDir: File,
        assets: NavalAssets,
        spec: ReplaySpec,
    ): ReplayResult {
        val dir = File(reDir, "captures/${spec.dir}")
        assertTrue(dir.isDirectory, "Missing capture directory: $dir")
        val argsJson = File(dir, "args.json").readText()
        val player = parseArg(argsJson, "player_fleet")
        val ai = parseArg(argsJson, "ai_fleet")
        val pass0Bytes = File(dir, "pass0.bin").readBytes()
        val log = File(dir, "log.jsonl").readLines().filter { it.isNotBlank() }.map(::parseLogLine)

        val ds = DsImage(pass0Bytes.copyOf())
        val clock = ReplayClock(ds, log)
        val rams = mutableListOf<NavalRamEvent>()
        val sim = NavalSim(
            ds = ds,
            rng = Rng(ds),
            timer = clock,
            collide = assets.collide,
            hullBounds = assets.hullBounds,
            arrowBounds = assets.arrowBounds,
            player = player,
            ai = ai,
            oarBounds = assets.oarBounds,
            onRam = { rams += it },
        )

        while (clock.cur < log.size && log[clock.cur].kind != "pass") {
            clock.cur++
        }

        var compared = 0
        var executedPasses = 0
        var unseenPassStops = 0
        var refilledPasses = 0
        var edge = 0
        var what = "pass"
        var boardBits = 0
        var legacyTidesIdx = 0
        var stuckCur = -1
        val allowances = MarkAllowanceCounts()
        var justDidTidesYes = false
        var missedSlot0SinceHost = false
        var refilledSinceHost = false
        var refilledSlot0SinceHost = false
        var modelRedrewSinceHost = false
        var prevHostSlot0 = dsU32(ds, 0x46)

        fun classifyPassEnd(keyResult: Int, nextEdge: Int, bits: Int): Pair<String, Int> =
            when (val d = sim.classifyPassEnd(keyResult, nextEdge, bits)) {
                is PassDecision.Continue -> {
                    edge = d.edge
                    "pass" to 0
                }
                is PassDecision.Board -> {
                    edge = d.edge
                    "board" to d.boardBits
                }
                is PassDecision.Tides -> {
                    edge = d.edge
                    "tides" to 0
                }
                is PassDecision.End -> {
                    edge = d.edge
                    "end" to 0
                }
            }

        // Combat pass loop (ov5:B248..B418)
        while (clock.cur < log.size && what == "pass") {
            val rec = log[clock.cur]
            when (rec) {
                is SnapshotRecord -> {
                    assertEquals("pass", rec.kind, "${spec.dir} rec ${clock.cur}: expected pass, got ${rec.kind}")
                    if (executedPasses > 0) {
                        val diffs = compareSnapshot(ds, rec, spec.fleetChunkBytes)
                        assertEquals(
                            emptyList(),
                            diffs,
                            "${spec.dir} pass $executedPasses (rec ${clock.cur}): ${diffs.size} diffs (${diffs.take(12)})",
                        )
                        compared++
                    }
                    val hostKind = when {
                        executedPasses == 0 -> HostApplyKind.PASS0
                        justDidTidesYes -> HostApplyKind.PASS_AFTER_TIDES_YES
                        else -> HostApplyKind.PASS
                    }
                    applyHost(
                        ds = ds,
                        clock = clock,
                        rec = rec,
                        kind = hostKind,
                        capDir = spec.dir,
                        allowances = allowances,
                        missedSlot0 = missedSlot0SinceHost,
                        refilled = refilledSinceHost,
                        refilledSlot0 = refilledSlot0SinceHost,
                        modelRedrew = modelRedrewSinceHost,
                        prevHostSlot0 = prevHostSlot0,
                    )
                    justDidTidesYes = false
                    missedSlot0SinceHost = false
                    refilledSinceHost = false
                    refilledSlot0SinceHost = false
                    modelRedrewSinceHost = false
                    prevHostSlot0 = dsU32(ds, 0x46)
                    clock.cur++
                }
                is ReadRecord -> {
                    unseenPassStops++
                    assertTrue(
                        stuckCur != clock.cur,
                        "${spec.dir} rec ${clock.cur}: timer read (slot ${rec.slot}) not consumed by pass $executedPasses",
                    )
                    stuckCur = clock.cur
                }
                else -> error("${spec.dir} rec ${clock.cur}: unexpected ${rec.kind} at pass head")
            }

            // Snapshot before running pass ONLY in case a missed read had prevNow != nextNow
            val savedDs = ds.bytes.copyOf()
            val savedCur = clock.cur
            val savedNow = clock.nowTick
            val savedMissed = clock.missedReads
            val savedEdge = edge
            val savedRamCount = rams.size

            clock.fills = IntArray(0)
            clock.guessedCount = 0
            clock.missedSlot0 = false
            clock.refilledSlot0 = false
            val key0 = keyCodeFromLog(log, clock)
            val res0 = sim.stepPass(held = ds.u8(HELD), key = key0, edge = edge, runRedraw = true)
            var (nextWhat, nextBits) = classifyPassEnd(res0.keyResult, res0.edge, res0.boardBits)
            var passMissedSlot0 = clock.missedSlot0
            var passRefilledSlot0 = clock.refilledSlot0
            var passModelRedrew = res0.redrew

            val guessed = clock.guessedCount
            val nextIsPass = (log.getOrNull(clock.cur) as? SnapshotRecord)?.kind == "pass"
            if (guessed > 0 && nextIsPass) {
                fun agreesWithNextPass(): Boolean {
                    if (nextWhat != "pass") return false
                    val nxt = log.getOrNull(clock.cur) as? SnapshotRecord ?: return false
                    return nxt.kind == "pass" && compareSnapshot(ds, nxt, spec.fleetChunkBytes).isEmpty()
                }
                if (!agreesWithNextPass()) {
                    assertTrue(
                        guessed <= 6,
                        "${spec.dir} pass $executedPasses (rec ${clock.cur}): guessed=$guessed exceeds retry limit 6",
                    )
                    var matched = false
                    val limit = 1 shl guessed
                    for (combo in 1 until limit) {
                        savedDs.copyInto(ds.bytes)
                        clock.cur = savedCur
                        clock.setNow(savedNow)
                        clock.missedReads = savedMissed
                        clock.missedSlot0 = false
                        clock.refilledSlot0 = false
                        clock.guessedCount = 0
                        clock.fills = IntArray(guessed) { j -> (combo ushr j) and 1 }
                        edge = savedEdge
                        while (rams.size > savedRamCount) rams.removeAt(rams.lastIndex)

                        val keyTry = keyCodeFromLog(log, clock)
                        val resTry = sim.stepPass(held = ds.u8(HELD), key = keyTry, edge = edge, runRedraw = true)
                        val (wTry, bTry) = classifyPassEnd(resTry.keyResult, resTry.edge, resTry.boardBits)
                        nextWhat = wTry
                        nextBits = bTry
                        if (agreesWithNextPass()) {
                            refilledPasses++
                            refilledSinceHost = true
                            passMissedSlot0 = clock.missedSlot0
                            passRefilledSlot0 = clock.refilledSlot0
                            passModelRedrew = resTry.redrew
                            matched = true
                            break
                        }
                    }
                    assertTrue(
                        matched,
                        "${spec.dir} pass $executedPasses (rec ${clock.cur}): missed-read retry loop found no match for guessed=$guessed",
                    )
                }
            }
            if (passMissedSlot0) missedSlot0SinceHost = true
            if (passRefilledSlot0) refilledSlot0SinceHost = true
            if (passModelRedrew) modelRedrewSinceHost = true

            what = nextWhat
            boardBits = nextBits
            executedPasses++

            if (what == "tides") {
                var j = clock.cur
                var loggedYes: Boolean? = null
                while (j < log.size && (log[j] is ReadRecord || log[j] is TidesRecord)) {
                    val r = log[j]
                    if (r is TidesRecord) loggedYes = r.yes
                    j++
                }
                val reengage = loggedYes ?: spec.legacyTidesAnswers.getOrElse(legacyTidesIdx++) {
                    error("${spec.dir}: tides reached without logged tides record or legacyTidesAnswers entry")
                }
                val tidesRes = sim.applyTidesChoice(reengage = reengage, edgeBits = edge)
                edge = tidesRes.edgeBits
                what = if (tidesRes.end) "end" else "pass"
                if (!tidesRes.end) justDidTidesYes = true
                clock.cur = j
            }
        }

        // Boarding phase (ov5:BB7E..BD86)
        var boardCount = 0
        if (what == "board") {
            while (clock.cur < log.size && log[clock.cur] is ReadRecord) {
                clock.cur++
            }
            val head = log.getOrNull(clock.cur)
            if (head !is SnapshotRecord || head.kind != "boarding") {
                // slice6/duel1 truncated mid-boarding without a boarding record
                return ReplayResult(
                    comparedRecords = compared,
                    executedPasses = executedPasses,
                    boardCount = 0,
                    resolveCount = 0,
                    duelBits = null,
                    outcome = null,
                    rams = rams,
                    unseenPassStops = unseenPassStops,
                    missedReads = clock.missedReads,
                    refilledPasses = refilledPasses,
                    skippedNoOpRedraws = allowances.skippedNoOpRedraws,
                    refilledSlot0Passes = allowances.refilledSlot0Passes,
                )
            }
            val headDiffs = compareSnapshot(ds, head, spec.fleetChunkBytes)
            assertEquals(emptyList(), headDiffs, "${spec.dir} boarding head: ${headDiffs.take(12)}")
            compared++
            clock.cur++

            sim.initBoarding(boardBits)
            clock.resetForBoarding()
            while (!sim.isBoardingOver()) {
                val brec = log.getOrNull(clock.cur) as? SnapshotRecord
                    ?: error("${spec.dir} rec ${clock.cur}: expected board snapshot")
                assertEquals("board", brec.kind, "${spec.dir} rec ${clock.cur}: expected board, got ${brec.kind}")
                val bdiffs = compareSnapshot(ds, brec, spec.fleetChunkBytes)
                assertEquals(emptyList(), bdiffs, "${spec.dir} board step $boardCount: ${bdiffs.take(12)}")
                compared++
                applyHost(
                    ds = ds,
                    clock = clock,
                    rec = brec,
                    kind = HostApplyKind.BOARD,
                    capDir = spec.dir,
                    allowances = allowances,
                )
                prevHostSlot0 = dsU32(ds, 0x46)
                clock.cur++
                sim.boardingStep()
                boardCount++
            }
            sim.finishBoarding()
            missedSlot0SinceHost = false
            refilledSinceHost = false
            refilledSlot0SinceHost = false
            modelRedrewSinceHost = false
        } else {
            assertEquals("end", what, "${spec.dir}: unexpected duel loop exit $what")
        }

        // Final pass record at ov5:B248 with end == true
        while (clock.cur < log.size && log[clock.cur] is ReadRecord) {
            clock.cur++
        }
        val lastPass = log.getOrNull(clock.cur) as? SnapshotRecord
            ?: error("${spec.dir} rec ${clock.cur}: expected final pass record")
        assertEquals("pass", lastPass.kind, "${spec.dir} rec ${clock.cur}: expected final pass, got ${lastPass.kind}")
        val lastDiffs = compareSnapshot(ds, lastPass, spec.fleetChunkBytes)
        assertEquals(emptyList(), lastDiffs, "${spec.dir} last pass: ${lastDiffs.take(12)}")
        compared++
        applyHost(
            ds = ds,
            clock = clock,
            rec = lastPass,
            kind = HostApplyKind.LAST_PASS,
            capDir = spec.dir,
            allowances = allowances,
            missedSlot0 = missedSlot0SinceHost,
            refilled = refilledSinceHost,
            refilledSlot0 = refilledSlot0SinceHost,
            modelRedrew = modelRedrewSinceHost,
            prevHostSlot0 = prevHostSlot0,
        )
        clock.cur++

        // Post-duel: flagship return, wreck turns, sinking & sharks, enemy flight (ov5:B419..B49D)
        val duelBits = sim.finishDuelShips()
        when (val turn = sim.initWreckTurn(duelBits)) {
            is WreckTurnState.Turning -> {
                while (!turn.done) {
                    sim.stepWreckTurn(turn)
                }
                sim.finishWreckTurn(turn)
            }
            WreckTurnState.BothSunk, null -> {}
        }
        val sink = sim.initSinking(duelBits)
        while (!sink.done) {
            sim.stepSinking(sink)
        }
        sim.applyEnemyFlight(edge)

        // Post-duel fleet resolution loop (ov5:B49E..B4C3)
        var resolveCount = 0
        if (sim.shouldRunPostDuelFleetRolls()) {
            while (true) {
                val rrec = log.getOrNull(clock.cur)
                if (rrec is SnapshotRecord && rrec.kind == "resolve") {
                    val rdiffs = compareSnapshot(ds, rrec, spec.fleetChunkBytes)
                    assertEquals(emptyList(), rdiffs, "${spec.dir} resolve $resolveCount: ${rdiffs.take(12)}")
                    compared++
                    clock.cur++
                }
                resolveCount++
                if (sim.fleetRoll()) break
            }
            sim.updateCounts()
        }
        assertTrue(
            log.getOrNull(clock.cur)?.kind != "resolve",
            "${spec.dir}: log has extra resolve record at ${clock.cur} that model did not execute",
        )

        // Outcome writeback & result text (ov5:B4C6..B695)
        val outcome = sim.resolveOutcome(duelBits = duelBits, edgeBits = edge)

        val endRec = log.getOrNull(clock.cur) as? SnapshotRecord
            ?: error("${spec.dir} rec ${clock.cur}: expected end record")
        assertEquals("end", endRec.kind, "${spec.dir} rec ${clock.cur}: expected end, got ${endRec.kind}")
        val endDiffs = compareSnapshot(ds, endRec, spec.fleetChunkBytes, includeSharks = true)
        assertEquals(emptyList(), endDiffs, "${spec.dir} end record: ${endDiffs.take(12)}")
        compared++

        val afterFile = File(dir, "after.bin")
        assertTrue(afterFile.isFile, "${spec.dir}: missing after.bin")
        val afterDiffs = compareAfterBin(ds, DsImage(afterFile.readBytes()))
        assertEquals(emptyList(), afterDiffs, "${spec.dir} after.bin: ${afterDiffs.take(12)}")
        compared++

        return ReplayResult(
            comparedRecords = compared,
            executedPasses = executedPasses,
            boardCount = boardCount,
            resolveCount = resolveCount,
            duelBits = duelBits,
            outcome = outcome,
            rams = rams,
            unseenPassStops = unseenPassStops,
            missedReads = clock.missedReads,
            refilledPasses = refilledPasses,
            skippedNoOpRedraws = allowances.skippedNoOpRedraws,
            refilledSlot0Passes = allowances.refilledSlot0Passes,
        )
    }

    private fun loadAssets(): Pair<File, NavalAssets>? {
        val dataDir = TestData.dataDirOrSkip() ?: return null
        val reDir = TestData.reDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val assets = NavalAssets.load(GameAssets.strategic(ready))
        return reDir to assets
    }

    @Test
    fun replayMatchesAll34CapturesAtZeroDiffs() {
        val (reDir, assets) = loadAssets() ?: return
        assertEquals(34, replaySpecs.size)

        var totalCompared = 0
        var totalSkippedNoOpRedraws = 0
        var totalRefilledSlot0Passes = 0
        for (spec in replaySpecs) {
            val res = replayOne(reDir, assets, spec)
            assertEquals(spec.comparedRecords, res.comparedRecords, "${spec.dir}: comparedRecords")
            assertEquals(spec.executedPasses, res.executedPasses, "${spec.dir}: executedPasses")
            assertEquals(spec.boardCount, res.boardCount, "${spec.dir}: boardCount")
            assertEquals(spec.resolveCount, res.resolveCount, "${spec.dir}: resolveCount")
            assertEquals(spec.duelBits, res.duelBits, "${spec.dir}: duelBits")
            assertEquals(spec.outcome, res.outcome, "${spec.dir}: outcome")
            assertEquals(spec.unseenPassStops, res.unseenPassStops, "${spec.dir}: unseenPassStops")
            assertEquals(spec.missedReads, res.missedReads, "${spec.dir}: missedReads")
            assertEquals(spec.refilledPasses, res.refilledPasses, "${spec.dir}: refilledPasses")
            assertEquals(spec.skippedNoOpRedraws, res.skippedNoOpRedraws, "${spec.dir}: skippedNoOpRedraws")
            assertEquals(spec.refilledSlot0Passes, res.refilledSlot0Passes, "${spec.dir}: refilledSlot0Passes")
            totalCompared += res.comparedRecords
            totalSkippedNoOpRedraws += res.skippedNoOpRedraws
            totalRefilledSlot0Passes += res.refilledSlot0Passes
        }
        assertEquals(20_782, totalCompared, "Total compared records across all 34 duels")
        assertEquals(10, totalSkippedNoOpRedraws, "Total skipped no-op redraws across all 34 duels")
        assertEquals(1, totalRefilledSlot0Passes, "Total refilled slot-0 passes across all 34 duels")
    }

    @Test
    fun Q_NAVAL_04_slice35Oar0Replay() {
        val (reDir, assets) = loadAssets() ?: return
        val spec = replaySpecs.first { it.dir == "slice35/oar0" }
        val res = replayOne(reDir, assets, spec)

        assertEquals(1, res.rams.size)
        val ram = res.rams.single()
        assertEquals(1, ram.rammer)
        assertEquals(0, ram.oar)
        assertEquals(4, ram.angle)
        assertEquals(5, ram.rand16)
        assertEquals(253, ram.dmg)
        assertEquals(45, ram.hull0Before)
        assertEquals(60, ram.hull1Before)
        assertEquals(48, ram.hull0After)
        assertEquals(60, ram.hull1After)
        assertEquals(100, ram.crew0Before)
        assertEquals(100, ram.crew1Before)
        assertEquals(0, ram.crew0After)
        assertEquals(100, ram.crew1After)
        assertEquals(2, ram.bits)

        assertEquals(20, res.boardCount)
        assertEquals(6, res.resolveCount)
        assertEquals(2, res.duelBits)
        assertEquals(1, res.outcome)
    }

    @Test
    fun Q_NAVAL_04_slice35DriveReplay() {
        val (reDir, assets) = loadAssets() ?: return
        val spec = replaySpecs.first { it.dir == "slice35/drive" }
        val res = replayOne(reDir, assets, spec)

        assertTrue(res.rams.isNotEmpty())
        val ram = res.rams.last()
        assertEquals(0, ram.rammer)
        assertEquals(3, ram.oar)
        assertEquals(7, ram.angle)
        assertEquals(13, ram.rand16)
        assertEquals(20, ram.dmg)
        assertEquals(45, ram.hull0Before)
        assertEquals(17, ram.hull1Before)
        assertEquals(25, ram.hull0After)
        assertEquals(253, ram.hull1After)
        assertEquals(22, ram.crew0Before)
        assertEquals(0, ram.crew1Before)
        assertEquals(6, ram.crew0After)
        assertEquals(0, ram.crew1After)
        assertEquals(3, ram.bits)

        assertEquals(0, res.boardCount)
        assertEquals(1, res.resolveCount)
        assertEquals(1, res.duelBits)
        assertEquals(1, res.outcome)
    }
}
