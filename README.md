# Centurion

A Kotlin Multiplatform / Compose Multiplatform reimplementation of
*Centurion: Defender of Rome* (1990). Desktop (JVM) is the primary target;
Web (Wasm), Android and iOS are declared and follow later.

## Run it

There is no download yet: build the app once. You need this repo, Java 17 or
newer and an internet connection; the first build fetches the rest.

    ./gradlew :desktopApp:createDistributable

On a Mac the app is then `desktopApp/build/compose/binaries/main/app/Centurion.app`.
Copy it where you like and open it. The app itself needs no Java and nothing from this repo.

At the first start the game asks for the folder of the original game. Choose it; the
game remembers it.

No original game data is included. Supply your own copy (GOG or an original
release). The files stay where they are and are only read.

F1 lists the keys, F2 opens the settings, and F11 or Ctrl+Cmd+F (on a Mac) turns
full screen on and off.

The game shows touch buttons on phones and tablets, also in their browsers.

The game remembers the chosen folder and full screen in `settings.txt` beside the folder of its saves, also of the one given with
`--saves-dir`.

On the desktop the whole game can be played: the map and its turns, negotiation,
land battles, sea duels, the chariot race, the gladiator show, saving and
loading. Web and Android still show a placeholder; iOS has no app yet.

## Debug menu

F12 or "Debug" at the bottom right (in a race and in the arena it is in Settings)
opens a menu that is not in the original. The game waits while it is open. On the
map it gives money, fame, provinces, men and ships; in a battle, race or arena it
heals, repairs or encourages your side a little or weakens the other; in a talk it
shows what each answer leads to. No button wins or ends anything. On the map the
last change can be undone until the menu is closed. The "Inspector" page shows and
changes the raw memory, which can break the game.

A changed game is marked: the menu says so, and its saves get a file
`<slot>.csv.meta` beside them, so the mark is still there after loading. Opening the
menu, looking and closing it changes nothing.

## Build

    ./gradlew :desktopApp:run                  # run from the repo
    ./gradlew :desktopApp:createDistributable  # the app
    ./gradlew :desktopApp:packageDmg           # a disk image, in desktopApp/build/compose/binaries/main/dmg

From the repo the game also looks for `game-data/` at its root and uses it without
asking. That directory is gitignored and must never be committed.

Options, for `run` as `--args="..."`, for the app after
`Centurion.app/Contents/MacOS/Centurion`: `--data-dir DIR`, `--seed N` (BIOS ticks,
pins the copy-protection question), `--no-mouse`, `--saves-dir DIR`,
`--settings-file FILE`. They hold for that run only and are never stored.

The version is `centurion` in `gradle/libs.versions.toml`. A new or updated library
must be added to `licenses/libraries.txt`; the build of the app and a test check that.

Not tested: the packages for Windows (`packageMsi`) and Linux (`packageDeb`) are
configured but were never built, as each must be built on its own system. Intel Macs
were not tried. The app is not signed with a developer account, so a Mac blocks a
copy that was downloaded until you allow it.

## Music

The game plays the original songs from your own game data, as an AdLib card did: the
original's AdLib driver and the card's sound chip are part of the game. Nothing is
prepared or stored. Ctrl+S turns the sound off and on.

## Fidelity

Original bugs/quirks and how the port handles them: [docs/quirks.md](docs/quirks.md).

## License

MIT, see [LICENSE](LICENSE). Applies to this code only, not to the game data.
Parts derived from other projects keep their own licenses, see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
