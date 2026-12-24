# Quirk register

Every known bug/oddity of the original game and how the port handles it.
This file is the source of truth for tests and debug behaviour.

## How to use

- Default is `faithful`: reproduce the original, bug included.
- Decide each quirk with the owner, one at a time, **before** implementing its subsystem. Add/complete the entry first, then code.
- `Decision` is one of:
  - `faithful`: original behaviour.
  - `fixed`: corrected; `Rationale` says why and what changed.
  - `deterministic-default`: the original depends on host timing, uninitialised state, or a crash; the port picks one fixed value.
  - `not applicable`: the port does not have the part of the original the quirk is in.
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

## Strategic map (Plan 3a)

### Q-GFX-01 Picture-cache last-pixel corruption `(319,199)`
- Subsystem: picture cache
- Proof: `13F8` reads n packed bytes to offset n−1 of a 2n buffer; `88A7` expands in place (chani L3980–3989)
- Observed: last pixel = `table[table[hi] & 15]`, `hi` = nibble (318,199)
- Test vector: MAP.CBM (319,199) = 105, not 111 (`tools/mapview.py`, 64,000/64,000 vs `captures/slice3/map-275bc-raw.png`)
- Decision: faithful
- Rationale: visible in the original map; pixel parity with captures
- Owner discussion: 2026-12-19, faithful
- Tests: `StrategicDataTest.Q_GFX_01_mapLastPixel`
- Status: decided

### Q-MAP-01 Province outline flood `22EA` edges
- Subsystem: map redraw / province outlines
- Proof: listing `22EA`: scan stops at `x ≥ 319`, skips pops with `y ≥ 199`; `get_pixel 83BD` has no clip, row −1 aliases row 0 (`DS:AACE = 0`, map-new.bin); 500-point ring
- Observed: column 319 and row 199 never recoloured; above/below runs alternately enqueued
- Test vector: all 27 filled on MAP.CBM: counts `[328,207,259,276,285,68,111,127,166,192,140,148,517,179,161,268,207,172,157,126,316,64,90,481,147,346,411]`. A 4-connected fill differs for 1 (210), 2 (262), 16 (208), 17 (174), 18 (158), 19 (128). Max ring use 8, 10 reads at row −1
- Decision: faithful
- Rationale: outline pixels match the original; any linear offset ≥ 64,000 reads 0 (unreachable on MAP.CBM; deterministic default)
- Owner discussion: 2026-12-19, faithful
- Tests: `StrategicDataTest.Q_MAP_01_counts`
- Status: decided

### Q-MAP-02 Channel easter egg
- Subsystem: location map
- Proof: `6C67`: cell `0xFE` → `59D4(DS:[57BC])`, returns `0xFF`
- Observed: six map cells pop a box ("Gaul was divided into three parts…")
- Test vector: (52,76), (50,74), (51,75), (55,76) → `0xFE`; rect (60,70,258,128) via `panel.py`
- Decision: faithful
- Rationale: original content
- Owner discussion: 2026-12-19, faithful
- Tests: `MapBoxesTest.Q_MAP_02_easterEgg`
- Status: decided

### Q-MAP-03 A map redraw starts song 1 only if it is not current
- Subsystem: map redraw / music
- Proof: `494A` ends with `5D29(1)` (`4A13..4A16`), and `5D29` does nothing while `DS:3EEE` is already 1 (`5D39..5D3D`). So the tune starts again only if something stopped it (`5D20` writes `FF`) or played another song: opening a province (`0866`) or the date box (`0828`), a legion move onto land (`398F`; `397E..3984` skips it for a sea), a battle (`ov2:DF31`), a sea duel (`ov5:BD90`), the circus, the arena, Cleopatra's banquet (`62CF`, `6473`)
- Observed: the map tune runs on through "M", End Turn, fleet moves and a legion going aboard; it starts from the top after a province panel
- Test vector: boot, then two `494A` → songs `[1]`, not `[1, 1, 1]`; open and leave a province → `play(1)`, `stop`, `play(1)`
- Decision: faithful
- Rationale: original behaviour. First registered as "restarts on every redraw", which missed the check in `5D29`
- Owner discussion: 2026-12-19, faithful; correction accepted 2026-12-23
- Tests: `MapGoldenTest.Q_MAP_03_redrawsDoNotRestartTheSong`, `MapGoldenTest.Q_MAP_03_aProvincePanelRestartsTheSong`, `LegionFlowTest.moveWithinRome`, `PanelFlowTest.italiaContinueExits`, `NavalEndToEndTest.Q_NAVAL_05_zeroShipMaraudersFromMap`, `SongPathTest.aSongAlreadyPlayingIsNotStartedAgain`, `SongPathTest.aStopAllowsTheSameSongAgain`, `SongTourTest.endTurnAndRedrawKeepTheTune`, `SongTourTest.provincePanelAndBack`, `SongTourTest.loadingAGameRestartsOnlyThroughTheMap`
- Status: decided

### Q-MAP-04 Outlines skipped if `22CC` malloc (500×4) fails
- Subsystem: map redraw / province outlines
- Proof: `494A` branch on `22CC`
- Observed: host heap dependent
- Test vector: n/a
- Decision: deterministic-default
- Rationale: allocation never fails; outlines always drawn
- Owner discussion: 2026-12-19, deterministic default: never fails
- Tests: none (no failure path modelled)
- Status: decided

### Q-TURN-05 Year 0 AD
- Subsystem: date panel
- Proof: `4A24`: `itoa(abs(275−n))` + `" BC"` if `275−n > 0` else `" AD"` (chani L4031–4038)
- Observed: n = 275 → "0 AD"
- Test vector: `captures/slice3/end-turn-0ad.png`
- Decision: faithful
- Rationale: visible original text
- Owner discussion: 2026-12-19, faithful
- Tests: `MapGoldenTest.Q_TURN_05_zeroAd`
- Status: decided

### Q-MENU-01 Disabled items are pickable
- Subsystem: menu engine
- Proof: `54C8` / `552B` / `5593` never test the item flag
- Observed: a click or hotkey on a dimmed item runs it
- Test vector: 3b: Build Fleet dimmed but pickable in Alpes (p 11)
- Decision: faithful
- Rationale: original gameplay; callers guard where it matters
- Owner discussion: 2026-12-19, faithful
- Tests: `MenuTest.Q_MENU_01_disabledPickable`, `PanelGoldenTest.Q_MENU_01_buildFleetAlpes`
- Status: decided

### Q-INPUT-01 `066A` warps the pointer to a location anchor
- Subsystem: map input / pointer
- Proof: `494A(loc ≠ FF)` → `066A(DS:1AB8 + 4·loc)`; host pointers are absolute
- Observed: DOS mouse jumps
- Test vector: after `494A(0)`: `B6/B8` = (125,114) (map-new.bin)
- Decision: fixed
- Rationale: warp the game pointer only; the next host move wins; never warp the OS cursor
- Owner discussion: 2026-12-19, warp the game pointer only
- Tests: `MapGoldenTest.Q_INPUT_01_anchorWarp`
- Status: decided

### Q-INPUT-02 No-mouse virtual pointer
- Subsystem: map input / no-mouse mode
- Proof: `3603` (listing)
- Observed: 8 px per `elapsed0 ≥ 2` (1 px with Ctrl or ScrollLock, `A4 & 0x14`); Space/Insert = left, Enter/'+' = right; `A5 == 0` → `A2 ^= A3`
- Test vector: from (125,114) hold Right 4 ticks → x 141 (2 steps); owner capture C-6 confirms cadence
- Limits: a held Space repeats, and each repeat is a buffered key and a new click, as in DOS. In the gladiator show it may so run through the boxes, cards and menus and buy both men
- Decision: faithful
- Rationale: no-mouse mode only
- Owner discussion: 2026-12-19, faithful
- Tests: `MapInputTest.Q_INPUT_02_noMouse`
- Status: decided

### Q-INPUT-03 Right click on touch
- Subsystem: UI input (modern layer)
- Proof: n/a (modern layer)
- Observed: the map needs right click (local legions, `08EF`)
- Test vector: long-press ≥ 500 ms → `PointerButton(2)` press+release
- Decision: fixed
- Rationale: touch has no right button; long-press + one-shot "Right click" touch toggle
- Owner discussion: 2026-12-19, long-press + one-shot toggle
- Tests: `GameSessionTest.Q_INPUT_03_longPressRightClick`
- Status: decided

