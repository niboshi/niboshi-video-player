package app.localplayer

import android.content.Context
import android.content.Intent
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** クラウド上のファイルを選ぶと別のアプリが通信するので、端末内のものだけを選ばせる。 */
class PickLocalFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

class PickLocalFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

/** [uri] は、フォルダならツリー、ファイルなら文書の URI。 */
data class Item(val uri: String, val name: String)

/** 動画ごとに覚えておくこと。[engine] が null なら自動で選ぶ。 */
data class Memory(val positionMs: Long = 0, val durationMs: Long = 0, val engine: EngineKind? = null)

/** 登録したフォルダとファイル、動画ごとの再生位置を端末内に保存する。 */
class Library(private val context: Context) {
    private val sources = context.getSharedPreferences("sources", Context.MODE_PRIVATE)
    private val memories = context.getSharedPreferences("memories", Context.MODE_PRIVATE)
    private val resolver get() = context.contentResolver

    var folders: List<Item>
        get() = read("folders")
        private set(value) = write("folders", value)
    var files: List<Item>
        get() = read("files")
        private set(value) = write("files", value)

    fun addFolder(tree: Uri) {
        keep(tree)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        folders = (folders + Item(tree.toString(), nameOf(root))).distinctBy { it.uri }
    }

    fun addFiles(uris: List<Uri>) {
        uris.forEach(::keep)
        files = (files + uris.map { Item(it.toString(), nameOf(it)) }).distinctBy { it.uri }
    }

    fun removeFolder(folder: Item) {
        letGo(folder)
        folders = folders - folder
    }

    fun removeFiles() {
        files.forEach(::letGo)
        files = emptyList()
    }

    /** フォルダの中の動画を、下の階層までたどって探す。 */
    fun scan(folder: Item): List<Item> {
        val tree = Uri.parse(folder.uri)
        val found = mutableListOf<Item>()
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        while (pending.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
            // 消されたフォルダなど、読めないものは飛ばす。
            runCatching {
                resolver.query(children, columns, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0)
                        val name = c.getString(1).orEmpty()
                        val mime = c.getString(2)
                        if (mime == Document.MIME_TYPE_DIR) pending.add(id)
                        else if (Rules.isVideo(name, mime)) {
                            found += Item(DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), name)
                        }
                    }
                }
            }
        }
        // 「第2話」が「第10話」より先に来るよう、数字は数として比べる。
        val order = (Collator.getInstance() as RuleBasedCollator).apply { numericCollation = true }
        return found.sortedWith { a, b -> order.compare(a.name, b.name) }
    }

    fun memory(uri: String): Memory {
        val j = memories.getString(uri, null)?.let(::JSONObject) ?: return Memory()
        return Memory(
            j.optLong("position"), j.optLong("duration"),
            EngineKind.entries.firstOrNull { it.name == j.optString("engine") },
        )
    }

    fun remember(uri: String, memory: Memory) = memories.edit {
        putString(
            uri,
            JSONObject().put("position", memory.positionMs).put("duration", memory.durationMs)
                .putOpt("engine", memory.engine?.name).toString(),
        )
    }

    /** 別のアプリから渡された動画。一覧には加えない。 */
    fun itemOf(uri: Uri) = Item(uri.toString(), nameOf(uri))

    private fun nameOf(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /** アプリを開き直しても読めるように、読み取りの許可を持ち続ける。 */
    private fun keep(uri: Uri) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun letGo(item: Item) {
        runCatching { resolver.releasePersistableUriPermission(Uri.parse(item.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun read(key: String): List<Item> {
        val saved = JSONArray(sources.getString(key, null) ?: return emptyList())
        return (0 until saved.length()).map { saved.getJSONObject(it) }.map { Item(it.getString("uri"), it.getString("name")) }
    }

    private fun write(key: String, items: List<Item>) = sources.edit {
        putString(key, JSONArray(items.map { JSONObject().put("uri", it.uri).put("name", it.name) }).toString())
    }
}
