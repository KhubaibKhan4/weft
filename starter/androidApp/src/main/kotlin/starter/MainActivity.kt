package starter

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.weft.core.androidStorage

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // An emulator finds your computer at 10.0.2.2. A real phone needs a cable, and `adb reverse tcp:8090 tcp:8090`.
        val emulator = Build.HARDWARE in setOf("ranchu", "goldfish")
        val storage = androidStorage(this)
        setContent { App(storage, "http://${if (emulator) "10.0.2.2" else "localhost"}:$LOCAL_PORT") }
    }
}
