# Quirk register

Every known bug/oddity of the original game and how the port handles it.
This file is the source of truth for tests and debug behaviour.

## How to use

- Default is `faithful`: reproduce the original, bug included.
- Decide each quirk with the owner, one at a time, **before** implementing its subsystem. Add/complete the entry first, then code.
- `Decision` is one of:
  - `faithful`: original behaviour.
  - `fixed`: corrected; `Rationale` says why and what changed.
  - `deterministic-default`: the original depends on host timing or uninitialised state; the port picks one fixed value.
- Tests are named after the ID (class or method name contains it, e.g. `q_boot_07_elapsedHighWordChange`).
- Addresses: `ov1:XXXX` = overlay-1 code at `017f:B0E0 + OVL0 file offset`; `chani Lnnnn` = `centurion.chani` line; `captures/...` = private RE repo.
- Entry fields: `ID`, `Subsystem`, `Title`, `Proof`, `Observed`, `Test vector`, `Decision`, `Rationale`, `Owner discussion`, `Tests`, `Status` (`decided` | `pending (Plan N)`).
- New entries: append to the subsystem section; IDs are never reused or renumbered.

## Boot (Plan 2)

### Q-BOOT-01 Attract palette cycle indexes `mod 4` over 5 entries
- Subsystem: attract / palette cycle
- Proof: `ov1:B8FE` (file `0x81E..0x88F`), `mov cx,4 / idiv cx` at file `0x85C..0x860`; chani L4264–4294; live slice 66 (5 raw phase shots, 64,000/64,000)
- Observed: phase `p=(p+1) mod 5`; for `i=0..4` DAC`[DS:6AD8[(p+i) mod 4]] = RGB[i]`; index 166 never written; `(32,56,56)` never shown; phase 4 == phase 0, so one frame is held every 25 ticks
- Test vector: DAC 162..166 (6-bit) after step to phase p: p1 `(28,52,52)(28,52,48)(28,56,56)(28,56,52)(28,52,48)`; p2 `(28,56,52)(28,52,52)(28,52,48)(28,56,56)(28,52,48)`; p3 `(28,56,56)(28,56,52)(28,52,52)(28,52,48)(28,52,48)`; p4 = p0 `(28,52,48)(28,56,56)(28,56,52)(28,52,52)(28,52,48)` (`captures/slice66/screens/03..07-*-raw.png`)
- Decision: faithful
- Rationale: visible original shimmer; fix (`mod 5`) would change the look
- Owner discussion: 2026-12-18, faithful
- Tests: `AttractTest.qBoot01PaletteStepsEvery5TicksMod4`, `AttractTest.qBoot08NoKeyTimeline`, `FullDataTest.qBoot01AttractMatchesSlice66` (5 phases + restore, pixel-exact); `BootGoldenTest.attractWithoutKey`
- Status: decided

### Q-BOOT-02 Copy protection: cracked compare, Escape and tries
- Subsystem: copy protection
- Proof: `ov1:B466` (file `0x386..0x5B3`); crack `eb 06` at file `0x516`; Escape → `017f:36ED` returns 0 → try burnt (file `0x4E3`); 3 burnt tries → result 0 → `exit(2)` at `ov1:B1B9`; chani L3629–3708, slice 79
- Observed: shipped (cracked) copy accepts any typed answer incl. empty Enter; 3× Escape exits the game; uncracked: 3 wrong tries exit
- Test vector: Escape ×1 → accepted immediately, question closes, ritual ran (never exits); empty Enter → accepted, ritual ran
- Decision: fixed
- Rationale: any typed answer matches (as shipped); Escape accepts immediately and closes the question (no tries burnt, never exits)
- Owner discussion: 2026-12-18, any answer matches; Escape accepts and closes, never exits (design Decision 4)
- Tests: `QuestionScreenTest` (`qBoot02EmptyEnterAcceptedAndRitualRan`, `qBoot02EscapeAcceptsImmediately`, `qBoot02AnyAnswerAccepted`)
- Status: decided

