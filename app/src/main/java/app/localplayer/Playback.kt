package app.localplayer

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 1 本の動画の再生。エンジンの選択と切り替え、再生位置の保存を受け持つ。 */
class Playback(private val context: Context, private val library: Library, private val video: Item) {
    var engine by mutableStateOf<PlayerEngine?>(null)
        private set
    var position by mutableLongStateOf(0)
        private set
    var duration by mutableLongStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var audioTracks by mutableStateOf(emptyList<Track>())
        private set
    var subtitleTracks by mutableStateOf(emptyList<Track>())
        private set
    /** 画面に出すお知らせ。再生できない理由など。 */
    var message by mutableStateOf<String?>(null)
        private set
    /** null は自動。自動で libVLC に切り替えたら、次からは最初から libVLC で開く。 */
    var preferred by mutableStateOf<EngineKind?>(null)
        private set

    private var paused = false
    private var startAt = 0L
    private var savedAt = 0L

    // 同じ動画を開き直したときに引き継ぐ選択。null は未選択、OFF は字幕なし。
    private var chosenAudio: String? = null
    private var chosenSubtitle: String? = null
    private var tracksRestored = false

    init {
        val memory = library.memory(video.uri)
        position = memory.positionMs
        duration = memory.durationMs
        preferred = memory.engine
    }

    /** 画面が見えている間だけエンジンを持つ。戻ってきたときは、止めた位置で一時停止しておく。 */
    fun onStart() = open(preferred ?: EngineKind.MEDIA3, position)

    fun onStop() {
        save()
        paused = true
        close()
    }

    private fun open(kind: EngineKind, at: Long) {
        if (engine != null && engine?.kind != kind) {
            // トラックの番号はエンジンごとに違う。
            chosenAudio = null
            chosenSubtitle = null
        }
        close()
        message = null
        startAt = at
        position = at
        tracksRestored = false
        engine = (if (kind == EngineKind.VLC) VlcEngine(context) else Media3Engine(context))
            .also { it.open(Uri.parse(video.uri), at, paused) }
    }

    private fun close() {
        engine?.release()
        engine = null
        isPlaying = false
    }

    /** 画面から定期的に呼び、エンジンの状態を写す。 */
    fun update() {
        val e = engine ?: return
        if (preferred == null && e is Media3Engine) {
            val reason = e.fallbackReason()
            if (reason != null) {
                preferred = EngineKind.VLC
                open(EngineKind.VLC, position)
                save()
                message = "libVLC に切り替えました（$reason）"
                return
            }
        }
        val failure = e.error ?: "映像も音声も見つかりません".takeIf { e.isEnded && !e.hasOutput }
        if (failure != null) {
            isPlaying = false
            message = "再生できません（${e.kind.label}: $failure）"
            return
        }
        if (e.durationMs > 0) duration = e.durationMs
        // 動き出すまではエンジンが 0 を返すことがある。
        position = when {
            e.isEnded -> duration
            e.hasOutput -> e.positionMs
            else -> startAt
        }
        isPlaying = e.isPlaying
        audioTracks = e.audioTracks()
        subtitleTracks = e.subtitleTracks()
        if (!tracksRestored && e.hasOutput) {
            tracksRestored = true
            restoreTracks(e)
        }
        if (isPlaying && kotlin.math.abs(position - savedAt) > 5_000) save()
    }

    private fun restoreTracks(e: PlayerEngine) {
        chosenAudio?.let(e::selectAudio)
        when (val id = chosenSubtitle) {
            // ASS 字幕があるために libVLC で開いた動画では、既定の印がない字幕でも表示する。
            null -> if (e is VlcEngine && e.hasAss && subtitleTracks.none { it.selected }) {
                subtitleTracks.firstOrNull()?.let { e.selectSubtitle(it.id) }
            }
            OFF -> e.selectSubtitle(null)
            else -> e.selectSubtitle(id)
        }
    }

    private fun save() {
        savedAt = position
        library.remember(video.uri, Memory(Rules.resumePoint(position, duration), duration, preferred))
    }

    fun togglePlay() {
        val e = engine ?: return
        paused = e.isPlaying
        when {
            e.isEnded -> open(e.kind, 0)
            e.isPlaying -> e.pause()
            else -> e.play()
        }
    }

    fun seekTo(ms: Long) {
        val e = engine ?: return
        val target = ms.coerceIn(0, (duration - 1_000).coerceAtLeast(0))
        // libVLC は最後まで再生すると止まり、開き直すまでシークできない。
        if (e.isEnded) open(e.kind, target) else e.seekTo(target)
        startAt = target
        position = target
    }

    fun selectAudio(id: String) {
        chosenAudio = id
        engine?.selectAudio(id)
    }

    /** null は字幕なし。 */
    fun selectSubtitle(id: String?) {
        chosenSubtitle = id ?: OFF
        engine?.selectSubtitle(id)
    }

    /** null は自動。 */
    fun prefer(kind: EngineKind?) {
        preferred = kind
        save()
        open(kind ?: EngineKind.MEDIA3, position)
    }

    private companion object { const val OFF = "off" }
}
