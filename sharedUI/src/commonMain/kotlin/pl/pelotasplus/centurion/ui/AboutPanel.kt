package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** [licences]: the name of a part and its text. */
class AboutInfo(val version: String, val licences: List<Pair<String, String>>)

/** Opened from Settings. The text scrolls by finger, wheel and keys; Close stays in view. */
@Composable
internal fun AboutPanel(about: AboutInfo, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun scroll(key: Key): Boolean {
        val page = list.layoutInfo.viewportSize.height * 0.9f
        when (key) {
            Key.DirectionDown -> scope.launch { list.scrollBy(page / 8) }
            Key.DirectionUp -> scope.launch { list.scrollBy(-page / 8) }
            Key.PageDown -> scope.launch { list.scrollBy(page) }
            Key.PageUp -> scope.launch { list.scrollBy(-page) }
            Key.MoveHome -> scope.launch { list.scrollToItem(0) }
            Key.MoveEnd -> scope.launch { list.scrollToItem(list.layoutInfo.totalItemsCount - 1) }
            else -> return false
        }
        return true
    }

    Surface(modifier.padding(8.dp).widthIn(max = 640.dp), tonalElevation = 6.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
            // By paragraphs: the licences are too long to be laid out at once.
            LazyColumn(
                Modifier.weight(1f, fill = false).fillMaxWidth()
                    .onKeyEvent { it.type == KeyEventType.KeyDown && scroll(it.key) }
                    .focusRequester(focus).focusable(),
                list,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Text(
                        "Centurion ${about.version}. A fan remake of Centurion: Defender of Rome (1990). " +
                            "It contains no original game files.",
                    )
                }
                for ((name, text) in about.licences) {
                    item { Text(name, style = MaterialTheme.typography.titleMedium) }
                    items(text.trim().split("\n\n")) { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            Button(onClose) { Text("Close") }
        }
    }
}
