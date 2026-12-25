package app.localplayer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一覧の 1 区切り。[folder] が null なら、個別に追加したファイル。 */
data class Shelf(val folder: Item?, val videos: List<Item>)

@Composable
fun LibraryScreen(library: Library, shelves: MutableState<List<Shelf>?>, listState: LazyListState, onPlay: (Item) -> Unit) {
    // 数が変わるたびに読み直す。画面に戻ったときも、増えたり消えたりしたファイルを反映する。
    var reload by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { reload++ }
    LaunchedEffect(reload) {
        shelves.value = withContext(Dispatchers.IO) {
            library.folders.map { Shelf(it, library.scan(it)) } +
                listOfNotNull(library.files.takeIf { it.isNotEmpty() }?.let { Shelf(null, it) })
        }
    }
    val pickFolder = rememberLauncherForActivityResult(PickLocalFolder()) { uri ->
        if (uri != null) { library.addFolder(uri); reload++ }
    }
    val pickFiles = rememberLauncherForActivityResult(PickLocalFiles()) { uris ->
        if (uris.isNotEmpty()) { library.addFiles(uris); reload++ }
    }

    Column(Modifier.safeDrawingPadding()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ pickFolder.launch(null) }) { Text("フォルダを追加") }
            FilledTonalButton({ pickFiles.launch(arrayOf("*/*")) }) { Text("ファイルを追加") }
        }
        val current = shelves.value
        if (current == null) Notice("読み込み中…")
        else if (current.isEmpty()) Notice("動画の入ったフォルダを追加してください。フォルダの中は、開くたびに自動で読み直します。")
        else LazyColumn(Modifier.fillMaxSize(), listState) {
            current.forEach { shelf ->
                item {
                    ShelfHeader(shelf) {
                        if (shelf.folder == null) library.removeFiles() else library.removeFolder(shelf.folder)
                        reload++
                    }
                }
                items(shelf.videos) { VideoRow(it, library.memory(it.uri)) { onPlay(it) } }
            }
        }
    }
}

@Composable
private fun Notice(text: String) = Text(text, Modifier.padding(16.dp))

@Composable
private fun ShelfHeader(shelf: Shelf, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${shelf.folder?.name ?: "個別のファイル"}（${shelf.videos.size}）",
            Modifier.weight(1f), MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        TextButton(onRemove) { Text("一覧から外す") }
    }
}

@Composable
private fun VideoRow(video: Item, memory: Memory, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(video.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (memory.positionMs > 0 && memory.durationMs > 0) {
            Text(
                "${Rules.clock(memory.positionMs)} / ${Rules.clock(memory.durationMs)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                { memory.positionMs.toFloat() / memory.durationMs }, Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}
