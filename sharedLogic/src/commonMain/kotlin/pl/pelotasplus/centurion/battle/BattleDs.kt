package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.CAREER_ENEMY_LOST as DS_CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.strategic.CAREER_ROMAN_LOST as DS_CAREER_ROMAN_LOST

// Overlay 2 (ov2) read-only data tables in OVL0 DGROUP (verified against centurion-listing.txt).

/** Unit footprint width W[type] (u8×4: CAV=2, ELE=2, INF=2, GEN=1; `ov2:B12D`, `C7FB`). */
internal const val UNIT_WIDTH = 0x6AE8

/** Unit footprint depth D[type] (u8×4: CAV=2, ELE=3, INF=2, GEN=2; `ov2:C802`, `CA88`). */
internal const val UNIT_DEPTH = 0x6AEC

/** Melee damage divisor table (u8×36: `(ta*3 + td)*4 + relFacing`; `ov2:B34D`). */
internal const val DAMAGE_DIV = 0x6AF0

/** Melee roll count divisor per attacker type (u8×3: CAV=15, ELE=2, INF=50; `ov2:B3BC`). */
internal const val HIT_DIV = 0x6B14

/** AI release discipline thresholds (u8×16; `ov2:B587`). */
internal const val RELEASE_THRESH = 0x6B18

/** Animation base picture indices (u16[]; `ov2:B9A9`). */
internal const val ANIM_BASE_PIC = 0x6B28

/** Animation frame counts (u8[]; `ov2:BA17`). */
internal const val ANIM_FRAMES = 0x6BD0

/** Animation id table by `[cmd][type][facing]` (u8[5][4][4]; `ov2:B8AC`, `B8E8`). */
internal const val CMD_ANIM = 0x6C24

/** Pointers to per-animation frame sequence arrays (u16[]; `ov2:B97E`, `B99C`). */
internal const val ANIM_SEQ_PTR = 0x6DA6

/** Pointers to per-animation pose screen offset pairs (u16[]; `ov2:BAC4`). */
internal const val POSE_OFFSET_PTR = 0x719C

/** Initial animation id by `side + 2*type` (`ov2:C6A3`). */
internal const val INIT_ANIM = 0x7244

/** Next command table after command completion (u8[16]; `ov2:B915`). */
internal const val NEXT_CMD_AFTER = 0x724C

/** 16-byte sprite colour nibble remap table (colour 4 patched from [ENEMY_COLOURS]; `ov2:BCDE`). */
internal const val REMAP_TABLE = 0x7252

/** Enemy colour nibble per nation (`ov2:BCDE`). */
internal const val ENEMY_COLOURS = 0x7262

/** Descending sprite sheet base-picture table (`ov2:BAD9`, `BB04`). */
internal const val SHEET_TABLE = 0x727E

/** Choose Formation menu descriptor (`ov2:BF10`, `BF98`). */
internal const val FORM_MENU = 0x73B6

/** Choose Tactic menu descriptor (`ov2:C0A4`, `C0AF`). */
internal const val TACTIC_MENU = 0x73C8

/** Pointer to Choose Tactic menu items array (`ov2:C020`). */
internal const val TACTIC_ITEMS_PTR = 0x73D2

/** Elephant deployment X coordinates by `6 * formation + k` (u8; `ov2:C356`). */
internal const val ELEPHANT_X = 0x73DA

/** Elephant deployment Y coordinate by `formation` (u8; `ov2:C366`). */
internal const val ELEPHANT_Y = 0x73F8

/** Enemy unit count computed by `ov2:C153` (u16; `ov2:C1A5..C1CC`, `BF4F`). */
internal const val ENEMY_UNITS_COUNT = 0x73FE

/** Roman unit count computed by `ov2:C153` (u16; `ov2:C1E2..C1F9`). */
internal const val ROMAN_UNITS_COUNT = 0x7400

/** Minimum Roman cohort size by land difficulty (u16×4: 500, 400, 300, 200; `ov2:C180`). */
internal const val COHORT_MIN = 0x7402

