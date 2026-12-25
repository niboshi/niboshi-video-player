package app.localplayer

/** 1 つのエンジンで開いてみて観察した結果。 */
data class Observation(
    val hasVideo: Boolean = false,
    val hasAudio: Boolean = false,
    val videoOk: Boolean = false,
    val audioOk: Boolean = false,
    val hasAss: Boolean = false,
    val detail: String = "",
    val droppedFrames: Int = 0,
    val error: String? = null,
)

enum class Verdict(val label: String) {
    OK("再生できた"),
    NO_VIDEO("映像が出ない"),
    NO_AUDIO("音が出ない"),
    FAILED("開けない"),
    CRASHED("アプリが落ちた"),
}

object Judge {
    /**
     * [other] はもう一方のエンジンの観察結果。Media3 は知らないコーデックのトラックを黙って捨てることがあるため、
     * 相手側にだけ映像や音声があれば「出ない」と判定する。
     */
    fun verdict(own: Observation, other: Observation? = null): Verdict {
        val expectsVideo = own.hasVideo || other?.videoOk == true
        val expectsAudio = own.hasAudio || other?.audioOk == true
        return when {
            !own.videoOk && !own.audioOk -> Verdict.FAILED
            expectsVideo && !own.videoOk -> Verdict.NO_VIDEO
            expectsAudio && !own.audioOk -> Verdict.NO_AUDIO
            else -> Verdict.OK
        }
    }

    /**
     * 自動モードで Media3 から libVLC に切り替える理由。切り替えないなら null。
     * [decodingFailed] は解析かデコードのエラー、[videoUnsupported] などは対応デコーダーがないトラック。
     */
    fun fallbackReason(
        decodingFailed: Boolean,
        tracksKnown: Boolean,
        hasVideo: Boolean,
        looksLikeVideo: Boolean,
        videoUnsupported: Boolean,
        audioUnsupported: Boolean,
        hasAss: Boolean,
    ): String? = when {
        decodingFailed -> "Media3 では開けない形式"
        !tracksKnown -> null
        videoUnsupported -> "映像のデコーダーがない"
        audioUnsupported -> "音声のデコーダーがない"
        !hasVideo && looksLikeVideo -> "Media3 が映像を認識しない"
        hasAss -> "ASS 字幕がある"
        else -> null
    }
}