### Q-INPUT-04 Taps shorter than a tick
- Subsystem: map input / event queue
- Proof: `359B` samples `DS:00B2` once per poll
- Observed: DOS could miss a sub-poll click
- Test vector: press+release in one host frame → down on tick 1, up on tick 2
- Limits: the chariot race's track reads the buttons and held keys once a frame of 7 ticks, as DOS does (`ov4:CECC`), so a lash or whip press shorter than a frame can be missed there. The gallery and the parades do count short taps (`Q-GALLERY-01`, `Q-GALLERY-03`)
- Decision: deterministic-default
- Rationale: never drop (already the queue's behaviour)
- Owner discussion: 2026-12-19, never drop
- Tests: `ReplayTest.Q_INPUT_04_tapNeverDropped`, `MapInputTest.Q_INPUT_04`, `GalleryParadeTest.Q_INPUT_04_aOneTickTapEndsTheGalleryAndTheParades`, `GalleryParadeTest.Q_INPUT_04_aHeldClickEndsTheSceneOnTheSameTick`, `GalleryParadeTest.Q_INPUT_04_theOpeningClickIsNotATap`, `GalleryParadeTest.Q_INPUT_04_aTapWithoutAMouseDriverIsNoTap`, `RaceInputTest.Q_INPUT_04_oneTouchTapEndsTheGalleryAndTheParade`
- Status: decided

### Q-INPUT-05 Touch buttons beside the picture
- Subsystem: UI input (modern layer), chariot race and gladiator show
- Proof: n/a (modern layer)
- Observed: in landscape, rows of touch buttons cover the lower part of the picture
- Test vector: window 640x360 dp → bars of 80 dp, all buttons, Help and Settings too, beside the picture, labels at 14 sp; 640x343 → the same columns above a row of Help and Settings; 360x640 → rows
- Differs from DOS: (1) The buttons stand in two columns, in the bars left and right of the picture, when each bar is at least 76 dp wide, every label fits on one line at 14, 13 or 12 sp (one size for all), and the longer column fits with each button at least 48 dp high. Help and Settings stand under the right column, in its bar, where all six buttons fit there (window height 344 dp, 392 at the font scale of 2) and "Settings" fits on its line; else in their row at the bottom right, the columns above it (from 288 dp, 328 at the font scale of 2). Without room for columns all stand in rows, Help and Settings at the bottom right. In the race before the track, and where there are no touch buttons (Mac, desktop browsers), Help and Settings keep their row over the picture. (2) The race has columns from the start of the track on; before it Cancel stands alone in the centred row. In the gladiator show Cancel stands in the left column from the title on, or in a left-aligned row, so that it covers no item of the training menu, where a tap on it loses the man (`Q-ARENA-01`). (3) A touch between the buttons of a column goes no further, and in the gladiator show neither does one between the buttons in rows: it would drag, close a box or vote. In the race's rows it reaches the picture. (4) In the race and the gladiator show there is no Debug button beside Help and Settings: the Settings panel has it, "Close debug" while the debug panel is open. F12 works everywhere
- Decision: fixed
- Rationale: the buttons must cover neither the picture nor a menu where there is room beside it, and be large enough for a finger; the bars for health, speed and chariot are at the bottom of the picture, where the Help row covered them
- Owner discussion: 2026-12-22, side columns approved for the race and the gladiator show; 2026-12-23, Debug behind Settings there, Help and Settings always at the bottom right; 2026-12-23, Debug beside the touch switch, so that the volume slider shows whole at 640x360; 2026-12-24, neither switch nor slider any more: the device decides on the touch buttons
- Tests: `TouchControlsLayoutTest.sideColumnsLeaveThePictureFree`, `TouchControlsLayoutTest.columnLabelsFitOnOneLine`, `TouchControlsLayoutTest.aLabelTooWideForTheColumnKeepsTheRows`, `TouchControlsLayoutTest.columnsNeedTheirWholeHeightAboveTheHelpRow`, `TouchControlsLayoutTest.shellButtonsStandInTheBarWhereAllSixFit`, `TouchControlsLayoutTest.aSettingsLabelTooWideForTheBarKeepsTheHelpRow`, `TouchControlsLayoutTest.onlyTheRaceAndTheArenaHideDebug`, `TouchControlsLayoutTest.portraitKeepsTheRows`, `ShellWiringTest.debugOpensThroughSettings`, `ShellWiringTest.debugShowsWholeInTheRaceAndTheArena`, `ShellWiringTest.settingsStandAboveAnOpenHelp`, `ShellWiringTest.f12OpensDebugInTheRaceAndTheArena`, `RaceInputTest.aTapInAColumnGapReachesNothing`, `ArenaInputTest.aTapInAGapReachesNothing`, `ArenaInputTest.Q_ARENA_01_cancelLeavesTheTrainingMenuFree`
- Status: decided

### Q-INPUT-06 What is held as the battle's command bar opens
- Subsystem: map input / land battle's command bar (`ov2:D0F2..D197`)
- Proof: `ov2:D0F2` opens the bar on a press count of either button, or on Space, Enter, `+` (`2Bh`) or `10h` in the type-ahead, and clears only the type-ahead. `ov2:D198` polls the buttons and `359B` takes a button that is down as a click, also one pressed long before
- Observed: a button held from the fanfare on works in the bar on the tick it opens: over "Retreat" the retreat box comes at once. The fanfare is long (`Q-AUDIO-06`), so such a press is easily made
- Test vector: Alpes, button down over Retreat from tick 100 of the fanfare on (which ends it), Space → the bar opens and waits 60 ticks; let go → it waits; a new press → the retreat box
- Differs from DOS: (1) A mouse button, finger or key that is down as the bar opens does nothing in it until it is let go and pressed again. This goes for every opening in the battle: a press held on a cohort opens the bar, but no longer takes the cohort in the same go. (2) With `--no-mouse` an arrow held as the bar opens no longer moves the pointer there, and a held Space, the button there, no longer clicks: both must be pressed again. (3) Input that comes in the same tick as the one that opens the bar, but after it, is dropped
- Decision: fixed
- Rationale: a press made before the bar could be seen must not order a retreat
- Owner discussion: 2026-12-23, approved
- Tests: `LandBattleFlowTest.Q_INPUT_06_aButtonHeldSinceTheFanfareDoesNothingInTheBar`, `BattleInputTest.Q_INPUT_06_whatIsHeldSinceTheFanfareDoesNothingInTheBar`, `BattleInputTest.Q_INPUT_06_aSecondFingerHeldSinceTheFanfareDoesNothingInTheBar`, `BattleInputTest.Q_INPUT_06_aPauseDoesNotPressWhatIsHeldAgain`, `BattleInputTest.Q_INPUT_06_withoutAMouseHeldKeysDoNothingInTheBar`
- Status: decided

### Q-EXIT-01 Quit to DOS / loss / victory end the program
- Subsystem: map loop / exit
- Proof: `0EE7(0)` exit after loop
- Observed: process exits
- Test vector: `strategicLoop` returns `MapOutcome.Quit` / `Fallen` / `Victory`
- Decision: fixed
- Rationale: no process exit; shell end overlay with "Restart" (fresh boot) and "Close" (desktop)
- Owner discussion: 2026-12-19, shell end overlay
- Tests: `GameSessionTest.Q_EXIT_01_gameOverStopsTicks`, `GameSessionTest.Q_EXIT_01_ticksStopMidFrameWhenTheScriptEnds`, `GameSessionTest.Q_EXIT_01_hostInputDroppedAfterGameOver`
- Status: decided

### D-1 Dead `GameScheduler` input API
- Subsystem: scheduler (port, not original)
- Proof: Plan 2 final review
- Observed: `GameInput`, `submit`, `awaitInput`, `isWaitingForInput`; `submit` bypasses one-event-per-tick
- Test vector: n/a (`SchedulerTest` only)
- Decision: fixed
- Rationale: removed; frozen-interface exception
- Owner discussion: 2026-12-19, remove
- Tests: `SchedulerTest` (input-API tests removed with it)
- Status: decided

## City screen, lists, money (Plan 3b)

### Q-PANEL-01 Banner RNG on each province panel open
- Subsystem: city banner `708A`
- Proof: `70BA`: `rand(100)` always for p ≠ 0; `rand(4)` when `DS:58A6[p] ≤ r` (sky)
- Observed: the RNG stream depends on how often panels are opened; Italia (`p = 0`, `ROME.CBM`) draws none
- Test vector: 0.CSV (`RNG 1B0F/E6F9`), Gaul: `rand(100) = 49 ≥ 40`, `rand(4) = 2` → `sky2.cbm`, `negbgB.cbm`, `negfgD.cbm`; RNG after = `F729/75A9` (gaul.bin)
- Decision: faithful
- Rationale: RNG stream parity with the original; replays stay deterministic via `m.rng`
- Owner discussion: 2026-12-20, Recommend value
- Tests: `PanelGoldenTest.Q_PANEL_01_gaulBannerRng`
- Status: decided

### Q-PANEL-02 Courage word index past the table
- Subsystem: city screen state block `6F0C` / legion list `3DB7`
- Proof: `6F0C`: `DS:7486[u8 +0x0E / 25]`; `3DB7` mode ≠ 0: `7486[u8 legion +0x0B / 25]`; `[4]` = ptr `0x007C`
- Observed: courage 100 prints the bytes at `DS:007C` (map-new.bin: ten `0xFF`, then `0x06`)
- Test vector: province `+0x0E` is never written directly (reads in MAIN at `443F`, `4696`, `4F12`, `4FFD`, `6FE7`, `7C2E` and in overlays at ovl0:`0313`, ov2:`DF7D`, ov5:`B1AE`, `B21C`); max 90 in NEWGAME and 0/1/2.CSV, so it is unreachable without a debug edit
- Decision: faithful
- Rationale: read `ptrStr(0x7486, 4)`; no clamp
- Owner discussion: 2026-12-20, Recommend value
- Tests: `CityScreenTest.Q_PANEL_02_courageIndex4`, `LegionFlowTest.Q_PANEL_02_legionCourageIndex4` (`3DB7` mode ≠ 0 via `3CB0`)
- Status: decided

### Q-PANEL-03 Banner skipped if MNEGO fails to open
- Subsystem: city banner `708A`
- Proof: `708A`: `00F7B(7, buf)` fails → nothing drawn, not even `71BB`
- Observed: depends on the floppy/host
- Test vector: n/a
- Decision: deterministic-default
- Rationale: never fails; a missing MNEGO is a load error, as for MMAP
- Owner discussion: 2026-12-20, Recommend value
- Tests: none (no failure path modelled)
- Status: decided

### Q-PANEL-04 Plunder with nothing to plunder still punishes
- Subsystem: Plunder `6DB2`
- Proof: `6DE5..6E44`: popularity and unrest change before `t == 0` is tested
- Observed: "There's nothing to plunder" after the yes, with popularity halved or quartered
- Test vector: status 1, popularity 100, unrest 40, plunder 0 → popularity 50, unrest 80, treasury unchanged, box `DS:5834`
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value
- Tests: `MoneyTest.Q_PANEL_04_plunderNothing`
- Status: decided

### Q-PANEL-05 Hold Games affordability
- Subsystem: Provincial Hold Games `3342`
- Proof: `3342`: only `15D4[0] = 15` is checked before the menu; a pick costing more than the treasury → box `[15D8]`, return
- Observed: an unaffordable pick closes the Games menu instead of letting you choose again
- Test vector: treasury 20, pick Gladiator (30) → box "You don't have enough Talents\nfor such a spectacle", no state change, back in the panel
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value
- Tests: `PanelFlowTest.Q_PANEL_05_unaffordablePick`
- Status: decided

### Q-PANEL-06 Plunder's "no legion" box suppressed after an earlier plunder attempt
- Subsystem: province panel loop `6CB8` / Plunder `6DB2`
- Proof: `6CB8` keeps `[bp-8]` for the whole panel: 0 at `6CE2`, `FFFF` at `6EA1` once a legion was found; the box at `6EA6` shows only while it is 0
- Observed: after a plunder attempt with a legion, a later attempt in the same panel with no legion shows no box, just unlights the item; reachable once a legion command (3c) moves the legion and returns 0
- Test vector: 0.CSV, legion 0 poked to loc 4; Gaul, 'p', 'n'; a `legionCommand` that moves legion 0 to loc 8 and returns false; 'p' → no box, item 1 unlit
- Decision: faithful
- Rationale: found in pre-flight; faithful is the Decisions default
- Owner discussion: 2026-12-20, pre-flight, faithful by default
- Tests: `PanelFlowTest.Q_PANEL_06_plunderFlagSticks`
- Status: decided

### Q-TEXT-01 "Provincal Games" [sic]
- Subsystem: Provincial Hold Games `3342`
- Proof: `DS:15B0` title string (map-new.bin)
- Observed: typo in the shipped title
- Test vector: title text == "Provincal Games"
- Decision: faithful
- Rationale: keep as shipped; runtime strings come from the DGROUP
- Owner discussion: 2026-12-20, Recommend value
- Tests: `PanelFlowTest.Q_TEXT_01_provincalGames`
- Status: decided

### Q-TOUCH-01 L / P touch buttons
- Subsystem: touch overlay (modern layer)
- Proof: n/a (modern layer)
- Observed: touch players reach the lists only through the panel item "See Province List"
- Test vector: `overlayActions(StrategicMap)` unchanged
- Decision: faithful
- Rationale: no new buttons in 3b. The touch overlay is context-blind, so a P button would also send 'P' (Plunder) inside a panel. Revisit when panels get their own `InputContext` (Plan 6/7)
- Owner discussion: 2026-12-20, Recommend value
- Tests: `OverlayStateTest.Q_TOUCH_01_noListButtons`
- Status: decided

## Legions and fleets (Plan 3c)

### Q-LEGION-01 Strengthen cost truncates
- Subsystem: Strengthen `453B`
- Proof: `46CD..46E7`: `treasury −= (added·cost) / full` (u32, `9D04` then `A048`)
- Observed: small reinforcements are free
- Test vector: type 0 (cap 4200/0, cost 20), inf 4000, province manpower 5000, treasury 20 → inf 4200, treasury 20 (200·20/4200 = 0); inf 200, same otherwise → inf 4200, manpower 1000, treasury 1 (4000·20/4200 = 80000/4200 = 19; a 16-bit product gives 14464/4200 = 3, divide-first gives 0). Caps `1AAC[0]` 4200, `1AB2[0]` 0, cost `1EC8[0]` 20; cost ≤ treasury (`45B5`) so avail = manpower
- Decision: faithful
- Rationale: original gameplay; the u32 multiply-then-divide order is kept
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `LegionRulesTest.Q_LEGION_01_freeReinforcement`
- Status: decided

### Q-LEGION-02 Fallen commanders revived
- Subsystem: commander pick for Raise `477C`
- Proof: `477C..47A6`: no commander with state 1 → every state ≠ 0 (incl. 2 = fallen) becomes 1 and joins the list
- Observed: a dead general can command a new legion
- Test vector: all 24 states 2 except c 0 = 0, seed `1B0F/E6F9` → free list c 1..23 (all revived to 1), `rand(23)` = 11 → the new legion's commander is 12, state(12) 0; the other 22 are 1, c 0 stays 0. Proven in `slice23/garrison-lost` (3d turn model)
- Decision: faithful
- Rationale: original gameplay; RNG stream parity via `m.rng`
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `LegionRulesTest.Q_LEGION_02_fallenRevived`
- Status: decided

### Q-MOVE-01 Moved before the fight
- Subsystem: Move a legion `382A` / Move a fleet `2B40`
- Proof: `3987`: legion `+0E = 1` before `4B3F`/`5F82`; `2C05`: fleet `+08 = 1` before `4ADA`/`B0E0`; `2B40` sets `[bp-4] = sea` whatever the outcome
- Observed: a repelled legion/fleet has still acted; the pointer warps to the clicked sea even when the fleet stays
- Test vector: 0.CSV fleet 0 at 33 → sea 30 (fleet 3 there), `seaDuel` 0 → fleet 0 loc 33, status 1, pointer at `anchor(30)`
- Decision: faithful
- Rationale: original gameplay; also makes the hook defaults (`landBattle` false, `seaDuel` 0, `parley` 0) safe until Plan 4 / 3e
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `LegionFlowTest.Q_MOVE_01_movedBeforeFight`, `FleetFlowTest.Q_MOVE_01_fleetMovedAndWarped`
- Status: decided

### Q-FLEET-01 Dead slot keeps its ships
- Subsystem: Build Fleet `2458`
- Proof: `257B..258D` reads the slot's ships as "old"; `2642`: a new fleet comes alive when Σships ≠ 0, with no purchase needed; `5244`'s nowhere-to-retreat path `52FE` sets `+08` = FF and keeps the ships (`captures/slice21/cross2`: `+08` FF with 11 ships); storm loss `1F34..2155` (`2089`): `x = (n·pct and 0xFFFF)/100`, 1 → 2, pct ≤ 19
- Observed: rebuilding in a slot left dead with ships (`5244` nowhere-to-retreat `52FE` writes only `+08`; duels) revives them; a storm never empties a kind (pct ≤ 19)
- Test vector: fleet 0 alive at 33 (not Italia's sea 32), fleet 1 dead with ships 5/0/0, fleet 2 dead, rank 4 (`5968[4]` = 2 > count 1; at rank 2 gate 5 refuses with `1244`) → `shipyard(0)` = `Open(1, false)`; Continue → fleet 1 alive, status 2, ships 5/0/0, loc `coast(0)` = 32, home 0, treasury unchanged
- Decision: faithful
- Rationale: original gameplay; the slot is reached through `5244` and duels (3d), never through a storm
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `SeaRulesTest.Q_FLEET_01_deadSlotShips`, `RandomEventTest.Q_FLEET_01_stormNeverSinks` (`stormLoss(n, pct)` < n for n 1..65535, pct 0..19)
- Status: decided

### Q-FLEET-02 Reinforcing keeps men per ship
- Subsystem: Build Fleet `2458`
- Proof: `2667..2677` only sets `+08 = 2`; `+0A` is written only by `3AE4`/`531F`
- Observed: the fleet's `+0A` is stale after buying ships
- Test vector: 2.CSV fleet 0 (`+0A` as loaded), buy 1 trireme → `+0A` unchanged
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `FleetFlowTest.Q_FLEET_02_menPerShipStale`
- Status: decided

### Q-FLEET-03 Marauding Fleet with zero ships
- Subsystem: army → fleet `531F`
- Proof: `531F`: men = 8·elephants + 4·cavalry + infantry (`5339..5349`, army `+0A`/`+04`/`+06`); q = men / `8EDE[kind]` (50/100/200, `rand(3)`, `5353..535B`); ships = q + q/8 (`535D..5363`); men < `8EDE[kind]` → ships 0, then `+0A` = men / ships divides by zero at `53AF`
- Observed: the original crashes (DOS divide error) (inferred, listing; no capture)
- Test vector: army with inf 40, cav 0, elephants 0, `rand(3)` = 0 → ships 0; inf 10, cav 5, elephants 2, `rand(3)` = 0 → men 46 → ships 0 (swapped cav/inf weights give 61 → 1 ship), `+0A` = 0, no crash
- Decision: deterministic-default
- Rationale: ships 0, `+0A` = 0, no crash. The original crashes, so any value is a choice; 0 keeps the slot dead-looking and the duel hook sees no ships
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `SeaRulesTest.Q_FLEET_03_zeroShips`
- Status: decided

### Q-FLEET-04 A foreign navy hides a Roman fleet
- Subsystem: map sea click `08C9`
- Proof: `0892..08C7`: a sea click takes the last alive slot 0..5 at that sea; slot ≥ 3 → name box
- Observed: clicking a sea shared with a foreign fleet never selects the Roman fleet
- Test vector: fleet 0 and fleet 3 both at 33, click `anchor(33)` → name box, no `fleet` hook call (3a code, test only)
- Decision: faithful
- Rationale: original gameplay; 3a code already behaves this way
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `FleetFlowTest.Q_FLEET_04_navyHidesFleet`
- Status: decided

### Q-NAVAL-01 Naval disband flag
- Subsystem: legion disband `4816` / boarding `382A` / fleet move `2B40`
- Proof: `4816` sets legion type/loc FF and frees the commander, but leaves fleet `+09` and legion `+11`; `382A` boards only `+09 == FF` (`38AC`); `2C3D..2C49` writes `+0C` of the legion in `+09`
- Observed: after a legion aboard is lost the fleet cannot take another legion, and fleet moves write the dead legion's loc. A new legion in that slot is taken to sea with the fleet though its `+11` is FF; when it lands, `39FF..3A09` writes FF to `DS:1D0B` (0C * FF + 1117), a stray byte in the game's texts
- Test vector: fleet 0 `+09` = 1, legion 1 disbanded, fleet 0 moves 33 → 32 → legion 1 `+0C` = 32, type still FF; Narbonensis legion → fleet 0 not offered (no offset mark). Proven `slice32/sunk`
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `SeaRulesTest.Q_NAVAL_01_staleLegion`, `SeaRulesTest.Q_NAVAL_01_deadLegionRidesAlong`, `FleetFlowTest.Q_NAVAL_01_noBoarding`
- Status: decided

## End Turn (Plan 3d)

### Q-TURN-01 Lost-province popularity +25%
- Subsystem: End Turn revolt `0D13` / army takeover `4F27`
- Proof: `5175..51A4`: `517A` writes status `+19` = 0, then `5183..51A4` computes `pop = (5 − status)·pop·25/100` (`imul bx`, `imul cx`, `cwd`/`idiv 100`, byte store `mov [634Eh], al`) with status already 0; revolt `0D38..0D59` runs the same code before the status write
- Observed: an army taking a province raises popularity by 25% (×125/100) and can store above the 100 cap; a revolt in a status-4 province quarters it
- Test vector: status 0: pop 80 → 100; pop 100 → 125 (a clamp to 100 gives 100); pop 3 → 3 (divide before the multiply by 5 gives 0); pop 255 → 62 (318 stored as a byte; a wider store gives 318). Status 4: pop 100 → 25. `captures/slice41/takeover`: pop 100 → 125
- Decision: faithful
- Rationale: original gameplay; the 16-bit multiply, signed divide and byte store are kept
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `TurnRulesTest.Q_TURN_01_losePopularity`, `TurnReplayTest.Q_TURN_01_takeover`
- Status: decided

### Q-TURN-02 Tribute `+30` overwrite
- Subsystem: End Turn province economy `0A7D`
- Proof: `0BE2..0BE5`: `+12 = 04FA(unrest, 30, 100)` when `+17 < rate`; `0BE8..0BF1` then overwrites `+12` with the rate-adjusted unrest `max([bp-1], 1)` computed from the old value
- Observed: over-taxing costs 15 popularity but adds no unrest
- Test vector: unrest 50, rate 4 (+20), tolerated 3, pop 40 → pop 25, unrest 70 (the +30 landing first gives 100)
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `TurnRulesTest.Q_TURN_02_tributeOverwrite`
- Status: decided

### Q-TURN-03 `DS:C092` counter
- Subsystem: End Turn step 11
- Proof: `0CE9..0CFC`: `bx = [bp-4]·32` with the province loop ended at 27, `mov al, [bx+5281h]` = `DS:55E1` = 108 (`'l'` of "Restless"), `add [C092h], ax` / `adc [C094h], dx`
- Observed: the career "talents in tribute" grows by 108 per turn, whatever the tribute
- Test vector: `C092` 0 → 108 (`captures/slice4` turn0 → turn1); `0x0000FFF0` → `0x0001005C` (a 16-bit add gives `0x0000005C`)
- Decision: faithful
- Rationale: original career text; the 32-bit carry is kept
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `TurnRulesTest.Q_TURN_03_tributeCounter`, `TurnRulesDataTest.slice4FirstTurn`
- Status: decided

### Q-TURN-04 Rank-8 Nero event out-of-bounds read
- Subsystem: random event 2 `1E98`
- Proof: `1F66..1F6E`: `bl = [5971h]` (rank), `shl bx, 1`, `push [bx+5974h]`: the *next* rank's name; rank 8 reads `DS:5984` = `0x654C` → "   Upon reaching manhood, the twins founded Rome on the banks\n"
- Observed: the box shows legend text and is wider than the screen
- Test vector: `captures/slice34/rank8` (rank 5 → 8 this turn, event 2): box text `"You discover Nero's fiddle in a junk shop\nand donate it to a museum.  The publicity\nwill help you reach    Upon reaching manhood, the twins founded Rome on the banks\n."` (bx = 2·rank: a byte index would read `DS:597C`)
- Decision: faithful
- Rationale: the text is the original's. Pixels outside 320×200 are clipped, as on VGA
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `TurnReplayTest.Q_TURN_04_rank8Text`, `StrategicEndToEndTest.rank8Victory`
- Status: decided

### Q-TURN-06 Ghost march
- Subsystem: foreign armies march `4F27` / land battle entry `ov2:DF24`
- Proof: `4F82` → `4FE5`: an army at loc 0 (Italia) clears `+08` and marches to `4F27`'s `[bp-0Ah]`, the previous move's dest (each call shares the frame); the first move of a turn reads what an interrupt left there. An ended army met by a legion: `ov2:DF24..DFAA` returns Rome won without a battle (`C0F8 += 1`, `C28C = legion +10`, army `+02..+0D` → `C29A..C2A5`)
- Observed: an army entering Italia vanishes and its ghost fights at the last dest
- Test vector: first move, no seam → dest 0x0FE2 = 4066, army `+01` = 0xE2 (byte), no hook call (`captures/slice38/first`); seam dest 30 → army `+01` 30, sea path; `captures/slice24/ghost` (legion, DFAA: no `landBattle` call for the ghost); `captures/slice37/ghost` (sea, 2 duels)
- Decision: deterministic-default
- Rationale: the original reads stack leftovers. The port uses the captured value / DX model, so a replay is deterministic. The march itself is faithful; the first-move dest defaults to 0x0FE2, the captured word, and the `ghostDest` seam reproduces other interrupt captures
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `ForeignArmiesTest.Q_TURN_06_ghostFirstMove`, `ForeignArmiesTest.Q_TURN_06_ghostSeam`, `ForeignArmiesTest.Q_TURN_06_dfaaCopy`, `ForeignArmiesTest.Q_TURN_06_ghostSeaFleet`, `TurnReplayTest.Q_TURN_06_ghostLegion`, `TurnReplayTest.Q_TURN_06_ghostFirst`, `TurnReplayTest.seaDuels` (37/ghost)
- Status: decided

### Q-TURN-07 Stale rebel slot
- Subsystem: rebels `4E2D`
- Proof: `4E4E`: with rebel slots 7..10 all busy, `mov di, [bp-6]` takes the DX the last call left (`4F32` wander 0, `4F7E` march loc, `51E6` 0 per fleet, `B0C2` 0 after outcomes 1/4, `481F` 0, `7350` FFFF after a takeover, `B06E` 0); `cmp di, 0Bh; jnb` → nothing for `≥ 11`
- Observed: a rebel army respawns in an active army's slot (0..10), overwriting it
- Test vector: slots 7..10 active, DX 5, seed `8534/CFFA` → army 5 refilled at 6, trace `["the stale slot 5", "rebels: army 5 in 6"]`; DX 0xFFFF → nothing, no draw (a signed compare would take slot −1); seam word 640 → nothing, no draw. `captures/slice24/stale-slot`, `slice39/march5`, `slice40/invasion`, slices 42–49, `slice71/wiped`
- Decision: deterministic-default
- Rationale: the original reads stack leftovers. The port uses the captured value / DX model, so a replay is deterministic. DX values `tools/turn.py` leaves unknown (after DFAA, after an outcome-2/3 duel) default to 0; B0C2 refused (0) leaves 1 with a mouse, 0 without (seam `refusedDx`; slices 45, 49); the `staleWord` / `refusedDx` seams reproduce interrupt captures
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `ForeignArmiesTest.Q_TURN_07_staleSlot`, `ForeignArmiesTest.Q_TURN_07_staleFFFF`, `ForeignArmiesTest.Q_TURN_07_staleWordSeam`, `TurnReplayTest.landArmies` (24/stale-slot, 39/march5, 40/invasion), `TurnReplayTest.seaDuels` (42–49), `ForeignArmiesTest.atSeaRefusedDx`, `TurnReplayTest.fullSingles` (71/wiped)
- Status: decided

### Q-TURN-08 Disease strikes legion slot 0's place
- Subsystem: random event 3 `1E98`
- Proof: `1F88..205B`: `rand(0)` (always 0) picks slot 0; every record 0..11 whose `+0C` equals slot 0's `+0C` loses inf/10, dead slots included; the name is `5222[slot0 +0C]`
- Observed: with slot 0 disbanded (`+0C` FF) the dead slots lose men and the text reads `ptr DS:5420` (province 13 `+14/+15`) (inferred, code-read; owner capture C-25)
- Test vector: legion 0 at 5 inf 1000, legion 3 at 5 inf 999, legion 2 at 7 inf 500 → 900, 900, 500 (`inf − inf/10`; `inf·9/10` gives 899 for 999), text names province 5, one draw. Slot 0 dead, legion 1 alive at 4, dead slot 5 inf 300 `+0C` FF → slot 5 inf 270, legion 1 unchanged, text from `ptr DS:5420`
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `RandomEventTest.Q_TURN_08_diseaseSlot0`, `RandomEventTest.Q_TURN_08_diseaseDeadSlot0`
- Status: decided

### Q-TURN-09 Governor's demand outlives a lost province
- Subsystem: games demands `21A4`
- Proof: `21A4`: `ED6 ≠ 0` keeps the governor box without checking that province's status
- Observed: "The governor of X requests…" for a province Rome lost
- Test vector: ED8 0, EDA FFFF, ED6 5, province 5 status 0, ED5 0 → one draw, governor text naming province 5, ED4/ED5 +5; `captures/slice36/lost` t37, t38: trace `["governor"]`
- Decision: faithful
- Rationale: original gameplay
- Owner discussion: 2026-12-20, Recommend value adopted
- Tests: `RandomEventTest.Q_TURN_09_lostProvinceDemand`, `TurnReplayTest.Q_TURN_09_governorKept`
- Status: decided

## Negotiation (Plan 3e)

### Q-NEGO-01 Scouts' report words past their tables
- Subsystem: scouts' report `7B56`
- Proof: `7BD1..7BE1` `5F52[u8 +18 / 40]` (8-bit `div`); `7BFB..7C14` `5F5A[((3·u16 +06 + u16 +04) and FFFF) / 2500]` (16-bit, unsigned `div cx`); `7C2E..7C3E` `5F62[u8 +0E / 25]` (8-bit `div`); tables of 4 words, adjacent (`5F52`, `5F5A`, `5F62`, `5F6A`)
- Observed: plunder 160..255 reads the army words. Aegyptus (`+18` = 200 → index 5 = `5F5A[1]`) reads "The wealth of Aegyptus is ordinary" (`captures/slice20/screens/19-aegyptus-scouts.png`). An army of 10000+ reads the courage words; courage ≥ 100 reads `5F6A`
- Test vector: plunder 159 → "legendary", 160 → "insignificant", 200 → "ordinary"; army 9999 → "huge", 10000 → "tendency to panic."; cav 21846, inf 0 → `65538 and FFFF` = 2 → "insignificant" (32-bit: index 26); courage 99 → "fierce courage.", 100 → `cstr(u16(5F6A))`
- Decision: faithful
- Rationale: the port reads the same DS bytes. Tables stay where OVL0 puts them, so the out-of-range reads are deterministic. The pointer is read at `table + 2·index`, no clamp (cf. Q-PANEL-02)
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `ParleyScreenTest.Q_NEGO_01_aegyptusOrdinary`, `ParleyScreenTest.Q_NEGO_01_wordIndexes`
- Status: decided

### Q-NEGO-02 Popularity ≥ 102 gives band 3
- Subsystem: talk state machine `602E` (band `6058`, matrix `6217`)
- Proof: `6058..6061` band = `u8 popularity / 34` (`div cl`); `6085..6092` `s8(unrest) > 75 && b > 0` → `b - 1` (`cmp byte ptr [bx+527Eh], 4Bh; jle; cmp byte ptr [bp-7], 0; jz; dec`); `6217..6230` matrix byte `[u16(455A[p]) + 2·row·band + (weaker ? row : 0) + 4124[code]]`; the six rows end at `2·row·3`
- Observed: popularity 102..255 (125 after Q-TURN-01) gives band 3..7, and the matrix read runs past the six rows into the next table. Armenia not weaker, state 1, Diplomatic (code 48) → state 10 (`DS:4525`) where band 2 gives 4
- Test vector: band(101, 10) = 2, band(102, 10) = 3, band(125, 10) = 3, band(125, 76) = 2, band(255, 10) = 7; Armenia band 3 → 10, band 2 → 4; Hispania weaker, band 3, Friendly (code 2) → 46 (`DS:4564`, a byte of the `455A` pointer table)
- Decision: faithful
- Rationale: the port reads the same DS bytes. Tables stay where OVL0 puts them, so the out-of-range reads are deterministic. Every table read is a DS byte read, no clamp
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `NegoRulesTest.Q_NEGO_02_band3`, `NegoDataTest.Q_NEGO_02_band3Data`, `NegoReplayTest.Q_NEGO_03_carthagoBand3`
- Status: decided

### Q-NEGO-03 A state with no text
- Subsystem: TEXT block copy `04B8` (talk `60D8`)
- Proof: `60D8..60F0` `04B8(AC60, state, text)` copies `[offset[n], offset[n+1])` with no bound; for n = count, `offset[n+1]` is string bytes (`rep movsb` of ~24 KB into `AC60`, wrapping DS: a likely crash). Only band 3 reaches it: Carthago, Parthia, Dacia, Narbonensis, Sarmatia (13); Hispania, Mauretania, Arabia, Sicilia (46, 62, 67, 68, 118, 176, 226)
- Observed: unknown (no capture; owner capture C-30)
- Test vector: `NegoText.raw(2)` and `raw(200)` of a 2-string block = ""; `pick` of a missing string → "", `AC60` = "", one draw (RNG `F729/75A9` → `1E54/32A4`). Carthago, popularity 102, rank 5, not weaker: Diplomatic (code 40) at state 1 → 13 (TEXTA has 13 strings); state 13's codes `DS:424D..424F` = 0, 4, 5 → 3 items: label `cstr(u16(4226))`, "Go to War", "Withdraw"
- Decision: deterministic-default
- Rationale: the original copies heap bytes past the TEXT block (and likely corrupts DS). The port shows an empty line, keeps the draw, and goes on from the DS option bytes: `NegoText.raw(n ≥ count)` = "" (an empty quoted line `""`), and `6501`'s `rand(3)` is still drawn
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `NegoTextTest.Q_NEGO_03_noString`, `NegoReplayTest.Q_NEGO_03_carthagoBand3`
- Status: decided

### Q-NEGO-04 16-bit army sums
- Subsystem: weaker test `609C` / alliance manpower `623C`
- Proof: `609C..60B1` `(+06 + +08) and FFFF` vs `(+04 + +06) and FFFF`, `jnb` (unsigned); `625A..627B` `+08 += +06; +08 += +04` (16-bit), then `min(+08, +0A)` unsigned (`626E..6272` `cmp`/`jnb`)
- Observed: sums wrap at 65536 before the compare and before the cap
- Test vector: weaker: legion 65000 + 1000 (= 464) vs natives 5000 + 0 → weaker (32-bit: not); legion 1000 + 0 vs natives 65000 + 1000 (464) → not weaker; 5000 vs 5000 → not weaker; legion 40000 + 0 vs natives 1000 + 0 → not weaker (signed: weaker). Alliance: mp 0, natives inf 65000, cav 1000, cap 4500 → 464 (32-bit: 4500); mp 100 + 2000 + 1000, cap 2500 → 2500; mp 100 + 1000 + 2000, cap 40000 → 3100 (signed min: 40000); `C106` 0xFFFF → 0
- Decision: faithful
- Rationale: original gameplay; the 16-bit adds and unsigned compares are kept
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `NegoRulesTest.Q_NEGO_04_weakerWraps`, `NegoRulesTest.Q_NEGO_04_allyManpowerWraps`
- Status: decided

### Q-NEGO-05 A pause eats a key
- Subsystem: skippable pause `0143`
- Proof: `0148..017B`: mark 0; each pass `0644`, `B2 ≠ 0` → end; `3603` reads (consumes) a key, non-zero → end; else until `n` ticks. Used: 72 after a player's line (`61F8`), Withdraw (`64A6`), 144 guards/barge (`639A`, `63D7`), 72 dinner (`48A9`), 9 per blink (`655D`)
- Observed: a click or key cuts the wait short, and the key is gone. A menu hotkey typed during the 72-tick pause is lost (slice 20: "S did not take", chani L2532–2537, INFERRED there; owner capture C-31)
- Test vector: key 'd' at tick 5 of `pause(72)` → returns at tick 5, ring empty; no-mouse Space → no early end (`3603` sets `B2` 1, the next `0644` writes `B2` = 0), returns at 72
- Decision: faithful
- Rationale: original input behaviour; one poll per tick keeps replays deterministic
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `MapInputTest.Q_NEGO_05_pauseEatsKey`, `MapInputTest.Q_NEGO_05_noMouseSpace`, `NegoReplayTest.Q_NEGO_05_pauseEatsHotkey`
- Status: decided

### Q-GALLERY-02 Barge-blink exit
- Subsystem: negotiation: the barge `63B0..6455`
- Proof: `6425..6455`: `0644`; one blink at once (`654B`: LOVE2 frame 3 at (0,0), `0143(9)`, `6973(0,0,13F,3F)`); then until `B2 ≠ 0`: `03AA` key → end; `0644`; `01AE > 72` → `00F8`, `rand(12) < 2` → blink. `tools/nego.py loop` checks the bytes
- Observed: queen-barge: 35 `rand(12)` draws, exit input not recorded. A key during a blink's 9 ticks is eaten by `0143`'s `3603`, and the loop goes on (click exit live: owner capture C-29)
- Test vector: queen-barge (35 blinks) → `captures/slice20/nego/queen1-after.bin`, 0 bytes differ; first draw 73 ticks after the loop's first blink starts; key during the first blink → still waiting
- Decision: faithful
- Rationale: the exit input is unknown, and either input leaves the same DS. The draw count is player time in ticks, so it is deterministic in a replay. The loop is faithful, one poll per tick; replays exit with a key after the captured draw count
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `NegoReplayTest.Q_GALLERY_02_bargeBlinks`, `NegoReplayTest.Q_GALLERY_02_firstDrawAt73`, `NegoReplayTest.Q_GALLERY_02_keyDuringBlink`, `NegoReplayTest.Q_GALLERY_02_clickExits`, `NegoReplayTest.Q_GALLERY_02_noMouseKey`
- Status: decided

## Save / Load (Plan 3f)

### Q-SAVE-01 Unsaved fields kept across Load (`DS:3D9C`, RNG, `DS:800D`, cats 10..12, fleet slot 6, garrison slot 12, race `DS:892E`)
- Subsystem: save / load (`75A3`/`75E8`, `7737`)
- Proof: `75A3`/`75E8` (`75B0..7624`) copies only the 24 chunks at `DS:5BDE..5C41` (`5BDE..5C3D` + `0/0` at `5C3E`, loop bound `dx < 5C44`; 1,780 bytes, `tools/save.py layout`); `7737` calls `75E8` (`7771`) and touches no other DS range; chani L841–844, L965, L993, L1026, L1083–1092, L1134, L6358
- Observed: loading a save replaces the 24 chunks and keeps the running session's RNG (`DS:00C8..00CB`), invasion chance (`DS:3D9C`), arena accumulator (`DS:800D`), cats 10..12 (`DS:7EA2..7EBF`), Marauding Fleet (`DS:1156..1161`), Rome garrison (`DS:1A08..1A1B`), and race byte (`DS:892E`)
- Test vector: poke `3D9C = 40`, RNG `1234/5678`, `800D = 25`, `7EA2 = 0x42`, `1156 = 7`, `1A18 = 5`, `892E = 3`; load `0.CSV` → all 24 chunks equal `0.CSV` (1,780/1,780) while all 7 unsaved locations keep their poked values
- Decision: faithful
- Rationale: `75E8` writes only the 24 chunks; unsaved fields keep current memory values, keeping original DS parity and gameplay
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `SaveLoadTest.Q_SAVE_01_unsavedFieldsKeptOnLoad`, `StrategicEndToEndTest.saveAndLoadRoundTripFromMap`
- Status: decided

### Q-SAVE-02 `7A54` clear loop uses uninitialised `[bp-2]`, `7996` returns 0 for both 0 and 1 files, and `7A54` ignores short-read byte counts
- Subsystem: slot scan (`7996`/`7A54`)
- Proof: `7A5C..7A75`: loop increments `si` 0..8 but writes `""` (`5CEA`) to `0xA6C0 + 0x31 * [bp-2]` (`7A65 imul word ptr [bp-2]`, never written in `7A54`; inherits `7996`'s `[bp-2]` = count ≥ 1, or uninitialised stack word on 0 files); `799E..79B2` & `7A4A`: 0 matches returns `di = 0`, same as 1 match, so `7A54` (`7B0B..7B11` signed `jg`) still runs index 0 on stale `A87A`; `7AA4..7AB6`: checks only DOS error code, not `[bp-8]` bytes read, so a 0-byte file (`captures/slice78/save-write-error-empty.csv`) reuses stale `"10A\0"` in `A922`
- Observed: deleting a save leaves a stale description in `DS:A6C0`; 0 `.csv` files writes NUL to an arbitrary DS offset and tries to open stale `A87A`; a 0-byte `.csv` after a valid save passes the `"10A"` version check via stale `A922`
- Test vector: 0 files with stale `"Old"` in `A6C0` and `"0.CSV"` in `A87A` → all 9 `A6C0` slots empty, `A87A` empty, 0 reads; scan 3 files then delete slot 1 and rescan → slot 1 is `""`; 0-byte / 3-byte / 40-byte / `"10B\0"` files → skipped (`A6C0` stays `""`)
- Decision: fixed
- Rationale: avoids uninitialised stack corruption and stale slot entries; clear all 9 `A6C0` and `A87A` slots cleanly, skip the read loop when 0 files exist, and require ≥ 52 bytes with header `0..3 == "10A\0"` in `7A54`
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `SaveLoadTest.Q_SAVE_02_zeroFilesClearsStale`, `SaveLoadTest.Q_SAVE_02_deletedSlotCleared`, `SaveLoadTest.Q_SAVE_02_shortAndBadVersionSkipped`
- Status: decided

### Q-SAVE-03 `7A54` maps any `*.csv` by its first char only, and `7737` scatters without checking read success or file length
- Subsystem: slot scan `7A54` / load file `7737`
- Proof: `799E..79E9` globs `*.csv` (`5CD4`/`5CE4`), `7ABF..7ACC` maps `si = s8([di]) - 0x30` (`cbw; sub si, 30h; js; cmp si, 9; jge`), so `"0extra.csv"` fills slot 0 while `76C2` (`7710`) loads `"0.csv"`; `7752..7774` gathers current DS into `AC60`, calls `9EBE` ignoring return code and `[bp-4]` bytes read, then scatters `AC60` unconditionally
- Observed: stray `*.csv` files corrupt slot labels; a read failure or truncated `< 1,780`-byte save mixes the old game's tail from `AC60` into live game state
- Test vector: storage with `"0.CSV"`, `"0extra.csv"`, `"9.csv"`, `"foo.csv"` → only canonical `"0.csv".."8.csv"` (case-insensitive) populate slots 0..8; 100-byte file starting `"10A\0Trunc"` shows `"Trunc"` in list, then Load shows `5CB4` `"Load Failed\nCould not open file"` with game state unchanged
- Decision: fixed
- Rationale: prevents partial-load state corruption and stray-filename confusion; accept canonical slots `0..8` (`"0.csv".."8.csv"`, case-insensitive) only, and require `SaveReadResult.Ok` with exact length 1,780 in `7737` before updating `AC60` and scattering, else show `DS:5CB4`
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `SaveStorageTest.Q_SAVE_03_slotFromFileName`, `FileSaveStorageTest.fileStorageRoundTripAndCanonicalFilter`, `SaveLoadTest.Q_SAVE_03_onlyCanonicalSlots`, `SaveLoadTest.Q_SAVE_03_shortFileRejectedOnLoad`
- Status: decided

### Q-SAVE-04 Floppy-swap prompts (`7B1E`, `DS:0698`) and DOS drive switching (`0373`/`0363`)
- Subsystem: save / load (`762D`, `76C2`, `7B1E`)
- Proof: `7635..764F`, `76A7..76B9`, `76C9..76E3`, `771D..772F`, `7B1E..7B53`: gated on `DS:0698 != 0` (floppy boot only; `MainStartup.apply` sets `DS:0698 = 0`, `DS:0696 = 0`; `captures/slice87/`)
- Observed: on hard-disk DOS (`DS:0698 == 0`), diskette prompts and drive switches never run
- Test vector: `DS:0698 == 0` after startup; even with `DS:0698` poked to 1, `saveGame` and `loadGame` skip `7B1E` and open the slot menu directly
- Decision: fixed
- Rationale: floppy prompts `7B1E` and DOS drive switches (`0373`/`0363`) are omitted on modern hosts per `design.md`; `DS:0698` stays 0
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `SaveLoadTest.Q_SAVE_04_floppyPromptsDisabled`
- Status: decided

### Q-SAVE-05 Description entry (`7852`/`36ED`): Escape leaves edits in `DS:A8F0`, empty Enter stores `"Untitled"` without redrawing, 48 narrow chars fill chunk 1 with no NUL
- Subsystem: save description entry (`7852`/`36ED`)
- Proof: `7859..7875` zeroes 48 bytes at `A8F0..A91F` and copies `A6C0[slot]`; `78BC` calls `36ED(A8F0, (0x41, 0x3F + 10*slot), 0x30, 0xD5)` editing `A8F0` live (`37A2`/`37F4`) with width guard `(0xD5 - mW + 0x41 - 1) and 0xFFFF > cx` (`378B..3797`, 270 > cx, i.e. 205 px on font 0); `78C3..78DF` copies `5CDB` `"Untitled"` on empty Enter without redrawing (`captures/slice74/save-failed.png` + `.bin`, 64,000/64,000); Escape (`3755..375A`, `3820`, `78BF..78C1`, `78E6`) returns `0xFF` without restoring `A8F0`
- Observed: typing `"abc"` then Esc leaves `"abc"` in `A8F0` without saving; empty Enter writes `"Untitled"` in `A8F0` while the slot row still shows only the white cursor bar; 48 `'i'`s (96 px < 205) fill `A8F0..A91F` with no NUL inside the 48-byte chunk (`DS:A920` stays 0; `A6C0 + 0x30` stays 0)
- Test vector: empty slot + `"abc"` + Esc → not saved, `cstr(A8F0) == "abc"`; empty slot + Enter → `cstr(A8F0) == "Untitled"`, white cursor bar remains on screen (`save-failed` golden); font 0: 50 `'i'`s → 48 chars (`A920 == 0`), 45 `'a'`s → 41 chars (205 px), 30 `'M'`s → 26 chars (208 px; 27th rejected since `cx = 273 >= 270`)
- Decision: faithful
- Rationale: original behaviour and pixel parity with `slice74/save-failed.png`; `readLine` writes at most `maxChars` bytes `0..47` so `DS:A920` stays 0, and `scanSlots` keeps `A6C0 + 0x31*k + 0x30 == 0`
- Owner discussion: 2026-12-21, Recommend value adopted (pre-decided)
- Tests: `SaveLoadTest.Q_SAVE_05_full48CharDescription`, `SaveLoadTest.Q_SAVE_05_enterDescriptionEdges`, `SaveLoadGoldenTest.Q_SAVE_05_realFontWidthCapsAndClip`
- Status: decided

## Land Battle (Plan 4a)

### Q-LAND-01 THE ELEPHANT BUG: melee elephant-shock panic test reads `DS:C28E[attacker.side]` (`C290`) instead of defender's side (`C28E`)
- Subsystem: land battle / melee (`ov2:B0E0`, `E003`)
- Proof: `ov2:E003..E023` sets `C28E = (legion +0x0F == 0 ? 1 : 0)` and, when `C2A2 != 0`, sets `legion +0x0F = 0xFF` and `C290 = 0`; `ov2:B1C9..B1DC` reads `[bx-3D72h]` (`C28E + 2*attacker.side`); chani L2951–2953, L3107–3115; `tools/battle.py:277–281`; proven `captures/slice14/asia1..3` (120 elephant strikes, 0 shock tests, RNG tick-for-tick exact)
- Observed: Elephants are always side 1, where `C290 == 0`, so the inexperienced-legion elephant panic test (`rand(100) > max(eff(t) - 25, 0)`) never runs; `legion +0x0F` is still marked `0xFF`
- Test vector: Side-1 elephant strikes inexperienced side-0 infantry (`C28E = 1`, `C290 = 0`): 0 shock RNG draws, defender does not panic; poking `C290 = 1` runs the test (`rand(100) > max(eff - 25, 0)` → state 3 & flee); `slice14/asia1..3` match tick-for-tick
- Decision: faithful
- Rationale: read `DS:C28E + 2 * attacker.side`; keeps original balance and RNG parity across all elephant captures
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `BattleSimTest.Q_LAND_01_elephantBugSkipsPanicTest`, `BattleSimTest.Q_LAND_01_pokedC290RunsPanicTest`, `BattleReplayTest.elephantsSlice14And29`
- Status: decided

### Q-LAND-02 1-wide unit (general) reads an uninitialised second front cell in `seek` and `step`
- Subsystem: land battle / movement (`ov2:B5E3`, `C948`, `CDC7`)
- Proof: `ov2:C948..CA54` writes only `W` bytes (`k = 0..W-1`; `W(3) = 1` for general); `ov2:B744..B789` (`seek`, `[bp-0Eh]`) and `ov2:CEF2..CF34` (`step`, `[bp-0Ch]`) both loop `si = 0..1` testing both bytes; chani L3532–3545; `tools/battle.py:150–170, 388–394, 469–473`; proven live `captures/slice23/garrison-lost/t037-battle1` tick 158 (enemy general took `oy` `0x43` instead of `ox` `0x86` because `[bp-0Dh]` held a friendly unit id)
- Observed: A general seeking or blocked-stepping reads 1 byte of uninitialised stack memory as `cells[1]`; if it equals a friendly (in `seek`) or enemy (in `step`) unit id, behaviour changes
- Test vector: General (`W = 1`) seeking with `cells[0] = 0`: default (`staleFrontCell = 0`) keeps `ox`; with seam `staleFrontCell = friendId`, switches to `oy`; `slice23/garrison-lost` matches 264/265 ticks with default `0` and all 265/265 when seam supplies tick 158's byte
- Decision: deterministic-default
- Rationale: `cells[1] = 0`, matching `tools/battle.py`; optional test seam `staleFrontCell` reproduces `slice23/garrison-lost` tick 158
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `BattleSimTest.Q_LAND_02_oneWideSeekStaleFrontCell`, `BattleSimTest.Q_LAND_02_oneWideStepBlockedFrontCell`, `BattleReplayTest.Q_LAND_02_garrisonLostTick158`
- Status: decided

### Q-LAND-03 Ghost / stale slots & deployment overflow in `ov2`: ended army (`DFAA`), slot 17 & >17 unplaced units (`C478`), `TACTICS.LZW` OOB read (`C59B`)
- Subsystem: land battle / entry & deployment (`ov2:DFAA`, `C478`, `C581`)
- Proof: `ov2:DFAA..DFB9`: if `C2A0 == 0` after `DF31..DFA8` (music stopped, `C28C` set, `C0F8 += 1`, army copied to `C29A..C2A5`), returns `0xFFFF` (win) with no battle/writeback/`C0FA` (cf. `Q-TURN-06`); `ov2:C478..C50F`: formation has 17 slots (`0..16`), `cmp [bp-10h], 11h; ja` lets slot 17 read `rec + 0x24` (Rome's base pair) as a slot, and units past 17 stay unplaced at `(0,0)` with `+0x06 = 0x80` (`state` then set to `1` at `C56A`); `ov2:C581..C59B` indexes `TACTICS.LZW[off + tmp]`, which reads past 629 bytes for unplaced `tmp = 0x80` on high offsets or slot 17 on `0x264`
- Observed: Ended army counts as a won battle (`C0F8 += 1`, `C0FA` unchanged); 18th non-cav unit deploys at `base + base`; 19th+ unit stays off-grid at `(0,0)` and its `C525` order read spills past `TACTICS.LZW` into DOS heap
- Test vector: Ended army `C2A0 == 0` → returns `true`, `C0F8 += 1`, `C0FA` unchanged, 0 ticks; 19 infantry units → unit 18 reads `rec + 0x24`, unit 19 stays `(0,0)` off-grid; `TacticsTable.order(0x264, 17)` and `order(0x242, 0x80)` return `0x80`
- Decision: deterministic-default
- Rationale: faithful for `DFAA`, slot 17 `rec + 0x24`, unplaced `(0,0)` units, and in-bounds `0..628` `TACTICS.LZW` reads; deterministic `0x80` for reads `>= 629`
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `TacticsTableTest.Q_LAND_03_oobReturnsNoOrder`, `BattleSetupTest.Q_LAND_03_slot17AndUnplacedUnits`, `LandBattleFlowTest.Q_LAND_03_endedArmyEarlyWin`
- Status: decided

### Q-LAND-04 Escape from Choose Formation or Choose Tactic counts as a defeat with `BATTLES_FOUGHT` (`DS:C0F8`) incremented and no writeback
- Subsystem: land battle / pre-battle menus (`ov2:DF46`, `BFA5`, `C0BC`)
- Proof: `ov2:DF46` increments `DS:C0F8` before `BE3C`; `ov2:BFA5..BFC8` (Formation Esc) and `ov2:C0BC..C0C0` (Tactic Esc) jump to `BFA9` → `E205`, returning `[bp-2] = 0` (defeat) without calling `E21A` (`writeback`) or `E1B9`; chani L2923–2925, L2944
- Observed: Cancelling setup leaves casualties/courage/enemy untouched, increments `BATTLES_FOUGHT`, and returns defeat to caller (e.g. a revolt disbands the legion; a parley war stays outside the province with legion status `1`)
- Test vector: Enter battle with `C0F8 = 5`, press Esc at Choose Formation (or Choose Tactic) → returns `false`, `C0F8 == 6`, `C0FA == 0`, legion men/courage and enemy record unchanged, 0 battle ticks
- Decision: faithful
- Rationale: original menu/escape flow and `C0F8` count
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `LandBattleFlowTest.Q_LAND_04_escFormationCountsBattleAndReturnsFalse`, `LandBattleFlowTest.Q_LAND_04_escTacticCountsBattleAndReturnsFalse`, `BattleEndToEndTest.Q_LAND_04_escapeFormationReturnsDefeatToMap`
- Status: decided

### Q-LAND-05 Writeback & report oddities: `C29A == province` test, `DS:77F0` size bucket spill, report Survivors omits elephants, general men u16 wrap
- Subsystem: land battle / setup, combat, writeback & report (`ov2:BF4F`, `B288`, `E1B9`, `E314`, `E357`)
- Proof: `ov2:E1B9` & `E357` compare `[C29A] == province` (nation == province) instead of `enemy == 0xFF`; `ov2:BF4F..BF96` computes `bucket = (enemyUnits - 2) >> 2` with no clamp, running `row = (style*4 + bucket)*5` into the next style's `DS:77F0` rows when `enemyUnits >= 18`; `ov2:E314..E31D` sums `ei + ec` (omitting `ee` elephants) for report Survivors while `E2FB..E311` subtracts `ei + ee + ec` for Casualties; `ov2:B288` does `dec word ptr [bx]` on a struck general so two hits on the same tick at `men == 1` wrap to `0xFFFF`
- Observed: Fighting a foreign army inside its own home province writes survivors to the province instead of the army; huge enemy armies read later `DS:77F0` rows; report shows fewer enemy survivors than elephants left (`slice14/asia1`); general hit twice at 1 HP wraps to 65535
- Test vector: Foreign army of nation `p` fighting in `p` writes back to province `p` on defeat / updates `p` manpower on win; `enemyUnits = 18` (`bucket = 4`) reads `DS:77F0[(style*4 + 4)*5]`; battle with 20 surviving elephants reports `enemySurvivors = ei + ec` and `enemyCasualties = e0 - ei - ec - 20`; general at `men = 1` struck twice on same tick wraps `men` to `0xFFFF`
- Decision: faithful
- Rationale: all deterministic in-DS arithmetic/tables; matches `tools/battle.py`, `tools/panel.py`, and all 27 battle captures
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `BattleSetupTest.Q_LAND_05_formationBucketOverflow`, `BattleSimTest.Q_LAND_05_generalMenWrap`, `BattleSimTest.Q_LAND_05_c29aProvinceWriteback`, `BattleReportTest.Q_LAND_05_reportOmitsElephantsFromSurvivors`
- Status: decided

### Q-LAND-06 `ov2:BB97` / `BE3C` / `DFEE` asset load or heap `calloc` failure: defeat, skipped setup, or non-VGA `BB1`/`BB2.CBM` fallback
- Subsystem: land battle / asset loading (`ov2:BB97`, `BE3C`, `DFEE`)
- Proof: `ov2:BEB6` / `BF21` return `0` from `BE3C` → `ov2:DFFD` returns defeat (`0`); `ov2:DFEC..DFEE` (`or ax, ax; jz 0e000h`) on grid `calloc` failure skips `BE3C` setup and jumps directly into `ov2:E000` with `C2AE == 0`; `ov2:BD15..BD2A` falls back to non-VGA `BB1`/`BB2.CBM` on load failure or `DS:9B26 != 2`; chani L2746–2753, L2908
- Observed: Depends on floppy I/O and DOS conventional heap; `BB1`/`BB2.CBM` are EGA/Tandy fallbacks (out of scope per `design.md` Decision 8)
- Test vector: n/a (validated `BATL` archive and fixed high-DS scratch never fail)
- Decision: deterministic-default
- Rationale: allocations and validated `BATL` asset loads never fail; VGA `DESERT.CBM` / `BATTLENW.CBM + WATER.CBM` always used, matching `Q-MAP-04` and `Q-PANEL-03`
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: none (no failure path modelled)
- Status: decided

### Q-LAND-08 A retreat that is stuck for good
- Subsystem: land battle / Retreat, movement, end test (`ov2:D299`, `CDC7`, `E5B8`)
- Proof: a runaway stops at an enemy unit (`ov2:C890`, `CE74..CE9F`) and does not fight (`B110`), so runaways of both sides that meet head-on stand for ever and block their own side behind them (`C7E7`); a boxed-in elephant cannot turn to attack (`CD5E..CD80`). Retreat (`D299`) only orders the units to flee: they are not runaways, so their own side still blocks them, a hit from another side turns them and wipes out the order, and they still count as standing in the end test (`E5B8`)
- Observed: about 1 battle in 2,500 with Melee orders comes to a deadlock that neither Melee nor Retreat ends; with the commander dead no unit takes an order, so the game must be closed. Seen in the port and in `tools/battle.py` from the same 20 positions; DOS itself was not run
- Test vector: Roman and enemy runaways head-on, a cohort and the general behind: Retreat, then 60 battle ticks without a change → every Roman unit has state 4 and is off the grid, 31 end-test passes later the battle is over: a defeat, all men left are survivors
- Decision: fixed
- Rationale: when Retreat was the last order and no unit on either side has changed men, place or state for 60 battle ticks (about 10 s), the Roman units left leave the field and the game's own end test ends the battle. While enemies still walk about, they may be on their way to the Romans or never arrive: then it takes 600 battle ticks (about 100 s) without a change of a Roman unit and without an enemy loss. Any other order cancels it, each change starts the wait anew, and Retreat again leaves at least 60. In simulation, compared with the old code, about 65,000 battles went on after a single Retreat; it ended 75, all of which would never have ended without a further order (Melee or another Retreat would still have freed some). Retreat pressed again and again within 10 s keeps putting the end off. Runaways brought back by the debug menu after Retreat still count as retreating until they get another order. It does not apply once a side has no standing unit: that battle ends by itself, and may be a victory. The order and the wait are kept outside DS; every other battle is as in DOS
- Owner discussion: 2026-12-24, announced to the owner, who had asked for the recommended value for all quirks (fixed)
- Tests: `BattleSimTest.Q_LAND_08_stuckRetreatLeavesTheField`, `Q_LAND_08_stuckRetreatIsADefeatWithSurvivors`, `Q_LAND_08_anotherOrderCancelsIt`, `Q_LAND_08_theWaitStartsAnew`, `Q_LAND_08_aWalkingEnemyMakesTheWaitLonger`, `Q_LAND_08_theCommanderMayDieAfterTheOrder`, `Q_LAND_08_aBattleAlreadyWonStaysWon`, `Q_LAND_08_aRetreatThatGetsAwayIsUnchanged`; `LandBattleFlowTest.Q_LAND_08_stuckRetreatEndsTheBattle`; `StuckRetreatDataTest.Q_LAND_08_realDeadlocksEndWithRetreat`, `Q_LAND_08_aRetreatThatIsNotStuckIsLeftAlone`
- Status: decided

### Q-LEGION-03 Strengthen (`017f:453B` / `46C3`) on a 0-man legion with 0 men added divides by `(cur + added) == 0`
- Subsystem: Strengthen `453B`
- Proof: `017f:4689..46C9`: `add ax, [bp-4]` (`cur + added`), `call 0A048` (`div cx` at `A05C` with `cx == 0`); guarded in `LegionRules.kt`
- Observed: DOS divide error crash (`INT 00h`) if an alive legion with 0 infantry & 0 cavalry is strengthened when `manpower == 0` or `treasury == 0` (reachable via debug edits or zero-ship boarding `Q-NAVAL-03`; note `ov2:E3C1` disbands 0-man legions on defeat)
- Test vector: Alive legion (`type = 0`, `inf = 0`, `cav = 0`, `courage = 60`) strengthened in province with `manpower = 0` (or `treasury = 0`): `strengthenLegion` returns `true`, `courage` stays `60`, `inf/cav/treasury/status` unchanged, no crash
- Decision: deterministic-default
- Rationale: when `(cur + added) and 0xFFFF == 0`, skip the courage division and keep `legionCourage(k)` unchanged, no crash; matches `Q-FLEET-03`'s policy for DOS divide-by-zero
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `LegionRulesTest.Q_LEGION_03_zeroManStrengthenNoCrash`
- Status: decided

## Sea Duel (Plan 4b)

### Q-NAVAL-02 Sea pass rate (host timing)
- Subsystem: naval battle pass loop (`ov5:B248..B417`)
- Proof: `ov5:B248..B417` loops unthrottled with no wait between passes. Every gameplay rate is strictly PIT-tick-gated: movement `ov5:B811..B81D` (`elapsed(8i+2) > DS:93FE[speed]`), turning `ov5:C3E5..C3F6` (`elapsed(8i+3) > DS:9828[kind]`), oars `ov5:C434..C445` (`elapsed(8i+4) > DS:982C[kind]`), fire-pot cooldown `ov5:C868..C86F` (`elapsed(8i+5) > 0x90`), arrow step `ov5:C9C0..C9C6` (`elapsed(8i+1) > 8`), fire-pot step `ov5:CB33..CB39` (`elapsed(8i+1) > 6`), in-combat fleet rolls `ov5:B2F4..B321` (`elapsed(8) > DS:C386`), and redraw `ov5:B324..B365` (`elapsed(0) > 2`, which runs burning `ov5:B96A`→`CD4B` and grapple `ov5:BA7A`). `launchArrow` (`ov5:C92B..C952`) is deterministic (`DIST < 0x5A`, no `rand(8)`). Only `readPlayerInput` (`ov5:C366`), `launchArrow` trigger polling, and `aiThink` (`ov5:B6A0`, overwriting `POAR[0]` with fresh i.i.d. `rand(2)`/`rand(3)` sampled only every 72–144 ticks via `DS:982C`, plus `PTURN[0]` draws `ov5:B705` `rand(16)` when `rel == 8 && PTURN[0] == 0` — which can also call cooldown-gated `ov5:C846(0)` gated by `elapsed(5) > 0x90` — and `ov5:B7B3` `rand(3)` when `DS:C393 != 0`, likewise sampled only every 72–144 ticks via `DS:9828`) run per pass without a tick gate. On VGA (`DS:9B26 == 2`), `017f:689F` copies 64 KB via `017f:0494` without waiting for vblank (`017f:84BB` is only at `017f:68BB` for `DS:9B26 == 4`)
- Observed: Measured across all 16 unthrottled multi-pass recordings (excluding pauses `dt > 5` ticks): 8 long duels (`slice6/duel1..3`, `slice14/duel4..6`, `slice70`, `slice73`): logged `17,282 / 13,971 = 1.237` passes/tick (`0.97–1.57`), executed incl. missed pass stops `17,389 / 13,971 = 1.245` passes/tick (`0.98–1.58`); all 16 unthrottled captures (adding `slice21/cross*`, `slice30/*`, `slice43/*`, `slice44/disband`): logged `18,685 / 15,038 = 1.242` passes/tick, executed `18,791 / 15,038 = 1.250` passes/tick, range `0.81–1.79` passes/tick (`dt = 0` on 72.9%, `dt = 3` on 23.2% from VGA 64 KB redraw CPU cycles; `slice35/drive` was debugger-throttled to `0.32` passes/tick). Because zero probabilistic gameplay rates depend on pass rate, a player perceives no difference between `1.00` and `1.24` passes/tick (marginal AI oar odds are identical; polling latency differs by `< 14 ms`)
- Test vector: `SeaDuelTest.Q_NAVAL_02_onePassPerPitTick` runs 14 ticks of live `seaDuel` from fixed seed `0x1B0F/0xE6F9` with a fire-pot launched on tick 0, asserting exact `ticks == 14`, exact `rng.state()` (14 single-pass `aiThink` steps), 4 redraws (ticks 3, 6, 9, 12), and 2 pot steps (ticks 7 and 14, `elapsed(9) > 6`): 2 passes/tick diverges `rng.state()` on tick 1 (double `aiThink` draws); 1 pass/2 ticks diverges `rng.state()` on tick 1 and shifts redraw/pot steps from ticks 3/7 to 4/8
- Decision: deterministic-default
- Rationale: choose 1 pass per virtual PIT tick (`nextTick()` once per pass), squarely inside the measured `0.81–1.79` passes/tick range without overfitting Spice86's emulator speed for zero visible gain; capture replay harness uses recorded `t` directly
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `SeaDuelTest.Q_NAVAL_02_onePassPerPitTick`
- Status: decided

### Q-NAVAL-03 Zero-ship fleet divide-by-zero in `boardFleet` (`017f:3B77`) and `storm` (`017f:20F2`)
- Subsystem: boarding (`017f:3B39..3BA0`) / storm random event (`017f:205E..2107`, Plan 3d ruling folded here)
- Proof: `017f:3B6B..3B83`: `boardFleet` computes `menPerShip = ((4 * cav + inf) and 0xFFFF) / total` via `div word ptr [bp-2]` at `017f:3B77`, writing legion `+08` (cav), `+06` (inf), fleet `+0A`, and province `+08` (`manpower += cut` capped); does NOT write fleet `+09` or legion `+11/+0C/+0E` (caller `017f:393D..397B` writes those). `017f:20E3..20F5`: `storm` fits an embarked Roman legion (`+09 != 0xFF`) at `loc < 0x22` and computes `menPerShip` via `div word ptr [bp-8]` at `017f:20F2`, writing fleet ship counts `0..2`, legion `+08/+06`, and fleet `+0A`; does NOT write fleet `+08` (stays alive), fleet `+09`, legion `+00/+0C/+11` (not disbanded), or province manpower (cut men drown)
- Observed: DOS `INT 00h` divide error crash; JVM throws `ArithmeticException: / by zero` when boarding a 0-ship fleet or when a storm leaves a fleet carrying a legion with 0 ships (`Q-FLEET-03`/debug/high `pct`; note `stormLoss(1, 100) == 2` wraps `1 - 2 = 0xFFFF`, whereas `2/0/0 + storm(100)` gives `left = 0`)
- Test vector: (1) `boardFleet`: fleet 0 with `0/0/0` ships + Legion 0 (`4200` inf, `250` cav) in loc 24 (`maxManpower >= 4450`) → `fitLegion` cuts all 4450 to manpower, `inf = 0`, `cav = 0`, `menPerShip = 0`, fleet `+09` and legion `+11/+0C/+0E` untouched, no crash; control `1/0/0` ships, `300` inf, `50` cav → `(4*50 + 300) / 1 = 500 & 0xFF = 244` (proves u8 truncation on non-zero). (2) `storm`: fleet 0 at sea 30 with `0/0/0` ships + Legion 0 (`100` inf, `10` cav), `storm(15)` → `inf = 0`, `cav = 0`, `menPerShip = 0`, returns `0`; fleet with `2/0/0` ships + `storm(100)` (`stormLoss(2, 100) == 2`, `left = 0`) → `inf = 0`, `cav = 0`, `menPerShip = 0`, fleet status stays active and legion not disbanded, province manpower untouched, returns `2`
- Decision: deterministic-default
- Rationale: store `setMenPerShip(f, 0)` when `total == 0` (`3B77`) or `left == 0` (`20F2`) instead of dividing by zero, matching `Q-FLEET-03` and `Q-LEGION-03`
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `LegionRulesTest.Q_NAVAL_03_boardZeroShipFleetNoCrash`, `RandomEventTest.Q_NAVAL_03_stormZeroShipsLeftNoCrash`
- Status: decided

### Q-NAVAL-04 Ram damage unsigned-byte underflow at oar 0 and signed-byte hull clamp
- Subsystem: naval battle / ramming & HUD clamp (`ov5:CDEB..CE64`, `ov5:C728..C785`)
- Proof: `ov5:CDEB..CDFC`: `dmg = (rand(16) + power * oar - 8) & 0xFF` (`sub cl, 8` at `ov5:CDF9`, stored `[bp-1]` at `ov5:CDFC`); `ov5:CDFF..CE0B` halves unsigned (`shr byte ptr [bp-1], 1` at `ov5:CE0B`) when parallel (`angle <= 2 || angle >= 14`). `ov5:CE11` subtracts `dmg` mod 256 (`sub [si-3c72h], al`), healing hull at oar 0 (`45 - 253 = 48`), while `ov5:CE21` draws `rand(dmg)` victim crew losses (`ov5:CE4C`/`CE5D` repeat on rammer when head-on `6..10`). `ov5:C728..C734` and `ov5:C773..C77F` (`cmp byte ptr [0C38Eh/F], 0; jg`) test hull as signed byte (`<= 0` → zeroes both hull and crew `DS:C37E`/`C380`)
- Observed: Proven live in `captures/slice35/oar0` (`rammer 1 oar 0 angle 4 rand(16) 5 dmg 253: hulls 45,60 -> 48,60; crews 100,100 -> 0,100; bits 2`) and `captures/slice35/drive` (`rammer 0 oar 3 angle 7 rand(16) 13 dmg 20: hulls 45,17 -> 25,253 -> 0; crews 22,0 -> 6,0; bits 3`)
- Test vector: (1) `oar = 0, power = 8, angle = 4, rand(16) = 5`: `dmg = 253`, target hull `45 -> 48` (healed, stays `48 > 0`), crew draws `rand(253)`. (2) Parallel `oar = 0, angle = 1, rand(16) = 5`: unsigned `shr` gives `253 >>> 1 = 126` (separates `shr` from signed `sar` → `-2`). (3) `hull = 17, dmg = 20` → `253` (`s8 = -3 <= 0` → hull `0` and crew `0`); `hull = 200, dmg = 10` → `190` (`s8 = -66 <= 0` → hull `0` and crew `0`, separates signed `<= 0` from unsigned `== 0`)
- Decision: faithful
- Rationale: original gameplay, RNG stream parity, and exact replay match on `slice35/oar0` and `slice35/drive`
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `NavalSimTest.Q_NAVAL_04_ramOar0UnderflowHealsHullAndDrawsHighCrew`, `NavalSimTest.Q_NAVAL_04_ramParallelUsesUnsignedShr`, `NavalSimTest.Q_NAVAL_04_signedHullClampAtC71B`, `NavalReplayTest.Q_NAVAL_04_slice35Oar0Replay`, `NavalReplayTest.Q_NAVAL_04_slice35DriveReplay`
- Status: decided

### Q-NAVAL-05 Zero-ship fleet entering `ov5:B12A`
- Subsystem: naval battle / setup & flagship pick (`ov5:BDAF..BDDF`, `ov5:C274..C30E`, `ov5:B174`, `ov5:B1DE`)
- Proof: `ov5:BDAF..BDDF` only writes `DS:C37A` for ship kinds with `count != 0`; if `fleet[ai]` has `0/0/0` ships (reachable via `Q-FLEET-03` Marauding Fleet of a 0-man army), `DS:C37A` keeps stale data and `ov5:B174` (`dec word ptr [bx+110eh]`) wraps `0 -> 0xFFFF`. `ov5:C274..C30E`: if `fleet[player]` has `0/0/0` (`DI == 0 <= 1`, `jbe 0C307h` at `ov5:C2D4`), `ov5:C307` (`mov al, [bp+si-8]`) reads uninitialised stack byte `[bp-8]` and `ov5:B1DE` (`dec word ptr [bx+110eh]`) wraps `0 -> 0xFFFF`
- Observed: Uninitialised stack read (`ov5:C307`), stale `DS:C37A`, and 16-bit ship count wrap `0 -> 65535` (inferred from listing; owner capture C-45)
- Test vector: (1) `ai` (slot 6 Marauding Fleet) `0/0/0`, `player` `1/0/0`: no menu/intro/combat/box/wrap; enemy `+08 = 0xFF`, riding army cleared, `DS:C0FE += 1` (matching `ov5:B618` on outcome `2`), `DS:C0FC` unchanged, returns `2`. (2) `player` `0/0/0`, `ai` `1/0/0`: player `+08 = 0xFF`, riding legion disbanded (`017f:4816`), `DS:C0FE`/`C0FC` unchanged, returns `1`. (3) Both `0/0/0`: both `+08 = 0xFF`, `DS:C0FE`/`C0FC` unchanged, returns `3`
- Differs from DOS: the original has stopped the song by then (`ov5:BD90`); the port lets the map's song play on
- Decision: deterministic-default
- Rationale: if either fleet has 0 total ships on entry, skip menu/intro/combat and run empty-fleet writeback (`ov5:B4C6..B55A`, plus `DS:C0FE += 1` on outcome `2`) only; avoids uninitialised stack reads and ship-count underflow
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `NavalSetupTest.Q_NAVAL_05_zeroShipAiReturnsVictoryWithoutWrap`, `NavalSetupTest.Q_NAVAL_05_zeroShipPlayerReturnsDefeatWithoutStackRead`, `NavalSetupTest.Q_NAVAL_05_bothZeroShipsReturns3`, `NavalEndToEndTest.Q_NAVAL_05_zeroShipMaraudersFromMap`
- Status: decided

### Q-NAVAL-06 Both-sunk same ship kind skips enemy shark initialization
- Subsystem: naval battle / sinking & sharks (`ov5:D6DD..D6E3`)
- Proof: `ov5:D6C8..D6E3`: when `bits == 3` (`test byte ptr [bp+4], 2` and `[bp-8] != 0`) and `DS:C37B == DS:C37A` (`ov5:D6D4..D6DB`), `ov5:D6DD..D6E3` reuses Rome's sinking sheet handle (`[bp-6] = [bp-8]`) and executes `jmp 0D735h`, skipping `ov5:D6E5..D730` — which also initializes enemy shark `DS:AACA`/`AACE`/`AAC7` (`ov5:D714..D730`) from the enemy wreck rect (`DS:9932[kind[0]]`: `x = wreck.x1`, `y = if (wreck.y2 + 4 < 0xB9) wreck.y2 + 4 else wreck.y1 - 2`, frame = `1` at `ov5:D730`). Listing wins over `tools/naval.py:917-922` and chani L6010–6013 (captured both-sunk duels had mixed kinds)
- Observed: `DS:AAC6..AACF` are zero-initialised globals in `OVL0.OVL`; on the first same-kind both-sunk duel, enemy shark stays at `(0, 0)` frame `0`; on a later duel it keeps previous coordinates while both ships still sink and step (proven by listing; owner capture C-44)
- Test vector: `bits == 3`, `ship[0] = (100, 80)`, `ship[1] = (200, 110)`, pre-seeded `AACA = 42, AACE = 55, AAC7 = 5`: with `C37A == C37B == 0` (`DS:9932[0] = (-28, -19, 19, 17)`), `AACA/AACE/AAC7` remain `(42, 55, 5)` while Rome's `AAC8/AACC/AAC6` (`ov5:D6A7..D6C7`) become `(172, 131, 0)`; with `C37A = 1` (`DS:9932[1] = (-27, -21, 21, 20)`), `C37B = 0`, `AACA/AACE/AAC7` become `(73, 104, 1)` (frame `1`, not `2`)
- Decision: faithful
- Rationale: deterministic in `DsImage` (zero-initialised static DS globals in `OVL0.OVL`); reproduces exact `ov5` disassembly
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `NavalLifecycleTest.Q_NAVAL_06_sameKindBothSunkSkipsEnemySharkInit`
- Status: decided

### Q-NAVAL-07 Intro water DAC cycling never restored (`ov5:C18C` dead code) and exit on mouse OR key (`ov5:C11D`/`C172`)
- Subsystem: naval battle / intro (`ov5:C105..C273`)
- Proof: On VGA (`DS:9B26 == 2`), `ov5:C12B` calls `ov5:C1BB`: when unsigned 32-bit `now > [DS:9812..9815] + 4` (`ov5:C1BD..C1DB`), increments persistent phase bytes `DS:9816` (`0..5`, `ov5:C1DE..C1EC`) and `DS:9817` (`0..4`, `ov5:C1EE..C1FC`) and writes static RGB triples from `DS:9778..979B` (6) and `DS:979C..97B9` (5) to `DS:9762[2*((p1 + i) % 6)]` (`140..135`) and `DS:976E[2*((p2 + i) % 5)]` (`132, 103, 133, 191, 134`) via `017f:01B6` (`VgaDac.set`), matching `PaletteCycle.kt` (`CMAP[191] = (16, 20, 24)` differs from `DS:979C[3] = (20, 24, 28)`). Restore routine `ov5:C18C..C1BA` has zero callers (`ov5:C17C..C18B` exits via `017f:67B6`/`6837`/`19A0`). `DS:9812..9817` persist across duels. Listing wins over chani L5646: `ov5:C11D` (`[0B2h] != 0`) AND `ov5:C172..C17A` (`017f:03AA != 0`) exit intro on either mouse button or ASCII key
- Observed: Raw 64,000-byte `NAVL/GALLEYS.LZW` (`103, 132..140`, no palette table) and palette tables 8 (`MNEGO/LOVE2`, `103, 191`), 15 (`MNAVAL/FLAG`, all 11), and 25 (`BATL/WATER.CBM`, `139`) keep shifted static `DS:9778..97B9` RGBs until next `CMAP` reload; `ov5:C105` calls `017f:6887` immediately on entry (`ov5:C11B` → `C16F`) and draws `FLAG` frame `1` first on `elapsed(0) > 3` (`ov5:C12E..C16C`)
- Test vector: At `now = 5` (`5 > 0 + 4`, initial `9816 = 0, 9817 = 0`): `9816 -> 1`, `9817 -> 1`, `DAC[140] = DS:9778[5] (32, 36, 36)`, `DAC[139..135] = DS:9778[0..4]`, `DAC[132] = DS:979C[4] (12, 20, 24)`, `DAC[134] = DS:979C[3] (20, 24, 28)` (separates static table from `CMAP[191] = (16, 20, 24)`), `DS:9812..9815 = 5`. At `now = 9`: unchanged; at `now = 10`: `9816 -> 2, 9817 -> 2`. Arrow key (`ascii = 0`) does not exit intro; any mouse button OR `' '` exits leaving modified DAC intact
- Decision: faithful
- Rationale: original intro visuals, persistent phase state, and click/key exit semantics
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `NavalRendererTest.Q_NAVAL_07_waterCycleWritesStaticTableEvery5Ticks`, `NavalRendererTest.Q_NAVAL_07_waterCycleNotRestoredOnExit`, `SeaDuelTest.Q_NAVAL_07_introClickAndKeyExitAndWaterCycle`
- Status: decided

### Q-NAVAL-08 Deterministic `ov5` input, AI, edge, fleet-roll, and music oddities
- Subsystem: naval battle / input, AI, edges, fleet rolls, music (`ov5:C366..C3D2`, `ov5:B7F0`, `ov5:B3B4`, `ov5:B493`, `ov5:B4AC`, `ov5:C44A..C4CF` + `017f:5D29`)
- Proof: (1) `ov5:C3A5..C3CC` checks `'r'` (`0x72`) without `toUpper`, ignoring `'R'` (`0x52`); `Enter` (`0x0D`) and `'+'` (`0x2B`) set grapple timer `DS:C3AB = 20` (`ov5:C3BC`), while `Insert` (`0x10`) and `Space` (`0x20`) call `firePot(1)` (`ov5:C3C7`). (2) `ov5:C369..C39B`: in `DS:00A2`, Down (`4`) overwrites Up (`8`) and Right (`1`) overwrites Left (`2`); `ov5:C369` skips clearing `POAR[1]`/`PTURN[1]` when `DS:00A2 == 0`. (3) `ov5:B7F0` calls `BA7A(0)` for enemy grapple, but `DS:C3AA` is only ever zeroed (`ov5:BE80`) and never set non-zero, so the enemy never grapples. (4) When `edge == 12` (both ships outward), `ov5:B3B4` tests bit 4 (Tides) first; if answered No, `ov5:B493` checks `edge == 8` (`12 != 8`), so enemy hull `DS:C38E` is not zeroed and outcome is `4`. (5) `ov5:B4AC..B4B9` `do ... while (!fleetRoll())` always runs `>= 1` fleet roll when a flagship sank, even with 0 remaining ships (`captures/slice21/both-sunk`, `captures/slice32/sunk`). (6) `ov5:C44A..C4CF`: when `POAR == 0`, `ov5:C44E` (`jz 0C499h`) skips `mark(12)` (`ov5:C491`), calling `017f:5D29(song)`/`017f:5D20` every pass after cooldown; `017f:5D29` deduplicates via `DS:3EEE` (`017f:5D39 cmp [3EEE], al; jz 5D6D`)
- Observed: All six verified in `centurion-listing.txt` and across the 34 runnable recordings; `017f:5D29` `DS:3EEE` dedup prevents music restart spam while coasting
- Test vector: (1) `'R'` returns `0` (not retreat), `'r'` returns `4` (sets `edge = 4`, ends pass loop); `'+'` sets `C3AB = 20` (not `firePot`). (2) `A2 = 0x0C` → `POAR[1] = -1` (`0xFF`); `A2 = 0x03` → `PTURN[1] = 1`; `A2 = 0` preserves pending `POAR[1]`/`PTURN[1]`. (3) Close enemy with `better = true, dist = 40`: `C3AA == 0`, `grapple(0) == 0`. (4) `edge = 12` + Tides No → `hull[0] > 0`, 0 fleet rolls, outcome `4`. (5) `both-sunk` with 0 ships left → 1 fleet roll, outcome `3`. (6) Coasting at oar 2 for 10 ticks calls `MusicSink.play(14)` once (`DS:3EEE == 14`)
- Decision: faithful
- Rationale: all deterministic in-DS logic; preserves original controls, AI, outcomes, and audio deduplication across every capture
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: `NavalSimTest.Q_NAVAL_08_onlyLowercaseRRetreatsAndPlusGrapples`, `NavalSimTest.Q_NAVAL_08_opposingDirectionPrecedence`, `NavalSimTest.Q_NAVAL_08_enemyGrappleDeadWithZeroC3AA`, `NavalSimTest.Q_NAVAL_08_coastingOarsDoesNotSpamSong`, `NavalLifecycleTest.Q_NAVAL_08_edge12TidesNoSkipsEnemyFlightZero`, `NavalLifecycleTest.Q_NAVAL_08_bothSunkZeroShipsStillRunsOneFleetRoll`
- Status: decided

### Q-NAVAL-09 Asset load failure (`ov5:BF50`, `ov5:D698`, `ov5:D70A`) and non-VGA `GALLEYS.CBM` fallback (`ov5:BFC1..BFEC`)
- Subsystem: naval battle / asset loading (`ov5:BF50..C0E1`, `ov5:D698`, `ov5:D70A`)
- Proof: `ov5:BF50` (`ov5:BF67`, `ov5:BFB9`) returns `0` → `ov5:B14B..B14F` jumps to `ov5:B592` returning `0` on `MNAVAL`/`NAVL` load or `calloc` failure; `ov5:BFC1..BFEC` loads EGA `GALLEYS.CBM` when `DS:9B26 != 2`; `ov5:D698` and `ov5:D70A` show error box (`DS:9978`/`9995`) and jump to `ov5:D893`, skipping missing sink sprites
- Observed: Depends on floppy I/O and DOS heap; EGA/Tandy fallback is out of scope per `design.md` Decision 8
- Test vector: n/a (validated `MNAVAL`/`NAVL` archives never fail; VGA `GALLEYS.LZW` always used)
- Decision: deterministic-default
- Rationale: validated `MNAVAL`/`NAVL` loads and allocations never fail; VGA `GALLEYS.LZW` is always used, matching `Q-MAP-04`, `Q-PANEL-03`, and `Q-LAND-06`
- Owner discussion: 2026-12-21, Recommend value adopted
- Tests: none (no failure path modelled)
- Status: decided

### Q-NAVAL-10 Sea intro waits for mouse button release before accepting click-to-skip
- Subsystem: naval battle / intro (`ov5:C105..C18B`)
- Proof: `ov5:C11D..C122` (`cmp word ptr [00B2h], 0; jnz 0C17Ch`) and `ov5:C172` (`call 0644`) exit the intro loop immediately when `DS:00B2` (`MouseDriver.BUTTONS`) is non-zero. On DOS, disk loading of `MNAVAL`/`NAVL` assets (`ov5:BF50..C104`) elapsed before `ov5:C105`, giving the player time to release the click that initiated the attack (`017f:2B40` `moveFleet` enters `seaDuel` with the mouse button still held from `waitInput`, and single-ship-kind fleets skip the flagship menu at `ov5:C2D4`). Because the port loads assets in 0 ticks (cf. `Q-BOOT-08`), the click that starts the attack would also skip the intro immediately on entry
- Observed: Host I/O timing vs player button release; with 0-tick asset loads, holding the attack click skips the intro on tick 0
- Test vector: (1) Mouse button held on `seaDuel` entry (both `DS:00B2 == 1` and stale `DS:00B2 == 0` with `mouse.buttons == 1`): stays in intro while held, stamps `mark0` as the intro loop starts after release, and exits on a fresh click or ASCII key. (2) No button held on entry (both `DS:00B2 == 0` and stale `DS:00B2 == 1` with `mouse.buttons == 0`): adds 0 ticks (`mark0 == entryTick`, pennant advances at `+4`)
- Decision: deterministic-default
- Rationale: refresh `DS:00B2` via `m.mouse.poll()` and reuse `waitRelease(m)` (`017f:35DB`) after `drawIntroBackground` and before `m.timer.mark0()` and the intro loop; adds 0 ticks when no button is held while preventing 0-tick asset loads from skipping the intro on a held attack click
- Owner discussion: 2026-12-22, Task 9 directive (deterministic-default)
- Tests: `SeaDuelTest.Q_NAVAL_10_heldButtonDoesNotSkipIntroAndFreshClickDoes`, `SeaDuelTest.Q_NAVAL_10_noButtonHeldAddsZeroTicks`
- Status: decided

Note, an enemy fleet of mixed kinds: once a flagship has sunk or the enemy has fled, the fleet rolls (`ov5:B4AC..B4B9`) go on until one side has no ships. The enemy shoots and loses ships only in its flagship's kind (`DB95..DBE7`, `DE51..DE99`), but the end test adds up all three kinds (`DC2F..DC83`). With that kind at 0 and others left the duel may never end, in DOS as in the port. No path of the game builds such a fleet (`navyBack` and `naviesGrow` keep one kind, marauders have one), only an edited save could; the code is left as it is.

## Chariot race & victory parade (Plan 4c)

7-tick frame cadence summary (measured vs chosen):
- **Race frame loop (`ov4:D0C2`, `ov4:D0C7..D14B`):** *Measured* across all 13 DOS recordings (`15,156` frame records / `15,143` adjacent intervals in `log.jsonl`): out of `15,059` consecutive (`df == 1`) intervals, `15,051` (`99.95%`) have `dt == 7` (`4` at `8`, `1` at `9`, `2` at `10`, `1` at `14` from emulator host jitter), plus `84` missed-head intervals (`85` missed heads: `82 × df=2/dt=14`, `1 × df=2/dt=15`, `1 × df=3/dt=21`). Fixed in listing at `ov4:D12B..D131` (`elapsed0() < 7`) and `ov4:D0BE..D0C2` (`0x12` = 18-tick start wait). *Chosen:* exact `7` virtual PIT ticks per race frame (`nextTick()` until `elapsed0() >= 7`), exact `18`-tick start wait, and `0`-tick asset loads (`Q-BOOT-08`); deterministic scene tests enforce 0-tick tolerance so 6-tick or 8-tick rates fail immediately.
- **Gallery, parade, and medics (`ov4:BEAF..BEB5`, `BF09..BF0F`, `C0E6..C0EC`, `C1A6..C1AC`, `D87C..D882`, `D929..D92F`, `D9D4..D9DA`):** Fixed in listing at `7` PIT ticks/frame (`elapsed0() >= 7`); see `Q-GALLERY-01`, `Q-GALLERY-03`, and `Q-GALLERY-04` below for measured cut frames vs chosen live cadence.

### Q-RACE-01 Contact-table overflow & rect-5 spill
- Subsystem: chariot race / contact detection (`ov4:D5E1..D735`)
- Proof: `ov4:D5E9..D602` zeroes `DS:C344..C34F` (6 rects × 2 bytes, `[bx+di-3CBCh]`); outer loop `k = 0..5` (`[bp-0Ah] = 2*k`, advanced by `2` at `ov4:D71D`) and inner loop `j = 0..3` (`[bp-4] = n`, init `0` at `ov4:D69B`) write `0x10|j` (horse hit) at `ov4:D6D2..D6E2` (`mov [bx+di-3CBCh], al` at `ov4:D6DE`, `inc word ptr [bp-4]` at `ov4:D6E2`) and `0x20|j` (chariot hit) at `ov4:D6FA..D70A` (`mov [bx+di-3CBCh], al` at `ov4:D706`, `inc word ptr [bp-4]` at `ov4:D70A`) with NO cap at 2 (`DS:C344 + 2k + n`). On rect 5 (`C34E`), because `j == i` is skipped (`ov4:D6B0..D6B4`), rect 5 writes at most 6 total bytes across `DS:C34E..C353`: `n >= 2` spills up to 4 bytes past `DS:C34F` into `DS:C350` (`LEAD`), `DS:C351` (unused pad), and `DS:C352..C353` (`MED` sprite-sheet pointer). In DOS, `[DS:C352]` is both dereferenced during `runMedics` (`ov4:D83F..D9B4` → garbage descriptors) and unconditionally freed on every race exit via `ov4:D14E`/`C33B`/`C712` → `ov4:BCF4..BCF8` → `017f:19A0` → `017f:86A0` → `017f:868C` (`INT 21h AH=49h` freeing `[ptr+0x0C]`) + `017f:74B7` (near-heap `free(ptr)`), corrupting DOS memory
- Observed: Proven live in `captures/slice19/race4` (record 500 `DS:C34C = 0x22`, record 879 `DS:C34C = 0x12`: rect 3 overflow writes into rect 4). Modelled on `frame0.bin`: rect 0 spills into `DS:C346..C347` (rect 1); rect 5 spills into `DS:C350..C353` (`LEAD` and `MED` pointer; live rect-5 capture requested in owner capture C-50). The port stores decoded `MED` `List<Picture>` in Kotlin memory and never dereferences or frees `DS:C352..C353`, so faithful DS writes are crash-free and deterministic
- Test vector: (1) Live `captures/slice19/race4`: record 500 `C34C == 0x22`, record 879 `C34C == 0x12`. (2) Synthetic rect-0 spill (`i = 0`, 2 overlapping chariots `j = 1, 2` hitting horses & chariot): `DS:C344..C347 == [0x11, 0x21, 0x12, 0x22]` (overwrites rect 1; separates unbounded `n` from capped `n < 2`). (3) Synthetic rect-5 spill (`i = 0`, 3 overlapping chariots `j = 1, 2, 3`): `DS:C34E..C353 == [0x11, 0x21, 0x12, 0x22, 0x13, 0x23]` (6 total bytes: 2 in-bounds at `C34E..C34F`, 4 spilled across `C350..C353`), setting `LEAD (C350) = 0x12` and mutating `C352..C353` without crashing `runMedics` or exit cleanup
- Decision: faithful
- Rationale: keeps exact DS contact-table spill parity (including `slice19/race4` and `LEAD` spill) while storing decoded `MED` sprites in Kotlin memory so spilling `DS:C352..C353` never crashes
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `RaceSimTest.Q_RACE_01_contactsIntraTableAndRect5Spill`, `RaceSimTest.Q_RACE_01_spilledLeadIsSeenByTheLapTest`, `RaceReplayTest.Q_RACE_01_contactSpillInSlice19Race4`, `RaceReplayTest.all13RacesReplayWithoutADifference`
- Status: decided

### Q-RACE-02 Wreck speed check, horse-lash mis-indexing, and empty-rect bump
- Subsystem: chariot race / wreck, lash & bump (`ov4:B72C..B731`, `ov4:B914..B96F`, `ov4:B977..B9C6`)
- Proof: (a) `ov4:B725..B731`: when `WRK[i] < 24` (`0x18`), executes `cmp byte ptr [0C2FEh], 46h; jbe 0B739h` — testing player's `SPD` (`DS:C2FE`, unsigned byte `<= 70`) for every wrecked chariot `i` instead of `SPD[i]`. (b) `ov4:B914..B96F`: when picked contact byte `al` has bit `0x10` (horses) and not `0x20` (chariot), computes `18 * al` using unmasked `al = 0x10|j`, adding `rand(10)` (u8 mod 256, floored unsigned to `0x14` at `ov4:B93A..B940`) to `DS:C2C8 + 18*(0x10|j) = DS:C3E8 + 18j`, writing `FRAMES` (`DS:C322`) to `DS:C324 + 2*(0x10|j) = DS:C344 + 2j` (contact table!), calling `hitHorses(al & 0xF, 1)` (`ov4:D590`), and comparing unmasked `al == 3` (`ov4:B963`, never sets `F_SPD` at `DS:C32E`). (c) `ov4:B977..B9C6`: `bump(i, k)` does NOT return on empty rect (`pick == 0`), falling through at `ov4:B9AF..B9C0` to `ram(i, 0, 0)` (`ov4:B9C9`) against chariot 0's horses
- Observed: (a) Wrecked AI chariots accelerate/brake based on player speed. (b) Proven live in `captures/slice58/lash` (`8` horse lashes, `DS:C3FA: 0 -> 40`, `0` diffs on `DS:C3E8..C42F`). (c) Proven live in `captures/slice7/race2` (`bump` on empty rect rolls 2 `rand(100)` against chariot 0)
- Test vector: (1) Wreck: `i = 0, WRK[0] = 5`, nothing ahead or behind: `SPD[0] = 90, SPD[3] = 80 (> 70)` → `SPD[0] = 85` (brakes by 5); `SPD[0] = 20, SPD[3] = 80` → `SPD[0]` stays `20` (`ov4:B82B..B830` floors braking at `0x14`; testing `SPD[0]` instead would speed it up); `SPD[0] = 90, SPD[3] = 60 (<= 70)` → `SPD[0]` rises by `rand(10) + 10`; `SPD[0] = 90, SPD[3] = 0x80` (`u8 = 128 > 70`) → `85` (separates unsigned `jbe` from signed `jle`). (2) Lash: `pick = 0x11` (chariot 1 horses), `FRAMES = 123`, `C3FA = 0` → `C3FA = max(0x14, (old + rand(10)) & 0xFF)`, `C346 == 123`, chariot 1 `SPD (C2DA)` unchanged, chariot 1 `H` decrements by `1`; `old = 0xFE` with `rand(10) = 5` → wraps u8 to `3` → floors unsigned to `0x14`; `pick = 0x13` leaves `F_SPD (C32E) == 0`. (3) Bump: empty rect `k = 1`, chariot `i = 1` (`TYPE = 2`, ram chance 50) → consumes exactly 2 `rand(100)` draws and damages chariot 0's horses when `< 50`
- Decision: faithful
- Rationale: original gameplay, RNG stream parity, and exact replay match across `slice58/lash` and `slice7/race2`
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `RaceSimTest.Q_RACE_02_bumpOnEmptyRectRamsChariot0`, `RaceSimTest.Q_RACE_02_lashOnHorsesMisindexesC3E8AndC344`, `RaceSimTest.Q_RACE_02_wreckChecksPlayerSpdUnsigned`, `RaceReplayTest.Q_RACE_02_horseLashSpillInSlice58`, `RaceReplayTest.all13RacesReplayWithoutADifference`
- Status: decided

### Q-RACE-03 Uninitialised stack local `[bp-12h]` = `DS:CBAA` in AI
- Subsystem: chariot race / AI leader distance (`ov4:DABA`, `ov4:D3C2`)
- Proof: `ov4:DACA..DADA` computes maximum leader distance `(s8(LAP) + 1) * 368 + prevPos` across chariots `0..3` (`cmp ax, [bp-12h]; jbe 0DADDh; mov [bp-12h], ax` at `ov4:DAD5..DADC`), starting from uninitialised local `[bp-12h]` (`DS:CBAA`, since `SS == DS`, `SP == 0xCBC0` at `ov4:D0CA` → `BP == 0xCBBC`). On frames `>= 1`, `ov4:D3C2(-1)` (`panel`, called at `ov4:D141` with `BP == 0xCBBA`) writes deterministic stack words at `0xCBAA`: `D400`→`D453`→`call 979Ch` (`STATE[3] != 5`) leaves return address `0xD499`; `D49A`/`D4EC`→`call 7E74` (`STATE[3] != 5 && (F_HORSE != 0 || F_CDMG != 0)`) overwrites it with `D3C2`'s saved `BP = 0xCBBA`; `D392`→`call 8E62` (`F_LAPS != 0`, runs even when `STATE[3] == 5`) overwrites it with `D392`'s saved `BP = 0xCBB6`. Only when `STATE[3] == 5 && F_LAPS == 0` does `D3C2` never touch `0xCBAA`, leaving whatever an interrupt (e.g. PIT ISR `017f:0000` pushing `DS = 0x0FE2`) wrote there
- Observed: **Capture-proven stack values:** `captures/slice7/probe/cbaa.jsonl` (`1,200` hits across frames `0..301`) directly proves frame 0 `[0, 0xDC, 0xDC, 0xDC]` (`DADA` writes `0xDC` after chariot 0) and frames `1..301` = `0xD499` (`1,180` hits), `0xCBBA` (`12` hits), `0xCBB6` (`4` hits) — all `>= 52,150 > 47,471` (max possible `s8 LAP = 127` distance). `captures/slice19/race5` proves that when `STATE[3] == 5 && F_LAPS == 0`, any value `>= 0x0197` (including PIT ISR's `DS = 0x0FE2`) replays all 233 frame records with 0 diffs while `0x0196` diverges in the frame from log record 209 (`DS:C322` = 213; the difference shows in record 210) (the exact `0x0FE2` word when player is down is inferred from the PIT ISR / `Q-TURN-06`, not dumped directly at `CBAA`). **Test seam only:** `downStackWord` (default `0x0FE2`) is strictly a test seam for threshold sensitivity (`0x0197` vs `0x0196`) and reproducing alternate interrupt stack words; live play always uses the deterministic default `0x0FE2`
- Test vector: (1) `cbaa.jsonl` model: frame 0 `DS:CBAA = 0` → hits `[0, 0xDC, 0xDC, 0xDC]`; after `panel(-1)`: when `STATE[3] != 5`, `D400` leaves `0xD499`, overwritten by `0xCBBA` if `F_HORSE != 0 || F_CDMG != 0`; overwritten by `0xCBB6` if `F_LAPS != 0` (even when `STATE[3] == 5`); else (`STATE[3] == 5 && F_LAPS == 0`) `downStackWord` (`0x0FE2` default). (2) `race-cruise`: `slice14/race3/frame0.bin` with `LAP = 0, prevPos = 0x40`, opp 0 `TOP = 0x6E, SPD = 0x78`: `DS:CBAA = 0` fires AI cruise (`ORDER = 9, HOLD_N = 0x19`); `SPD = 0x77` or `CBAA = 0xFFFF` does not. (3) `slice19/race5` test seam: `downStackWord = 0x0197` → 233 frame records, 0 diffs; `0x0196` → diverges in the frame from log record 209 (`DS:C322` = 213, shown in record 210)
- Decision: deterministic-default
- Rationale: original reads stack leftovers; port uses `0` at frame 0, then the exact `ov4:D3C2` stack word (`0xD499`/`0xCBBA`/`0xCBB6`), or `0x0FE2` when `STATE[3] == 5 && F_LAPS == 0` (matching `tools/race.py`), with optional test seam `downStackWord` only for testing interrupt-word sensitivity
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `RaceSimTest.Q_RACE_03_aiCruiseDependsOnCbaa`, `RaceSimTest.Q_RACE_03_aiCruiseOnSlice14Race3`, `RaceSimTest.Q_RACE_03_leaderDistanceStaysOnTheStackAndThePanelOverwritesIt`, `RaceReplayTest.Q_RACE_03_slice19Race5DownStack0x197PassesAnd0x196DivergesAtRecord209`, `RaceReplayTest.Q_RACE_03_slice7ProbeCbaaMatches1200HitsOver302Frames`, `RaceReplayTest.all13RacesReplayWithoutADifference`
- Status: decided

### Q-RACE-04 Deterministic `ov4` prep, sort, race, input, and animation oddities
- Subsystem: chariot race & parade (`ov4:C9B6..CA96`, `CB59..CB99`, `B30C..B326`/`B3E6..B459`, `C7F8..C850`/`C5A9..C5B9`, `CFA0..CFD7`/`CFE4..D082`, `BD64..BD81`, `BFB4..BFC7`/`C019..C01F`, `CB00..CB1C`)
- Proof: (1) `ov4:C9B6..CA96` (tie branch `ov4:CA4D..CA58`): equal unsigned `FIN` and equal unsigned `ACC` calls `rand(1)`, which always returns `0` (`((a xor b) * 1) >>> 16 == 0`), advancing RNG by 1 and always swapping. (2) `ov4:CB59..CB99`: adds `DS:8966[place]` (`+8/+4/0/-2`) to `DS:8BA6`, then `ov4:CB61..CB84` adjusts by difficulty `DS:048F` (`0: -3`, `1: +3`, `2: +6`, `3: 0`), and `ov4:CB85..CB99` clamps signed `75..95` (`0x4B..0x5F`). (3) `ov4:B30C..B326` + `ov4:B3E6..B459`: opponents finishing lap 3 set `STATE = 7` and `FIN = FRAMES` while keeping `ACT != 0` and can roll laps 4–6; if `running == 1` (`ACT != 0 && LAP != 3`, `ov4:B3EB..B3F6`) and player `STATE !in (5, 0xB)`, ends race setting `OVER = 0xFFFF` and `FIN[3] = FRAMES + 1`. (4) `ov4:C7F8..C850`, `ov4:C5A9..C5B9`: Physician (`0x1E`) and Gods (`0x32`) check `treasury < cost` BEFORE `DS:AAB6/AAB8 != 0` once-check; Prepare Exit (`C5A9`→`C443`→`C70F`) does NOT refund chariot or skulduggery. (5) `ov4:CFA0..CFD7`, `ov4:CFE4..D082`: with `DS:00BA == 0` and non-zero ASCII key `[bp-3]`, `ov4:CFEF` skips clearing `DS:8A9E`; keyboard Up checks `STATE == 0` (`ov4:D009`) while mouse buttons (`DS:00B2`, `ov4:CFA0..CFD7`) ignore `STATE`; `DS:00A2` bit `8` beats `4/2/1` and `8+1` beats `8+2`; without `8`, `2` beats `1`; `DS:8A9E` `2 -> 9` beats `1 -> 0xA` beats `8 -> 8` (`4` unmapped), then non-zero `si` overwrites `ORDER (C302)` (`ov4:D07A..D082`). (6) `ov4:BD64..BD81`: `inc byte ptr [si+0Eh]` (`tick++` at `BD64`), `cmp [si+0Eh], tpf; ja 0BD82h` (`BD6A..BD6D`), skipping frame advance only if `tick > tpf`, so `tpf = 1` and `tpf = 2` both reset `tick = 0` and advance `frame` every frame. (7) `ov4:BFB4..BFC7` / `C019..C01F`: `BF6A(1)` rolls 10 `rand(3)` calls (`i = 0..9`) then overwrites `body[9] = 0`. (8) `ov4:CB00..CB1C`: 1st place adds `(odds + 1) * bet` to `treasury` (16-bit `add`) and signed `s16((odds + 1) * bet)` (`imul; cwd`) to `DS:C096` (`CAREER_BETS`)
- Observed: All 8 verified directly in `centurion-listing.txt`; (1) proven by `race-tie` (live tie requested in owner capture C-50), (2) by `captures/slice55`..`slice62`, (3) by `race6/7` and `slice59/61/62`, (4) by `captures/slice19/race4` (`physician,physician`), (5–8) by listing + `captures/slice69` / `captures/slice7/race2`
- Test vector: (1) Initial RNG `00C8/00CA = 0000/0000`, `FIN = [100,100,100,0xFFFF]`: `ACC = [500,500,500,0]` → 3 tie swaps, `order = [1,0,2,3]`, RNG `00C8/00CA = F729/7CED` (all 4 equal `FIN = [100,100,100,100], ACC = [500,500,500,500]` → 6 tie swaps, `order = [1,3,2,0]`, RNG `00C8/00CA = E216/D270`); distinct `ACC = [500,700,600,0]` → 0 tie swaps, `order = [1,2,0,3]`, RNG unchanged `0000/0000`. (2) `DS:8BA6 = 80, place = 0 (+8), diff DS:048F = 0/1/2/3` → `DS:8BA6 = 85/91/94/88`; `DS:8BA6 = 76, place = 3 (-2), diff = 0 (-3)` → `DS:8BA6 = 75` (low clamp); `DS:8BA6 = 90, place = 0 (+8), diff = 2 (+6)` → `DS:8BA6 = 95` (high clamp); `DS:8BA6 = 0xFE (-2), place = 2 (0), diff = 3 (0)` → `DS:8BA6 = 75` (`0x4B`; unsigned clamp gives `95`). (3) `FRAMES = 200, OVER = 0, FIN[3] = 0xFFFF`, opponents `0..2` with `ACT = 1, LAP = 3, STATE = 7`, player `3` with `ACT = 1, LAP = 2, STATE = 0` → `running == 1` → `OVER = 0xFFFF, FIN[3] = 201` (checking `STATE != 3` instead of `LAP != 3` would count opponents `0..2` and fail to end); same with player `STATE = 5` (or `0xB`) → `OVER = 0` (does not end); opponent `0` rolled to `LAP = 4, STATE = 7` (with `1..2` at `LAP = 3`) → `running == 2` → `OVER = 0`. (4) Physician (`cost = 30`) with `treasury (DS:634A) = 20, DS:AAB6 = 0xFFFF` shows `DS:880A` (`"You don't have enough Talents"`), not `DS:8824` (`"You can only do that once"`); Gods (`cost = 50`) with `treasury = 40, DS:AAB8 = 0xFFFF` shows `DS:880A`; Prepare Exit from `treasury = 100` after buying Physician (`treasury = 70`) returns with `treasury == 70` (no refund). (5) From `ACT[3] != 0, ORDER (DS:C302) = 0`, mouse `dx = dy = 0`: `DS:00BA = 0, DS:8A9E = 2, key = 'x', DS:00A2 = 0` → `DS:8A9E = 2, ORDER = 9` (with `key = 0` → `DS:8A9E = 0, ORDER = 0`); `STATE[3] = 1` ignores keyboard whip (`DS:00BA = 0, DS:00A2 = 8` → `DS:8A9E = 4, ORDER = 0`) but accepts mouse whip (`DS:00BA = 1, DS:00B2 = 3, DS:00A2 = 0` → `DS:8A9E = 0, ORDER = 1`); `STATE[3] = 0, DS:00BA = 0, key = 0`: `DS:00A2 = 0x0B` → `DS:8A9E = 4, ORDER = 3`; `DS:00A2 = 0x03` → `DS:8A9E = 2, ORDER = 9` (not `ORDER = 2`). (6) `nf = 4, cf = 0, tk = 0, tpf = 2` → `tk = 0, cf = 1` in 1 step (`tpf = 0` → `tk = 1, cf = 0`). (7) `BF6A(1)` from initial RNG `00C8/00CA = 0000/0000`: 10 `rand(3)` draws (`[1,1,1,2,2,0,0,2,0,2]`) → RNG `00C8/00CA = A14A/6210`, `body[0..9] = [1,1,1,2,2,0,0,2,0,0]` (`body[9]` rolled `2`, overwritten to `0`). (8) From `treasury (DS:634A) = 100, BETS (DS:C096 u32) = 20000`: `bet (DS:C366) = 20, odds = 3` → `treasury = 180, BETS = 20080`; `bet = 10000, odds = 4` (`50000 = 0xC350`, signed `-15536`) → `treasury = 50100, BETS = 4464` (`20000 + (-15536)`; separates `imul; cwd` from u32 multiply `70000`)
- Decision: faithful, except one picture: past lap 3 the port draws no lap count. Opponents that roll laps 4-6 (3), or Q-RACE-01's spill, can take the leader's laps `DS:C350` above 3; `ov4:D39C..D3AE` has no upper bound and draws "sprite" `LEAD` of the four in `LAPS`, heap bytes that depend on the DOS memory. No recording gets there (`LEAD` ends at 0 or 3 in all 13 `after.bin`). `DS` is as in the original; the last count stays on the panel
- Rationale: all deterministic in-DS logic; preserves exact original gameplay, RNG stream parity, and career writeback across every capture
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `RaceSimTest.Q_RACE_04_difficultySkillBaseCurveAndSignedClamp`, `RaceSimTest.Q_RACE_04_equalAccTieAlwaysSwapsAndStepsRng`, `RaceSimTest.Q_RACE_04_firstPlacePayoutSignedImulCwdAndUnrestAndPopularity`, `RaceSimTest.Q_RACE_04_inputAsymmetriesNoMouseSticky8A9EAndMouseIgnoresState`, `RaceSimTest.Q_RACE_04_playerAloneRunningEndsRaceWithFramesPlus1`, `RaceSimTest.Q_RACE_04_spriteTreeStepsWhenTickLeTpf`, `RacePrepParityTest.Q_RACE_04_skulduggeryCostCheckedBeforeOnceAndPrepareExitNoRefund`, `GalleryParadeTest.Q_RACE_04_victoryParadeConsumesTenthRand3`, `RaceRendererTest.lapCounter`, `RaceReplayTest.all13RacesReplayWithoutADifference`, `RaceEndToEndTest.noMouseChariotRaceMenuAndKeypadFlow`
- Status: decided

### Q-RACE-05 Asset load failures and non-VGA fallback paths
- Subsystem: chariot race & gallery / asset loading & video mode (`ov4:BC15`, `ov4:BDA4`, `ov4:C300`, `ov4:C5E7..C5EC`, `ov4:D11E`, `ov4:D133`, `ov4:DA34`, `ov4:DE9E..DEB8`)
- Proof: `ov4:BC15` returns `0` if `RACE` (`DS:C2BC`) or `LAPS` (`DS:C306`) fails (ignoring `MED == 0` at `DS:C352`); `ov4:BDA4` sets `DS:C364 = 0` on load failure so `ov4:BE10`/`BF6A` no-op; `ov4:C300` cleans up via `BCF4`/`C2C2` on load failure; `DS:9B26 != 2` uses EGA/CGA colours (`ov4:C5E7..C5EC`, `DA34`) and dust blitter mode-table jump (`ov4:DE9E..DEB8`), and Tandy (`DS:9B26 == 6`) runs double-panel `D3C2(0)` + `6887` (`ov4:D11E`, `D133`)
- Observed: Depends on floppy I/O and DOS heap; non-VGA EGA/CGA/Tandy paths are out of scope per `design.md` Decision 8
- Test vector: n/a (validated `MRACE` archive loads never fail; VGA `DS:9B26 == 2` paths always used)
- Decision: deterministic-default
- Rationale: validated `MRACE` loads and allocations never fail; VGA `DS:9B26 == 2` is always used, matching `Q-MAP-04`, `Q-PANEL-03`, `Q-LAND-06`, and `Q-NAVAL-09`
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: none (no failure path modelled)
- Status: decided

### Q-RACE-06 Relative mouse steering and touch canvas drag on modern hosts without OS cursor warp
- Subsystem: chariot race / input (`ov4:C6CB..C6D3`, `ov4:CECC` / `ov4:CEFA..CFE3`, modern input layer)
- Proof: `ov4:C6CB..C6D3` centers DOS mouse at `(160, 100)`; `ov4:CEFA..CFE3` clears `DS:8A9E = 0` at `ov4:CF01`, polls `0644` at `ov4:CF06`, computes `dx = DS:8A9A - DS:00B6` and `dy = DS:8A9C - DS:00B8` at `ov4:CF09..CF15`, and calls `mouse.setPosition(160, 100)` (`ov4:CF3F`) whenever `B6 !in 20..300 || B8 !in 20..180`. Compose hosts cannot warp or lock the OS cursor (`Q-INPUT-01`), so feeding absolute coordinates after a `CF3F` recenter reverses steering (`160 - 301 = -141` → steers RIGHT when user moved LEFT) and stalls at `x = 319`
- Observed: Without relative delta translation, mouse steering reverses direction after crossing `x > 300` or `x < 20`, and touch drags fire Lash Left (`PointerButton(1)`). **Known limit (Desktop & Web):** Desktop and Web have no pointer lock (`Q-INPUT-01`), so mouse-only steering stops once the pointer reaches the window or screen edge (~5 s of continuous same-direction steering from center because `ov4:CF01` clears `DS:8A9E` every frame), until the mouse is moved back/repositioned (`CanvasMapping.toGameFloat` maximizes runway across pillarbox bars and `PointerEventType.Exit` resets `PointerDeltaTracker` to avoid re-entry jump spikes). Keyboard steering (`A`/`D`/arrows) is unaffected and unbounded, and Android/iOS touch drags naturally re-anchor on each stroke
- Test vector: (1) Push mouse right past `300` (`CF3F` recenters `B6 = 160, 8A9A = 160`), then nudge host mouse `-4` px left → `PointerDelta(-4, 0)` → `B6 = 156, dx = +4 > 2` → `8A9E |= 2` → steers LEFT (`ORDER = 9`, NOT `0x0A`). (2) Touch drag left/right/down while `relativePointer == true` emits `PointerDelta` with zero `PointerButton` events (no accidental Lash Left). (3) Synchronous `wasRelative` transition in `gamePointer`, `PointerMoves.clear()`, Mouse `PointerEventType.Exit`, focus loss, pause, touch release, or leaving `relativePointer`/`ChariotRace` clears `PointerDeltaTracker` and releases all held keys/buttons/directions
- Differs from DOS: (1) Mouse buttons and keys held or typed over the finish are dropped: when `relativePointer` goes off the buttons are let go, queued button and key presses and the type-ahead ring are cleared, and a key still down is silent until it is let go. DOS has no flush at `ov4:D14E`, so there a held lash or a repeating key would close the result box unread. A key or click made on purpose in the last frame (7 ticks) is dropped too; Esc pressed during the medics still cuts them. At the end of the race the same holds for a key or finger down since its last screen: nothing on the map until it is let go. (2) The touch buttons Left, Right, Brake, Whip, Lash L and Lash R show from the start of the track (`relativePointer` on) until the race ends, medics, result box and parade included. After the finish they do nothing, but stay in place, so a tap still meant for the track neither closes the box nor cuts the medics or the parade; Cancel does. In the preparation and gallery only Cancel shows, so nothing covers the menu items in landscape. Where the buttons stand: `Q-INPUT-05`. (3) A steering or whip key let go while a touch button holds the same bit does not clear it, so Lash L stays a lash; between two keys the bit is cleared as in DOS
- Decision: deterministic-default
- Rationale: keep `ov4:CECC` 100% faithful in DS while routing relative host motion via `GameAction.PointerDelta` + `PointerDeltaTracker` ONLY while `machine.relativePointer == true` (live race loop `ov4:D0B5..D14E`), giving smooth desktop mouse steering (subject to the no-pointer-lock edge limit) and buttonless touch canvas dragging with zero prep-menu interference
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `RaceSimTest.Q_RACE_06_relativeMouseDeltaAfterCenterRecenterSteersLeft`, `ChariotRaceTest.Q_RACE_06_aButtonDownOverTheFinishDoesNotCloseTheBox`, `ChariotRaceTest.Q_RACE_06_cancelCleanup`, `ChariotRaceTest.Q_RACE_06_pointerIsRelativeOnTheTrackOnly`, `PointerDeltaTest.qRace06DeltaCountsFromTheGamesRecentre`, `PointerDeltaTest.switchingRelativePointerOffDropsKeysTypedAndQueued`, `OverlayStateTest.Q_RACE_06_pointerDeltaTrackerMouseAndTouchDragAndReset`, `OverlayStateTest.Q_RACE_06_touchDragSteersWithoutClicks`, `OverlayStateTest.Q_RACE_06_focusLossPauseAndRelativeExitReleaseHeldAndClearDelta`, `OverlayStateTest.Q_RACE_06_aLashButtonLetGoKeepsTheSteeringKeyHeld`, `RaceInputTest.Q_RACE_06_touchDragAndButtonsReachTheRaceTogether`, `RaceInputTest.Q_RACE_06_noKeyHeldOverTheFinishClosesTheBox`, `RaceInputTest.Q_RACE_06_aKeyHeldOverTheLastBoxDoesNothingOnTheMap`, `RaceInputTest.Q_RACE_06_aFingerDownSinceTheLastBoxDoesNotClickOnTheMap`, `RaceInputTest.Q_RACE_06_steeringTapsCutNeitherTheMedicsNorTheBox`, `TouchControlsLayoutTest.Q_RACE_06_steeringButtonsStayFromTheStartOfTheTrackToTheEndOfTheRace`, `RaceEndToEndTest.italiaHoldGamesBetSkulduggeryWinAndParadeReturn`
- Status: decided

### Q-GALLERY-01 Gallery entrance & pawing wait
- Subsystem: chariot race / gallery (`ov4:BE10..BF69`, host timing)
- Proof: `ov4:BE1C` sets `x = 331` (`0x14B`); `ov4:BE72` calls `waitRelease` (`35DB`); gallop (`ov4:BE77..BED1`) steps `x -= 6` up to 46 frames (`x <= 56` at `ov4:BE9E..BEA2`), breaking on frame 46 at `ov4:BEA2` BEFORE the 7-tick wait (`ov4:BEAF..BEB5`, `elapsed0() < 7`) and `presentBack` (`ov4:BEB7`), giving 45 waits = 315 ticks; any key or click in frames 1..45 sets `cut = 0xFFFF` and skips pawing. Pawing (`ov4:BEDD..BF4A`) waits 7 PIT ticks/frame (`ov4:BF09..BF0F`) and calls `rand(25)` (`ov4:BF14..BF18`) once per frame until key or click; exits via `waitRelease` if `B2 != 0` (`ov4:BF62`)
- Observed: **Measured** across the 12 `prep` captures: `paw` ran `0..1310` frames (`slice61/62`: 0; `slice55/58`: 14; `race4`: 16; `race6/7`: 67; `race2`: 68; `race1`: 372; `slice60`: 1310) and gallop cut ran at frame 2 (`slice59`) and frame 45 (`race5`) depending on host click timing. Frame interval is fixed in code at `7` PIT ticks (`ov4:BEAF..BEB5`, `BF09..BF0F`)
- Test vector: **Chosen:** exact 7-tick/frame gallop & pawing waits (`0`-tick asset load; replay harness accepts `pawFrames` / `gallopCutFrame`). Wrong-rate detection: full gallop + 5 pawing frames then click → asserts exact `315 + 35 = 350` ticks (tolerance `0`), exact 5 `rand(25)` RNG steps, and exact `DS:8418 = (b0 + 51) % 5` (a 6-tick `300t` or 8-tick `400t` rate fails immediately)
- Differs from DOS: (1) The gallery polls the buttons once a frame, so DOS misses a click shorter than a frame that falls between two polls. The port counts a button seen down during a frame's wait in the next frame's check (`Q-INPUT-04`); a held click ends the scene on the same tick as in DOS. (2) The port polls the mouse once more, before `waitRelease` at `ov4:BE72`: loading takes no time here, so `DS:00B2` can still be 0 under the click that led to the scene (as `Q-NAVAL-10`)
- Decision: deterministic-default
- Rationale: exact 7-tick/frame live cadence (`0`-tick asset load, cf. `Q-BOOT-08`) with deterministic replay cut-frame injection
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `GalleryParadeTest.Q_GALLERY_01_everyGallopFrameShowsItsPosition`, `GalleryParadeTest.Q_GALLERY_01_exactSevenTickGallopAndPawCadence`, `GalleryParadeTest.Q_GALLERY_01_gallopCutSkipsPawing`, `GalleryParadeTest.Q_GALLERY_01_heldButtonOnEntryWaitsForRelease`, `GalleryParadeTest.Q_GALLERY_01_pawingFlipsLegsAndRocksOnZero`, `RaceEndToEndTest.italiaHoldGamesBetSkulduggeryWinAndParadeReturn`, `GalleryParadeTest.Q_INPUT_04_aOneTickTapEndsTheGalleryAndTheParades`, `GalleryParadeTest.Q_INPUT_04_aHeldClickEndsTheSceneOnTheSameTick`, `GalleryParadeTest.Q_INPUT_04_theOpeningClickIsNotATap`, `GalleryParadeTest.Q_INPUT_04_aTapWithoutAMouseDriverIsNoTap`, `RaceInputTest.Q_INPUT_04_oneTouchTapEndsTheGalleryAndTheParade`
- Status: decided

### Q-GALLERY-03 Race win parade & strategic victory parade wait
- Subsystem: chariot race & victory / parade (`ov4:BF6A..C23A`, host timing)
- Proof: `ov4:C04F` calls `waitRelease` (`35DB`); Phase 1 (`ov4:C055..C10E`) runs 7 PIT ticks/frame (`ov4:C0E6..C0EC`, `elapsed0() < 7`) until `x[p] <= 56` (`ov4:C108..C10C`: `99` frames = `693` ticks for `mode 0`, `189` frames = `1323` ticks for `mode 1` — unlike gallery gallop, final frame waits & presents; key/click sets `cut = 0xFFFF` and skips Phase 2 completely). Phase 2 (`ov4:C121..C213`) runs up to `76` frames (`n = 1..76`, `532` ticks, `cmp byte ptr [bp-2], 4Bh; jg` at `ov4:C207..C20B`) at 7 ticks/frame (`ov4:C1A6..C1AC`), drawing `rand(15)` while `k <= 4` (`ov4:C1B7..C1D0`, `n = 1..34`, 34 draws per `DS:8412..841A = [0, 1, 32, 33, 34, 0, brazier_lo, 0, 76]`), exiting on key/click or `n > 75`. Exit (`ov4:C216..C225`): `mode 0` stops song `2` (`5D20` + `5E1A(2)`); `mode 1` skips `stopSong()` so song `0` continues into End Credits
- Observed: **Measured** live: `captures/slice14/race3` cut `mode 0` Phase 2 at frame `18` (`--parade 18`); `captures/slice69` cut `mode 1` Phase 1 at frame `12` (key: `x 1186->1114, DS:8418 0->2`, 0 Phase-2 draws, `song == 0`) and frame `15` (mouse: `x 1186->1096, DS:8418 0->0`, 0 Phase-2 draws, `song == 0`). Frame interval is fixed in code at `7` PIT ticks (`ov4:C0E6..C0EC`, `C1A6..C1AC`)
- Test vector: **Chosen:** exact 7-tick/frame Phase 1 & Phase 2 waits (`0`-tick asset load; replay harness accepts `paradeCutFrame`). Wrong-rate detection: `mode 0` uncut = exact `693 + 532 = 1225` ticks (34 `rand(15)` draws, song `2` stopped), `mode 1` uncut = exact `1323 + 532 = 1855` ticks (10 `rand(3)` + 34 `rand(15)` draws, `DS:3EEE == 0` still playing), and `slice69` Phase 1 cuts at `12*7 = 84` / `15*7 = 105` ticks (tolerance `0`; 6-tick or 8-tick rates fail immediately)
- Differs from DOS: (1) The parade polls the buttons once a frame, so DOS misses a click shorter than a frame that falls between two polls. The port counts a button seen down during a frame's wait in the next frame's check (`Q-INPUT-04`); a held click ends the scene on the same tick as in DOS. (2) The port polls the mouse once more, before `waitRelease` at `ov4:C04F`: loading takes no time here, so `DS:00B2` can still be 0 under the click that led to the scene (as `Q-NAVAL-10`)
- Decision: deterministic-default
- Rationale: exact 7-tick/frame live cadence (`0`-tick asset load) with faithful `mode 1` music-exit continuation and deterministic replay cut-frame injection
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `GalleryParadeTest.Q_GALLERY_03_exactSevenTickRaceAndVictoryParadeCadence`, `GalleryParadeTest.Q_GALLERY_03_keyOnTheLastPhase1FrameSkipsPhase2`, `GalleryParadeTest.Q_GALLERY_03_mouseCutWaitsForTheRelease`, `GalleryParadeTest.Q_GALLERY_03_phase2KeyCutsAfterTheDraw`, `GalleryParadeTest.Q_GALLERY_03_slice69VictoryParadePhase1KeyAndMouseCut`, `RaceReplayTest.theWinParadesHaveTheirRecordedLength`, `RaceEndToEndTest.italiaHoldGamesBetSkulduggeryWinAndParadeReturn`, `RaceEndToEndTest.rank8VictoryRunsCareerBoxesTenChariotParadeWithSong0AndEndCredits`, `GalleryParadeTest.Q_INPUT_04_aOneTickTapEndsTheGalleryAndTheParades`, `GalleryParadeTest.Q_INPUT_04_aHeldClickEndsTheSceneOnTheSameTick`, `GalleryParadeTest.Q_INPUT_04_theOpeningClickIsNotATap`, `GalleryParadeTest.Q_INPUT_04_aTapWithoutAMouseDriverIsNoTap`, `RaceInputTest.Q_INPUT_04_oneTouchTapEndsTheGalleryAndTheParade`
- Status: decided

### Q-GALLERY-04 Medics stretcher cutscene wait
- Subsystem: chariot race / medics (`ov4:D738..DA59`, host timing)
- Proof: Stops song `3` (`ov4:D745`), rolls `rand(2)` (`ov4:D748..D780`: `!= 0` (`1`) → seq 0, `28` load frames, `bp-0C=0, bp-20=0`; `== 0` → seq 1, `26` load frames, `bp-0C=0xFFFF, bp-20=0x19`), flushes keyboard (`ov4:D80A`), and runs 3 phases at 7 PIT ticks/frame (`ov4:D87C..D882`, `D929..D92F`, `D9D4..D9DA`, `elapsed0() >= 7`), polling `03AA == 0x1B` (Esc ONLY — mouse clicks and non-Esc keys do NOT skip): Phase 1 `cy = player.VY + 0x1D`, `n = (0xAA - cy) / 2 + 15` (`35` for `VY = 100`; Esc at `ov4:D875..D8A9` breaks BEFORE wait/copy and skips Phases 2 & 3); Phase 2 `28`/`26` frames (Esc at `ov4:D922..D952` breaks BEFORE wait/copy and skips Phase 3); Phase 3 while `x < 319 && y > 21` (`ov4:D970..D97D`; Esc at `ov4:D9CA..D9F4` breaks AFTER wait/copy); then `ov4:DA2E` clears view & draws standing dust, `ov4:D9FF..DA24` restores clips from `DS:83DC`, and `ov4:DA25` flushes keyboard
- Observed: **Measured** in `captures/slice7/race1` and `captures/slice19/race5` (triggered on player wreck `WRK >= 24 && !OTHERS`) and `slice17`/`slice18` panel captures (`medics`, `medics22`, `race-runin`, `race-leave`). Frame interval is fixed in code at `7` PIT ticks (`ov4:D87C..D882`, `D929..D92F`, `D9D4..D9DA`)
- Test vector: **Chosen:** exact 7-tick/frame 3-phase waits + faithful Esc-only cut (`0`-tick overhead). Wrong-rate detection: (1) Space and mouse clicks do NOT cut Phases 1–3; (2) from `VY = 100`, `seq = 0` (`rand(2) = 1`), uncut elapsed ticks == exact `(35 + 28 + phase3Frames) * 7` (tolerance `0`); (3) Esc on Phase 1 frame 3 cuts BEFORE wait at exact `21` ticks (`3 * 7`, skipping Phases 2 & 3) and still restores clips `DS:83DC` (6-tick or 8-tick rates fail immediately)
- Decision: deterministic-default
- Rationale: exact 7-tick/frame live cadence (`0`-tick overhead) with faithful Esc-only cut timing and clip restoration
- Owner discussion: 2026-12-22, Recommend value adopted
- Tests: `ChariotRaceTest.Q_GALLERY_04_escInPhase3CutsAfterTheWaitAndCopy`, `ChariotRaceTest.Q_GALLERY_04_escInPhases1And2CutsBeforeTheWaitAndSkipsTheRest`, `ChariotRaceTest.Q_GALLERY_04_medicsExactSevenTickCadence`, `ChariotRaceTest.Q_GALLERY_04_oneKeyAFrameAndTheRestIsFlushed`, `ChariotRaceTest.Q_GALLERY_04_onlyEscCuts`, `RaceEndToEndTest.italiaHoldGamesCrashMedicsEscCutAndFailReturn`
- Status: decided

## Gladiator show (Plan 4d)

### Q-ARENA-01 Escape in "How Much Training?" leaves the man taken
- Subsystem: gladiator show / buying (`ov3:B38B..B4D7`, `B4DA`)
- Proof: a click on a card sets the man's status, `DS:7E43 + 10i`, to 1 (`ov3:B579`) before the training menu opens; Escape there returns `0xFF` (`B666..B671`). The clean-up `B4A3` only turns 3 (offered) into 0 (`B4BA..B4C7`). Escape for the opponent jumps to `B45F` (`B48E`): it frees the first man (`B467`) but skips the refund at `B459..B45C`
- Observed: the man is never offered again, and the save keeps it (chunk 7). A first man already trained is not refunded. Live: `captures/slice19/esc-cards`, `slice19/esc-opp`
- Test vector: (1) `esc-cards`: Escape on slot 0 (man 5) → `DS:7E75` = 1, treasury stays 909. (2) `esc-opp`: man 4 trained to level 0, Escape on slot 1 (man 9) → status of 9 = 1, status of 4 = 0, treasury 909 → 899
- Decision: faithful
- Rationale: original gameplay, proven live and kept in saves
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaBuyTest.Q_ARENA_01_escapeLeavesTheManTaken`, `ArenaInputTest.Q_ARENA_01_cancelLeavesTheTrainingMenuFree`, `ArenaEndToEndTest.escapedMenStaySavedAndTheCardsStillWork`
- Status: decided

### Q-ARENA-02 Cats are not saved and have no visible generation
- Subsystem: gladiator show / roster (`DS:7E3E`, 13 records of 10 bytes)
- Proof: records 10..12 (`DS:7EA2..7EBF`) are outside save chunk 7 (`DS:7E3E`, 100 bytes; `Q-SAVE-01`). A death (`ov3:C0F9`) clears won and lost (`C10C`, `C110`), counts up the generation (`C114`) and clears the status (`C13E`), but skips the new body and personality of a cat (`C118..C11D`). A cat is picked by `rand(3)` alone (`B57E..B58A`), whatever its status. A card shows no generation for a cat (`B73B..B740`), but it does show "Bouts Won" (`B771..B7A1`, no test for a cat), and a cat that wins gets its win (`BE86`)
- Observed: a cat's record lasts for the session, not in the save: its "Bouts Won" is lost when the game is restarted and a save is loaded (the Snow Leopard, record 12, has 1 in `captures/slice8/show2/after.bin`). An Escape leaves a cat's status at 1, without effect
- Test vector: on `captures/slice63/gap/setup.bin` (RNG `1057/7DB9`): `death(12)` → generation 0 → 1, won, lost and status 0, body 4 and personality 4 kept, RNG unchanged. `death(4)` → generation 2 → 3, body 1, personality 0, RNG `72B1/7469`
- Decision: faithful
- Rationale: original behaviour; saves stay byte-compatible
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ShowEndTest.Q_ARENA_02_catsDieWithoutANewBody`, `ArenaEndToEndTest.lostToACat`
- Status: decided

### Q-ARENA-03 A click beside the cards hangs the game
- Subsystem: gladiator show / card pick (`ov3:B4DA..B679`)
- Proof: `ov3:B50F` sets "clicked" (`[bp-8]`) and nothing clears it, so `B514..B518` never calls `017f:359B` again. `017f:35DB` (`B591`) polls the mouse only while `DS:00B2` is not 0, so after the release `DS:00B6/B8` stay at the release point: it is tested once against the six cards (`B51A..B569`), then the loop runs for ever and reads no key. Without a mouse the same: Space sets `DS:00B2` = 1 (`017f:363F`) and `0644` clears it
- Observed: DOS must be restarted. If the button is let go over a card, that card is taken. Read from the listing, not seen live (owner capture C-52)
- Test vector: (1) click (0,0), release (0,0), 100 ticks, click (30,30) → slot 0 taken. (2) Press (0,0), release (30,30) → slot 0 taken
- Decision: fixed
- Rationale: a hang is no gameplay, and a tap beside a card is common on touch. The release point is tested once, as in DOS; then the port waits for the next click
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaBuyTest.Q_ARENA_03_aMissedClickIsIgnored`, `ArenaBuyTest.Q_ARENA_03_releaseOverACardTakesIt`
- Status: decided

### Q-ARENA-04 A click does not end the title
- Subsystem: gladiator show / title (`ov3:B1AC..B1C0`)
- Proof: the loop tests `DS:00B2` (`ov3:B1BB`) but calls only the timer `017f:01AE` and the key read `03AA`, never the mouse poll `0644`; the menu before it ends in `35DB`, so `DS:00B2` is 0. It ends at 432 ticks (`B1AF`, `0x1B0`) or on a key. `03AA` skips keys with ASCII 0 (`03CC..03CE`), so arrows and F-keys do not end the title; Insert does (`03B8..03BD` turns it into `0x10`)
- Observed: only a key with an ASCII code, Insert, or 5.9 s end the title. chani says that a click does; the listing says no. Not seen live (owner capture C-53)
- Test vector: click on tick 50 → song 7 on tick 50. No input → song 7 at exactly 432 ticks
- Decision: fixed
- Rationale: the test of `DS:00B2` shows that a click was meant to work, and touch has no keys. The port polls each tick, after it has waited for the menu click to be let go
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaShowTest.Q_ARENA_04_theTitleLasts432TicksOrUntilAClick`, `ArenaShowTest.Q_ARENA_04_theMenuClickIsNotATitleClick`, `ArenaEndToEndTest.showWonByTouchAndBack`
- Status: decided

### Q-ARENA-05 Fewer than six free men: a card without a man
- Subsystem: gladiator show / dealing the cards (`ov3:B3B4..B409`)
- Proof: a slot starts at `rand(10)` and looks for the next man with status 0. When none is left, `ov3:B3E4` jumps over `B3EB`, the write of `offers[slot]`, so the slot keeps an old stack byte (`DS:CB9A..CB9F`) that `B56E..B579` later uses as a roster index, for a write too. The card drawn is `si` (`B3FA`), which is back at the drawn number
- Observed: DOS is unpredictable and could write outside the table. Reachable after five Escapes (`Q-ARENA-01`). Read from the listing, not seen live (owner capture C-54)
- Test vector: `captures/slice63/up/entry.bin` with status 1 for men 0..4 → offers `[5,6,7,8,9,0]`; for men 0..5 → `[6,7,8,9,9,0]`; for all ten → `[4,5,1,2,9,0]`
- Decision: deterministic-default
- Rationale: a stack byte cannot be reproduced; the slot holds the man whose card is drawn. One man may then fight himself, without a crash, and is free again after the show (`B353`, `B361`)
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaBuyTest.Q_ARENA_05_fewerThanSixFreeMen`, `ArenaBuyTest.Q_ARENA_05_aManMayFaceHimself`, `ArenaEndToEndTest.escapedMenStaySavedAndTheCardsStillWork`
- Status: decided

### Q-ARENA-06 A guard still held votes at once
- Subsystem: gladiator show / thumbs vote (`ov3:BFFB..C073`)
- Proof: when the box "Thumbs Up or Down?" (`DS:800E`, `ov3:BFFB..BFFF`) has closed, the loop reads the held byte `DS:00A2`: 8 is up (`C050`), 4 is down (`C05E`). In the bout 8 is the high guard and 4 the low guard (jump table `B91C`)
- Observed: a guard still held as the box closes votes at once and can kill the player's own man. Not seen live (owner capture C-56)
- Test vector: (1) Down held from the last pass, through the box and 100 ticks more → no vote; let go, pressed again → down. (2) Down pressed while the box stands and still held when it closes → no vote either. (3) Low and Short down in the box, Short let go 0..3 ticks after the click that closes it → no vote. (4) End, then Down held in the box and repeating every 1..6 ticks, End let go after it has closed → no vote; Down let go and pressed again → down
- Differs from DOS: as at the end of the race (`Q-RACE-06`), when the bout or the vote ends (`GameMachine.live` goes off) the mouse buttons are let go, and queued button and key presses and the typed-ahead keys are dropped, so none of them closes the box that follows. A press meant for the box but queued for that very tick is dropped too. Queued releases stay, and a direction first pressed after that tick reaches `DS:00A2`; the rule below covers it at the vote. As the vote begins, the box just closed, the same happens once more (`GameMachine.endHolds`), and in both cases `GameSession` then lets go of everything held: directions and mouse buttons are released once, and a key is silent until it is let go, its repeats included. A finger on the canvas since before the box closed is no click when it lifts. The start of the bout ends no hold: an arrow or touch button held since the box steers, but W/A/S/D pressed before the bout stay letters until they are let go. The touch buttons Advance, Back, Long, Short, High and Low show from the start of the bout to the end of the show; in the vote High and Low are the thumbs. The end of the show ends all holds too: a key or finger down since the last box does nothing on the map until it is let go
- Decision: fixed
- Rationale: a vote must be meant. What is held when the box closes is dead until it is let go. `DS:00A2` cannot tell a press from a key repeat or from a shared bit coming back, so the host, which knows what is down, ends the holds. For bits still set in `DS:00A2` then, let go means clear for two ticks running, because a release that shares bits with another held key clears it for one tick
- Limits: the host's releases are applied from the tick after the box has closed, one a tick. A new press of a bit that was held then does not count if it comes before that bit has been clear for two ticks (about 30 ms). A tap queued in the same host frame as the event that closes the thumbs box does not vote (accepted 2026-12-23). A guard key held through a loss of focus during the vote may vote on its next repeat: its release may have gone elsewhere, so the session forgets which keys were down (accepted)
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaShowTest.Q_ARENA_06_aHeldGuardDoesNotVote`, `ArenaShowTest.Q_ARENA_06_aSharedBitComingBackDoesNotVote`, `ArenaInputTest.Q_ARENA_06_aSharedBitComingBackAsTheBoxClosesDoesNotVote`, `ArenaInputTest.Q_ARENA_06_aKeyRepeatAfterTheVoteBeganDoesNotVote`, `ArenaInputTest.Q_ARENA_06_aPressAfterTheBoxHasClosedVotes`, `LiveInputTest.endHoldsDropsWhatLiveOffDrops`, `ArenaShowTest.aPressQueuedAsTheBoutEndsIsDropped`, `ArenaInputTest.theMachinesOwnLiveTakesTheKeysFromTheBoutToTheVote`, `ArenaInputTest.Q_ARENA_06_aGuardButtonHeldOverTheEndDoesNotVote`, `ArenaInputTest.Q_ARENA_06_aFingerDownSinceTheBoxDoesNotVote`, `ArenaInputTest.Q_ARENA_06_aTapRightAfterTheBoxVotes`, `ArenaInputTest.aKeyHeldOverTheLastBoxDoesNothingOnTheMap`, `ArenaInputTest.aFingerDownSinceTheLastBoxDoesNotClickOnTheMap`, `ArenaEndToEndTest.thumbsDownKillsTheMan`
- Status: decided

### Q-ARENA-07 A press between two orders is lost
- Subsystem: gladiator show / the player's orders (`ov3:B8D2..B992`)
- Proof: a counter allows an order once every `(4 - level) * 4` passes (`ov3:B8D8..B8E6`, counted down at `B997`), and only while the player's man is idle (`B8F9..B8FD`). The order is the held byte `DS:00A2` at that moment (`B909`)
- Observed: at level 0 a read comes every 64 ticks (0.9 s); a shorter press between two reads does nothing in DOS
- Test vector: level 0, ticks from the first read: (1) Short (6) down on tick 10, up on tick 12 → state 0 until tick 64, then 4; the next read gives 0. (2) Advance (2) held from tick 4, Short tapped on ticks 10..12 → state 4 at tick 64, state 1 at tick 128. (3) A press held on → as in DOS
- Differs from DOS: the last press since the previous taken read counts once if it has been let go by then, even while another direction is held; otherwise the held value counts. Never more than one order a read. A bout played live with recorded presses can so go differently from DOS (131 of 1,858 recorded reads differ), so the replay tests feed the recorded values to the simulation directly
- Limits: Short (6) let go and Low (4) or Advance (2) tapped on the next tick (`DS:00A2` = 6, 0, 4, 0) reads as Short, and the new tap is lost. With Low held under Short, letting go of Short gives the same 6, 0, 4: its release clears the shared bit for one tick and Low's comes back. `DS:00A2` holds only the bits, not whose they are, so the two look alike until the bit goes. With two clear ticks between them the tap counts
- Decision: deterministic-default
- Rationale: never drop a tap (`Q-INPUT-04`); most touch taps would do nothing at level 0
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaShowTest.Q_ARENA_07_aShortPressCountsAtTheNextOrder`, `ArenaShowTest.Q_ARENA_07_aHeldKeyIsAsInDos`, `ArenaShowTest.Q_ARENA_07_aTapDuringAHoldCounts`, `ArenaShowTest.Q_ARENA_07_aSharedBitComingBackIsNoPress`, `ArenaInputTest.aTapOnShortAttacks`, `ArenaInputTest.aTapOnShortWhileAdvanceIsHeldAttacks`
- Status: decided

### Q-ARENA-08 Length of a pass and of the crowd's cooling
- Subsystem: gladiator show / bout (`ov3:B8B9..BB2A`, host timing)
- Proof: a pass waits until `elapsed0() >= 4` (`ov3:BAD3..BAD9`), a step of the end walk likewise (`BF91..BF97`). The crowd cools by 1 when `elapsed(1) > 216` (`BADF..BAE5`), then timer 1 starts again (`BAF2`). It also starts before the first pass (`B883`) and at a hit or block (`BC42`). `BC42` comes before the wait of its own pass (`BAD3`), `BAF2` after it, so the pass of a hit or block counts and the pass of a cooling does not
- Observed: **Measured** in the 17 recorded bouts: 17,396 of 17,574 intervals between two passes are 4 ticks, 142 are 8 (mostly a pass the recorder missed). A cooling falls at 217..220 ticks, mostly 220
- Test vector: **Chosen:** (1) 55 idle passes → exactly one cooling, on pass 55, tick 220. (2) `captures/slice63/up/entry.bin`, P slot 0 level 3, O slot 4 level 0; orders: Left (2) until `|xP - xO| < 0x14`, then short attack (6) until the first hit, then step back (1). In 300 passes: one hit, on pass 96 (tick 380, before that pass waits), and coolings on passes 55, 150, 205, 260 (ticks 220, 600, 820, 1040). (3) The five scripted bouts of `ArenaSimTest` with their exact number of passes and ticks
- Decision: deterministic-default
- Rationale: exactly 4 ticks a pass, so the crowd cools 220 ticks after timer 1 last started: on the 55th pass after the start of the bout or a cooling, on the 54th after the pass of a hit or block. A hit or block on the pass where a cooling is due comes first, so there is no cooling
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaSimTest.Q_ARENA_08_theCrowdCoolsOnThe55thPass`, `ArenaSimTest.Q_ARENA_08_theCrowdCoolsOnThe54thPassAfterAHit`, `ArenaShowTest.Q_ARENA_08_fourTicksAPass`
- Status: decided

### Q-ARENA-09 Fixed `ov3` oddities
- Subsystem: gladiator show (`ov3:B0E0..C38F`)
- Proof: (1) The bout ends only when a man has fallen (state `0xFF`, `ov3:B8BF..B8CD`, `BAF5..BB1F`); keys are read and dropped (`B8B9`). (2) Far from the player, personality 1 retreats (`BD10`) and 2 and 3 guard (`BD32..BD51`). (3) The high guard works from state 0 only and is 6 or 7 by `rand(2)` (`B962..B97E`). (4) The opponent's reaction counter `DS:800D` (`BC82..BC90`) is never reset between shows and is not saved (`Q-SAVE-01`). (5) Escape does nothing on the cards: `B505` compares `DS:C07F` with `0x1B` only after a click, and `017f:359B` has then cleared it (`35BF`), so `B50C` is never reached. (6) A right click takes a card too (`35CE..35D5`). (7) The last-show turn `DS:154C` is set only after a bout (`B313..B316`). (8) Won, lost and generation are bytes (`BE39`, `BE71`, `BE86`, `BEC3`, `C114`)
- Observed: no key leaves a bout; against personality 1, 2 or 3 a player who does nothing is never attacked and the bout never ends; leaving the buying without a bout allows another try in the same turn; the three counters wrap at 256
- Test vector: idle against man 9, personality 2 → no end in 20,000 passes, HP 19 and 10 unchanged. `DS:800D`: 21 left by `captures/slice8/show1`, 21 at the start of `show2`
- Decision: faithful
- Rationale: original gameplay, deterministic
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: `ArenaBuyTest.Q_ARENA_09_escapeDoesNothingOnTheCards`, `ArenaBuyTest.Q_ARENA_09_aRightClickTakesACard`, `ArenaSimTest.Q_ARENA_09_anIdlePlayerIsLeftAlone`, `ArenaShowTest.backingOutKeepsTheTurn`, `ArenaEndToEndTest.buyingTheAmphitheatre`, `ArenaEndToEndTest.refundWhenTheSecondIsTooDear`, `ArenaEndToEndTest.onlyOneShowPerTurn`
- Status: decided

### Q-ARENA-10 Load failures and the non-VGA bar colour
- Subsystem: gladiator show / loading and bars (`ov3:B0E0..B119`, `B37F`, `C302`)
- Proof: without `MGLAD` a box "Can't Load Gladiator Graphics" (`ov3:B37F`, `DS:7BA1`) ends the show; a failed read skips the title (`B106`, `B117..B119`); the HP bars use colour 8 instead of `0x36` when `DS:9B26` is not 2 (`C307..C311`)
- Observed: depends on the floppy and the graphics card
- Test vector: n/a
- Decision: deterministic-default
- Rationale: checked data always loads; the port is VGA only
- Owner discussion: 2026-12-22, Recommend value confirmed by the owner
- Tests: none (no failure path modelled)
- Status: decided

## Audio (Plan 5)

### Q-AUDIO-01 AdLib notes 96..127 read past the pitch table
- Subsystem: audio / AdLib driver (`ADLIB.LZW`)
- Proof: the pitch table (`+014`) has 96 notes; note + transpose is masked to 0..127 and never range-checked, so 96..127 read whatever bytes follow (`+0D4` on, the reset list). The words of 125 and 126 contain the key bit, so "note off" leaves the note on
- Observed: a few very low (20 and 44 Hz) or odd notes, as on a real AdLib card in 1990. Six songs do it: CN1 (index 126, ticks 3484, 3495, 3653, 3664), CN8A (126, ticks 340, 383), CN4C (125 and 123, 8 times each), CN9B, CN9C and CN9D (96: silent)
- Test vector: synthetic table word at index 126 = `2B34`: note on writes `A0` = `34`, `B0` = `2B`; note off writes `B0` = `2B`, bit `20` still set
- Decision: faithful
- Rationale: the music as the original's AdLib driver plays it
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: `AdLibDriverTest.Q_AUDIO_01_aNoteOutOfRangeReadsTheBytesBehindTheTable`, `SongStreamTest.streamsMatchTheModel`, `SongStreamTest.syntheticSongsMatchTheModel`
- Status: decided

### Q-AUDIO-02 Tandy latch bug
- Subsystem: audio / Tandy driver (`TANDY.LZW`)
- Proof: the tone latch of voice 3 (`+1F3`) is `00` instead of `E0`, so its tone bytes change whichever register was latched last. Only bass drum note 36 triggers it: its vibrato writes them every tick
- Observed: nothing: no shipped song plays note 36, and Tandy sound is not rendered
- Test vector: `music.py coverage`: "drums 36 and 42: 0"
- Decision: not applicable
- Rationale: the port has no Tandy driver
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: none (no such driver in the port)
- Status: decided

### Q-AUDIO-03 Roland `Dn` short read, MPU `0x331` write, speaker and Tandy table over-reads
- Subsystem: audio / Roland, speaker and Tandy drivers
- Proof: Roland `Dn` reads one byte too few, and the driver writes MPU port `0x331`. The speaker (note 96) and Tandy (CN4B program 49) read past their tables
- Observed: nothing: Roland, speaker and Tandy sound are not rendered
- Test vector: none: no such driver in the port
- Decision: not applicable
- Rationale: the port has only the AdLib driver
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: none (no such driver in the port)
- Status: decided

### Q-AUDIO-04 A song that has ended is not started again while it is current
- Subsystem: audio / song start (`017f:5D29`)
- Proof: `5D29` compares the song with `DS:3EEE` only (`5D39..5D3D`), and the end of a song does not change `DS:3EEE`
- Observed: the arena title, the gallery and the battle report go quiet if the player waits. The title song ends after 93 s
- Test vector: `playSong(4)`, 468 ticks (its length) and more, `playSong(4)` → one `play(4)`
- Decision: faithful
- Rationale: original behaviour; no song is repeated that the original does not repeat
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: `SongPathTest.Q_AUDIO_04_anEndedSongStaysSilent`
- Status: decided

### Q-AUDIO-05 Sound off mutes the song, it does not stop it
- Subsystem: audio / Ctrl+S (`017f:0428`, `DS:3EE9`)
- Proof: Ctrl+S flips `DS:3EE9` and cuts all notes, but the song runs on silently. In DOS a note held over the return stays silent until its next strike
- Observed: the port turns the sound down; the driver and its chip run on, with the held note
- Test vector: mute 48,000 frames, unmute → the sample heard is the one at that position, not at the pause
- Differs from DOS: a note held over the return is heard at once, so the sound returns a moment earlier. Off and on fade over 240 frames (5 ms) from the level reached
- Decision: deterministic-default
- Rationale: resume at once; the song keeps its place as in DOS
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: `TrackMixerTest.Q_AUDIO_05_mutedMusicRunsOn`
- Status: decided

### Q-AUDIO-06 Sound is on at start; the fanfare holds up each land battle
- Subsystem: audio / start (`ov1:B255`), land battle (`ov2:E052..E077`)
- Proof: the AdLib detection sets `DS:3EEA` = `12` (`ov1:B0FB`), before the question. `ov1:B255` calls `5E86`: driver loaded → `3EE9` = `FF` (`5EA2`), `3EEC` = `FFFF` (`5EA7`). After the tactic menu `ov2:E052` compares `3EE9` with `FF`: if equal, it plays the first battle song and waits until timer 2 reaches `1B0` = 432 ticks (`E067..E071`), then plays the second; else the second at once. The wait reads no input and does not look at `3EE9` again
- Observed: `captures/slice67/after-init.bin` has `FF 12 00 FF FF` at `3EE9`. Each land battle starts 432 ticks (5.9 s) after the tactic menu, and no key skips that. Ctrl+S (`0428`) flips `3EE9`; after it there is no wait, but during the wait it only mutes. Presses during the wait are kept: `E048..E04F` clears the press counts before it, and nothing clears them or the type-ahead after it, so a click, Space or Enter opens the command bar at the end of the first battle step (`D0F2`). What is still held then does nothing in the bar (`Q-INPUT-06`)
- Test vector: after `bootInit`: `3EE9` = `FF`, `3EEA` = `12`, `3EEC` = `FFFF`. Armenia: `play(11)`, 432 ticks, `play(12)`; Alpes: 9 and 10. Sound off: 12 or 10 at once. Click or key on tick 100 of the wait → `play(12)` (Alpes: 10) at once and no command bar
- Differs from DOS: a click or a key ends the wait and is used up by that; the next one opens the command bar. Without one the wait is as in DOS
- Decision: fixed
- Rationale: the player should not have to wait 6 seconds before each battle. The values are the same where the music cannot play, so music never changes the game; there the wait is silent
- Owner discussion: 2026-12-23, Recommend value (faithful) adopted; 2026-12-24, the owner found the wait annoying, so it can be skipped
- Tests: `InitTest.Q_AUDIO_06_soundIsOnAfterTheQuestion`, `InitTest.ctrlSTurnsItOff`, `BattleEndToEndTest.Q_AUDIO_06_theFanfareComesFirst`, `BattleEndToEndTest.Q_AUDIO_06_noFanfareWithSoundOff`, `LandBattleFlowTest.fanfareWaits432TicksWhenSoundEnabled`, `LandBattleFlowTest.Q_AUDIO_06_aPressEndsTheFanfare`, `LandBattleFlowTest.Q_AUDIO_06_onlyAPressEndsTheFanfare`, `BattleInputTest.Q_AUDIO_06_aTapOnlyEndsTheFanfare`, `LandBattleFlowTest.Q_AUDIO_06_theTacticMenuClickDoesNotCount`, `LandBattleFlowTest.Q_AUDIO_06_ctrlSDuringTheFanfareKeepsTheWait`, `FullDataTest.bootInitMatchesSlice67`, `BootStateTest.dsAndRngAtHandoff`, `SongTourTest.battleAndBack`, `SongTourTest.barbarianBattleAndBack`, `SongTourSessionTest.musicDoesNotChangeTheGame`
- Status: decided

### Q-AUDIO-07 A new song cuts the old one
- Subsystem: audio / song start and stop (`017f:5D29`, `5D20`)
- Proof: a new song or a stop resets the chip: the old song is cut in the middle of a note
- Observed: a hard cut, no overlap
- Test vector: `start` over a playing track: 240 frames of the old one fading, then frame 0 of the new one
- Differs from DOS: the old song fades out over 5 ms and the new one starts after that, at its full level. Another start or stop during the fade does not lengthen it; the last one counts. Where nothing is heard (muted, paused, ended) the new song starts at once
- Decision: deterministic-default
- Rationale: a 5 ms fade, so that it does not click
- Owner discussion: 2026-12-23, Recommend value adopted
- Tests: `TrackMixerTest.Q_AUDIO_07_aNewSongCutsTheOldOneInFiveMilliseconds`, `TrackMixerTest.stopFadesOutToo`, `TrackMixerTest.aSecondChangeDuringTheFadeWins`
- Status: decided

## Picture (modern layer)

### Q-VIDEO-01 The picture on a screen it does not fit by whole numbers
- Subsystem: UI picture (modern layer), all screens
- Proof: n/a (modern layer)
- Observed: DOS shows 320x200 on a 4:3 screen, so a game pixel is higher than wide. At 960x720 each row should be 3.6 pixels high; with the nearest pixel alone some rows get 3 and others 4 (84% to 112% of the mean), and moving pictures flicker
- Test vector: one white row on black at 960x720 → the same summed brightness for all 200 rows, ±2.5% (measured: 98.7% to 102.0%; less even in small windows, about 94% to 104% at 640x480); 1600x1200 → only the two source colours
- Differs from DOS: (1) Where the picture is not a whole multiple of 320x200 in both directions, it is drawn as if enlarged to the next whole multiple with sharp edges and then shrunk smoothly: edges between game pixels get a blended line at most one screen pixel wide. (2) Exact multiples stay sharp. The picture's place and size on the screen, the 320x200 picture itself and the pointer's mapping do not change
- Decision: fixed
- Rationale: even rows without flicker, for slightly softer edges
- Owner discussion: 2026-12-23, smoothing approved, to be judged by before and after pictures
- Tests: `GameCanvasTest.everyRowHasTheSameWeightAt960x720`, `GameCanvasTest.exactMultiplesStaySharp`, `GameCanvasTest.prescaleRoundsUpToWholeMultiples`, `GameCanvasTest.thePictureFillsItsPlaceToTheEdge`, `GameCanvasTest.everyFrameShowsItsPictureAndPalette`, `GameCanvasTest.theShaderDrawsWhatTheBitmapWouldGive`
- Status: decided

## Debug menu (modern layer)

### Q-DEBUG-01 A menu that changes the running game
- Subsystem: debug menu (modern layer): map, land battle, sea duel, chariot race, gladiator show, negotiation
- Proof: n/a (modern layer)
- Observed: the original has no such menu
- Test vector: open the menu, look through it, close it → the game goes on exactly as without it. Use a helper on the map, save, load → the change and the mark are there
- Differs from DOS: (1) The helpers write to DS and the raw memory page also to the RNG, only while the game waits at a safe place, and each write is logged and marks the game. New Game or loading a clean save clears the mark, unless the raw memory page changed a byte that no save holds: that change stays until the app is closed or restarted, and so does the mark. The mark is kept in `<slot>.csv.meta` beside the save, the save itself keeps its format. (2) On the map the last change can be undone until the menu closes; the map is then drawn again. (3) The helpers keep the records consistent and within the game's own limits; the raw memory page does not and may break the game. (4) No helper wins, loses or ends anything: the last province is refused, nobody becomes Caesar by a click, units, gladiators and ships that are gone stay gone. A strengthened game can still win by its own rules. (5) In a talk the menu only shows what the answers lead to
- Decision: fixed
- Rationale: for testing and for trying things out; a game in which no helper is used is byte for byte the same
- Owner discussion: 2026-12-23, list of helpers and raw memory page approved
- Tests: `SongTourSessionTest.openingTheDebugMenuDoesNotChangeTheGame`, `InspectorTest.lookingChangesNothing`, `MapHelpersTest.lookingChangesNothing`, `DebugPanelTest.lookingWithTheInspectorChangesNothing`, `DebugPanelTest.theInspectorOnlyLooksWithoutAPoint`, `InspectorTest.noPointNoWrite`, `InspectorTest.aWriteIsLoggedMarkedAndUndone`, `DebugMenuTest.undoIsGoneOnceThePanelCloses`, `DebugPanelTest.savedAndLoadedGamesStayMarked`, `DebugMenuTest.aMarkedSaveStaysMarked`, `DebugMenuTest.aByteThatOutlivesTheGameKeepsTheMark`, `MapHelpersPlayTest.anEditedGameSavesAndLoads`, `MapHelpersPlayTest.anEditedGamePlaysTenTurns`, `MapHelpersPlayTest.noHelperWinsOrLosesTheGame`, `MapHelpersTest.aHundredClicksStayLegal`, `EventHelpersTest.aHundredClicksNeverEndAnEvent`, `EventHelpersTest.theHintWritesNothing`, `EventHelpersPlayTest.theHintIsRight`, `InspectorTest.badHexIsRefused`
- Status: decided

## Pending

None. A stub goes here until its entry is completed with the owner, before the subsystem is implemented.