/** Turning X shift table for ELE/GEN (`4*old + new`, s8; `ov2:CD32`). */
internal const val TURN_SHIFT_X = 0x740A

/** Turning Y shift table for ELE/GEN (`4*old + new`, s8; `ov2:CD4C`). */
internal const val TURN_SHIFT_Y = 0x741A

/** Command bar 4 button rects (4×4 u16; `ov2:D93E`, `D9AE`). */
internal const val BAR_RECTS = 0x748E

/** Command bar 4 button label pointers (u16×4; `ov2:D93B`). */
internal const val BAR_LABELS = 0x74AE

/** Pointer to `" Cohort"` string (u16 ptr; `ov2:D821`, `DD1B`). */
internal const val COHORT_PTR = 0x74BA

/** 12 `(dx, dy)` signed-byte pairs searched by `ov2:D2DD` (`nearestUnit`). */
internal const val NEARBY_OFFSETS = 0x74BC

/** Pointer to unpacked `BATL/TACTICS.LZW` (u16; `ov2:BEF1`, `C597`). */
internal const val TACTICS_PTR = 0x76EA

/** Formation record pointer table (u16×5; `ov2:C309`). */
internal const val FORMATION_PTRS = 0x76EC

/** Tactic records (25×10B: name ptr, 3 order offsets, aggressive byte, pad; `ov2:C01C`, `C09D`, `C0E8`). */
internal const val TACTIC_RECORDS = 0x76F6

/** Enemy formation odds table (`(style*4 + bucket)*5 + form`; `ov2:BF8C`). */
internal const val ENEMY_FORM_ODDS = 0x77F0

/** Enemy tactic odds table pointers (`2*(5*style + enemyForm)`; `ov2:C03F`). */
internal const val ENEMY_TACTIC_ODDS = 0x7986

/** Battle report string pointer table (`ov2:E479`, `E4B4`). */
internal const val REPORT_STRS = 0x7AD4

// Live Overlay 2 battle state in DS.

/** Province terrain byte copied by `ov2:BB97` (1 = desert, 0 = grass/water; `ov2:BBAA`). */
internal const val BATTLE_TERRAIN = 0xA926

/** Draw list entry count (u16, max 36; `ov2:B9BE`, `BA2D`). */
internal const val DRAW_COUNT = 0xA928

/** Draw list records (36×6B; `ov2:BA33`). */
internal const val DRAW_RECORDS = 0xA92A

/** Sorted draw list indices (36×u16; `ov2:BA51`, `BA7E`). */
internal const val DRAW_ORDER = 0xAA02

/** Next unit index allocated by `ov2:C5EC` (u16; `ov2:C238`, `C702`). */
internal const val NEXT_UNIT_ID = 0xAA4A

/** End-of-battle pass counter (u8; battle ends when `> 30`; `ov2:DFE7`, `E60D`). */
internal const val END_COUNTER = 0xAA4C

/** Per-side consecutive idle tick counters (u8×2; `ov2:E02D` `[bx-55B2h]`, `E141`). */
internal const val IDLE_TICKS = 0xAA4E

/** Career enemy battle casualties (u32; `ov2:E583`), shared in `strategic/DsUtil.kt`. */
internal const val CAREER_ENEMY_LOST = DS_CAREER_ENEMY_LOST

/** Career Roman battle casualties (u32; `ov2:E575`), shared in `strategic/DsUtil.kt`. */
internal const val CAREER_ROMAN_LOST = DS_CAREER_ROMAN_LOST

/** Inexperienced-against-elephants flags per side (u16×2: `C28E` Rome, `C290` enemy; `ov2:E00F`, `E01E`, `B1CC`). */
internal const val BATTLE_INEXP = 0xC28E

/** Unit array pointer in DS (u16; `ov2:C20C`). */
internal const val BATTLE_UNITS = 0xC292

