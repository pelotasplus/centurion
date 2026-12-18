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
