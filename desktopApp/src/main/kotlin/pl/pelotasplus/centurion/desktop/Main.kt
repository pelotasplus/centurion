package pl.pelotasplus.centurion.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.singleWindowApplication
import pl.pelotasplus.centurion.ui.CenturionApp
import java.io.File

fun main(args: Array<String>) {
    val path = dataDirArg(args)
    val dir = LocalDataDirectory(File(path))
    singleWindowApplication(title = "Centurion", state = WindowState(size = DpSize(960.dp, 760.dp))) {
        CenturionApp(dir, path)
    }
}

/** `--data-dir PATH` or `--data-dir=PATH`; default `./game-data`. */
internal fun dataDirArg(args: Array<String>): String {
    val i = args.indexOf("--data-dir")
    val path = if (i >= 0) args.getOrNull(i + 1) else args.firstOrNull { it.startsWith("--data-dir=") }?.substringAfter('=')
    if (i < 0 && path == null) return "./game-data"
    require(!path.isNullOrBlank()) { "--data-dir needs a path" }
    return path
}
