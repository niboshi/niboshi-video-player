package app.localplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Entry(
    val uri: String,
    val name: String,
    val isVideo: Boolean,
    val results: Map<EngineKind, Observation> = emptyMap(),
    val crashed: Set<EngineKind> = emptySet(),
) {
    fun verdict(kind: EngineKind): Verdict? {
        if (kind in crashed) return Verdict.CRASHED
        val own = results[kind] ?: return null
        return Judge.verdict(own, results[EngineKind.entries.first { it != kind }])
    }
}

/** 一覧と判定結果を端末内のファイルに保存する。 */
class TestStore(context: Context) {
    private val file = File(context.filesDir, "results.json")
    /** 判定中の印。ネイティブコードごとアプリが落ちた場合に、次の起動で原因のファイルが分かる。 */
    private val marker = File(context.filesDir, "running.json")

    fun load(): List<Entry> {
        val saved = runCatching { JSONArray(file.readText()) }.getOrNull() ?: return emptyList()
        val entries = (0 until saved.length()).map { read(saved.getJSONObject(it)) }
        val running = runCatching { JSONObject(marker.readText()) }.getOrNull() ?: return entries
        marker.delete()
        val kind = EngineKind.valueOf(running.getString("engine"))
        return entries.map { if (it.uri == running.getString("uri")) it.copy(crashed = it.crashed + kind) else it }
            .also(::save)
    }

    fun save(entries: List<Entry>) {
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONArray(entries.map(::write)).toString())
        temp.renameTo(file)
    }

    fun begin(entry: Entry, kind: EngineKind) =
        marker.writeText(JSONObject().put("uri", entry.uri).put("engine", kind.name).toString())

    fun end() { marker.delete() }

    private fun write(e: Entry) = JSONObject()
        .put("uri", e.uri).put("name", e.name).put("isVideo", e.isVideo)
        .put("crashed", JSONArray(e.crashed.map { it.name }))
        .put("results", JSONObject().also { all ->
            e.results.forEach { (kind, o) ->
                all.put(kind.name, JSONObject()
                    .put("hasVideo", o.hasVideo).put("hasAudio", o.hasAudio)
                    .put("videoOk", o.videoOk).put("audioOk", o.audioOk).put("hasAss", o.hasAss)
                    .put("detail", o.detail).put("dropped", o.droppedFrames).putOpt("error", o.error))
            }
        })

    private fun read(j: JSONObject): Entry {
        val crashed = j.getJSONArray("crashed")
        val results = j.getJSONObject("results")
        return Entry(
            j.getString("uri"), j.getString("name"), j.getBoolean("isVideo"),
            results.keys().asSequence().associate { key ->
                val o = results.getJSONObject(key)
                EngineKind.valueOf(key) to Observation(
                    o.getBoolean("hasVideo"), o.getBoolean("hasAudio"), o.getBoolean("videoOk"), o.getBoolean("audioOk"),
                    o.getBoolean("hasAss"), o.getString("detail"), o.getInt("dropped"),
                    if (o.has("error")) o.getString("error") else null,
                )
            },
            (0 until crashed.length()).map { EngineKind.valueOf(crashed.getString(it)) }.toSet(),
        )
    }
}

/** Claude などに貼り付けられる形の結果。ファイル名を含む。 */
fun report(entries: List<Entry>): String = buildString {
    appendLine("${android.os.Build.MODEL} / Android ${android.os.Build.VERSION.RELEASE}（API ${android.os.Build.VERSION.SDK_INT}）")
    entries.forEach { e ->
        appendLine("■ ${e.name}")
        EngineKind.entries.forEach { kind ->
            val o = e.results[kind]
            append("  ${kind.label}: ${e.verdict(kind)?.label ?: "未判定"}")
            if (o != null) {
                if (o.detail.isNotEmpty()) append(" | ${o.detail}")
                if (o.droppedFrames > 0) append(" | コマ落ち ${o.droppedFrames}")
                if (o.hasAss) append(" | ASS 字幕")
                if (o.error != null) append(" | ${o.error}")
            }
            appendLine()
        }
    }
}
