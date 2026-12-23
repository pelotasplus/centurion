package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.LEVELS

// Overlay 3 (ov3) gladiator show DS addresses and OVL0 tables (verified against centurion-listing.txt).
// Shared constants (LAST_SHOW, LAST_RACE, GAMES_HELD, SHOW_ODDS, SHOW_DEMAND, LEVELS, HELD, TEXT_COLOUR, FILL_COLOUR,
// ROMAN_BUF) live in strategic/DsUtil.kt; treasury, turn and prestige in GameState.
// P = the player's gladiator, O = the opponent.

/** Roster index of O and P (u8; `ov3:B484`, `B419`). */
internal const val ARENA_O_INDEX = 0xAA50
internal const val ARENA_P_INDEX = 0xAA51

/** Fighter records; the fields below are offsets into either. */
internal const val ARENA_P = 0xAA52
internal const val ARENA_O = 0xAA6A

/** Animation table (u16 pointer; 4-byte entries by state), x and y (s16; `ov3:BA36` `jge`, `C200`). */
internal const val FIGHTER_TABLE = 0x0
internal const val FIGHTER_X = 0x2
internal const val FIGHTER_Y = 0x4

/** State (u8, FFh = fallen; `ov3:B8BF`), the state of the last order (u8; `B98F`), level 0..3 (u8; `B84F` `ja`). */
internal const val FIGHTER_STATE = 0x6
internal const val FIGHTER_LAST = 0x7
internal const val FIGHTER_LEVEL = 0x8

/** State of a dead man (u8; `ov3:C08A`), hit points (s8; `BC58` `jg`, `BE2B` `jle`). */
internal const val FIGHTER_DEAD = 0x9
internal const val FIGHTER_HP = 0xA

// The bout: words between and inside the fighter records.

/** Hits and blocks of the bout (u16, only counted; `ov3:BC1F`, `BC33`). */
internal const val ARENA_HITS = 0xAA5E
internal const val ARENA_BLOCKS = 0xAA64

/** Rises and falls of the crowd in a row (s16; `ov3:BB73`, `BB9D` `jle`). */
internal const val ARENA_UPS = 0xAA60
internal const val ARENA_DOWNS = 0xAA68

/** Crowd 0..1Eh (s16; `ov3:BB45` `jns`, `BB4F` `jle`), its mood 0..2 (s16; `BB84` `jle`, `BBAE` `jns`). */
internal const val ARENA_CROWD = 0xAA62
internal const val ARENA_MOOD = 0xAA66

/** O's reaction counter (u8; `ov3:BC86` `jnb`); kept between shows, not saved (Q-ARENA-09). */
internal const val ARENA_AI = 0x800D

/** The gladiators' difficulty (u8; `ov3:BC7C`), the third of [LEVELS]. */
internal const val ARENA_DIFFICULTY = LEVELS + 2

// Roster: ten men, saved, then three cats, not saved (Q-ARENA-02).

internal const val GLADIATORS = 0x7E3E
internal const val GLADIATOR_SIZE = 10
internal const val MEN = 10

/** Name (u16 pointer), generation, bouts won and lost (u8; `ov3:B72B`, `B749`, `B78C`, `BE71`). */
internal const val MAN_NAME = 0
internal const val MAN_GENERATION = 2
internal const val MAN_WON = 3
internal const val MAN_LOST = 4

/** 0 free, 1 taken, 3 on a card (u8; `ov3:B3CC`, `B579`, `B3F2`). */
internal const val MAN_STATUS = 5

/** Personality 0..3, or [CAT] (u8; `ov3:B73B`, `C137`). */
internal const val MAN_PERSONALITY = 6
internal const val CAT = 4

/** Body 0 man, 1 wimp, 2..4 the cats (u8; `ov3:B24D`), level 0..3 (u8; `B63D`, `C293`). */
internal const val MAN_BODY = 7
internal const val MAN_LEVEL = 8

// OVL0 tables by body. P is never a cat: its tables have two entries, O's five.

/** Sprite set names (u16 pointers; `ov3:B255`, `B276`). */
internal const val ARENA_P_SETS = 0x7BCC
internal const val ARENA_O_SETS = 0x7BD0

/** Animation tables (u16 pointers; `ov3:C2BA`, `C2CC`). */
internal const val ARENA_P_TABLES = 0x7FE8
internal const val ARENA_O_TABLES = 0x7FEC

