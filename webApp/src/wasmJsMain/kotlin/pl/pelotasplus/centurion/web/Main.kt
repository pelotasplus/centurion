@file:OptIn(ExperimentalWasmJsInterop::class)

package pl.pelotasplus.centurion.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get
import org.w3c.xhr.ARRAYBUFFER
import org.w3c.xhr.XMLHttpRequest
import org.w3c.xhr.XMLHttpRequestResponseType
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.GameDataManifest
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.ui.CenturionApp
import pl.pelotasplus.centurion.util.findCaseInsensitive

private const val DATA_PATH = "game-data"

fun main() {
    fetchGameData(GameDataManifest.required.map { it.name }) { files ->
        val load = GameDataLoader.validate(MapDataSource(files))
        show(load)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun show(load: LoadResult) {
    ComposeViewport(document.body!!) {
        CenturionApp(DATA_PATH, load)
    }
}

private class MapDataSource(private val files: Map<String, ByteArray>) : DataSource {
    override fun list(): List<String> = files.keys.toList()
    override fun read(name: String): ByteArray? =
        findCaseInsensitive(files.keys.toList(), name)?.let(files::get)
}

/** Fetches the files from `game-data/` (synced into the distribution by the build). */
private fun fetchGameData(names: List<String>, onDone: (Map<String, ByteArray>) -> Unit) {
    val files = mutableMapOf<String, ByteArray>()
    var index = 0
    fun next() {
        if (index == names.size) return onDone(files)
        val name = names[index++]
        val request = XMLHttpRequest()
        request.open("GET", "$DATA_PATH/$name")
        request.responseType = XMLHttpRequestResponseType.ARRAYBUFFER
        request.onload = {
            if (request.status.toInt() == 200) {
                val bytes = (request.response as ArrayBuffer).toByteArray()
                files[name] = bytes
                next()
            } else {
                next()
            }
        }
        request.onerror = { next() }
        request.send()
    }
    next()
}

private fun ArrayBuffer.toByteArray(): ByteArray = Int8Array(this).let { a -> ByteArray(a.length) { a[it] } }
