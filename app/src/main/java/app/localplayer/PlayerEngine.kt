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
    val isEnded: Boolean
    /** 映像か音が実際に出たか。 */
    val hasOutput: Boolean
    val positionMs: Long
    val durationMs: Long
    val hasAss: Boolean
    val error: String?

    fun open(uri: Uri, startMs: Long, paused: Boolean)
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    fun audioTracks(): List<Track>
    fun subtitleTracks(): List<Track>
    fun selectAudio(id: String)
    /** null は字幕なし。 */
    fun selectSubtitle(id: String?)
    fun release()
}
