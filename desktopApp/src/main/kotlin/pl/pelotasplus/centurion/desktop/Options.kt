package pl.pelotasplus.centurion.desktop

import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.ui.desktopSettingsFile
import java.io.File

/** [message] is one line for the player. */
class BadOption(message: String) : IllegalArgumentException(message)

/** The `--` options, for this run only; null: not given. [boot]: for each game, also after a restart. */
class Options(
    val dataDir: String?,
    val savesDir: File?,
    val musicDir: File?,
    val settingsFile: File?,
    val boot: () -> BootOptions,
)

/** Each option as `--name VALUE` or `--name=VALUE`; `--no-mouse` stands alone. Throws [BadOption]. */
fun parseOptions(args: Array<String>, millisSinceMidnight: () -> Long): Options {
    val seed = seed(args)
    val noMouse = "--no-mouse" in args
    return Options(
        dataDir = path(args, "--data-dir"),
        savesDir = path(args, "--saves-dir")?.let(::File),
        musicDir = path(args, "--music-dir")?.let(::File),
        settingsFile = path(args, "--settings-file")?.let(::File),
        // Without a seed the local time (Q-BOOT-12).
        boot = { BootOptions(biosTicks = seed ?: MainStartup.biosTicks(millisSinceMidnight()), noMouse = noMouse) },
    )
}

/** Beside the saves in use, so a run with other saves leaves the player's settings alone too. */
internal fun Options.settingsInUse(): File =
    settingsFile ?: savesDir?.let(::desktopSettingsFile) ?: desktopSettingsFile()

/** Null if [name] is not given, "" if its value is missing. */
private fun value(args: Array<String>, name: String): String? {
    val i = args.indexOf(name)
    return if (i >= 0) args.getOrElse(i + 1) { "" } else args.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
}

private fun path(args: Array<String>, name: String): String? =
    value(args, name)?.also { if (it.isBlank()) throw BadOption("$name needs a path") }

/** BIOS ticks, a debug pin. */
private fun seed(args: Array<String>): Long? = value(args, "--seed")?.let { raw ->
    raw.toLongOrNull()?.takeIf { it in 0 until MainStartup.TICKS_PER_DAY }
        ?: throw BadOption("--seed needs BIOS ticks 0..${MainStartup.TICKS_PER_DAY - 1}")
}
