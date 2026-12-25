package app.localplayer

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.ContextThemeWrapper
import android.view.View
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors

class VlcEngine(private val context: Context) : PlayerEngine {
    override val kind = EngineKind.VLC

    private val vlc = LibVLC(context)
    private val player = MediaPlayer(vlc)

    /**
     * libVLC は端末が縦向きだと表示領域の縦横を入れ替えて計算し、横長の領域では映像が小さくなる。
     * 表示領域はいつも横長なので、向きを横に固定した設定を渡して避ける。
     */
    private val layout = VLCVideoLayout(
        ContextThemeWrapper(context, context.theme).apply {
            applyOverrideConfiguration(Configuration().apply { orientation = Configuration.ORIENTATION_LANDSCAPE })
        },
    )
    override val view: View get() = layout

    private var media: Media? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var muted = false
    private var ended = false
    private var failed: String? = null
    private var voutSeen = false
    private var chosenAudio: Int? = null
    private var chosenSubtitle: Int? = null

    init {
        player.attachViews(layout, null, true, false)
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.EncounteredError -> failed = "libVLC が再生に失敗"
                MediaPlayer.Event.EndReached -> ended = true
                MediaPlayer.Event.Vout -> if (event.voutCount > 0) voutSeen = true
                MediaPlayer.Event.Playing -> if (muted) player.setVolume(0)
            }
        }
    }

    override val isPlaying get() = !ended && player.isPlaying
    override val positionMs get() = if (ended) durationMs else player.time.coerceAtLeast(0)
    override val durationMs get() = player.length.coerceAtLeast(0)

    override val isEnded get() = ended
    override val isPreparing get() = !voutSeen && !ended && failed == null && !fontsReady(context)

    override fun open(uri: Uri, startMs: Long, muted: Boolean) {
        this.uri = uri
        this.muted = muted
        ended = false
        closeMedia()
        try {
            // content:// は libVLC では開けないので、ファイル記述子で渡す。
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: error("ファイルを開けない")
            file = descriptor
            val m = Media(vlc, descriptor.fileDescriptor)
            media = m
            m.setHWDecoderEnabled(true, false)
            if (startMs > 0) m.addOption(":start-time=${startMs / 1000.0}")
            // 最後まで再生したあとに開き直しても、選んだ音声と字幕を引き継ぐ。
            chosenAudio?.let { m.addOption(":audio-track-id=$it") }
            chosenSubtitle?.let { m.addOption(":sub-track-id=$it") }
            player.media = m
            player.play()
        } catch (e: Exception) {
            failed = e.message ?: e.javaClass.simpleName
        }
    }

    override fun play() {
        val u = uri
        if (ended && u != null) open(u, 0, muted) else player.play()
    }
    override fun pause() { if (player.isPlaying) player.pause() }
    override fun seekTo(ms: Long) {
        val u = uri
        if (ended && u != null) open(u, ms, muted) else player.time = ms
    }

    private fun tracks(all: Array<MediaPlayer.TrackDescription>?, current: Int) =
        all.orEmpty().filter { it.id != -1 }.map { Track(it.id.toString(), it.name.orEmpty(), it.id == current) }

    override fun audioTracks() = tracks(player.audioTracks, player.audioTrack)
    override fun subtitleTracks() = tracks(player.spuTracks, player.spuTrack)
    override fun selectAudio(id: String) {
        chosenAudio = id.toInt()
        player.audioTrack = id.toInt()
    }
    override fun selectSubtitle(id: String?) {
        chosenSubtitle = id?.toInt()
        player.spuTrack = id?.toInt() ?: -1
    }

    override fun observe(): Observation {
        val m = media
        val stats = m?.stats
        // libVLC は最初に読んだトラック一覧を覚えてしまうので、再生が始まってから読む。
        val started = voutSeen || (stats?.playedAbuffers ?: 0) > 0
        val found = if (m == null || !started) emptyList() else (0 until m.trackCount).mapNotNull { m.getTrack(it) }
        val v = found.firstOrNull { it.type == IMedia.Track.Type.Video } as? IMedia.VideoTrack
        val a = found.firstOrNull { it.type == IMedia.Track.Type.Audio }
        val hasVideo = v != null || tracks(player.videoTracks, 0).isNotEmpty()
        val hasAudio = a != null || audioTracks().isNotEmpty()
        return Observation(
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            videoOk = voutSeen && (stats?.displayedPictures ?: 0) > 0,
            audioOk = (stats?.playedAbuffers ?: 0) > 0,
            hasAss = found.any { it.type == IMedia.Track.Type.Text && it.codec.orEmpty().contains("SubStation", true) },
            detail = listOfNotNull(
                v?.let { "映像 ${it.codec} ${it.width}x${it.height}" },
                a?.let { "音声 ${it.codec}" },
            ).joinToString("、"),
            droppedFrames = stats?.lostPictures ?: 0,
            error = failed,
        )
    }

    private fun closeMedia() {
        media?.release()
        media = null
        file?.close()
        file = null
    }

    /** stop() は libVLC の処理が一段落するまで戻らないことがあるので、画面を止めないよう別スレッドで行う。 */
    override fun release(done: () -> Unit) {
        player.setEventListener(null)
        player.detachViews()
        cleaner.execute {
            player.stop()
            player.release()
            closeMedia()
            vlc.release()
            Handler(Looper.getMainLooper()).post(done)
        }
    }

    companion object {
        private val cleaner = Executors.newSingleThreadExecutor()

        /** libVLC は最初の映像を出す前に端末の全フォントを読んで一覧を作る。二度目からは保存済みの一覧を使う。 */
        fun fontsReady(context: Context) =
            File(context.getDir("vlc", Context.MODE_PRIVATE), ".cache/fontconfig").list().orEmpty().any { ".cache-" in it }
    }
}
