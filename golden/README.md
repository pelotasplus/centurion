# Golden render fixtures

`*.png`: 320x200 8-bit RGB PNG, no alpha, no scaling. Pixel `(x,y)` is the game framebuffer
(CMAP indices) converted through `CENT/CMAP.BIN`, six-bit components expanded as `(v<<2)|(v>>4)`,
i.e. `Framebuffer.toArgb(cmap)` masked to RGB. Compared exactly by the top-level `compareGolden` in `GoldenRenderTest.kt`.

## romulus.png

`MINIT/ROMULUS.CBM` (320x200, hotspot 0,0, palette table 6) drawn opaque on a black (index 0)
screen. Derived from the owner's own GOG copy with the private offline RE tools (`tools/cbm.py`
decode, `tools/png.py` write), independent of this repo's Kotlin code, and verified equal to the
Spice86 emulator capture `captures/slice1/romulus.png`: 64,000/64,000 pixels. Owner-approved golden
capture, allowed in this public repo; original game data stays private.

Regenerate: in the private RE repo decode the block with `cbm.decode_cbm("MINIT", "ROMULUS.CBM")`,
map nibbles through `cbm.read_table(6)` and `cbm.read_palette()`/`cbm.to8`, write 200 rows of 320 RGB pixels
with `png.write`, then check it against the capture.

Test: `CENTURION_DATA_DIR=<game dir> ./gradlew :sharedLogic:jvmTest --tests '*GoldenRenderTest*'`.

## Boot screens (Plan 2 Task 13)