### Q-BOOT-03 Archive-name decrypt ritual on success
- Subsystem: copy protection
- Proof: file `0x51E..0x59B`: key `DS:6444` XOR `0x47` → "kenny", names `DS:6420[0..6]` XOR key with lengths `DS:644A` (5,5,5,4,6,5,4, no wrap), key wiped `0xEA`, first six names get `'m'` (VGA)
- Observed: DS after boot: names `mnego mrace mglad mmap mnaval minit batl`, `DS:6444..6448 = EA×5` (`captures/slice67/after-init.bin`)
- Test vector: DS bytes above
- Decision: faithful
- Rationale: DS parity; invisible to the player
- Owner discussion: 2026-12-18, faithful
- Tests: `CopyProtectionTest.qBoot03RitualDecryptsNamesWithVgaPrefix`, `CopyProtectionTest.qBoot03RitualUsesEPrefixWhenNotVga`, `FullDataTest.qBoot03RitualOnRealDgroup`; `BootStateTest.dsAndRngAtHandoff`
- Status: decided

### Q-BOOT-04 Key during the legend flushes remaining lines instantly
- Subsystem: attract
- Proof: loop file `0x6F0..0x73E`: after `si = -1` the per-line wait is skipped but lines keep drawing; then the "400 years" box lands over ROMULUS + full legend
- Observed: INFERRED from code, no capture
- Test vector: key at legend line 2 → all 8 lines drawn in the same tick, box at that tick
- Decision: faithful
- Rationale: matches original code path
- Owner discussion: 2026-12-18, faithful
- Tests: `AttractTest.qBoot04KeyDuringLegendDrawsRemainingLinesAtOnce`
- Status: decided

### Q-BOOT-05 What skips the attract
- Subsystem: attract / input
- Proof: every attract wait polls only `017f:03AA` (BIOS ASCII); `ov1:B8B7` = cycle + `03AA`
- Observed: ASCII keys (letters, digits, Space, Enter, Esc, Insert→`0x10`) skip; arrows, F-keys, modifiers, Ctrl+S, mouse clicks do not
- Test vector: Up arrow during step 1 → no skip; mouse click during step 1 → skip
- Decision: fixed
- Rationale: ASCII keys skip as original; additionally a mouse click (desktop/web) or tap (mobile) skips, injected as Enter from pointer press in attract contexts. Non-ASCII keys (arrows, F-keys) still don't skip
- Owner discussion: 2026-12-18, FIXED: click/tap also skip
- Tests: `ActionInjectorTest.qBoot05ClickSkipsInAttract`, `qBoot05ArrowDoesNotSkipInAttract`, `qBoot05ClickIsPlainButtonOutsideAttract`; `GameMachineTest.qBoot05ClickSkipsInAttractNotInCopyProtection`; `AttractTest.qBoot05ArrowDoesNotSkipClickDoes`
- Status: decided

### Q-BOOT-06 BIOS type-ahead buffer
- Subsystem: input / keyboard
- Proof: `017f:03AA` consumes one buffered key per poll; BIOS buffer 15 keys (standard BIOS, UNVERIFIED in chani)
- Observed: keys typed during the question beyond Enter skip attract steps
- Test vector: `"ab\r"` then 2 buffered keys → step 1 (ROMULUS) and step 5 (box wait) skipped in the same tick; 16th key dropped
- Decision: faithful
- Rationale: capacity 15, overflow dropped
- Owner discussion: 2026-12-18, faithful
- Tests: `PcKeyboardTest.qBoot06BufferKeeps15AndDropsOverflow`, `AttractTest.qBoot06TypeAheadSkipsRomulusAndBox`
- Status: decided

### Q-BOOT-07 `elapsed()` returns `0xFFFF` when the tick high word changed
- Subsystem: timer
- Proof: `017f:0183` (`sub dx,[slot+2]; sbb ax,[slot]`)
- Observed: any wait ends early if `DS:0042` crosses a 65,536-tick boundary (every ~15 min, e.g. idling at the question)
- Test vector: slot `0x0000FFF0`, now `0x00010000` → `0xFFFF`
- Decision: faithful
- Rationale: rare, harmless, keeps timer semantics exact
- Owner discussion: 2026-12-18, faithful
- Tests: `PcTimerTest.qBoot07ElapsedIsFfffWhenHighWordChanged`
- Status: decided

