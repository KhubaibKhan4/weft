package dev.weft.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.weft.core.*

internal val workflowOwnsClick = WorkflowComponent.entries.filter { it.kind == WorkflowKind.Action }.map { it.type }.toSet()

internal val workflowRenderers: Map<String, Renderer> = WorkflowComponent.entries.associate { component ->
    val renderer: Renderer = {
        val label = props.textOrNull("label") ?: component.label
        when (component.kind) {
            WorkflowKind.Metric -> MetricTile(label)
            WorkflowKind.Record -> WorkflowRow(label)
            WorkflowKind.Action -> WorkflowButton(label)
            WorkflowKind.Field -> WorkflowField(component, label)
            WorkflowKind.Progress -> WorkflowProgress(label)
            WorkflowKind.Notice -> WorkflowNotice(label)
        }
    }
    component.type to renderer
}

@Composable
private fun NodeScope.MetricTile(label: String) {
    OutlinedCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(props.text("value"), style = MaterialTheme.typography.headlineSmall)
            props.textOrNull("detail")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun NodeScope.WorkflowRow(label: String) {
    val status = props.textOrNull("status")
    ListItem(
        modifier = modifier,
        overlineContent = { Text(label) },
        headlineContent = { Text(props.text("title")) },
        supportingContent = { props.textOrNull("detail")?.let { Text(it) } },
        trailingContent = status?.let { { Text(it, style = MaterialTheme.typography.labelMedium) } },
    )
}

@Composable
private fun NodeScope.WorkflowButton(label: String) {
    var confirming by remember { mutableStateOf(false) }
    val enabled = props.bool("enabled", true)
    Button(modifier = modifier, enabled = enabled, onClick = {
        if (props.bool("confirm")) confirming = true else fire("click")
    }) { Text(label) }
    if (confirming && enabled) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(label) },
            text = { Text("Confirm this action?") },
            confirmButton = {
                TextButton(onClick = { confirming = false; fire("click") }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NodeScope.WorkflowField(component: WorkflowComponent, label: String) {
    val kind = when (component) {
        WorkflowComponent.PhoneNumberField -> "phone"
        WorkflowComponent.EmailAddressField -> "email"
        WorkflowComponent.WebsiteField -> "url"
        WorkflowComponent.TransferAmountField -> "number"
        WorkflowComponent.SystemPromptField, WorkflowComponent.UserPromptField,
        WorkflowComponent.CommentField, WorkflowComponent.MessageField,
        WorkflowComponent.ResponseFeedbackField -> "multiline"
        else -> "text"
    }
    val fields = Props(props.values + mapOf("label" to label, "kind" to kind))
    val scope = NodeScope(weft, node, locals, key, fields, modifier)
    inputRenderers.getValue("textField").invoke(scope)
}

@Composable
private fun NodeScope.WorkflowProgress(label: String) {
    val value = props.number("value", 0.0, 0.0..1.0).toFloat()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
        Text(props.textOrNull("detail") ?: "${(value * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NodeScope.WorkflowNotice(label: String) {
    val message = props.text("message")
    var dismissed by remember(label, message) { mutableStateOf(false) }
    if (dismissed) return
    Card(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (props.bool("dismissible")) {
                TextButton(onClick = { dismissed = true; fire("dismiss") }) { Text("Dismiss") }
            }
        }
    }
}
