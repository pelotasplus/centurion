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

Tests: `MapGoldenTest` (Task 7), `MapBoxesTest` (Task 9), `ControlMenuGoldenTest` (Task 12), run with `CENTURION_DATA_DIR=<game dir>`.
Rows are added by Tasks 7, 9 and 12.

| golden | source | stop / seed | compared through |
|---|---|---|---|
| `map-new` | raw shot `captures/slice15/screens/02-map-new-raw.png` (== `slice3/map-275bc-raw.png`, 0 px differ); DS `slice15/panels/map-new.bin` | seed 4 handoff, MAIN `07D0` (`494A(0)`, `1CCE`), first `359B` `1BE6(B6,B8)`: pointer INIT #0 at (125,114) | DAC |
| `map-0csv` | raw shot `captures/slice15/screens/15-0csv-map-raw.png`; DS `slice15/panels/0csv-map.bin` | as `map-new`, then `scatter(0.CSV)`, `494A(0xFF)`; pointer (125,114) = capture `B6/B8` | DAC |
| `date-274bc` | shot `captures/slice3/end-turn-1.png` (listing L4039–4042) | as `map-new`, turn 1, `494A(0xFF)`; only rect (277,2)-(317,18) compared | DAC |
| `date-0ad` | shot `captures/slice3/end-turn-0ad.png` (listing L4039–4042) | as `map-new`, turn 275, `494A(0xFF)`; only rect (277,2)-(317,18) compared | DAC |
| `namebox-31` | raw shot `captures/slice15/screens/04-namebox-raw.png`; DS `slice15/panels/namebox.bin` (`AC60` "Mare Adriaticum") | as `map-new`, then `720B(31)`: box (116,81)-(202,117) (`tools/panel.py box`), pointer hidden (`1D55(0)`) | DAC |

`date-274bc`/`date-0ad` have no `-raw` suffix, so they were checked as raw VGA before copying (2026-12-19, `tools/png.py`):
against `slice3/map-275bc-raw.png` each differs in 244 (`0ad`) / 220 (`274bc`) pixels, all inside the date rect
(277,2)-(317,18) or the two pointer boxes (pointer at (125,114) in the base shot, (125,114)-(135,129); at ~(250,10) in
the end-turn shots, (250,10)-(260,25)). Every other pixel is equal, so the shots are unscaled raw frames.
All five were RGBA and rewritten as RGB with `tools/png.py` (pixels unchanged).
