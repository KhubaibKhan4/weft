package sample.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.weft.core.*
import sample.App
import sample.SAMPLE_PORT

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = androidStorage(this); val network = AndroidConnectivity(this)
        setContent { App(storage, network, serverUrl = "http://10.0.2.2:$SAMPLE_PORT") } // the emulator's name for this computer
    }
}
