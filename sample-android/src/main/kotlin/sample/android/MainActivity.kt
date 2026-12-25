package sample.android

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import dev.weft.compose.WeftAppGate
import dev.weft.core.*
import dev.weft.ktor.WeftAppClient
import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import sample.*

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("demo", MODE_PRIVATE) }
    private val port = if (BuildConfig.DEBUG) BuildConfig.DEMO_PORT else 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: HttpClient? = null
    private var service: WeftAppClient? = null
    private val remote = MutableStateFlow<Map<String,Any?>>(emptyMap())
    private var settings by mutableStateOf(JsonObject(emptyMap()))
    private var loading by mutableStateOf(false)
    private var consent = false
    private var audience: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (port != 0) {
            val transport = HttpClient(OkHttp) {
                followRedirects = false
                defaultRequest { header("Weft-Demo", "local") }
                install(HttpTimeout) { requestTimeoutMillis = 4000 }
            }
            client = transport
            service = WeftAppClient(transport, "http://10.0.2.2:$port/app", "Android", BuildConfig.VERSION_CODE,
                Build.MODEL, "Android " + Build.VERSION.RELEASE, "Emulator")
            settings = runCatching { Json.parseToJsonElement(preferences.getString("config.$port", "{}")!!).jsonObject }
                .getOrDefault(JsonObject(emptyMap()))
            remote.value = settings["values"]?.toValue().asMap()
            loading = settings.isEmpty()
        }
        if ((port != 0 || CrashReports.available) && !preferences.contains("diagnostics.${CrashReports.available}.$port")) {
            val targets = listOfNotNull(if (port != 0) "the local Weft demo" else null,
                if (CrashReports.available) "Firebase Crashlytics" else null).joinToString(" and ")
            AlertDialog.Builder(this).setTitle("Share diagnostics?")
                .setMessage("Share app activity, device information and error reports with $targets for testing? The local dashboard uses a random installation ID for experiments. Clear sample app data to reset this choice.")
                .setCancelable(false).setPositiveButton("Allow") { _, _ -> start(true) }
                .setNegativeButton("Skip") { _, _ -> start(false) }.show()
        } else start(preferences.getBoolean("diagnostics.${CrashReports.available}.$port", false))
    }

    private fun start(allowed: Boolean) {
        consent = allowed
        preferences.edit().putBoolean("diagnostics.${CrashReports.available}.$port", allowed).apply()
        if (port != 0 && allowed) {
            audience = preferences.getString("audience.$port",null) ?: java.util.UUID.randomUUID().toString().also {
                preferences.edit().putString("audience.$port",it).apply()
            }
        }
        CrashReports.consent(allowed)
        val storage = androidStorage(this)
        val network = AndroidConnectivity(this)
        val hooks = SampleHooks(
            remote = remote,
            demoAudience = audience,
            goal = { goal ->
                if (audience != null && goal in setOf("ordered","signed_up")) scope.launch {
                    try {
                        client?.post("http://10.0.2.2:$port/app/goal/$goal") { header("Weft-Demo-Audience",audience) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* A failed demo goal must not stop navigation. */ }
                }
            },
            shown = { shown ->
                if (consent) CrashReports.screen(shown)
                shown?.let { send("screen_view", it.id, it.revision) }
            },
            event = { send(it.name, it.screen, it.revision) },
            problem = {
                if (consent) CrashReports.problem(it)
                send("error", it.screen, it.revision, if (it.loading) "LoadError" else "RenderError")
            },
        )
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xff7fdbb6)) else lightColorScheme(primary = Color(0xff07634f), surfaceContainerHigh = Color(0xffeef5f1))
            MaterialTheme(colors) {
                if (loading) CircularProgressIndicator() else WeftAppGate(settings, openStore = { address ->
                    val uri = Uri.parse(address)
                    if (uri.scheme == "https" && uri.host == "play.google.com") {
                        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        catch (_: android.content.ActivityNotFoundException) { Toast.makeText(this, "No store or browser available.", Toast.LENGTH_LONG).show() }
                    }
                }) { App(storage, network, serverUrl = if (port == 0) "http://10.0.2.2:$SAMPLE_PORT" else "http://10.0.2.2:$port/app", hooks = hooks) }
            }
        }
    }

    private fun send(event: String, screen: String?, revision: Long, code: String? = null) {
        val app = service ?: return
        if (consent) scope.launch {
            try { app.track(event, screen, revision, code = code) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Analytics must never interrupt the sample. */ }
        }
    }

    private var fetching: Job? = null
    override fun onResume() {
        super.onResume()
        val app = service ?: return
        if (fetching?.isActive == true) return
        fetching = scope.launch {
            try {
                settings = app.configuration()
                remote.value = settings["values"]?.toValue().asMap()
                preferences.edit().putString("config.$port", settings.toString()).apply()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Keep the last successful update policy. */ }
            finally { loading = false }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        client?.close()
        super.onDestroy()
    }
}
