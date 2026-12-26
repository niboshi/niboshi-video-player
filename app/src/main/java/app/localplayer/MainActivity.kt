package app.localplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val library = Library(applicationContext)
        showContent {
            var playing by remember { mutableStateOf<Item?>(null) }
            val listState = rememberLazyListState()
            val shelves = remember { mutableStateOf<List<Shelf>?>(null) }
            val video = playing
            if (video == null) LibraryScreen(library, shelves, listState, onPlay = { playing = it })
            else PlayerScreen(library, video, onBack = { playing = null })
        }
    }
}

/** 画面の端まで使う、暗い配色の画面を出す。 */
fun ComponentActivity.showContent(content: @Composable () -> Unit) {
    val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
    enableEdgeToEdge(bars, bars)
    setContent {
        MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize(), content = content) }
    }
}
