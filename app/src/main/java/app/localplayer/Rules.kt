package app.localplayer

/** 端末がなくてもテストできる判断をまとめる。 */
object Rules {
    /**
     * Media3 から libVLC に切り替える理由。切り替えないなら null。
     * [decodingFailed] は解析かデコードのエラー、[videoUnsupported] などは対応デコーダーがないトラック。
     */
    fun fallbackReason(
        decodingFailed: Boolean,
        tracksKnown: Boolean,
        hasVideo: Boolean,
        videoUnsupported: Boolean,
        audioUnsupported: Boolean,
        hasAss: Boolean,
    ): String? = when {
        decodingFailed -> "Media3 では開けない形式"
        !tracksKnown -> null
        videoUnsupported -> "映像のデコーダーがない"
        audioUnsupported -> "音声のデコーダーがない"
        // Media3 は知らない形式のトラックを、エラーにせず捨てることがある。
        !hasVideo -> "Media3 が映像を認識しない"
        hasAss -> "ASS 字幕がある"
        else -> null
    }

    /** 次に開いたときの再生位置。始まってすぐか、ほぼ見終わっていれば最初から。 */
    fun resumePoint(positionMs: Long, durationMs: Long): Long = when {
        positionMs < 5_000 -> 0
        durationMs > 0 && durationMs - positionMs < maxOf(5_000, durationMs / 50) -> 0
        else -> positionMs
    }

    fun clock(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private val videoExtensions = ("mp4 m4v mov mkv webm avi divx wmv asf rm rmvb flv f4v ts m2ts mts mpg mpeg vob mpe m2v " +
        "3gp 3g2 ogv ogm dv mxf nut wtv mjpg mjpeg h264 hevc vvc 266").split(" ").toSet()

    /** Android が種類を知らない動画もあるので、拡張子でも判断する。 */
    fun isVideo(name: String, mime: String?): Boolean =
        name.substringAfterLast('.', "").lowercase() in videoExtensions || mime?.startsWith("video/") == true
}