/** Unit array length (u16; unit 0 unused; `ov2:C200`). */
internal const val BATTLE_COUNT = 0xC294

/** Pending men array pointer in DS (u16; `ov2:C225`). */
internal const val BATTLE_PENDING = 0xC296

/** Roman general unit index (u8; `ov2:C276`). */
internal const val ROMAN_GENERAL = 0xC298

/** Battle intro and main song numbers (u8×2; `ov2:BCC4`, `BCD0`). */
internal const val BATTLE_SONGS = 0xC2A6

/** Enemy chosen formation 0..4 (u8, `0xFF` sentinel before pick; `ov2:BE44`, `BF7F`). */
internal const val ENEMY_FORMATION = 0xC2A9

/** Player chosen formation 0..4 (u8; `ov2:BFA2`). */
internal const val PLAYER_FORMATION = 0xC2AA

/** Enemy chosen tactic 0..4 (u8; `ov2:C053`, `C064`, `C085`). */
internal const val ENEMY_TACTIC = 0xC2AB

/** Player chosen tactic 0..4 (u8; `ov2:C0B9`). */
internal const val PLAYER_TACTIC = 0xC2AC

/** Enemy tactic aggressive flag (u8; `ov2:C0A1`). */
internal const val ENEMY_AGGRESSIVE = 0xC2AD

/** 48×48 battlefield grid pointer in DS (u16; `ov2:DFE4`). */
internal const val BATTLE_GRID = 0xC2AE

/** Per-side moved-this-tick flags (u16×2; `ov2:E026`, `E141`). */
internal const val SIDE_MOVED = 0xC2B0

// Fixed live battle heap scratch addresses in high DS (above OVL0 DGROUP 0xC410).

internal const val HEAP_GRID = 0xD000
internal const val HEAP_TACTICS = 0xD900
internal const val HEAP_UNITS = 0xDC00
internal const val HEAP_PENDING = 0xE800

internal const val GRID_STRIDE = 48
internal const val GRID_SIZE = GRID_STRIDE * GRID_STRIDE // 0x0900

// Unit record layout (18 bytes per unit).

internal const val UNIT_SIZE = 18

internal const val CAV = 0
internal const val ELE = 1
internal const val INF = 2
internal const val GEN = 3

internal const val IDLE = 0
internal const val WALK = 1
internal const val TURN = 2
internal const val ATTACK = 3
internal const val DIE = 4

internal const val STATE_PLACED = 0
internal const val STATE_ORDERS = 1
internal const val STATE_RELEASED = 2
internal const val STATE_PANICKED = 3
internal const val STATE_GONE = 4

internal const val WALL = 0xFE

internal const val U_MEN = 0x00
internal const val U_X = 0x02
internal const val U_Y = 0x03
internal const val U_TURNING = 0x04
internal const val U_ORDER1 = 0x06
internal const val U_ORDER2 = 0x07
internal const val U_ORDER3 = 0x08
internal const val U_ANIM = 0x09
internal const val U_TYPE = 0x0A
internal const val U_SIDE = 0x0B
internal const val U_MORALE = 0x0C
internal const val U_STATE = 0x0D
internal const val U_FACING = 0x0E
internal const val U_FRAME = 0x0F
internal const val U_CMD = 0x10
internal const val U_NEXT = 0x11

// Battle DS pointer, grid, and unit record accessors.

internal fun DsImage.battleUnitsBase(): Int = u16(BATTLE_UNITS)
internal fun DsImage.battleUnitCount(): Int = u16(BATTLE_COUNT)
internal fun DsImage.battlePendingBase(): Int = u16(BATTLE_PENDING)
internal fun DsImage.battleGridBase(): Int = u16(BATTLE_GRID)

internal fun DsImage.unitAddr(i: Int): Int = (u16(BATTLE_UNITS) + UNIT_SIZE * i) and 0xFFFF
internal fun DsImage.pendingAddr(i: Int): Int = (u16(BATTLE_PENDING) + 2 * i) and 0xFFFF
internal fun DsImage.gridCellAddr(x: Int, y: Int): Int =
    (u16(BATTLE_GRID) + (x and 0xFF) * GRID_STRIDE + (y and 0xFF)) and 0xFFFF