### Q-BOOT-08 Draw/IO latency (host timing)
- Subsystem: timing
- Proof: live 2026-12-08: TITLE at +2669 vs threshold 2664, "400 years" at +6207 vs 6192 (chani L4296–4301)
- Observed: 1990 hardware/Spice86 spend ticks drawing
- Test vector: port timeline hits exact thresholds (ROMULUS 0, TITLE 2664, box 6192, handoff 6912)
- Decision: deterministic-default
- Rationale: drawing costs 0 ticks; host-dependent in the original
- Owner discussion: 2026-12-18, deterministic default 0 ticks
- Tests: `AttractTest.qBoot08NoKeyTimeline`, `FullDataTest.bootInitMatchesSlice67` (slice 67's last palette step is 1 tick later than the port's); `BootEndToEndTest.noKeyReachesStubAtT0Plus6912`
- Status: decided

### Q-BOOT-09 DAC entries 250..255
- Subsystem: display
- Proof: `017f:9772` installs 256 entries from the 750-byte CMAP buffer (+18 heap bytes) (chani L4173–4175)
- Observed: host/heap dependent
- Test vector: DAC 250..255 = 0
- Decision: deterministic-default
- Rationale: 0 (black); never seen drawn
- Owner discussion: 2026-12-18, deterministic default 0
- Tests: `DisplayTest.qBoot09Dac250To255AreZeroAfterCmap`
- Status: decided

### Q-BOOT-10 `ov1:B397` fleet→army: last non-zero ship type wins; 16-bit product truncates before 8000 clamp
- Subsystem: new-game init
- Proof: file `0x2B7..0x382` (`mul di` low word, `cmp ax,1F40h`)
- Observed: unreachable with shipped fleets 3..5
- Test vector: synthetic k1=50, k2=10 galleons → infantry from k2 only (2000, crew 200); k2=328 → truncated product
- Decision: faithful
- Rationale: unreachable with shipped data; keeps DS parity
- Owner discussion: 2026-12-18, faithful
- Tests: `InitTest.qBoot10LastNonZeroShipTypeWins`, `InitTest.qBoot10ProductTruncatesBeforeClamp`; full data `FullDataTest.foreignFleetsOnRealDgroup`, `FullDataTest.bootInitMatchesSlice67`
- Status: decided

### Q-BOOT-11 Pointer move while hidden is ignored
- Subsystem: mouse / cursor
- Proof: `017f:1BE6` returns at once when `DS:0686 == 0` (x/y not updated)
- Observed: pointer reappears at its old place (visible in Plan 3)
- Test vector: hide, move to (10,10), show → drawn at old x/y
- Decision: faithful
- Rationale: original cursor behaviour
- Owner discussion: 2026-12-18, faithful
- Tests: `PointerTest.qBoot11MoveWhileHiddenIsIgnored`
- Status: decided

### Q-BOOT-12 Seed from BIOS ticks since midnight
- Subsystem: RNG / startup
- Proof: `017f:075A` at `017f:07A8`: `INT 1Ah` CX→`DS:00C8`, DX→`DS:00CA` (chani L1131–1138)
- Observed: sessions differ; Spice86 boots gave (0,3) and (0,4)
- Test vector: `biosTicks=4` → `next(66) == 65`, state `(0x1B0F, 0xE6F9)`; `biosTicks=3` → `next(66) == 53`
- Decision: faithful
- Rationale: seed from host local time (ticks since midnight); `--seed` CLI / debug pin for reproducible runs
- Owner discussion: 2026-12-18, decided by design (RNG section)
- Tests: `GameMachineTest.qBoot12SeedFromBiosTicks4`, `qBoot12SeedFromBiosTicks3`, `qBoot12SeedSplitsHighAndLowWords`, `qBoot12BiosTicksFromLocalTime`; `DataDirArgTest.parsesSeedAndNoMouse`, `DataDirArgTest.seedDefaultsToLocalTime`
- Status: decided

