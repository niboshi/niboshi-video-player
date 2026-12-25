package app.localplayer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

private const val FIRST_RUN = "初回は libVLC がフォントを読み込むため、映像が出るまで時間がかかります"

private fun newEngine(context: Context, kind: EngineKind): PlayerEngine =
    if (kind == EngineKind.MEDIA3) Media3Engine(context) else VlcEngine(context)

@Composable
private fun App() {
    val context = LocalContext.current
    val store = remember { TestStore(context) }
    var entries by remember { mutableStateOf(store.load()) }
    var playing by remember { mutableStateOf<Entry?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun update(new: List<Entry>) { entries = new; store.save(new) }

    val open = playing
    when {
        testing -> BatchScreen(entries, store, onUpdate = ::update, onDone = { testing = false })
        open != null -> PlayScreen(open, onBack = { playing = null })
        else -> ListScreen(entries, ::update, onPlay = { playing = it }, onTest = { testing = true })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListScreen(entries: List<Entry>, onUpdate: (List<Entry>) -> Unit, onPlay: (Entry) -> Unit, onTest: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(entries)
    fun add(load: () -> List<Entry>) {
        scope.launch {
            val found = withContext(Dispatchers.IO) { load() }
            val fresh = (current + found).distinctBy { it.uri }
            Toast.makeText(context, "${fresh.size - current.size} 件を追加しました", Toast.LENGTH_SHORT).show()
            onUpdate(fresh)
        }
    }
    val files = rememberLauncherForActivityResult(OpenLocalFiles()) { uris ->
        if (uris.isNotEmpty()) add { Files.fromPicked(context, uris) }
    }
    val folder = rememberLauncherForActivityResult(OpenLocalFolder()) { uri ->
        if (uri != null) add { Files.fromFolder(context, uri) }
    }
    val untested = entries.count { e -> EngineKind.entries.any { e.verdict(it) == null } }

    Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
        Text("再生テスト", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ files.launch(arrayOf("*/*")) }) { Text("ファイルを追加") }
            FilledTonalButton({ folder.launch(null) }) { Text("フォルダを追加") }
            Button(onTest, enabled = untested > 0) { Text("まとめて判定（$untested 件）") }
            if (entries.isNotEmpty()) {
                OutlinedButton({
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("再生テスト", report(entries)))
                }) { Text("結果をコピー") }
                TextButton({ onUpdate(entries.map { it.copy(results = emptyMap(), crashed = emptySet()) }) }) { Text("結果を消す") }
                TextButton({ onUpdate(emptyList()) }) { Text("一覧を空にする") }
            }
        }
        if (entries.isEmpty()) {
            Text(
                "動画のファイルかフォルダを追加してください。「まとめて判定」を押すと、1 件ずつ Media3 と libVLC で開き、映像と音が出るかを調べます。",
                Modifier.padding(top = 24.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(entries, key = { it.uri }) { e ->
                Column(Modifier.fillMaxWidth().clickable { onPlay(e) }.padding(vertical = 10.dp)) {
                    Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    EngineKind.entries.forEach { ResultLine(e, it) }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ResultLine(e: Entry, kind: EngineKind) {
    val verdict = e.verdict(kind)
    val o = e.results[kind]
    val color = when (verdict) {
        null -> MaterialTheme.colorScheme.onSurfaceVariant
        Verdict.OK -> Color(0xFF81C995)
        else -> Color(0xFFF2B8B5)
    }
    val extra = listOfNotNull(
        o?.detail?.takeIf(String::isNotEmpty), o?.error, o?.droppedFrames?.takeIf { it > 0 }?.let { "コマ落ち $it" },
        "ASS 字幕".takeIf { o?.hasAss == true },
    ).joinToString(" / ")
    Text("${kind.label}: ${verdict?.label ?: "未判定"}", color = color, style = MaterialTheme.typography.bodyMedium)
    if (extra.isNotEmpty()) Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BatchScreen(entries: List<Entry>, store: TestStore, onUpdate: (List<Entry>) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val window = LocalView.current
    var engine by remember { mutableStateOf<PlayerEngine?>(null) }
    var status by remember { mutableStateOf("") }
    BackHandler(onBack = onDone)
    // 映像の表示を確かめる判定なので、画面を離れたら中止する。
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onDone() }
    DisposableEffect(Unit) {
        window.keepScreenOn = true
        onDispose { window.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        var list = entries
        for (index in list.indices) for (kind in EngineKind.entries) {
            val e = list[index]
            if (e.verdict(kind) != null) continue
            status = "${index + 1} / ${list.size}　${kind.label}\n${e.name}"
            store.begin(e, kind)
            val result = try {
                val next = newEngine(context, kind)
                engine = next
                delay(150) // 表示先の Surface ができるのを待つ
                next.open(Uri.parse(e.uri), muted = true)
                watch(next)
            } finally {
                val old = engine
                engine = null
                // 後片付け中に落ちた場合も原因が分かるよう、終わってから印を消す。
                withContext(NonCancellable) {
                    if (old != null) suspendCancellableCoroutine { c -> old.release { c.resume(Unit) } }
                    store.end()
                }
            }
            list = list.toMutableList().also { it[index] = e.copy(results = e.results + (kind to result)) }
            onUpdate(list)
        }
        onDone()
    }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Text("判定中（音は出ません）", style = MaterialTheme.typography.titleMedium)
        Text(status, Modifier.padding(vertical = 8.dp))
        if (engine is VlcEngine && !VlcEngine.fontsReady(context)) Text(FIRST_RUN, color = Color(0xFFFDD663))
        EngineView(engine, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        TextButton(onDone) { Text("中止") }
    }
}

/** 映像と音の両方が出たら早めに切り上げ、出なければ 10 秒で打ち切る。準備中は最長 2 分まで待つ。 */
private suspend fun watch(engine: PlayerEngine): Observation {
    var rounds = 0
    var preparing = 0
    while (true) {
        delay(250)
        val now = engine.observe()
        if (now.error != null || engine.isEnded) return now
        if (engine.isPreparing && preparing++ < 480) continue
        rounds++
        val done = (!now.hasVideo || now.videoOk) && (!now.hasAudio || now.audioOk) && (now.videoOk || now.audioOk)
        // 3 秒は見て、遅れて現れるトラックやコマ落ちも拾う。
        if ((done && rounds >= 12) || rounds >= 40) return now
    }
}

@Composable
private fun EngineView(engine: PlayerEngine?, modifier: Modifier) {
    // SurfaceView の Surface は、配置後に画面が一度描き直されるまで作られない。
    // 動きのない画面では描き直しが起きず映像が出ないので、できるまで促す。
    LaunchedEffect(engine) {
        val view = engine?.view ?: return@LaunchedEffect
        while (!hasSurface(view)) {
            view.rootView.invalidate()
            delay(50)
        }
    }
    Box(modifier.background(Color.Black)) {
        if (engine != null) key(engine) { AndroidView({ engine.view }, Modifier.fillMaxSize()) }
    }
}

private fun hasSurface(view: View): Boolean = when (view) {
    is SurfaceView -> view.holder.surface.isValid
    is ViewGroup -> view.children.any(::hasSurface)
    else -> false
}

private enum class Mode(val label: String) { AUTO("自動"), MEDIA3("Media3"), VLC("libVLC") }

@Composable
private fun PlayScreen(entry: Entry, onBack: () -> Unit) {
    val context = LocalContext.current
    val window = LocalView.current
    var mode by remember { mutableStateOf(Mode.AUTO) }
    var note by remember { mutableStateOf("") }
    var engine by remember { mutableStateOf<PlayerEngine?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var info by remember { mutableStateOf(Observation()) }
    var audio by remember { mutableStateOf(emptyList<Track>()) }
    var subtitles by remember { mutableStateOf(emptyList<Track>()) }
    BackHandler(onBack = onBack)

    fun start(kind: EngineKind, at: Long) {
        engine?.release()
        engine = newEngine(context, kind).also { it.open(Uri.parse(entry.uri), at) }
    }

    LaunchedEffect(mode) {
        note = ""
        var showSubtitle = false
        start(if (mode == Mode.VLC) EngineKind.VLC else EngineKind.MEDIA3, position)
        while (true) {
            val e = engine ?: break
            if (mode == Mode.AUTO && e is Media3Engine) {
                val reason = e.fallbackReason(entry.isVideo)
                if (reason != null) {
                    note = "libVLC に切り替えました（$reason）"
                    showSubtitle = e.observe().hasAss
                    start(EngineKind.VLC, e.positionMs)
                    continue
                }
            }
            position = e.positionMs
            duration = e.durationMs
            isPlaying = e.isPlaying
            info = e.observe()
            audio = e.audioTracks()
            subtitles = e.subtitleTracks()
            // ASS 字幕のために切り替えたときは、既定の印がない字幕でも表示する。
            if (showSubtitle && subtitles.isNotEmpty()) {
                if (subtitles.none { it.selected }) e.selectSubtitle(subtitles.first().id)
                showSubtitle = false
            }
            window.keepScreenOn = isPlaying
            delay(300)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            window.keepScreenOn = false
            engine?.release()
            engine = null
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { engine?.pause() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        Column(if (wide) Modifier.fillMaxSize() else Modifier.safeDrawingPadding()) {
            EngineView(engine, if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            if (!wide) Column(Modifier.padding(16.dp)) {
                Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Slider(
                    value = seeking ?: position.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
                    onValueChange = { seeking = it },
                    onValueChangeFinished = { seeking?.let { engine?.seekTo(it.toLong()) }; seeking = null },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                )
                Text("${clock(seeking?.toLong() ?: position)} / ${clock(duration)}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ engine?.seekTo((position - 10_000).coerceAtLeast(0)) }) { Text("-10秒") }
                    Button({ engine?.let { if (it.isPlaying) it.pause() else it.play() } }) { Text(if (isPlaying) "一時停止" else "再生") }
                    FilledTonalButton({ engine?.seekTo((position + 10_000).coerceAtMost((duration - 1_000).coerceAtLeast(position))) }) { Text("+10秒") }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Mode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.label) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackMenu("音声", audio, allowNone = false) { id -> id?.let { engine?.selectAudio(it) } }
                    TrackMenu("字幕", subtitles, allowNone = true) { engine?.selectSubtitle(it) }
                }
                Text("使用中: ${engine?.kind?.label.orEmpty()}", Modifier.padding(top = 8.dp))
                if (engine is VlcEngine && !info.videoOk && !VlcEngine.fontsReady(context)) Text(FIRST_RUN, color = Color(0xFFFDD663))
                if (note.isNotEmpty()) Text(note, color = Color(0xFFFDD663))
                val lines = listOfNotNull(info.detail.takeIf(String::isNotEmpty), info.error, "コマ落ち ${info.droppedFrames}")
                Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TrackMenu(title: String, tracks: List<Track>, allowNone: Boolean, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, enabled = tracks.isNotEmpty()) {
            Text("$title: ${tracks.firstOrNull { it.selected }?.label?.take(18) ?: "なし"}")
        }
        DropdownMenu(open, { open = false }) {
            if (allowNone) DropdownMenuItem({ Text("なし") }, { onSelect(null); open = false })
            tracks.forEach { t -> DropdownMenuItem({ Text(t.label) }, { onSelect(t.id); open = false }) }
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
