package app.localplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JudgeTest {
    private val good = Observation(hasVideo = true, hasAudio = true, videoOk = true, audioOk = true)

    @Test fun playsBoth() = assertEquals(Verdict.OK, Judge.verdict(good))
    @Test fun silentVideoIsOk() = assertEquals(Verdict.OK, Judge.verdict(Observation(hasVideo = true, videoOk = true)))
    @Test fun audioFileIsOk() = assertEquals(Verdict.OK, Judge.verdict(Observation(hasAudio = true, audioOk = true)))
    @Test fun unsupportedVideo() = assertEquals(Verdict.NO_VIDEO, Judge.verdict(good.copy(videoOk = false)))
    @Test fun unsupportedAudio() = assertEquals(Verdict.NO_AUDIO, Judge.verdict(good.copy(audioOk = false)))
    @Test fun nothing() = assertEquals(Verdict.FAILED, Judge.verdict(Observation(error = "x")))

    @Test fun videoSilentlyDroppedIsFoundByComparing() {
        val media3 = Observation(hasAudio = true, audioOk = true)
        assertEquals(Verdict.OK, Judge.verdict(media3))
        assertEquals(Verdict.NO_VIDEO, Judge.verdict(media3, good))
    }

    private fun reason(
        failed: Boolean = false, known: Boolean = true, video: Boolean = true, looks: Boolean = true,
        noVideoDecoder: Boolean = false, noAudioDecoder: Boolean = false, ass: Boolean = false,
    ) = Judge.fallbackReason(failed, known, video, looks, noVideoDecoder, noAudioDecoder, ass)

    @Test fun staysOnMedia3() = assertNull(reason())
    @Test fun waitsForTracks() = assertNull(reason(known = false, video = false))
    @Test fun audioFileStays() = assertNull(reason(video = false, looks = false))
    @Test fun switches() {
        assertEquals("Media3 では開けない形式", reason(failed = true, known = false))
        assertEquals("映像のデコーダーがない", reason(noVideoDecoder = true))
        assertEquals("音声のデコーダーがない", reason(noAudioDecoder = true))
        assertEquals("Media3 が映像を認識しない", reason(video = false))
        assertEquals("ASS 字幕がある", reason(ass = true))
    }
}
