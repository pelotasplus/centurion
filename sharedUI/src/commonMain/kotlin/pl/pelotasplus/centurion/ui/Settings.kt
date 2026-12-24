package pl.pelotasplus.centurion.ui

/** What the app remembers between runs. [dataDir]: the folder of the game data, null if none was chosen. */
data class Settings(
    val volume: Int = 100,
    val touchControls: Boolean = false,
    val dataDir: String? = null,
    val fullScreen: Boolean = false,
) {
    /** The text of the settings file; [unknown]: lines of the old file to keep. */
    fun format(unknown: List<String> = emptyList()): String = buildList {
        add("$HEADER 1")
        add("$VOLUME=${volume.coerceIn(0, 100)}")
        add("$TOUCH_CONTROLS=${onOff(touchControls)}")
        // A name with a line break would read back as other lines.
        if (dataDir != null && dataDir.none { it == '\n' || it == '\r' }) add("$DATA_DIR=$dataDir")
        add("$FULL_SCREEN=${onOff(fullScreen)}")
        addAll(unknown)
    }.joinToString("\n", postfix = "\n")

    companion object {
        private const val HEADER = "centurion-settings"
        private const val VOLUME = "volume"
        private const val TOUCH_CONTROLS = "touch-controls"
        private const val DATA_DIR = "data-dir"
        private const val FULL_SCREEN = "full-screen"
        private val firstLine = Regex("$HEADER ([1-9][0-9]*)")

        private fun onOff(on: Boolean) = if (on) "on" else "off"

        fun parse(text: String): ParsedSettings {
            val lines = text.removePrefix("\uFEFF").lines() // some Windows editors add the mark
            val version = firstLine.matchEntire(lines.first())?.groupValues?.get(1) ?: return ParsedSettings.Damaged
            var settings = Settings()
            val unknown = mutableListOf<String>()
            for (line in lines.drop(1)) {
                if (line.isEmpty()) continue
                val value = line.substringAfter('=', "")
                settings = when (line.substringBefore('=')) {
                    VOLUME -> settings.copy(volume = value.toIntOrNull()?.coerceIn(0, 100) ?: Settings().volume)
                    TOUCH_CONTROLS -> settings.copy(touchControls = value == "on")
                    DATA_DIR -> settings.copy(dataDir = value.takeIf { it.isNotBlank() })
                    FULL_SCREEN -> settings.copy(fullScreen = value == "on")
                    else -> settings.also { unknown += line }
                }
            }
            return if (version == "1") ParsedSettings.Known(settings, unknown) else ParsedSettings.Newer(settings)
        }
    }
}

sealed interface ParsedSettings {
    data class Known(val settings: Settings, val unknown: List<String>) : ParsedSettings

    /** From a later version of the app: what this one knows of it. */
    data class Newer(val settings: Settings) : ParsedSettings

    data object Damaged : ParsedSettings
}

interface SettingsStore {
    val current: Settings

    /** Why changes are lost after this run, in one line for the player; null if they are kept. Compose state where it changes: the open screen shows it. */
    val problem: String?
    val writable: Boolean get() = problem == null

    /** Holds for this run even if it cannot be written. */
    fun update(change: (Settings) -> Settings)
}

/** Remembers as long as the app runs. */
class MemorySettingsStore(initial: Settings = Settings()) : SettingsStore {
    override var current = initial
        private set
    override val problem: String? get() = null

    override fun update(change: (Settings) -> Settings) {
        current = change(current)
    }
}
