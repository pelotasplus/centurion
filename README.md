# Centurion

A Kotlin Multiplatform / Compose Multiplatform reimplementation of
*Centurion: Defender of Rome* (1990). Desktop (JVM) is the primary target;
Web (Wasm), Android and iOS are declared and follow later.

## Game data

No original game data is included. Supply your own copy (GOG or an original
release) and place the files in `game-data/` at the repo root. That directory
is gitignored and must never be committed.

## Build

    ./gradlew :desktopApp:run

Options (`--args="..."`): `--data-dir DIR`, `--seed N` (BIOS ticks, pins the
copy-protection question), `--no-mouse`. The game boots through the
copy-protection question and attract to the strategic map (map loop and Game Control Menu; turn
actions are not implemented yet).

## Fidelity

Original bugs/quirks and how the port handles them: [docs/quirks.md](docs/quirks.md).

## License

MIT, see [LICENSE](LICENSE). Applies to this code only, not to the game data.
Parts derived from other projects keep their own licenses, see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
