package sample.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import sample.PreviewScreen

/** Shows a draft from the portal, drawn by this app. */
class PreviewActivity : ComponentActivity() {
    private var link by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(); link = intent.dataString.orEmpty()
        setContent { PreviewScreen(link) { finish() } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); link = intent.dataString.orEmpty() }
}