## Pending

Stubs from design candidates. No decision yet; complete the entry with the owner before the subsystem is implemented.

### Plan 3 (strategic map, End Turn, save)

#### Q-GFX-01 Picture-cache last-pixel corruption `(319,199)`
- Subsystem: picture cache
- Status: pending (Plan 3)

#### Q-TURN-01 Lost-province popularity +25%
- Subsystem: End Turn
- Status: pending (Plan 3)

#### Q-TURN-02 Tribute `+30` overwrite
- Subsystem: End Turn
- Status: pending (Plan 3)

#### Q-TURN-03 `DS:C092` counter
- Subsystem: End Turn
- Status: pending (Plan 3)

#### Q-TURN-04 Rank-8 event 2 out-of-bounds read
- Subsystem: End Turn
- Status: pending (Plan 3)

#### Q-TURN-05 Year 0 AD
- Subsystem: End Turn
- Status: pending (Plan 3)

#### Q-NAVAL-01 Naval disband flag
- Subsystem: fleets
- Status: pending (Plan 3)

#### Q-SAVE-01 Unsaved fields (`DS:3D9C`, RNG, `DS:800D`, cats 10..12, fleet slot 6)
- Subsystem: save/load
- Status: pending (Plan 3)

### Plan 4 (battles, arena, race, gallery)

#### Q-LAND-01 THE ELEPHANT BUG: panic-test side
- Subsystem: land battle
- Status: pending (Plan 4)

#### Q-LAND-02 1-wide unit stale second front cell
- Subsystem: land battle
- Note: host/uninitialised state; candidate `deterministic-default` (Python oracle value)
- Status: pending (Plan 4)

#### Q-LAND-03 Ghost / stale slots
- Subsystem: land battle
- Status: pending (Plan 4)

#### Q-ARENA-01 Escape-training status
- Subsystem: arena
- Status: pending (Plan 4)

#### Q-ARENA-02 Cat/status edge cases
- Subsystem: arena / gladiators
- Status: pending (Plan 4)

#### Q-RACE-01 Contact-table overflow / rect-5 spill
- Subsystem: chariot race
- Status: pending (Plan 4)

#### Q-RACE-02 Wreck/lash
- Subsystem: chariot race
- Status: pending (Plan 4)

#### Q-RACE-03 Race `DS:CBAA`
- Subsystem: chariot race
- Note: uninitialised state; candidate `deterministic-default` (Python oracle value)
- Status: pending (Plan 4)

#### Q-NAVAL-02 Sea pass rate
- Subsystem: naval battle
- Note: host timing; candidate `deterministic-default` (one sea pass per PIT tick)
- Status: pending (Plan 4)

#### Q-GALLERY-01 Pawing wait
- Subsystem: gallery (Cleopatra)
- Note: host timing; candidate `deterministic-default`
- Status: pending (Plan 4)

#### Q-GALLERY-02 Barge-blink exit
- Subsystem: gallery (Cleopatra)
- Note: unknown input (key vs click), not host timing; record default explicitly
- Status: pending (Plan 4)

#### Q-GALLERY-03 Parade wait
- Subsystem: gallery
- Note: host timing; candidate `deterministic-default`
- Status: pending (Plan 4)

#### Q-GALLERY-04 Medics wait
- Subsystem: gallery
- Note: host timing; candidate `deterministic-default`
- Status: pending (Plan 4)

### Plan 5 (audio)

#### Q-AUDIO-01 Driver out-of-bounds reads (speaker note 96, AdLib notes 97..127, Tandy CN4B program 49)
- Subsystem: audio
- Status: pending (Plan 5)

#### Q-AUDIO-02 Tandy latch bug
- Subsystem: audio
- Status: pending (Plan 5)

#### Q-AUDIO-03 Roland `Dn` over-read and MPU `0x331` write
- Subsystem: audio
- Status: pending (Plan 5)
