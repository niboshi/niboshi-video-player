package app.localplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun reason(
        failed: Boolean = false, known: Boolean = true, video: Boolean = true,
        noVideoDecoder: Boolean = false, noAudioDecoder: Boolean = false, ass: Boolean = false,
    ) = Rules.fallbackReason(failed, known, video, noVideoDecoder, noAudioDecoder, ass)

    @Test fun staysOnMedia3() = assertNull(reason())
    @Test fun waitsForTracks() = assertNull(reason(known = false, video = false))
    @Test fun switches() {
        assertEquals("Media3 では開けない形式", reason(failed = true, known = false))
        assertEquals("映像のデコーダーがない", reason(noVideoDecoder = true))
        assertEquals("音声のデコーダーがない", reason(noAudioDecoder = true))
        assertEquals("Media3 が映像を認識しない", reason(video = false))
        assertEquals("ASS 字幕がある", reason(ass = true))
    }

    @Test fun resumesInTheMiddle() = assertEquals(600_000, Rules.resumePoint(600_000, 1_440_000))
    @Test fun startsOverNearTheEnds() {
        assertEquals(0, Rules.resumePoint(4_000, 1_440_000))
        assertEquals(0, Rules.resumePoint(1_430_000, 1_440_000))
        assertEquals(0, Rules.resumePoint(1_440_000, 1_440_000))
    }
    @Test fun resumesWhenDurationIsUnknown() = assertEquals(60_000, Rules.resumePoint(60_000, 0))

    @Test fun formatsTime() {
        assertEquals("0:09", Rules.clock(9_999))
        assertEquals("1:02:03", Rules.clock(3_723_000))
    }

    @Test fun findsVideosByNameOrType() {
        assertTrue(Rules.isVideo("a.RMVB", null))
        assertTrue(Rules.isVideo("a.bin", "video/x-unknown"))
        assertFalse(Rules.isVideo("a.srt", "application/x-subrip"))
    }
}
