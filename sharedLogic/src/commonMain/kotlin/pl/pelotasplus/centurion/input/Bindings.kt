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
        InputContext.StrategicMapStub -> listOf(
            Binding("arrows/keypad", "scroll"),
            Binding("click", "select"),
        )
    }
}
