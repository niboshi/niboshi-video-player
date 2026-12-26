package app.localplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 別のアプリで開いた動画を 1 本だけ再生する。読み取りの許可は、この画面が閉じるまで有効。 */
class OpenActivity : ComponentActivity() {
    private var video by mutableStateOf<Item?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val library = Library(applicationContext)
        video = intent.data?.let(library::itemOf)
        if (video == null) return finish()
        showContent {
            video?.let { key(it) { PlayerScreen(library, it, onBack = ::finish) } }
        }
    }

    /** 再生中に、別のアプリから次の動画を渡された。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { video = Library(applicationContext).itemOf(it) }
    }
}
