# Centurion - Compose Multiplatform Remake

This project brings *Centurion: Defender of Rome* (1990) to modern platforms: you start as an officer
with one legion and try to conquer the known world for Rome. The rules, the pictures and the AdLib
music are rebuilt in Kotlin from the DOS version and checked against recordings of it. It runs on
Desktop and Web; Android and iOS are to follow.

It is playable end to end, from the title to the victory parade — and in your browser:

**[centurion.pelotasplus.dev →](https://centurion.pelotasplus.dev/)**

## Features

- The whole campaign: the map and its turns, provinces, legions, fleets and tributes
- Negotiation, land battles, sea duels, the chariot race and the gladiator show
- The original's rules, random numbers and timing, with most of its quirks
- Music played live, by the original's sound driver on an emulated AdLib chip
- Everything is read from your own game files; nothing needs converting first
- Touch buttons on phones and tablets
- Bugs, bugs, and more bugs. Help me squash them!

Not in the original:

- **Debug menu**: F12 helps you a little; see [below](#debug-menu)
- **Restart** after a victory, a defeat or quitting, instead of going back to DOS
- The copy protection accepts any answer

## Platforms

| Platform | Status |
|----------|--------|
| Desktop (JVM) | The main target, tried on Apple silicon Macs. Windows and Linux are configured but were never built |
| **[Web (Wasm)](https://centurion.pelotasplus.dev/)** | Deployed; saves are lost when the page is closed or reloaded |
| Android | Builds, but shows only a placeholder |
| iOS | The shared code is set up for it; there is no app yet |

### Controls

The game is played with the mouse. F1 lists all keys for the screen you are on.

| Key | Action |
|-----|--------|
| F1 | Help |
| F11, or Ctrl+Cmd+F on a Mac | Full screen (desktop) |
| F12 | Debug menu |
| Pause | Pause |
| Ctrl+S | Sound on / off |

On the map:

| Key | Action |
|-----|--------|
| Left click | Open or name a place |
| Right click, or a long press | Local legions |
| E | End the turn |
| F / L / P | Fleets / legions / provinces |
| M | Redraw the map |
| Esc | Game Control Menu |
| Q | Quit |

In action:

| | Keys |
|---|------|
| Land battle | Click, Space or Enter opens the command bar; drag a cohort to give it an order |
| Sea duel | Arrows or `W` `A` `S` `D` row and turn, Space fires, Enter grapples, `R` without Shift retreats |
| Chariot race | Mouse or arrows steer and brake, Up or both mouse buttons whip, left or right click lashes |
| Arena | Left / Right advance and step back, Up / Down guard, Home / End attack |

### Saves

There is no autosave. On the desktop the saves are kept here, with `settings.txt` (the game's folder
and full screen) beside the `saves` folder:

| System | Where |
|--------|-------|
| macOS | `~/Library/Application Support/Centurion/saves` |
| Windows | `%APPDATA%\Centurion\saves` |
| Linux | `~/.local/share/centurion/saves` |

## Getting the game data

The game's data files are not in this repository. You need your own copy of the DOS version; the
files are checked against the GOG release.

The desktop app asks for the folder at the first start and remembers it. The files stay where they
are and are only read. For the web build, and to run from the repo without being asked, put them into
`game-data/` at the root of the repo. That directory is gitignored and must never be committed.

A web build **includes** the files it finds in `game-data/`, so deploying it publishes them.
The deployed site asks for a password, kept in the Cloudflare secret `SITE_PASSWORD`; change it with
`npx wrangler secret put SITE_PASSWORD`.

## Quick Start

You need Java 17 or newer.

```bash
# Run desktop application
./gradlew :desktopApp:run
./gradlew :desktopApp:run --args="--data-dir PATH/TO/GAME"

# Build the desktop app, which needs no Java
./gradlew :desktopApp:createDistributable

# Run the web build
./gradlew :webApp:wasmJsBrowserDevelopmentRun

# Build for Android
./gradlew :androidApp:assembleDebug
```

The desktop app goes to `desktopApp/build/compose/binaries/main/app`. It is not signed, so a Mac
blocks a downloaded copy until you allow it.

Options of the desktop app, for one run only:

| Option | Meaning |
|--------|---------|
| `--data-dir DIR` | Folder of the game data |
| `--saves-dir DIR` | Folder of the saves |
| `--settings-file FILE` | Settings file |
| `--seed N` | Fixes the random numbers (BIOS ticks) |
| `--no-mouse` | Plays as on a PC without a mouse |

### Modules

- `sharedLogic` — reading the data, rules, pixel drawing, sound driver and chip. No Compose
- `sharedUI` — the Compose screens, input, sound output and saves. The game is drawn into a 320x200 `Framebuffer`
- `desktopApp`, `webApp`, `androidApp` — start-up and finding the player's files

The version is `centurion` in `gradle/libs.versions.toml`. A new or updated library must be added to
`licenses/libraries.txt`; the build of the app and a test check that.

### Tests

```bash
./gradlew :sharedLogic:jvmTest :sharedLogic:wasmJsBrowserTest :sharedUI:jvmTest :desktopApp:test
```

Tests that need the original skip without it. Environment variables say where it is:

```bash
CENTURION_DATA_DIR=...   # the game data
CENTURION_RE_DIR=...     # recordings of the original, not public
```

With everything in place, battles, sea duels, races and arena bouts are replayed against recordings
of the original, and the pictures are compared with [its screenshots](golden/README.md) pixel by pixel.

### Debug menu

F12, or "Debug" at the bottom right, opens a menu; the game waits while it is open. It gives money,
men or ships on the map, helps your side a little in a fight, and shows what each answer in a talk
leads to. No button wins or ends anything. On the map the last change can be undone until the menu is
closed.

A changed game is marked, and so are its saves, by a `<slot>.csv.meta` file beside them.

### The original's bugs

Most are kept, some are fixed. [docs/quirks.md](docs/quirks.md) lists each one and why.

## Credits

- **[Spice86](https://github.com/OpenRakis/Spice86)** — a PC emulator built for reverse engineering,
  which ran the DOS game and recorded what this one is checked against.
- **[ymfm](https://github.com/aaronsgiles/ymfm)** — Aaron Giles' emulation of Yamaha's FM chips. The
  AdLib chip here is a Kotlin port of its YM3812.

And, of course, the people who made the game in 1990.

## Legal

This is a fan project for educational purposes. The game's data files are not in this repository —
you need your own copy of the game to build and run it; see
[Getting the game data](#getting-the-game-data).

*Centurion: Defender of Rome* belongs to its owners; this project is not affiliated with or endorsed
by any of them.

## License

MIT, covering the code in this repository. See [LICENSE](LICENSE). Parts derived from other projects
keep their own licenses, see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
