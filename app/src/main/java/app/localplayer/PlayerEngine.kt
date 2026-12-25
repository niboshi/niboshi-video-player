package app.localplayer

import android.net.Uri
import android.view.View

enum class EngineKind(val label: String) { MEDIA3("Media3"), VLC("libVLC") }

data class Track(val id: String, val label: String, val selected: Boolean)

/** 画面から見た共通の窓口。Media3 と libVLC の違いはこの内側に閉じ込める。 */
interface PlayerEngine {
    val kind: EngineKind
    val view: View
    val isPlaying: Boolean
    val positionMs: Long
    val durationMs: Long
    val isEnded: Boolean
    /** 再生を始める前の準備中。判定の制限時間に数えない。 */
    val isPreparing: Boolean

    fun open(uri: Uri, startMs: Long = 0, muted: Boolean = false)
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    fun audioTracks(): List<Track>
    fun subtitleTracks(): List<Track>
    fun selectAudio(id: String)
    /** null は字幕なし。 */
    fun selectSubtitle(id: String?)
    fun observe(): Observation
    /** 後片付けが終わったら、メインスレッドで done を呼ぶ。 */
    fun release(done: () -> Unit = {})
}
