package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.Placeholder
import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.picture.CbmDecoder
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Blitter
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.state.OvlDgroup

/** Placeholder for targets without a data source yet (web, Android). */
@Composable
fun App() {
    MaterialTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(Placeholder.NAME)
        }
    }
}

@Composable
fun CenturionApp(dataSource: DataSource, dataLocationLabel: String) {
    val state = remember(dataSource, dataLocationLabel) { ShellState(dataSource, dataLocationLabel) }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            when (val load = state.load) {
                is LoadResult.Invalid -> SetupScreen(load, dataLocationLabel)
                is LoadResult.Ready -> {
                    val scene = remember(load) { decodeRomulus(load) }
                    Shell(state, scene)
                }
            }
        }
    }
}

private sealed interface Scene {
    class Picture(val framebuffer: Framebuffer, val palette: Palette) : Scene
    class Error(val message: String) : Scene
}

private fun decodeRomulus(data: LoadResult.Ready): Scene = try {
    fun archive(name: String) = Archive.parse(data.file("$name.DIR"), data.file("$name.DAT"))
    val palette = Palette.parseCmap(archive("CENT").stored("CMAP.BIN"))
    val tables = PaletteTables.fromDs(OvlDgroup.load(data.file("OVL0.OVL")))
    val picture = CbmDecoder.decode(archive("MINIT").stored("ROMULUS.CBM"), tables)
    val fb = Framebuffer()
    Blitter.draw(fb, picture, 0, 0, tables, transparent = false)
    Scene.Picture(fb, palette)
} catch (e: ArchiveFormatException) {
    Scene.Error("Could not decode MINIT/ROMULUS.CBM: ${e.message}")
}

private fun LoadResult.Ready.file(name: String): ByteArray =
    files[name] ?: throw ArchiveFormatException("$name not loaded")

@Composable
private fun Shell(state: ShellState, scene: Scene) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (scene) {
            is Scene.Picture -> GameCanvas(scene.framebuffer, scene.palette, Modifier.fillMaxSize())
            is Scene.Error -> Text(scene.message, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
        }
        Column(
            Modifier.align(Alignment.TopEnd).padding(8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(state::toggleHelp) { Text("Help") }
                Button(state::toggleDebug) { Text("Debug") }
                Button(state::toggleSettings) { Text("Settings") }
            }
            if (state.helpOpen) Panel("Help", "Centurion: Defender of Rome\nHelp/Debug/Settings toggle these panels.\nGameplay controls arrive with the boot shell.")
            if (state.debugOpen) Panel("Debug", "Debug (foundation)")
            if (state.settingsOpen) Panel("Settings", "Game data: ${state.dataLocationLabel}")
        }
    }
}

@Composable
private fun Panel(title: String, body: String) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body)
        }
    }
}
