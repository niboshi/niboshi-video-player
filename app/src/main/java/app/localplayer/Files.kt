package app.localplayer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.result.contract.ActivityResultContracts

/** クラウド上のファイルを選ぶと別のアプリが通信するので、端末内のファイルだけを選ばせる。 */
class OpenLocalFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

class OpenLocalFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

object Files {
    private val videoExt = ("mp4 m4v mov mkv webm avi divx wmv asf rm rmvb flv f4v ts m2ts mts mpg mpeg vob mpe m2v " +
        "3gp 3g2 ogv ogm dv mxf nut wtv mjpg mjpeg h264 hevc vvc 266").split(" ").toSet()
    private val audioExt = "mp3 m4a aac flac ogg opus wav wma ac3 dts mka ape wv tta tak ra amr mpc".split(" ").toSet()

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isVideo(name: String, mime: String?) = ext(name) in videoExt || (mime?.startsWith("video/") == true && ext(name) !in audioExt)
    private fun isMedia(name: String, mime: String?) =
        isVideo(name, mime) || ext(name) in audioExt || mime?.startsWith("audio/") == true

    fun fromPicked(context: Context, uris: List<Uri>): List<Entry> = uris.map { uri ->
        keep(context, uri)
        val name = context.contentResolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment.orEmpty()
        Entry(uri.toString(), name, isVideo(name, context.contentResolver.getType(uri)))
    }

    /** フォルダの中を下の階層までたどる。 */
    fun fromFolder(context: Context, tree: Uri): List<Entry> {
        keep(context, tree)
        val found = mutableListOf<Entry>()
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        while (pending.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
            runCatching {
                context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val (id, name, mime) = Triple(c.getString(0), c.getString(1).orEmpty(), c.getString(2))
                        if (mime == Document.MIME_TYPE_DIR) pending.add(id)
                        else if (isMedia(name, mime)) found += Entry(
                            DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), name, isVideo(name, mime),
                        )
                    }
                }
            }
        }
        return found.sortedBy { it.name }
    }

    private fun keep(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