/** Dead states (u8; `ov3:C2D6`, `C2DF`). */
internal const val ARENA_P_DEAD = 0x7ED0
internal const val ARENA_O_DEAD = 0x7ED2

// OVL0 tables of the bout.

/** O's states near P (u8 ×10 each) for personality 1 (`ov3:BD0A`) and for 2 and 3 (`BD21`). */
internal const val ARENA_AI_1 = 0x7FF6
internal const val ARENA_AI_2_3 = 0x8000

/** Songs by [ARENA_MOOD] (u8 ×3; `ov3:BBBA`). */
internal const val ARENA_SONGS = 0x800A

// OVL0 tables and texts of the pictures.

/** Background of the cards: 16 lines {u16 colour, u8 y, pad} (`ov3:B69A`), then 14 sprites {s16 x, s16 y, u8 frame, pad} (`B6BD`). */
internal const val SHOW_LINES = 0x7BDA
internal const val SHOW_LINE_SIZE = 4
internal const val SHOW_SPRITES = 0x7C1A
internal const val SHOW_SPRITE_SIZE = 6
internal const val SHOW_SPRITES_END = 0x7C6E

/** "VERSUS" (`ov3:B20E`) and "Bouts Won" (`B778`). */
internal const val VERSUS_TEXT = 0x7BBF
internal const val BOUTS_WON_TEXT = 0x7DAD

// Buying and training (`ov3:B38B`, `B5A2`).

/** Box texts: too poor for two (`ov3:B39A`), the first pick (`B40B`), the refund (`B452`), the second pick (`B476`), too dear (`B65D`). */
internal const val TWO_TOO_DEAR_TEXT = 0x7CC2
internal const val PICK_PLAYER_TEXT = 0x7CE4
internal const val REFUND_TEXT = 0x7D0A
internal const val PICK_OPPONENT_TEXT = 0x7D59
internal const val TRAINING_TOO_DEAR_TEXT = 0x7D7D

/** "How Much Training?" and its four items (`ov3:B601`, `B5AA`). */
internal const val TRAINING_MENU = 0x7CB0
internal const val TRAINING_ITEMS = 0x7C80

/** Level names (u16 pointers ×4) of a man and of a cat, then the pointer to " (N0 Talents)", whose N is written (`ov3:B5CB`, `B5C2`, `B5D8`). */
internal const val MAN_LEVEL_NAMES = 0x7C6E
internal const val CAT_LEVEL_NAMES = 0x7C76
internal const val PRICE_TEXT = 0x7C7E

// The show around the bout.

/** Box texts: empty over the versus screen (`ov3:B294`) and at the end (`B342`), and "Thumbs Up or Down?" (`BFFB`). */
internal const val VERSUS_BOX_TEXT = 0x7BC6
internal const val END_BOX_TEXT = 0x7BC7
internal const val THUMBS_TEXT = 0x800E

/** The two thumbs, a rect each (s16 ×4; `ov3:C02A`, `C042`): (79,20)-(156,81) and (157,20)-(234,81). */
internal const val THUMB_UP_RECT = 0x7EC0
internal const val THUMB_DOWN_RECT = 0x7EC8

/** Where the arena's floor goes (s16 x, y: 0, 126; `ov3:B2C2`, `C1B2`). */
internal const val ARENA_BTM_POS = 0x7BC8

/**
 * The four labels of "How Much Training?" (`ov3:B5AC`, `B5F2`): DOS builds them on the stack, at this address in
 * `arena-training.bin`. They end at `CB7C`, below the race's `CBAA`.
 */
internal const val TRAINING_LABELS = 0xCB18
internal const val TRAINING_LABEL_SIZE = 0x19

// Typed accessors; f = ARENA_P or ARENA_O, i = roster index 0..12.

internal fun DsImage.fighterTable(f: Int): Int = u16(f + FIGHTER_TABLE)
internal fun DsImage.setFighterTable(f: Int, v: Int) = w16(f + FIGHTER_TABLE, v)

internal fun DsImage.fighterX(f: Int): Int = s16(f + FIGHTER_X)
internal fun DsImage.setFighterX(f: Int, v: Int) = w16(f + FIGHTER_X, v)

internal fun DsImage.fighterY(f: Int): Int = s16(f + FIGHTER_Y)
internal fun DsImage.setFighterY(f: Int, v: Int) = w16(f + FIGHTER_Y, v)

