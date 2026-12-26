package app.localplayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.View
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class VlcEngine(private val context: Context) : PlayerEngine {
    override val kind = EngineKind.VLC

    private val vlc = LibVLC(context)
    private val player = MediaPlayer(vlc)
    private val layout = VLCVideoLayout(context)
    override val view: View get() = layout

    private var media: Media? = null
    private var file: ParcelFileDescriptor? = null
    private var voutSeen = false
    override var isEnded = false
        private set
    // 一時停止したまま開くと、libVLC は再生を始めるまで位置を 0 と答える。開いた位置とシーク先を自分で覚えておく。
    override var positionMs = 0L
        private set
    override var error: String? = null
        private set

    // 他のアプリの音との調整とイヤホンが抜けたときの停止は、Media3 と違って自分で行う。
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
        )
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause()
        }
        .build()
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    init {
        player.attachViews(layout, null, true, false)
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.EncounteredError -> error = "libVLC が再生に失敗"
                MediaPlayer.Event.EndReached -> isEnded = true
                MediaPlayer.Event.TimeChanged -> if (event.timeChanged > 0) positionMs = event.timeChanged
                MediaPlayer.Event.Vout -> if (event.voutCount > 0) voutSeen = true
            }
        }
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_NOT_EXPORTED)
    }

    override val isPlaying get() = !isEnded && player.isPlaying
    override val durationMs get() = player.length.coerceAtLeast(0)
    override val hasOutput get() = voutSeen || (media?.stats?.playedAbuffers ?: 0) > 0

    /** 初めて映像を出す前の、フォントを読み込んでいる間。 */
    val isReadingFonts get() = !voutSeen && player.videoTracksCount > 0 && !isEnded && error == null && !fontsReady(context)

    override fun open(uri: Uri, startMs: Long, paused: Boolean) {
        positionMs = startMs
        try {
            // content:// は libVLC では開けないので、ファイル記述子で渡す。
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("ファイルを開けない")
            file = descriptor
            val m = Media(vlc, descriptor.fileDescriptor)
            media = m
            m.setHWDecoderEnabled(true, false)
            if (startMs > 0) m.addOption(":start-time=${startMs / 1000.0}")
            if (paused) m.addOption(":start-paused")
            player.media = m
            if (paused) player.play() else play()
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
    }

    override fun play() {
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) player.play()
    }
    override fun pause() { if (player.isPlaying) player.pause() }
    override fun seekTo(ms: Long) {
        player.time = ms
        positionMs = ms
    }

    private fun tracks(all: Array<MediaPlayer.TrackDescription>?, current: Int) =
        all.orEmpty().filter { it.id != -1 }.map { Track(it.id.toString(), it.name.orEmpty(), it.id == current) }

    override fun audioTracks() = tracks(player.audioTracks, player.audioTrack)
    override fun subtitleTracks() = tracks(player.spuTracks, player.spuTrack)
    override fun selectAudio(id: String) { player.audioTrack = id.toInt() }
    override fun selectSubtitle(id: String?) { player.spuTrack = id?.toInt() ?: -1 }

    /** libVLC は最初に読んだトラック一覧を覚えてしまうので、再生が始まってから読む。 */
    override val hasAss: Boolean
        get() {
            val m = media?.takeIf { hasOutput } ?: return false
            return (0 until m.trackCount).mapNotNull { m.getTrack(it) }
                .any { it.type == IMedia.Track.Type.Text && it.codec.orEmpty().contains("SubStation", true) }
        }

    /** stop() は libVLC の処理が一段落するまで戻らないことがあるので、画面を止めないよう別スレッドで行う。 */
    override fun release() {
        context.unregisterReceiver(unplugged)
        audio.abandonAudioFocusRequest(focus)
        player.setEventListener(null)
        player.detachViews()
        cleaner.execute {
            player.stop()
            player.release()
            media?.release()
            file?.close()
            vlc.release()
        }
    }

    companion object {
        private val cleaner = Executors.newSingleThreadExecutor()

        /** libVLC は最初の映像を出す前に端末の全フォントを読んで一覧を作る。二度目からは保存済みの一覧を使う。 */
        private fun fontsReady(context: Context) =
            File(context.getDir("vlc", Context.MODE_PRIVATE), ".cache/fontconfig").list().orEmpty().any { ".cache-" in it }
    }
}