Test: `CENTURION_DATA_DIR=<game dir> ./gradlew :sharedLogic:jvmTest --tests '*BootGoldenTest*'`. t0 is the tick
the question's Enter is consumed. All private paths below are in the RE repo (`captures/`, `tools/`). Raw
Spice86 shots were RGBA; they were rewritten as RGB with `tools/png.py` (pixels unchanged). VGA memory dumps
(`tools/cn mem a000:0000 64000`) were converted through `CENT/CMAP.BIN` as above. Each golden equals the port's
rendering 64,000/64,000.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `question-q65` | raw shot `captures/slice15/screens/01-prompt-raw.png` | question shown, record 65, `biosTicks=4` | DAC |
| `question-q53` | raw shot `captures/slice89/v-question.png` | question shown, record 53, `biosTicks=3` | DAC |
| `question-typed` | Spice86 VGA dump, 2026-12-19 | record 53, `cn type XYZZY` (keys unshifted: `xyzzy`), paused 2 s later | DAC |
| `legend` | Spice86 VGA dump, 2026-12-19 | bp `017f:B820` (after the 8th line, DI=6A6C), no key; port t0+1656 | DAC |
| `title` | `captures/slice66/title-vga.bin` (VGA dump at `ov1:B7A5`) | port t0+2664 | CMAP |
| `title-phase1..4`, `title-phase0` | raw shots `captures/slice66/screens/03..07-title-phase*-raw.png` | port t0+2664+5i, i=0..4 | DAC |
| `credits-p1` | Spice86 VGA dump, 2026-12-19 | bp `017f:BA35` (first page's names drawn), no key; port t0+3024 | CMAP (mid palette cycle) |
| `years-over-world` | Spice86 VGA dump, 2026-12-19 | bp `017f:07D0` (MAIN after `B07A`), no key; port handoff t0+6912 | DAC |
| `years-over-title` | raw shot `captures/slice66/screens/08-after-restore-raw.png` | key during the title (port t0+2684), handoff | DAC |
| `years-over-romulus` | Spice86 VGA dump, 2026-12-19 | `cn key Space` ~3 s after Enter (ROMULUS), bp `017f:07D0`; port key at t0+10, handoff | DAC |

`question-typed` is a VGA dump converted through CMAP but compared through the BIOS DAC: the screen uses only
indices 0/7/8/15, whose CMAP entries equal the BIOS DAC ones, so both conversions give the same pixels.

`romulus` (above) is also checked as the attract's first frame at t0. The Spice86 dumps come from two headless
runs of the unpacked EXE (`run.sh`, `AUDIO=none`) in a scratch copy of the RE tools; question record 53 in the first (DS:00C8 = 1B0F CBEA), 65 in
the `years-over-romulus` run (1B0F E6F9). `title` equals `tools/cbm.py title` (WORLD.LZW + TITLE.CBM at (4,74), chani "TITLE.CBM placed").

Provenance gap (owner capture C-1): `question-typed`, `legend`, `credits-p1`, `years-over-world` and
`years-over-romulus` cite scratch Spice86 dumps, not yet archived in the RE repo. Once the owner archives
them (and the BootStateTest no-key DS) as a slice, replace those citations with the slice path.

## Strategic map (Plan 3a)

Tests: `MapGoldenTest`, `MapBoxesTest`, `ControlMenuGoldenTest`, run with `CENTURION_DATA_DIR=<game dir>`; the DS
cross-checks in `MapGoldenTest` and `ControlMenuGoldenTest` also need `CENTURION_RE_DIR=<RE repo>`.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `map-new` | raw shot `captures/slice15/screens/02-map-new-raw.png` (== `slice3/map-275bc-raw.png`, 0 px differ); DS `slice15/panels/map-new.bin` | seed 4 handoff, MAIN `07D0` (`494A(0)`, `1CCE`), first `359B` `1BE6(B6,B8)`: pointer INIT #0 at (125,114) | DAC |
| `map-0csv` | raw shot `captures/slice15/screens/15-0csv-map-raw.png`; DS `slice15/panels/0csv-map.bin` | as `map-new`, then `scatter(0.CSV)`, `494A(0xFF)`; pointer (125,114) = capture `B6/B8` | DAC |
| `date-274bc` | shot `captures/slice3/end-turn-1.png` (listing L4039–4042) | as `map-new`, turn 1, `494A(0xFF)`; only rect (277,2)-(317,18) compared | DAC |
| `date-0ad` | shot `captures/slice3/end-turn-0ad.png` (listing L4039–4042) | as `map-new`, turn 275, `494A(0xFF)`; only rect (277,2)-(317,18) compared | DAC |
| `namebox-31` | raw shot `captures/slice15/screens/04-namebox-raw.png`; DS `slice15/panels/namebox.bin` (`AC60` "Mare Adriaticum") | as `map-new`, then `720B(31)`: box (116,81)-(202,117) (`tools/panel.py box`), pointer hidden (`1D55(0)`) | DAC |
| `control-menu` | raw shot `captures/slice15/screens/07-control-menu-raw.png`; DS `slice15/panels/control-menu.bin` (`C07F` 27, `068A` 2, `0686` FFFF) | as `map-new`, pointer moved to (155,92), Esc (`359B`), `1A8B`: `DS:05A6` drawn, pointer INIT #0 at (155,92) in `54C8` | DAC |
| `difficulty-menu` | raw shot `captures/slice15/screens/08-difficulty-menu-raw.png`; DS `slice15/panels/difficulty-menu.bin` (`C07F` 'd') | `control-menu`, then 'd': `DS:05B8`, Galley Slave lit (`048E..0491` = 0); pointer (155,92) | DAC |
| `finetuning-menu` | raw shot `captures/slice15/screens/09-finetuning-menu-raw.png`; DS `slice15/panels/finetuning-menu.bin` (`C07F` 'f') | `difficulty-menu`, then 'f': `DS:05CA` + `1A5E` levels; pointer (155,92) | DAC |
| `about` | raw shot `captures/slice16/screens/18-about-raw.png`; DS `slice16/panels/about.bin` (turn 76, `AC60` = `05EE` + `046E`) | as `map-new`, then `scatter(gather(about.bin))`, `494A(0xFF)`, Esc, 'a': menu rect restored, box (76,48)-(242,150); pointer (125,114) hidden (`0686` 0, `068A` 2) | DAC |
| `nomouse-control` | raw shot `captures/slice17/screens/18-nomouse-control-raw.png`; DS `slice17/panels/nomouse-control.bin` (`00BA` 0, `068A` 1) | no-mouse handoff (`noMouse = true`), Esc: `DS:05A6`, item 0 lit (`5901`); pointer (125,114) hidden | DAC |
| `nomouse-cursor` | raw shot `captures/slice17/screens/19-nomouse-cursor-raw.png`; DS `slice17/panels/nomouse-cursor.bin` (`A2/A3/A5` = 0/4/FF) | `nomouse-control`, then two Down taps: item 2 lit | DAC |
| `nomouse-wrap-up` | raw shot `captures/slice18/screens/10-nomouse-wrap-up-raw.png`; DS `slice18/panels/nomouse-wrap-up.bin` (`A3` 8) | `nomouse-control`, then one Up tap: item 6 lit | DAC |
| `nomouse-wrap-down` | raw shot `captures/slice18/screens/11-nomouse-wrap-down-raw.png`; DS `slice18/panels/nomouse-wrap-down.bin` (`A3` 4) | `nomouse-wrap-up`, then one Down tap: item 0 lit (also Down held from item 0, `slice18/panels/nomouse-ticks.txt`) | DAC |

`date-274bc`/`date-0ad` have no `-raw` suffix, so they were checked as raw VGA before copying (2026-12-19, `tools/png.py`):
against `slice3/map-275bc-raw.png` each differs in 244 (`0ad`) / 220 (`274bc`) pixels, all inside the date rect
(277,2)-(317,18) or the two pointer boxes (pointer at (125,114) in the base shot, (125,114)-(135,129); at ~(250,10) in
the end-turn shots, (250,10)-(260,25)). Every other pixel is equal, so the shots are unscaled raw frames.
All five were RGBA and rewritten as RGB with `tools/png.py` (pixels unchanged).

The eight `ControlMenuGoldenTest` shots were RGBA with every alpha 255 and were rewritten as RGB with `tools/png.py` (pixels unchanged,
2026-12-19). Each matches the port at 64,000/64,000. `about`'s map is the slice16 game (turn 76), not `map-new`: 4,435
pixels outside the box differ from `map-new`, so the test scatters about.bin's save chunks before drawing.
Fine Tuning's area menu `DS:05DC` has no capture; `ControlMenuGoldenTest.fineTuningSetsOneArea` checks it via DS
(`048E..0491`, `A64C`) and the lit label only.

## City screen, lists, money (Plan 3b)

Tests: `PanelGoldenTest` (helpers in `PanelTestKit.kt`). Run with `CENTURION_DATA_DIR=<game dir>`; DS cross-checks also need
`CENTURION_RE_DIR=<RE repo>`.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `legions-L` | raw shot `captures/slice15/screens/05-legions-L-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/legions-L.bin` (`A6AE` 1, `A6AF` 1, `A6A2[0]` 0) | as `map-new`, pointer moved to (155,92), 'L' (`359B`), `4280`: box (2,76)-(317,123), pointer hidden (`1D55(0)`). `tools/panel.py legions` 15,168/15,168 in (2,76)-(317,123); outside the box 05 differs from `02-map-new` only in the pointer box (125,114) (32 px, all in (125,124)-(135,129)) | DAC |
| `provinces-P` | raw shot `captures/slice15/screens/06-provinces-P-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/provinces-P.bin` | as `map-new`, pointer moved to (155,92), 'P' (`359B`), `69CC`: Italia only, box (24,64)-(295,117), pointer hidden (`1D55(0)`). `tools/panel.py provinces` 14,688/14,688 in (24,64)-(295,117); outside the box 06 differs from `02-map-new` only in the pointer box (125,114) (75 px, all in (125,118)-(135,129)) | DAC |
| `provinces-0csv` | raw shot `captures/slice15/screens/17-provinces-0csv-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/provinces-0csv.bin` (`B6/B8` = (66,96) = `anchor(4)`) | as `map-0csv`, pointer moved to (66,96), 'P', `69CC`: page 1 of 15 owned (14 rows), box (24,12)-(295,169), pointer hidden. `tools/panel.py provinces` 42,976/42,976 in (24,12)-(295,169); 17 vs `15-0csv-map`: 0 px differ outside the box | DAC |
| `city-italia` | raw shot `captures/slice15/screens/03-italia-panel-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/italia.bin` (RNG `1B0F/E6F9`, names `5881` "rome.cbm") | stop: waiting in `54C8(5A30, 0)` after the `7366` head (`cityItalia`), pointer shown at (145,117). `tools/panel.py city` 64,000/64,000. `bannerItalia`: `708A(0)` (ROME.CBM, `71BB`) into the back buffer, (0,0)-(319,64) | DAC |
| `city-gaul` | raw shot `captures/slice15/screens/16-gaul-panel-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/gaul.bin` (RNG `F729/75A9`, `58DA` "sky2.cbm", `58CE` "negbgB.cbm", `58C2` "negfgD.cbm"; `58A6[4]` 40, `588A[4]` 1, `9B26` 2) | stop: waiting in `54C8(5790, 0)` after the `6CB8` head (`cityGaul`; `576F` 0), pointer shown at (75,75). `tools/panel.py city --province 4 --before 0csv-map.bin` 64,000/64,000. `bannerGaul`: 0.CSV, RNG `1B0F/E6F9` (`0csv-map.bin`), `708A(4)` into the back buffer, (0,0)-(319,64) | DAC |
| `tribute` | raw shot `captures/slice15/screens/11-tribute-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/tribute.bin` (`5282` rate 1, `B6/B8` (145,117), `0686` FFFF, `068A` 3) | Italia (click (145,117), `7366`), 'T' -> `7CE0(0)`: `5614(6054, 1)`, `585B(6054, 1, FFFF)`, stop waiting in `54C8(6054, 1)`, pointer shown at (145,117). `tools/panel.py city tribute.bin 11-tribute-raw.png --tribute 0` 64,000/64,000 | DAC |
| `tribute-policy` | raw shot `captures/slice15/screens/12-tribute-policy-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/tribute-policy.bin` (`5FC0` 1, `0686` FFFF, `068A` 3) | Italia, 'P' -> `7D42`: `5614(60AE, 1)`, `585B(60AE, 1, FFFF)`, stop waiting in `54C8(60AE, 1)`, pointer shown at (145,117). `tools/panel.py city tribute-policy.bin 12-tribute-policy-raw.png --policy` 64,000/64,000 | DAC |
| `games-italia` | raw shot `captures/slice15/screens/10-hold-games-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/hold-games.bin` (`B6/B8` (145,117), `0686` FFFF, `068A` 3) | Italia, 'h' -> `3457`: `1D55(0)`, `5614(15C2, 1)`, stop waiting in `54C8(15C2, 0)`, pointer shown at (145,117). `tools/panel.py city hold-games.bin 10-hold-games-raw.png --menu 15C2` 64,000/64,000 | DAC |
| `amph-cannot-afford` | raw shot `captures/slice19/amph/cannot-afford-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice19/amph/before-poor.bin` (`154A` 0, `634A` 40, `634C` 79) | map-new with `154A..154F`, `15D2/3`, `634A..634D` from before-poor; Italia, 'h', 'g' -> `59D4(161E)`. Box (94,76)-(224,122) only: `tools/panel.py city before-poor.bin cannot-afford-raw.png --menu 15C2 --msg 161E` differs in the box only in the 91 px pointer panel.py draws at (155,92) (the real screen hides it, `59E8`); outside it panel.py lacks the lit "Gladiator Show" (`54C8`) and the talents (poked after drawing) differ, so only the box is compared | DAC |
| `amph-one-show` | raw shot `captures/slice19/amph/one-show-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice19/amph/before-once.bin` (`154A` FFFF, `154C` 79 = `634C`) | as `amph-cannot-afford` from before-once -> `59D4(167A)`. Box (99,81)-(219,117) only: `tools/panel.py city before-once.bin one-show-raw.png --menu 15C2 --msg 167A` differs in the box only in 24 px of pointer at (136,111); only the box is compared | DAC |
| `nomouse-italia` | raw shot `captures/slice17/screens/20-nomouse-italia-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice17/panels/nomouse-italia.bin` (`00BA` 0, `B6/B8` (133,122), `3E40` 3E16) | no-mouse handoff (`noMouse = true`) through MAIN: Right held to x 133, Down to y 122 (Q-INPUT-02, location 0), Space (left, `3603`) -> `7366`; stop waiting in `54C8(5A30, 0)`, item 0 lit (`5901`), pointer hidden. `tools/panel.py city nomouse-italia.bin 20-nomouse-italia-raw.png --lit 5A30 0` 64,000/64,000 (without `--lit`, 89 px differ). RNG untouched by the panel (the dump's `1B0F/CBEA` is that session's seed). `nomouseList`: 's' from here draws the `provinces-P` box except its footer (`[3E40]`, `6A86`): `tools/panel.py provinces nomouse-italia.bin 06-provinces-P-raw.png` differs in 271 px, all in (109,105)-(209,113) | DAC |
| `nomouse-msg` | raw shot `captures/slice17/screens/21-nomouse-msg-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice17/panels/nomouse-msg.bin` (`1218` "You cannot command any\nfleets at this rank") | `nomouse-italia`, 'b': Build Fleet (3) lit, `59D4(1218)` from `2458` through `GameHooks` (rank 0, gate 2; Plan 3c Task 12), footer "Hit any key to continue" (`3E16`). `tools/panel.py city nomouse-msg.bin 21-nomouse-msg-raw.png --lit 5A30 3 --msg 1218` 64,000/64,000 | DAC |

Provenance gap (owner captures C-8..C-12, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-
and text-level only, and the tests say so:

- C-8: 0.CSV, map, `P`, click once: raw shot + DS (province list page 2, Thracia only).
- C-9: legion poked into Gaul (0.CSV), panel, Plunder, Yes: raw shot of the box + DS before/after.
- C-10: Gaul panel, Hold Games, Bestiarii: raw shot of the box + DS before/after.
- C-11: 0.CSV, click Alpes (101,81): panel raw shot + DS (Build Fleet dimmed, Q-MENU-01).
- C-12 (optional): Italia's "Only One Race Per Turn" and "You cannot afford to enter a chariot race." boxes: raw + DS.

## Legions and fleets (Plan 3c)

Tests: `LegionGoldenTest`, `LegionFlowTest`, `FleetGoldenTest` and `FleetFlowTest` (helpers in `PanelTestKit.kt`). Run with `CENTURION_DATA_DIR=<game dir>`; DS
cross-checks also need `CENTURION_RE_DIR=<RE repo>`.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `legion-command` | raw shot `captures/slice15/screens/13-legion-command-raw.png` (copied byte for byte); DS `slice15/panels/legion-command.bin` (`1B84`/`1B52` 42, `1B8C` 1, `1B90` FFFF; legion 0 record = map-new.bin) | Task 5 `LegionFlowTest.localListGolden`: map-new, `3CB0(0, 1D58)`; box (2,0)-(317,42) only, 13,588/13,588. Task 6 `LegionGoldenTest.legionCommand`: map-new through MAIN, click (145,117) (`7366`), 'l' -> `4065`: `4710` draws `1C0A` and `3CB0(0, 1D58)`, stop waiting in `54C8(1C0A, 0)`, pointer shown at (145,117) (`068A` 3); full screen 64,000/64,000. `tools/panel.py city legion-command.bin 13-legion-command-raw.png --legions` 64,000/64,000 | DAC |
| `legion-rank-cap` | raw shot `captures/slice15/screens/14-legion-rank-cap-raw.png` (copied byte for byte); DS `slice15/panels/legion-rank-cap.bin` (rank 0, `A6AE` 1, `0686` 0, `068A` 3) | `legion-command`, then 'r': `40DB` `595E[0]` 1 ≤ `A6AE` 1 -> `59D4(1CBA)`; Raise Legion stays lit (`54C8`), pointer hidden. Full screen 64,000/64,000. `tools/panel.py city legion-rank-cap.bin 14-legion-rank-cap-raw.png --legions --lit 1C0A 0 --msg 1CBA` 64,000/64,000 | DAC |
| `move-legion` | raw shot `captures/slice15/screens/18-move-legion-raw.png` (copied byte for byte); DS `slice15/panels/move-legion.bin` (`1B52` 31, `1B90` 0, `C080` 8, `B6/B8` (234,90), RNG `1E54/32A4`; 0.CSV with army 0 at Asia, `C113` = 9) | Task 5 `LegionFlowTest.moveBoxGolden`: map-new with legion 0's record poked from move-legion.bin `1918..192B`, `3EA3(0)`; (2,0)-(317,31) only, 10,112/10,112 (`tools/panel.py move move-legion.bin 18-move-legion-raw.png 0` 10,112/10,112 in (2,0)-(317,31); outside the box the marks at 7, 9 (Asia has the army) and 20 are subsets of sprite #3's mask at `anchor − hotspot (2,9)`). Task 7 `LegionGoldenTest.moveLegion`: 0.CSV, `C113` = 9, `494A(FF)`, seed `F729/75A9`; through MAIN click Pontus (234,90) (`6CB8`), 'l', 'm' -> `4065` Move: `3F23`, `494A(8)`, `3EA3(0)`, `1CCE`, `382A(0)` waiting with marks at 7, 9, 20; full screen 64,000/64,000 | DAC |
| `ship-types` | raw shot `captures/slice16/screens/20-ship-types-raw.png` (copied byte for byte); DS `slice16/panels/ship-types.bin` (rank 7, Fleet I 64/53/37 at 32; labels "Triremes:\n 64 ships" …, `11D8` 2, `12D2` 0, `12D4[]` 0, `11EC` FFFF) | Task 12 `FleetGoldenTest.shipTypes`: 2.CSV, map redrawn; through MAIN click Italia (145,117), 'b' -> `2458(0)` reinforces Fleet I; `2A32(0)` rewrites the labels, `5614(11DC, 1)`, ships #9..#11, "Fleet I"; stop waiting in `54C8(11DC, 0)`; full screen 64,000/64,000. `tools/panel.py city ship-types.bin 20-ship-types-raw.png --ships 0` 64,000/64,000 | DAC |
| `ship-count` | raw shot `captures/slice16/screens/21-ship-count-raw.png` (copied byte for byte); DS `slice16/panels/ship-count.bin` (`11D8` 4, `12D2` FFFF, `11EC` 0, `12D4[]` 0, `634A` 723, `068A` 3) | Task 13 `FleetGoldenTest.shipCount`: as `ship-types`, then 't' -> `54C8` picks 0 (lit), `55FF`, `26D0(0, 0, 64)`: `2852` draws `11CA` (count byte 2, then 4), arrows, "Triremes", "Cost:" 5, "Available talents:"; first `271B` pass 0 / 723; stop waiting in `2900(11CA)`, pointer shown at (145,117); full screen 64,000/64,000. `tools/panel.py city ship-count.bin 21-ship-count-raw.png --ships 0 --lit 11DC 0 --inactive 11DC --count 0` 64,000/64,000 | DAC |
| `nomouse-ship-count` | raw shot `captures/slice17/screens/22-nomouse-ship-count-raw.png` (copied byte for byte); DS `slice17/panels/nomouse-ship-count-rank0.bin` (`00BA` 0, `B6/B8` (133,122), `11D8` 4, `068A` 2, `634A` 1000; `5971` restored to 0: the rank was poked 2 after the panel drew it) | Task 13 `FleetGoldenTest.nomouseShipCount`: no-mouse map-new, treasury 1000, `nomouse-italia` keys, rank poked 2, 'b' -> `2458(0)` opens slot 0, Enter -> `5901` picks 0, `26D0(0, 0, 0)`: `2852` with count byte 0 (no OK/Cancel) and "Enter to Buy      ESC to Cancel" (`12F3`); stop waiting in `2983`, pointer hidden, RNG untouched; full screen 64,000/64,000. `tools/panel.py city nomouse-ship-count-rank0.bin 22-nomouse-ship-count-raw.png --ships 0 --lit 11DC 0 --inactive 11DC --count 0` 64,000/64,000 | DAC |

Provenance gap (owner captures C-13..C-19, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-
and text-level only, and the tests say so:

- C-13: 0.CSV, map, 'F': raw shot (`fleetListOne` full-screen golden).
- C-14: 0.CSV, click Fleet I at `anchor(33)`: raw shot (`moveFleetBox` + sea marks, sprite #7).
- C-15: 0.CSV, legions 1 and 2 moved to Gaul, right click Gaul: raw shot ("Select Legion" title + `1B7E`).
- C-16: 0.CSV, legion 0 in Narbonensis, Move onto fleet 0: raw shot of the boarding `5C20` prompt + DS after Yes.
- C-17: map-new, rank 1, Raise Infantry: raw shot of the commander box + RNG/commander DS.
- C-18: 2.CSV, ship count, '+' once and held: raw shots + DS (count/talents redraw, repeat timing).
- C-19: map-new, Raise with treasury 0 / manpower 50: raw shots of the `1D6A`/`1E98` boxes + number boxes.

## End Turn and victory (Plan 3d)

No goldens. No End Turn, event or victory screen has a `*-raw.png` capture, so Plan 3d copies none. Its tests assert DS,
traces (`tools/turn.py check`, the `turns.jsonl` clicks) and box text (`m.assertBox`) only.

Provenance gap (owner captures C-20..C-26, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-
and text-level only, and the tests say so:

- C-20: slice10/turns t076, End Turn: raw shot of the "show" box + DS (`59D4` End Turn box golden).
- C-21: slice34/rank8: raw shot of the rank-8 Nero box (Q-TURN-04 clipping golden).
- C-22: victory (rank 8): raw shots of the career box and the known-world box (`careerBox` footer x golden).
- C-23: victory: raw shot of a credits page and of the ides page; tick log from `ov1:B9A1` (credits layout/timing).
- C-24: map after End Turn 275→274 BC: raw shot (`494A(FF)` after End Turn).
- C-25: event 3 with legion slot 0 disbanded: DS before/after + raw box (Q-TURN-08 out-of-bounds text).
- C-26: refused duel inside End Turn with a click on a menu item (not outside), `5224` DX (Q-TURN-07 refused DX beyond Esc).

## Negotiation (Plan 3e)

No goldens. No negotiation screen has a `*-raw.png` capture (slice 11/20/25 screens are 320×240 stretched), so Plan 3e copies
none. Its tests assert DS (`tools/nego.py check`), traces and text lines read off those screens.

Provenance gap (owner captures C-27..C-32, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-
and text-level only, and the tests say so:

- C-27: 0.CSV, legion 0 Pontus → Armenia: raw shots of the scouts' screen (before the click) and of the state-1 menu + DS (`6570`/`5AE4`/menu goldens).
- C-28: Aegyptus alliance: raw shots of the banquet (LOVE2 frame 2 + texts) and of state 15 + DS (banquet golden).
- C-29: the barge: raw shots of a LOVE1 frame and of "Click to continue"; tick log of `4852`/`48EF` and of the blink loop, exit by a click (dinner timing; Q-GALLERY-02 click exit live).
- C-30: popularity poked 102, Carthago, Diplomatic at state 1 (→ 13): DS + screen, or the crash (Q-NEGO-02/03 live).
- C-31: a hotkey typed during the 72-tick pause; log `0143`/`3603` (Q-NEGO-05 live).
- C-32: `--args k` parley: raw shots of a `5901` menu with the lit item and of "Hit any key to continue" (no-mouse goldens).

## Save / Load (Plan 3f)

Tests: `SaveLoadGoldenTest` and `StrategicEndToEndTest` (helpers in `PanelTestKit.kt`). Run with `CENTURION_DATA_DIR=<game dir>`;
DS cross-checks and `slice4` `.csv` parity also need `CENTURION_RE_DIR=<RE repo>`. All six PNGs are byte copies of verified
320×200 8-bit sRGB RGBA captures with alpha 255 everywhere, verified 64,000/64,000 against `tools/panel.py` + `mapview.py`.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `save-slots` | raw shot `captures/slice16/screens/19-save-slots-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/save-slots.bin` | 2.CSV map, Esc, `'s'`: `5BCC` titled `5B18` ("Select a Save Position"), descriptions from shipped `0/1/2.CSV`, pointer `(125,114)` | DAC |
| `load-slots` | raw shot `captures/slice17/screens/01-load-slots-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice17/panels/load-slots.bin` | map-new, Esc, `'l'`: `5BCC` titled `5B4A` ("Select a Game to Load"), descriptions from shipped `0/1/2.CSV`, pointer `(125,114)` | DAC |
| `save-failed` | raw shot `captures/slice74/save-failed.png` (copied byte for byte, RGBA, alpha 255); DS `slice74/save-failed.bin` | map-new, Esc, `'s'`, `'4'`, Enter, `CreateFailed` → `59D4(5C72)` ("Save Failed\nCould not create file"), `"Enter a Game Description"` + white cursor bar at slot 4, cursor hidden | DAC |
| `save-write-error` | raw shot `captures/slice78/save-write-error.png` (copied byte for byte, RGBA, alpha 255); DS `slice78/save-write-error.bin` | map-new + slot 3 `"test"`, Esc, `'s'`, `'4'`, `"test"`, Enter, `WriteFailed` → `59D4(5C51)` ("Save Failed\nCould not write file"), cursor hidden | DAC |
| `load-no-saved` | raw shot `captures/slice83/load-no-saved.png` (copied byte for byte, RGBA, alpha 255); DS `slice83/load-no-saved.bin` | map-new, Esc, `'l'`, `'4'`, empty slot → `59D4(5C95)` ("No saved game\nat that position"), cursor hidden | DAC |
| `load-failed` | raw shot `captures/slice83/load-failed.png` (copied byte for byte, RGBA, alpha 255); DS `slice83/load-failed.bin` | map-new, Esc, `'l'`, `'1'`, `OpenFailed` → `59D4(5CB4)` ("Load Failed\nCould not open file"), cursor hidden | DAC |

Provenance gap (owner captures C-33..C-35, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-,
text-, and unit-level only, and the tests say so:

- C-33: Map, Esc, S, key 4 (empty slot) and key 1 (occupied `"Falcon2"`): raw shots of `"Enter a Game Description"` waiting in `36ED` + DS; plus a 48-`'M'` description clipped at `DS:5C42` `(36,46)-(284,153)` (standalone `7852`/`36ED` & `5C42` clip goldens; today `7852` is verified behind the error boxes in `slice74`/`slice78`).
- C-34: `--args k` (no mouse): Esc, Enter (Save slots), raw shot + DS of `5BCC` with sprite #1 marks and lit slot 1; plus Load empty slot 4 `"Hit any key to continue"` box (no-mouse Save/Load slot & error box goldens).
- C-35: Save slot 4, delete `3.csv` outside DOS, reopen Load slots; and boot with 0 `.csv` files, open Load slots, logging `7996` return and `7A54` `[bp-2]` (live confirmation of Q-SAVE-02, proven by listing `7A5C..7A75` & `799E..7A4A`).

## Land Battle (Plan 4a)

Tests: `BattleGoldenTest` and `BattleEndToEndTest`. Run with `CENTURION_DATA_DIR=<game dir>`; DS cross-checks and captured battle
state loading also need `CENTURION_RE_DIR=<RE repo>`. All 13 PNGs are byte copies of verified 320×200 captures: 10 are 8-bit sRGB
RGBA with alpha 255 everywhere (`20-battle-tactic-raw.png`, `01..08-*-raw.png`, `02-battle-report-raw.png`) and 3 are 8-bit sRGB
RGB (`09`/`10`/`11-*-vga.png`). All 13 are accepted by `compareGolden` and verified against `tools/panel.py` at 64,000/64,000 pixels
equal.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `battle-tactic` | raw shot `captures/slice15/screens/20-battle-tactic-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice15/panels/battle-tactic.bin` | Asia (`p = 9`, desert `DESERT.CBM`) deployed units + `Choose Tactic` menu `DS:73C8` mode 2 (`tools/panel.py battle --menu 73C8 2`, 64,000/64,000) | DAC |
| `battle-bar` | raw shot `captures/slice16/screens/01-battle-bar-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/battle-bar.bin` | Asia battle command bar open (`ov2:D92D`, `tools/panel.py battle --bar`, 64,000/64,000) | DAC |
| `battle-orders` | raw shot `captures/slice16/screens/02-battle-orders-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/battle-orders.bin` | Command bar + all Roman orders overlay (`ov2:DA00`, `tools/panel.py battle --bar --orders`, 64,000/64,000) | DAC |
| `battle-cohort` | raw shot `captures/slice16/screens/03-battle-cohort-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/battle-cohort.bin` | Command bar + Roman cohort 4 unit panel & order path (`ov2:DC72`, `DA35`, `tools/panel.py battle --bar --unit 4 --path 4`, 64,000/64,000) | DAC |
| `battle-after-drag` | raw shot `captures/slice16/screens/04-after-drag-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/after-drag.bin` | Command bar after dragging cohort 4 (`tools/panel.py battle --bar`, 64,000/64,000) | DAC |
| `battle-release-cohort` | raw shot `captures/slice16/screens/05-release-cohort-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/release-cohort.bin` | Command bar + `"Release Cohort IV"` box (`ov2:D7E8`, `tools/panel.py battle --bar --release 4`, 64,000/64,000) | DAC |
| `battle-cohort3` | raw shot `captures/slice16/screens/06-cohort3-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/cohort3.bin` | Command bar + Roman cohort 3 unit panel & order path (`tools/panel.py battle --bar --unit 3 --path 3`, 64,000/64,000) | DAC |
| `battle-run-away` | raw shot `captures/slice16/screens/07-run-away-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/run-away.bin` | Command bar + `"Run Away!"` box (`ov2:D77C`, `tools/panel.py battle --bar --run-away`, 64,000/64,000) | DAC |
| `battle-roman-general` | raw shot `captures/slice16/screens/08-roman-general-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice16/panels/roman-general.bin` | Command bar + Roman general (unit 12) Charisma/Voice panel, order path & voice circle (`ov2:DC72`, `DA35`, `tools/panel.py battle --bar --unit 12 --path 12`, 64,000/64,000) | DAC |
| `battle-enemy-unit` | raw shot `captures/slice16/screens/09-enemy-unit-vga.png` (copied byte for byte, RGB); DS `slice16/panels/enemy-unit.bin` | Command bar + enemy unit 21 panel (`ov2:DC72`, `tools/panel.py battle --bar --unit 21`, 64,000/64,000) | DAC |
| `battle-enemy-general` | raw shot `captures/slice16/screens/10-enemy-general-vga.png` (copied byte for byte, RGB); DS `slice16/panels/enemy-general.bin` | Command bar + enemy general (unit 29) `"General"` panel (`ov2:DC72`, `tools/panel.py battle --bar --unit 29`, 64,000/64,000) | DAC |
| `battle-panicked` | raw shot `captures/slice16/screens/11-panicked-vga.png` (copied byte for byte, RGB); DS `slice16/panels/panicked.bin` | Command bar + panicked Roman cohort 5 panel (`"Panicked"` in colour 4) & path (`tools/panel.py battle --bar --unit 5 --path 5`, 64,000/64,000) | DAC |
| `battle-report` | raw shot `captures/slice17/screens/02-battle-report-raw.png` (copied byte for byte, RGBA, alpha 255); DS `slice17/panels/report.bin` + `report-before.bin` | Defeat battle report (`ov2:E3FA..E58B`, legion 0 vs army 0 in Asia, numbers `4295/2541/155/2139`, `tools/panel.py report`, 64,000/64,000) | DAC |

Provenance gap (owner captures C-36..C-39, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-,
text-, and unit-level only, and the tests say so:

- C-36: New game, Legion I Ital → Alpes (`p = 11`), Go to War: raw 320×200 shots + DS of `Choose Formation` (`DS:73B6`, over `BATTLENW.CBM + WATER.CBM`), `Choose Tactic` (`DS:73C8`, `BG`/`BI` barbarian sprites & remap `DS:7262[11] = 8`), and victory `Battle Report` (`"A Glorious Victory!"`) (grassland, `Choose Formation`, barbarian `BG`/`BI`, and victory report pixel goldens; all 13 existing raw goldens are desert + non-barbarian + defeat).
- C-37: `--args k` (no-mouse battle): raw 320×200 shots + DS of `Choose Formation` / `Choose Tactic` (`5901` marks + lit item) and command bar keypad target editing (no-mouse battle pixel goldens; `slice27/28` logs are DS-only and `slice27/screens/23-k-tactic.png` is 320×240 stretched).
- C-38: Live battle with sound enabled (`DS:3EE9 = 0xFF`): tick log across `ov2:E052..E079` (live confirmation of the 432-tick `0x1B0` fanfare wait `C2A6` → `C2A7`; code-read today).
- C-39: Live battle with `> 17` units on one side (`ov2:C478`/`C581`), plus live `453B` Strengthen on a 0-man legion (live confirmation of `Q-LAND-03` deployment overflow and `Q-LEGION-03` divide-by-zero; proven by listing today).

## Sea Duel (Plan 4b)

Tests: `NavalGoldenTest` and `NavalEndToEndTest`. Run with `CENTURION_DATA_DIR=<game dir>`; DS cross-checks and captured naval
state/index loading also need `CENTURION_RE_DIR=<RE repo>`. All 7 PNGs are byte copies of verified 320×200 captures (verified
byte-identical with `cmp` and SHA-256): 2 are 8-bit sRGB RGBA with alpha 255 everywhere (`12-flagship-menu-raw.png`,
`23-sea-tides-raw.png`, per Plan 3b/4a convention) and 5 are 8-bit sRGB RGB (`24-sea-grapple-vga.png`, `25-sea-burn-vga.png`,
`01-sea-board-vga.png`, `02-sea-turn-vga.png`, `03-sea-sink-vga.png`). All 7 are accepted by `compareGolden` / `checkGoldenRect`
and verified against `tools/panel.py` (`tools/proofs.py`).

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `sea-flagship` | raw shot `captures/slice16/screens/12-flagship-menu-raw.png` (copied byte for byte, 320×200 RGBA, alpha 255); DS `slice16/panels/flagship-menu.bin` | `DS:9750` flagship menu mode 2 (`ov5:C2E6..C2F8`, `tools/panel.py menu ... 9750 2`); rect `(110,70)-(210,130)` only (`6,161/6,161` pixels equal) | DAC |
| `sea-tides` | raw shot `captures/slice17/screens/23-sea-tides-raw.png` (copied byte for byte, 320×200 RGBA, alpha 255); DS `slice17/panels/sea-tides.bin` | Tides `yesNo` box `DS:935A` (`ov5:B3BA..B3FB`, `tools/panel.py yesno ... 935A`); rect `(92,70)-(226,128)` only (`7,965/7,965` pixels equal) | DAC |
| `sea-grapple` | raw shot `captures/slice17/screens/24-sea-grapple-vga.png` (copied byte for byte, 320×200 RGB); DS `slice17/panels/sea-grapple-before.bin` + `sea-grapple.bin` | Combat pass frame with grapple hook `BOMBS[58..65]` (`ov5:B32C..B365`, `BA7A`, `tools/panel.py sea ... --pass sea-grapple-before.bin`), full frame `64,000/64,000` pixels equal | DAC |
| `sea-burn` | raw shot `captures/slice17/screens/25-sea-burn-vga.png` (copied byte for byte, 320×200 RGB); DS `slice17/panels/sea-burn-before.bin` + `sea-burn.bin` | Combat pass frame with burning enemy ship `BOMBS[48..50]` (`ov5:B96A`→`CD4B`, `DS:C3A0` poked to `0x28` the pass before, `tools/panel.py sea ... --pass sea-burn-before.bin`), full frame `64,000/64,000` pixels equal | DAC |
| `sea-board` | raw shot `captures/slice18/screens/01-sea-board-vga.png` (copied byte for byte, 320×200 RGB); DS `slice18/panels/sea-board-before.bin` + `sea-board.bin` | Boarding frame with `SMOK[1]` at ship midpoint and no grapple hooks (`ov5:BC62`, `SI = 1`, `tools/panel.py sea ... --board 1 sea-board-before.bin`), full frame `64,000/64,000` pixels equal | DAC |
| `sea-turn` | raw shot `captures/slice18/screens/02-sea-turn-vga.png` (copied byte for byte, 320×200 RGB); DS `slice18/panels/sea-turn.bin` | Wreck-turn frame (`ov5:D3F2`, `BP = 0xCB88`, `SI = 2`, survivor + turning wreck + `SMOK[2]`, `tools/panel.py sea ... --turn cb88 2`), full frame `64,000/64,000` pixels equal | DAC |
| `sea-sink` | raw shot `captures/slice18/screens/03-sea-sink-vga.png` (copied byte for byte, 320×200 RGB); DS `slice18/panels/sea-sink-before.bin` + `sea-sink-before-vga.bin` + `sea-sink.bin` | Incremental sinking + shark frame (`ov5:D60C`, `BP = 0xCB88`, `SI = 9`, `tools/panel.py sea ... --sink sea-sink-before-vga.bin cb88 9 sea-sink-before.bin`), full frame `64,000/64,000` pixels equal | DAC |

Raw 64,000-byte VGA index dumps without PNGs (never synthesized into PNGs; tested directly against `display.screen.pixels` at `64,000/64,000` palette indices in `NavalGoldenTest` when `CENTURION_RE_DIR` is set):

- `captures/slice16/panels/duel-intro-vga.bin` + `duel-intro.bin` (`GALLEYS.LZW` + `FLAG` frame `1`, `tools/panel.py sea ... --intro 1`, `64,000/64,000` indices equal)
- `captures/slice16/panels/duel-start-vga.bin` + `duel-start.bin` (initial sea frame `ov5:BEAE`, `tools/panel.py sea ... --start`, `64,000/64,000` indices equal)
- `captures/slice16/panels/duel-pass-vga.bin` + `duel-pass.bin` (active duel pass `ov5:B32C`, `tools/panel.py sea ... --pass`, `64,000/64,000` indices equal)

Uncaptured sea screens (no raw 320×200 PNG exists in the RE repo; verified via DS, text, and unit assertions until captured):
- Final duel result boxes (`ov5:B59F..B695`: victory, defeat, both sunk, enemy flight, retreat)
- Boarding outcome boxes (`ov5:BCD9..BD38`: Roman capture, enemy capture, both wiped)
- 2-item flagship menu (`ov5:C274`, e.g. Trireme + Galleon only) and no-mouse (`--args k`, `DS:00BA == 0`) flagship menu (`5901` lit item) and Tides Yes/No box
- Intro water DAC cycling live RGB (`ov5:C1BB`, `DS:9778..97B9` after `>= 5` ticks)
- Both-sunk same-kind sinking frame (`ov5:D6DD..D6E3`, `C37A == C37B`, `Q-NAVAL-06`)
- Mid-flight fire-pot (`BOMBS[0..31]` / splash `51..57`), mid-flight arrow volley (`BOMBS[32..47]`), and non-default HUD oar-message strips (`"STOPPED"`, `"CRUISING SPEED"`, `"ATTACK SPEED"`, `"RAMMING SPEED"`)

Provenance gap (owner captures C-40..C-45, not yet archived in the RE repo). Until they are, the assertions they unblock are DS-,
text-, and unit-level only, and the tests say so:

- C-40: Raw 320×200 RGBA screenshots (matching `slice16/panels/duel-{intro,start,pass}.bin`) of the intro (`GALLEYS.LZW` + `FLAG` frame 1 + cycled water DAC RGBs after `>= 5` ticks), initial sea frame (`BEAE`), and active duel pass (`B32C`).
- C-41: Raw 320×200 shots + DS of final duel result boxes (`ov5:B59F..B695`: victory, defeat, both sunk, enemy flight, retreat) and boarding outcome boxes (`ov5:BCD9..BD38`: Roman capture, enemy capture, both wiped).
- C-42: Raw 320×200 shots + DS of a 2-item flagship menu (`ov5:C274`, e.g. Trireme + Galleon only) and `--args k` (no-mouse, `DS:00BA == 0`) flagship menu (`5901` lit item) + Tides Yes/No box.
- C-43: Raw 320×200 shots + DS of mid-flight fire-pot (`BOMBS[0..31]` / splash `51..57`), mid-flight arrow volley (`BOMBS[32..47]`), and HUD oar-speed strings (`"STOPPED"`, `"CRUISING SPEED"`, `"ATTACK SPEED"`, `"RAMMING SPEED"`).
- C-44: Live both-sunk duel where both flagships have the same ship kind (`C37A == C37B`, e.g. both Triremes), capturing DS + raw 320×200 sinking frame (`ov5:D6DD..D6E3`, live confirmation of `Q-NAVAL-06`).
- C-45: Live sea duel with a 0-ship Marauding Fleet (`Q-FLEET-03`) or 0-ship Roman fleet entering `ov5:B12A`, plus live `017f:3B77` / `017f:20F2` zero-ship boarding/storm (live confirmation of `Q-NAVAL-03` and `Q-NAVAL-05`).

## Chariot race & victory parade (Plan 4c)

Tests: `RaceGoldenProvenanceTest`, `RaceGoldenTest`, and `RaceEndToEndTest`. Run with `CENTURION_DATA_DIR=<game dir>`; DS
cross-checks, byte-identity checks, and paired VGA index dump comparisons also need `CENTURION_RE_DIR=<RE repo>`. All 16 PNGs
are byte-for-byte copies of verified 320×200 captures in the read-only RE repo (verified byte-identical with `cmp`, never
re-encoded): 3 are 8-bit sRGB RGBA (`ct=6`) with `alpha=255` everywhere (`13-race-anyway-raw.png`, `03-race-cards-raw.png`,
`04-race-card-player-raw.png`) and 13 are 8-bit sRGB RGB (`ct=2`) CMAP-rendered `*-vga.png` paired with 64,000-byte `*-vga.bin`
VGA index dumps (`0/64,000` pixel diffs against their paired `*-vga.bin` through `CENT/CMAP.BIN`).

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `race-anyway` | raw shot `captures/slice16/screens/13-race-anyway-raw.png` (copied byte for byte, 320×200 RGBA `ct=6`, alpha 255); DS `slice16/panels/race-anyway.bin` | Prepare menu (`DS:88F8`, lit item 0) + `"Race Anyway?"` `yesNo(87BA)` + pointer `(155, 92)` (`proofs.py` checks 4,371-px box `(113,76)-(205,122)`; full `64,000/64,000` px) | DAC |
| `race-frame` | CMAP-rendered `captures/slice16/screens/14-race-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice16/panels/race-vga.bin` + `race-{before,after}.bin` | Live race frame (`64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-cards` | raw shot `captures/slice17/screens/03-race-cards-raw.png` (copied byte for byte, 320×200 RGBA `ct=6`, alpha 255); DS `slice17/panels/race-cards.bin` | Opponent race cards (`64,000/64,000` px) | DAC |
| `race-card-player` | raw shot `captures/slice17/screens/04-race-card-player-raw.png` (copied byte for byte, 320×200 RGBA `ct=6`, alpha 255); DS `slice17/panels/race-card-player.bin` | Player race card with its `"Click to continue"` box (`messageBox(3E02)`) on screen (`64,000/64,000` px) | DAC |
| `race-gallery` | CMAP-rendered `captures/slice17/screens/05-gallery-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/gallery-vga.bin` + `gallery.bin` | Gallery pawing frame (`bp=CB96`, `64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-wreck` | CMAP-rendered `captures/slice17/screens/10-race-wreck-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/race-wreck-vga.bin` + `race-wreck{-before,}.bin` | Player wreck frame (`64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-medics` | CMAP-rendered `captures/slice17/screens/11-medics-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/medics-vga.bin` + `medics.bin` | Medics seq 0 Phase 2 frame 0 (`bp=CB9E si=0 ptr=8B3A`, `35,200/35,200` view indices) | DAC / VGA idx |
| `race-medics-22` | CMAP-rendered `captures/slice17/screens/12-medics-22-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/medics22-vga.bin` + `medics22.bin` | Medics seq 0 Phase 2 frame 22 (`bp=CB9E si=16h ptr=8B66`, `35,200/35,200` view indices) | DAC / VGA idx |
| `race-finish` | CMAP-rendered `captures/slice17/screens/15-race-finish-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/race-finish-vga.bin` + `race-finish{-before,}.bin` | Race finish frame (`64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-parade-1` | CMAP-rendered `captures/slice17/screens/16-parade1-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/race3-parade1-vga.bin` + `race3-parade1.bin` | Race win parade Phase 1 (`bp=CB9C phase=1`, `64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-parade-2` | CMAP-rendered `captures/slice17/screens/17-parade2-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice17/panels/race3-parade2-vga.bin` + `race3-parade2.bin` | Race win parade Phase 2 (`bp=CB9C phase=2`, `64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-gallery-gallop` | CMAP-rendered `captures/slice18/screens/04-gallery-gallop-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice18/panels/race-gallop-vga.bin` + `race-gallop.bin` | Gallery entrance gallop frame (`bp=CB96 --gallop`, `64,000/64,000` VGA indices) | DAC / VGA idx |
| `race-medics-runin` | CMAP-rendered `captures/slice18/screens/05-medics-runin-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice18/panels/race-runin-vga.bin` + `race-runin.bin` | Medics seq 0 Phase 1 run-in (`bp=CB9E si=4 --run-in`, `35,200/35,200` view indices) | DAC / VGA idx |
| `race-medics-leave` | CMAP-rendered `captures/slice18/screens/06-medics-leave-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice18/panels/race-leave-vga.bin` + `race-leave.bin` | Medics seq 0 Phase 3 leave (`bp=CB9E si=3 --leave`, `35,200/35,200` view indices) | DAC / VGA idx |
| `victory-parade-1` | CMAP-rendered `captures/slice18/screens/07-victory-parade1-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice18/panels/victory-parade1-vga.bin` + `victory-parade1.bin` | Strategic victory parade Phase 1 (`bp=CBCE phase=1`, `64,000/64,000` VGA indices) | DAC / VGA idx |
| `victory-parade-2` | CMAP-rendered `captures/slice18/screens/08-victory-parade2-vga.png` (copied byte for byte, 320×200 RGB `ct=2`); paired `slice18/panels/victory-parade2-vga.bin` + `victory-parade2.bin` | Strategic victory parade Phase 2 (`bp=CBCE phase=2`, `64,000/64,000` VGA indices) | DAC / VGA idx |

Excluded non-raw captures (NOT copied into `golden/`):
- `captures/slice69/screens/01-key-phase1.png` and `captures/slice69/screens/02-mouse-phase1.png` are **320×240 stretched** (not raw 320×200 VGA frames) and are therefore excluded from `golden/`; `slice69`'s DS/RNG/frame-count state is verified in replay/unit tests instead.

Uncaptured 4c screens (no raw 320×200 capture exists in the RE repo, see Owner Captures `C-46..C-51`). Compared with 320×240
shots scaled back to 320×200:
- Prepare, betting (`Your Bet: N Talents`, available talents) and skulduggery menus, and the bribe, physician and "only once" boxes: 12 screens in `RacePrepParityTest.betAndSkulduggeryScreensMatchTheShots`
- Race result boxes: `RaceReplayTest.liveRacesMatchTheRecordings`

No picture at all, so DS-, text-, and unit-level only:
- Skulduggery's gods, everyone-bribed and too-poor boxes, `"Are You Sure\nYou Don't Want To Race?"` (`DS:8814`), and the unaffordable chariot box (`DS:880A`)
- Medics sequence 1 (`rand(2) == 0`, `DS:8B20`/`8B72`, 26 frames)
- The victor standing in the last chariot in Victory Parade Phase 1 (`ov4:C09D..C0BD`): still off screen in `victory-parade-1` (`GalleryParadeTest.theVictorStandsInTheLastChariotOfTheVictoryOnly`)
- `--args k` (no-mouse, `DS:00BA == 0`) race prep menus and boxes

The Victory Parade Phase 1 cut frames (`slice69`) exist only at 320×240; their DS and RNG are checked, not their pixels.

Provenance gap (owner captures C-46..C-51, not yet archived in the RE repo). Until they are, the assertions they unblock are
DS-, text-, and unit-level or against scaled shots, as above:

- C-46: Raw 320×200 RGBA shots + DS of unobstructed `How Shall We Prepare?` (`DS:88F8`), `What Will You Bet?` (`DS:890A`, with non-zero bet & `44E5(AABC)` available talents), and `What Skulduggery?` (`DS:891C`) + Bribe/Physician/Gods/Once boxes.
- C-47: Raw 320×200 RGBA shots + DS of race result boxes (`ov4:CAC2`/`CBA0`: 1st, 2nd, 3rd, 4th, and `"You Failed To Finish"`).
- C-48: Raw 320×200 RGBA shot + VGA dump + DS of Medics sequence 1 (`rand(2) == 0`, `DS:8B20`/`8B72`, frames 17..25 where seq 1 diverges from seq 0).
- C-49: Live race recording (`tools/racelog.py`) steered actively with DOS mouse movement & mouse buttons (crossing `x > 300` / `x < 20` edge recenter `ov4:CF3F` and pressing Left/Right/Both buttons while `STATE != 0`).
- C-50: Live race recording exercising `Q-RACE-01` rect-5 spill into `DS:C350..C353` (`LEAD` / `MED` ptr) and a live equal-`ACC` result tie (`ov4:CA52` `rand(1)`).
- C-51: Raw 320×200 shots + DS of `--args k` (no-mouse, `DS:00BA == 0`) race prep menus (`5901` sprite #1 marks), raw 320×200 Victory Parade Phase 1 cut frames, and a raw 320×200 shot + VGA dump + DS of Victory Parade Phase 1 with the victor in the last chariot on screen (`ov4:C09D..C0BD`).

## Gladiator show (Plan 4d)

Tests: `ArenaGoldenProvenanceTest`, and `ArenaGoldenTest`. The 11 PNGs are byte-for-byte copies of
320×200 captures in the read-only RE repo: 8 raw shots, 8-bit RGBA with alpha 255 everywhere, and 3 `*-vga.png` in RGB, drawn
from a 64,000-byte `*-vga.bin` dump of video memory. The DS dumps are in `captures/`. "Pointer": the picture shows it
(`DS:0686` = FFFF).

| golden | source | on screen; DS dump | compared through |
|---|---|---|---|
| `arena-title` | raw shot `captures/slice17/screens/06-arena-title-raw.png` | Title; `slice17/panels/arena-title.bin` | DAC |
| `arena-two-gladiators` | raw shot `captures/slice19/amph/two-gladiators-raw.png` | Title with the box "You Cannot Afford Two Gladiators." (`DS:7CC2`), no pointer; `slice19/amph/after-poor-buy.bin` (taken later, back in Italia: `DS:0686` is FFFF there) | DAC |
| `arena-buy-cards` | video memory `captures/slice17/screens/13-arena-buy-cards-vga.png` | Six cards to buy from; `slice17/panels/arena-buy-cards.bin`, `arena-buy-cards-vga.bin` | DAC / VGA idx |
| `arena-buy` | raw shot `captures/slice17/screens/07-arena-buy-raw.png` | The same with the box "Select a Gladiator for You to Control" (`DS:7CE4`); `slice17/panels/arena-buy.bin` | DAC |
| `arena-training` | raw shot `captures/slice18/screens/09-arena-training-raw.png` | Menu "How Much Training?" (`DS:7CB0`) over the cards, pointer at (48,46); `slice18/panels/arena-training.bin`. Slot 0 there (`DS:CB9A`) is already 12, the cat; the picture still shows man 4 | DAC |
| `arena-pick-cards` | video memory `captures/slice17/screens/14-arena-pick-cards-vga.png` | Six opponents, pointer at (136,111); `slice17/panels/arena-pick-cards.bin`, `arena-pick-cards-vga.bin` | DAC / VGA idx |
| `arena-pick` | raw shot `captures/slice17/screens/08-arena-pick-raw.png` | The same with the box "Select a Gladiator To Fight Against" (`DS:7D59`), no pointer; `slice17/panels/arena-pick.bin` | DAC |
| `arena-versus` | raw shot `captures/slice16/screens/15-versus-raw.png` | The two men before the bout, with an empty box (`DS:7BC6`); `slice16/panels/versus.bin` | DAC |
| `arena-bout` | video memory `captures/slice16/screens/16-bout-vga.png` | A pass of the bout; `slice16/panels/bout.bin`, `bout-vga.bin` | DAC / VGA idx |
| `arena-thumbs` | raw shot `captures/slice16/screens/17-thumbs-raw.png` | Box "Thumbs Up or Down?" (`DS:800E`); `slice16/panels/thumbs.bin`. The men's states there are past the last drawn frame: the picture shows 12 (`DS:AA58`) and 11 (`DS:AA70`) | DAC |
| `arena-thumbs-crowd` | raw shot `captures/slice17/screens/09-thumbs-raw.png` | The same after another bout; `slice17/panels/thumbs.bin`, the men as drawn from `thumbs-last.bin` | DAC |

`captures/slice19/amph/spend-50-raw.png` needs no golden: `PanelFlowTest` compares it.

No capture at all, so read from the listing only and tested without a recording:
- A missed click on the cards, a click on the title, and fewer than six free men (`Q-ARENA-03`, `Q-ARENA-04`, `Q-ARENA-05`)
- A guard held into the vote (`Q-ARENA-06`), and a press between two orders (`Q-ARENA-07`)
- Any part of the show without a mouse
- The wall clamp of a cat (`ov3:BDDD`), which cannot run in play. Right wall (x > `0x122`): a cat there is always close to the player, so it never advances. Left wall (x < `0x1E`): a cat steps back only from x >= `0x1E` (`BD6C..BD77`). A cat at the left wall is recorded (`captures/slice52/wall`, x 27, `BD73`)
- Difficulty 1 (0, 2 and 3 are recorded)
- Which song is heard: the recordings hold `DS:3EEE` only. `SongTourTest` follows the songs of every scene, read from the listing

No raw 320×200 picture (320×240 stretched shots exist for some and are not used):
- The refund and "too dear" boxes (`DS:7D0A`, `DS:7D7D`), a cat's training menu, the end walk, the picture after a down vote, and the last, empty box (`DS:7BC7`)

Provenance gap (owner captures C-52..C-56, not yet archived in the RE repo):

- C-52: Click beside the cards and let go there; then a second try, letting go over a card. Confirms the hang (`Q-ARENA-03`).
- C-53: Title: click for 2 s without a key. Confirms that clicks are ignored (`Q-ARENA-04`).
- C-54: Escape six men, then open the show: DS with the stack at `CB9A..CB9F`, and a raw picture. Shows what DOS really deals (`Q-ARENA-05`).
- C-55: Raw 320×200 shots + DS of the boxes `DS:7D0A` and `DS:7D7D`, a cat's training menu, the end walk, the frame after a down vote and the box `DS:7BC7`; and all menus with `--args k` (no mouse).
- C-56: Down held from the last blow through the vote box, with `tools/arenalog.py`. Confirms the instant vote (`Q-ARENA-06`).