internal fun DsImage.fighterState(f: Int): Int = u8(f + FIGHTER_STATE)
internal fun DsImage.setFighterState(f: Int, v: Int) = w8(f + FIGHTER_STATE, v)

internal fun DsImage.fighterLast(f: Int): Int = u8(f + FIGHTER_LAST)
internal fun DsImage.setFighterLast(f: Int, v: Int) = w8(f + FIGHTER_LAST, v)

internal fun DsImage.fighterLevel(f: Int): Int = u8(f + FIGHTER_LEVEL)
internal fun DsImage.setFighterLevel(f: Int, v: Int) = w8(f + FIGHTER_LEVEL, v)

internal fun DsImage.fighterDead(f: Int): Int = u8(f + FIGHTER_DEAD)
internal fun DsImage.setFighterDead(f: Int, v: Int) = w8(f + FIGHTER_DEAD, v)

internal fun DsImage.fighterHp(f: Int): Int = s8(f + FIGHTER_HP)
internal fun DsImage.setFighterHp(f: Int, v: Int) = w8(f + FIGHTER_HP, v)

// The animation entry of his state: s8 step, u8 next state, u8 sprite, u8 flags.

private fun DsImage.fighterEntry(f: Int): Int = fighterTable(f) + 4 * fighterState(f)
internal fun DsImage.fighterStep(f: Int): Int = s8(fighterEntry(f))
internal fun DsImage.fighterNext(f: Int): Int = u8(fighterEntry(f) + 1)
internal fun DsImage.fighterFlags(f: Int): Int = u8(fighterEntry(f) + 3)

/** Free to take an order (`ov3:B8F9`, `BF36`). */
internal fun DsImage.fighterIdle(f: Int): Boolean = fighterFlags(f) and 1 != 0

private fun man(i: Int, field: Int) = GLADIATORS + GLADIATOR_SIZE * i + field

/** Pointer to the name, which ends in a space ("Flavius "). */
internal fun DsImage.manName(i: Int): Int = u16(man(i, MAN_NAME))

internal fun DsImage.manGeneration(i: Int): Int = u8(man(i, MAN_GENERATION))
internal fun DsImage.setManGeneration(i: Int, v: Int) = w8(man(i, MAN_GENERATION), v)

internal fun DsImage.manWon(i: Int): Int = u8(man(i, MAN_WON))
internal fun DsImage.setManWon(i: Int, v: Int) = w8(man(i, MAN_WON), v)

internal fun DsImage.manLost(i: Int): Int = u8(man(i, MAN_LOST))
internal fun DsImage.setManLost(i: Int, v: Int) = w8(man(i, MAN_LOST), v)

internal fun DsImage.manStatus(i: Int): Int = u8(man(i, MAN_STATUS))
internal fun DsImage.setManStatus(i: Int, v: Int) = w8(man(i, MAN_STATUS), v)

internal fun DsImage.manPersonality(i: Int): Int = u8(man(i, MAN_PERSONALITY))
internal fun DsImage.setManPersonality(i: Int, v: Int) = w8(man(i, MAN_PERSONALITY), v)

internal fun DsImage.manBody(i: Int): Int = u8(man(i, MAN_BODY))
internal fun DsImage.setManBody(i: Int, v: Int) = w8(man(i, MAN_BODY), v)

internal fun DsImage.manLevel(i: Int): Int = u8(man(i, MAN_LEVEL))
internal fun DsImage.setManLevel(i: Int, v: Int) = w8(man(i, MAN_LEVEL), v)

/**
 * `ov3:C288`: puts the bought men ([ARENA_P_INDEX], [ARENA_O_INDEX]) in the ring. The hit points and the last order
 * are left alone.
 */
fun setUpFighters(ds: DsImage) {
    fun setUp(f: Int, i: Int, tables: Int, deadStates: Int, x: Int) {
        val body = ds.manBody(i)
        ds.setFighterLevel(f, ds.manLevel(i))
        ds.setFighterState(f, 0)
        ds.setFighterTable(f, ds.u16(tables + 2 * body))
        ds.setFighterDead(f, ds.u8(deadStates + body))
        ds.setFighterX(f, x)
        ds.setFighterY(f, 0xAF)
    }
    setUp(ARENA_P, ds.u8(ARENA_P_INDEX), ARENA_P_TABLES, ARENA_P_DEAD, 0xC0)
    setUp(ARENA_O, ds.u8(ARENA_O_INDEX), ARENA_O_TABLES, ARENA_O_DEAD, 0x7F)
}
