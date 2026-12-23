package pl.pelotasplus.centurion.input

/** Port help text (not game strings). */
data class Binding(val keys: String, val action: String)

object Bindings {
    val shell = listOf(
        Binding("F1", "help"),
        Binding("F2", "settings"),
        Binding("F12", "debug"),
        Binding("Pause", "pause"),
    )

    /** The original's own keys that work in every context. */
    val everywhere = listOf(Binding("Ctrl+S", "sound on / off"))

    fun forContext(c: InputContext): List<Binding> = when (c) {
        InputContext.CopyProtection -> listOf(
            Binding("A-Z, 0-9, Space", "type answer"),
            Binding("Backspace", "delete"),
            Binding("Enter", "submit (any answer accepted)"),
            Binding("Esc", "accept"),
        )
        InputContext.Attract -> listOf(
            Binding("any letter/digit, Space, Enter, Esc, Insert", "skip"),
            Binding("click/tap", "skip"),
            Binding("arrows, F-keys", "do not skip"),
        )
        InputContext.StrategicMap -> listOf(
            Binding("left click", "open / name"),
            Binding("right click (touch: long-press)", "local legions"),
            Binding("E", "End Turn"),
            Binding("F", "Fleets"),
            Binding("L", "Legions"),
            Binding("P", "Provinces"),
            Binding("M", "Redraw"),
            Binding("Esc", "Game Control Menu"),
            Binding("Q", "Quit"),
            Binding("no mouse: arrows", "move the pointer"),
            Binding("no mouse: Space, Insert", "left click"),
            Binding("no mouse: Enter, +", "right click"),
            Binding("panel: letter or click", "menu item"),
            Binding("panel, no mouse: Enter, Space", "lit item"),
            Binding("panel: Esc, C", "leave panel"),
            Binding("lists: click, no mouse: Space", "continue"),
            Binding("move: click a marked place", "move there"),
            Binding("move: Esc, own place", "stay"),
            Binding("ships: click + / - (held repeats)", "count"),
            Binding("ships, no mouse: Up / Down; Enter, Space, +", "count; buy"),
        )
        InputContext.SaveDescription -> listOf(
            Binding("A-Z, 0-9, Space", "type description"),
            Binding("Backspace", "delete"),
            Binding("Enter", "save (empty -> Untitled)"),
            Binding("Esc", "cancel"),
        )
        InputContext.LandBattle -> listOf(
            Binding("B, W, R, L / 1-5", "choose formation / tactic"),
            Binding("Esc", "cancel setup / close bar"),
            Binding("click, Space, Enter", "open command bar"),
            Binding("S", "show all orders"),
            Binding("M", "melee / release cohort"),
            Binding("R", "retreat / run away"),
            Binding("D, Esc", "done (resume battle)"),
            Binding("click + drag cohort", "set unit order"),
            Binding("no mouse: arrows", "move pointer / target"),
            Binding("no mouse: Space", "select unit / clear orders"),
            Binding("no mouse: Enter, Esc", "commit order"),
        )
        InputContext.SeaDuel -> listOf(
            Binding("Up / Down (W / S)", "increase / decrease oars"),
            Binding("Left / Right (A / D)", "turn port / starboard"),
            Binding("Space, Insert", "fire pot"),
            Binding("Enter, +", "grapple & board"),
            Binding("r (lowercase)", "retreat"),
            Binding("T, Q, G / Y, N / Esc", "flagship menu / tides / cancel"),
            Binding("click or any key", "skip intro / dismiss boxes"),
        )
        InputContext.ChariotRace -> listOf(
            Binding("Mouse move / touch drag", "steer left / right, brake (down)"),
            Binding("Left / Right click / Both", "lash left / lash right / whip"),
            Binding("Left / Right / Down (A / D / S)", "steer left / right / brake"),
            Binding("Up (W) / Up+Left / Up+Right", "whip / lash left / lash right"),
            Binding("L, M, H / R, S, B / +, -, L, D", "chariot / prep / bet / skulduggery"),
            Binding("click or any key", "skip gallery / parade / boxes"),
            Binding("Esc", "exit menu / skip medics"),
        )
        InputContext.Arena -> listOf(
            Binding("Left / Right (A / D)", "advance / step back"),
            Binding("Up / Down (W / S)", "high / low guard"),
            Binding("Left+Up / Left+Down (Home / End)", "long / short attack"),
            Binding("1-4", "training"),
            Binding("Up / Down or click", "thumbs up / down"),
            Binding("Esc", "leave the training menu (the man is lost)"),
            Binding("click or any key", "skip title / boxes"),
        )
    }
}
