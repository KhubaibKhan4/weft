package dev.weft.compose

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*

/** Render above your navigation root. A required update replaces app content until the host supplies an eligible build. */
@Composable
public fun WeftAppGate(
    configuration: JsonObject,
    openStore: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val update = configuration["update"] as? JsonObject
    val required = (update?.get("required") as? JsonPrimitive)?.booleanOrNull == true
    var later by remember(update) { mutableStateOf(false) }
    var dismissed by remember(configuration["messages"]) { mutableStateOf(setOf<String>()) }
    if (!required) content()
    if (update != null && (required || !later)) {
        val url = update.getValue("url").jsonPrimitive.content
        AlertDialog(
            modifier = Modifier.padding(horizontal = 16.dp),
            icon = { GateIcon("download") },
            onDismissRequest = { if (!required) later = true },
            title = { Text(update["title"]?.jsonPrimitive?.contentOrNull ?: if (required) "Update required" else "Update available") },
            text = { Text(update.getValue("message").jsonPrimitive.content, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { Button(onClick = { openStore(url) }) { Text(update["button"]?.jsonPrimitive?.contentOrNull ?: "Update now") } },
            dismissButton = if (required) null else ({ TextButton(onClick = { later = true }) { Text("Later") } }),
        )
    } else {
        val message = (configuration["messages"] as? JsonArray)?.filterIsInstance<JsonObject>()
            ?.firstOrNull { it.getValue("id").jsonPrimitive.content !in dismissed }
        if (message != null) {
            val close = { dismissed = dismissed + message.getValue("id").jsonPrimitive.content }
            AlertDialog(onDismissRequest = close, modifier = Modifier.padding(horizontal = 16.dp),
                icon = { GateIcon("notifications") },
                text = { Text(message.getValue("text").jsonPrimitive.content, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = close) { Text("Got it") } })
        }
    }
}

// This dialog can replace the entire WeftView, so it has no document or LocalWeft.
@Composable
private fun GateIcon(name: String) {
    val color = MaterialTheme.colorScheme.primary
    val path = remember(name) { PathParser().parsePathString(BuiltInIcons.getValue(name)).toPath() }
    Canvas(Modifier.size(32.dp)) {
        scale(size.minDimension / 24f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, color) }
    }
}