internal fun DsImage.gridCell(x: Int, y: Int): Int = u8(gridCellAddr(x, y))
internal fun DsImage.setGridCell(x: Int, y: Int, v: Int) = w8(gridCellAddr(x, y), v)

internal fun DsImage.unitWidth(type: Int): Int = u8(UNIT_WIDTH + (type and 0xFF))
internal fun DsImage.unitDepth(type: Int): Int = u8(UNIT_DEPTH + (type and 0xFF))

internal fun DsImage.unitMen(i: Int): Int = u16(unitAddr(i) + U_MEN)
internal fun DsImage.setUnitMen(i: Int, v: Int) = w16(unitAddr(i) + U_MEN, v)
internal fun DsImage.unitX(i: Int): Int = u8(unitAddr(i) + U_X)
internal fun DsImage.setUnitX(i: Int, v: Int) = w8(unitAddr(i) + U_X, v)
internal fun DsImage.unitY(i: Int): Int = u8(unitAddr(i) + U_Y)
internal fun DsImage.setUnitY(i: Int, v: Int) = w8(unitAddr(i) + U_Y, v)
internal fun DsImage.unitTurning(i: Int): Int = u16(unitAddr(i) + U_TURNING)
internal fun DsImage.setUnitTurning(i: Int, v: Int) = w16(unitAddr(i) + U_TURNING, v)
internal fun DsImage.unitOrder(i: Int, slot: Int): Int = u8(unitAddr(i) + U_ORDER1 + slot)
internal fun DsImage.setUnitOrder(i: Int, slot: Int, v: Int) = w8(unitAddr(i) + U_ORDER1 + slot, v)
internal fun DsImage.unitAnim(i: Int): Int = u8(unitAddr(i) + U_ANIM)
internal fun DsImage.setUnitAnim(i: Int, v: Int) = w8(unitAddr(i) + U_ANIM, v)
internal fun DsImage.unitType(i: Int): Int = u8(unitAddr(i) + U_TYPE)
internal fun DsImage.setUnitType(i: Int, v: Int) = w8(unitAddr(i) + U_TYPE, v)
internal fun DsImage.unitSide(i: Int): Int = u8(unitAddr(i) + U_SIDE)
internal fun DsImage.setUnitSide(i: Int, v: Int) = w8(unitAddr(i) + U_SIDE, v)
internal fun DsImage.unitMorale(i: Int): Int = u8(unitAddr(i) + U_MORALE)
internal fun DsImage.setUnitMorale(i: Int, v: Int) = w8(unitAddr(i) + U_MORALE, v)
internal fun DsImage.unitState(i: Int): Int = u8(unitAddr(i) + U_STATE)
internal fun DsImage.setUnitState(i: Int, v: Int) = w8(unitAddr(i) + U_STATE, v)
internal fun DsImage.unitFacing(i: Int): Int = u8(unitAddr(i) + U_FACING)
internal fun DsImage.setUnitFacing(i: Int, v: Int) = w8(unitAddr(i) + U_FACING, v)
internal fun DsImage.unitFrame(i: Int): Int = u8(unitAddr(i) + U_FRAME)
internal fun DsImage.setUnitFrame(i: Int, v: Int) = w8(unitAddr(i) + U_FRAME, v)
internal fun DsImage.unitCmd(i: Int): Int = u8(unitAddr(i) + U_CMD)
internal fun DsImage.setUnitCmd(i: Int, v: Int) = w8(unitAddr(i) + U_CMD, v)
internal fun DsImage.unitNext(i: Int): Int = u8(unitAddr(i) + U_NEXT)
internal fun DsImage.setUnitNext(i: Int, v: Int) = w8(unitAddr(i) + U_NEXT, v)
