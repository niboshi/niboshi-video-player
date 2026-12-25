package app.localplayer

import android.content.Context
import android.net.Uri
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class Media3Engine(context: Context) : PlayerEngine {
    override val kind = EngineKind.MEDIA3

    private val player = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setEnableDecoderFallback(true),
    ).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()

    private val playerView = PlayerView(context).apply {
        useController = false
        player = this@Media3Engine.player
    }
    override val view: View get() = playerView

    private var firstFrame = false
    private var audioAdvancing = false
    private var dropped = 0
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null

    init {
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(t: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                firstFrame = true
            }
            override fun onAudioPositionAdvancing(t: AnalyticsListener.EventTime, startedAtMs: Long) {
                audioAdvancing = true
            }
            override fun onDroppedVideoFrames(t: AnalyticsListener.EventTime, count: Int, elapsedMs: Long) {
                dropped += count
            }
            override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, name: String, atMs: Long, durationMs: Long) {
                videoDecoder = name
            }
            override fun onAudioDecoderInitialized(t: AnalyticsListener.EventTime, name: String, atMs: Long, durationMs: Long) {
                audioDecoder = name
            }
        })
    }

    override val isPlaying get() = player.isPlaying
    override val positionMs get() = player.currentPosition
    override val durationMs get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L

    override val isEnded get() = player.playbackState == Player.STATE_ENDED
    override val isPreparing get() = player.playbackState == Player.STATE_BUFFERING && !firstFrame && !audioAdvancing

    override fun open(uri: Uri, startMs: Long, muted: Boolean) {
        player.volume = if (muted) 0f else 1f
        player.setMediaItem(MediaItem.fromUri(uri), startMs)
        player.prepare()
        player.play()
    }

    override fun play() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }
    override fun pause() = player.pause()
    override fun seekTo(ms: Long) = player.seekTo(ms)

    private fun tracksOf(type: Int): List<Track> =
        player.currentTracks.groups.withIndex().filter { it.value.type == type }.flatMap { (g, group) ->
            (0 until group.length).map { i ->
                val f = group.getTrackFormat(i)
                val name = listOfNotNull(f.label, f.language, codecOf(f)).joinToString(" / ")
                Track("$g:$i", name + if (group.isTrackSupported(i)) "" else "（非対応）", group.isTrackSelected(i))
            }
        }

    override fun audioTracks() = tracksOf(C.TRACK_TYPE_AUDIO)
    override fun subtitleTracks() = tracksOf(C.TRACK_TYPE_TEXT)

    private fun select(type: Int, id: String?) {
        val params = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(type).setTrackTypeDisabled(type, id == null)
        if (id != null) {
            val (g, i) = id.split(":").map(String::toInt)
            val group = player.currentTracks.groups.getOrNull(g) ?: return
            params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
        }
        player.trackSelectionParameters = params.build()
    }
    override fun selectAudio(id: String) = select(C.TRACK_TYPE_AUDIO, id)
    override fun selectSubtitle(id: String?) = select(C.TRACK_TYPE_TEXT, id)

    private fun formats(type: Int): List<Format> = player.currentTracks.groups.filter { it.type == type }
        .flatMap { g -> (0 until g.length).map(g::getTrackFormat) }

    /** 字幕は解析時に変換されるため、元の形式は codecs 側に入る。 */
    private fun codecOf(f: Format): String =
        if (f.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) f.codecs.orEmpty() else f.sampleMimeType.orEmpty()

    private fun hasAss() = formats(C.TRACK_TYPE_TEXT).any { codecOf(it) == MimeTypes.TEXT_SSA }

    override fun observe(): Observation {
        val tracks = player.currentTracks
        val v = formats(C.TRACK_TYPE_VIDEO).firstOrNull()
        val a = formats(C.TRACK_TYPE_AUDIO).firstOrNull()
        return Observation(
            hasVideo = tracks.containsType(C.TRACK_TYPE_VIDEO),
            hasAudio = tracks.containsType(C.TRACK_TYPE_AUDIO),
            videoOk = firstFrame,
            audioOk = audioAdvancing,
            hasAss = hasAss(),
            detail = listOfNotNull(
                v?.let { "映像 ${codecOf(it)} ${it.width}x${it.height}" + (videoDecoder?.let { d -> " [$d]" } ?: "") },
                a?.let { "音声 ${codecOf(it)}" + (audioDecoder?.let { d -> " [$d]" } ?: "") },
            ).joinToString("、"),
            droppedFrames = dropped,
            error = player.playerError?.let { it.errorCodeName.removePrefix("ERROR_CODE_") },
        )
    }

    fun fallbackReason(looksLikeVideo: Boolean): String? {
        val code = player.playerError?.errorCode
        val tracks = player.currentTracks
        fun unsupported(type: Int) = tracks.containsType(type) && !tracks.isTypeSupported(type, true)
        return Judge.fallbackReason(
            // 3xxx は解析、4xxx はデコードの失敗。2xxx（読み込みの失敗）は libVLC でも直らないので切り替えない。
            decodingFailed = code != null && code in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED until 5000,
            tracksKnown = !tracks.isEmpty,
            hasVideo = tracks.containsType(C.TRACK_TYPE_VIDEO),
            looksLikeVideo = looksLikeVideo,
            videoUnsupported = unsupported(C.TRACK_TYPE_VIDEO),
            audioUnsupported = unsupported(C.TRACK_TYPE_AUDIO),
            hasAss = hasAss(),
        )
    }

    override fun release(done: () -> Unit) {
        playerView.player = null
        player.release()
        done()
    }
}
