package app.localplayer

import android.content.pm.ActivityInfo
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(library: Library, video: Item, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = LocalActivity.current
    val playback = remember { Playback(context, library, video) }
    var controls by remember { mutableStateOf(true) }
    // 操作するたびに増やし、操作部分を隠すまでの時間を数え直す。
    var touches by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onBack)

    LifecycleStartEffect(Unit) {
        playback.onStart()
        onStopOrDispose { playback.onStop() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            playback.update()
            delay(250)
        }
    }
    LaunchedEffect(controls, touches, playback.isPlaying) {
        if (controls && playback.isPlaying) {
            delay(4_000)
            controls = false
        }
        if (!playback.isPlaying) controls = true
    }
    DisposableEffect(playback.isPlaying) {
        view.keepScreenOn = playback.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(Unit) {
        // 端末の自動回転を切っていても、再生中は向きに合わせて回す。
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    DisposableEffect(controls) {
        val bars = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (!controls) bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        EngineView(playback.engine)
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {
                controls = !controls || !playback.isPlaying
            },
        )
        if (controls) Controls(playback, video.name, onBack) { touches++ }
    }
}

@Composable
private fun Controls(playback: Playback, title: String, onBack: () -> Unit, onTouch: () -> Unit) {
    val scrim = Color.Black.copy(alpha = 0.6f)
    var seeking by remember { mutableStateOf<Float?>(null) }
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(scrim).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), "戻る", tint = Color.White) }
            Text(title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.background(scrim, MaterialTheme.shapes.extraLarge).padding(horizontal = 12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                TextButton({ playback.seekTo(playback.position - 10_000); onTouch() }) { Text("-10秒", color = Color.White) }
                IconButton({ playback.togglePlay(); onTouch() }, Modifier.size(72.dp)) {
                    Icon(
                        painterResource(if (playback.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        if (playback.isPlaying) "一時停止" else "再生", Modifier.size(48.dp), Color.White,
                    )
                }
                TextButton({ playback.seekTo(playback.position + 10_000); onTouch() }) { Text("+10秒", color = Color.White) }
            }
            val readingFonts = (playback.engine as? VlcEngine)?.isReadingFonts == true
            listOfNotNull(
                playback.message,
                "libVLC の初回の準備中です。映像が出るまでお待ちください".takeIf { readingFonts },
            ).forEach {
                Text(it, Modifier.padding(top = 8.dp).background(scrim).padding(8.dp), Color(0xFFFDD663))
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(scrim)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp),
        ) {
            val end = playback.duration.toFloat().coerceAtLeast(1f)
            val now = (seeking ?: playback.position.toFloat()).coerceIn(0f, end)
            Slider(
                value = now,
                onValueChange = { seeking = it; onTouch() },
                onValueChangeFinished = { seeking?.let { playback.seekTo(it.toLong()) }; seeking = null },
                valueRange = 0f..end,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${Rules.clock(now.toLong())} / ${Rules.clock(playback.duration)}",
                    Modifier.weight(1f), Color.White, style = MaterialTheme.typography.bodyMedium,
                )
                val audio = playback.audioTracks
                Menu("音声", audio.map { Choice(it.label, it.selected) { playback.selectAudio(it.id) } }, onTouch)
                val subtitles = playback.subtitleTracks
                Menu(
                    "字幕",
                    if (subtitles.isEmpty()) emptyList()
                    else listOf(Choice("なし", subtitles.none { it.selected }) { playback.selectSubtitle(null) }) +
                        subtitles.map { Choice(it.label, it.selected) { playback.selectSubtitle(it.id) } },
                    onTouch,
                )
                Menu(
                    playback.engine?.kind?.label ?: "エンジン",
                    listOf(Choice("自動", playback.preferred == null) { playback.prefer(null) }) +
                        EngineKind.entries.map { Choice(it.label, playback.preferred == it) { playback.prefer(it) } },
                    onTouch,
                )
            }
        }
    }
}

private class Choice(val label: String, val selected: Boolean, val select: () -> Unit)

@Composable
private fun Menu(title: String, choices: List<Choice>, onTouch: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    // 選んでいる間に操作部分が隠れないようにする。
    LaunchedEffect(open) {
        while (open) {
            onTouch()
            delay(1_000)
        }
    }
    Box {
        TextButton({ open = true }, enabled = choices.isNotEmpty()) { Text(title) }
        DropdownMenu(open, { open = false }) {
            choices.forEach {
                DropdownMenuItem({ Text((if (it.selected) "✓ " else "　 ") + it.label) }, { it.select(); open = false })
            }
        }
    }
}

@Composable
private fun EngineView(engine: PlayerEngine?) {
    // SurfaceView の Surface は、配置後に画面が一度描き直されるまで作られない。
    // 動きのない画面では描き直しが起きず映像が出ないので、できるまで促す。
    LaunchedEffect(engine) {
        val view = engine?.view ?: return@LaunchedEffect
        while (!hasSurface(view)) {
            view.rootView.invalidate()
            delay(50)
        }
    }
    if (engine != null) key(engine) { AndroidView({ engine.view }, Modifier.fillMaxSize()) }
}

private fun hasSurface(view: View): Boolean = when (view) {
    is SurfaceView -> view.holder.surface.isValid
    is ViewGroup -> view.children.any(::hasSurface)
    else -> false
}
