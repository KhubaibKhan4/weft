package dev.weft.compose

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.weft.core.*

/**
 * Debug panel for a session: the timeline of state changes, actions, transitions and problems, with time travel;
 * the live state; and lint findings. Give the session's config a [Recorder]. Do not ship it to users: the state tab
 * shows real values except those under `sensitive` paths.
 */
@Composable
public fun WeftInspector(session: WeftSession, modifier: Modifier = Modifier) {
    val recorder = session.config.recorder
    val state by session.state.collectAsState()
    val document by session.document.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var pinned by remember { mutableStateOf<Int?>(null) }
    val findings = remember(document) { Linter(capabilities = session.config.capabilities).lint(document) }
    Surface(modifier, tonalElevation = 2.dp) { Column {
        @OptIn(ExperimentalMaterial3Api::class) SecondaryTabRow(tab) { listOf("Timeline", "State", "Lint ${findings.size}").forEachIndexed { i, t -> Tab(i == tab, { tab = i }, text = { Text(t) }) } }
        val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        when (tab) {
            0 -> if (recorder == null) Text("Set WeftConfig(recorder = Recorder()) to record a timeline.", Modifier.padding(16.dp)) else {
                val entries by recorder.entries.collectAsState()
                Text("Select a step to show its state. Side effects do not run again.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                LazyColumn { items(entries.asReversed(), { it.index }) { e ->
                    Row(Modifier.fillMaxWidth().background(if (pinned == e.index) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface).clickable { pinned = e.index; session.restore(e.state) }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(e.kind, Modifier.width(84.dp), if (e.kind == "problem") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = mono); Text(e.label, style = mono)
                    }
                } }
            }
            1 -> Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                state.machines.forEach { (n, v) -> Text("machine.$n = $v", style = mono) }
                session.redact(state.data).asMap().forEach { (k, v) -> Text("$k = ${v.toJson()}", style = mono) }
            }
            else -> LazyColumn { items(findings) { f -> Text("${f.severity.name.lowercase()} ${f.rule}: ${f.message} (${f.at})", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), if (f.severity == Severity.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = mono) } }
        }
    } }
}
