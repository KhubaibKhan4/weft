@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package dev.weft.compose

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.weft.core.*

internal val engagementRenderers: Map<String, Renderer> = renderers {
    r("feedbackScale") {
        val selected = bound().asNumber()?.toInt()
        val max = props.int("max", 10, 2..10)
        Field {
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (score in 0..max) {
                    FilterChip(selected == score, { update(score) }, { Text(score.toString()) },
                        modifier = Modifier.semantics { contentDescription = "$score / $max" }, enabled = props.bool("enabled", true))
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                props.textOrNull("low")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                props.textOrNull("high")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    r("checklist") {
        val all = choices().distinctBy { it.value }.take(80)
        val checked = bound().asList()
        val done = all.count { it.value in checked }
        val enabled = props.bool("enabled", true)
        Field {
            Text("$done / ${all.size}",style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { done.toFloat() / all.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
            all.forEach { option ->
                val on = option.value in checked
                Row(Modifier.fillMaxWidth().toggleable(on, enabled, Role.Checkbox) { picked ->
                    update(if (picked) checked + option.value else checked.filterNot { it == option.value })
                    if (picked && done + 1 == all.size) fire("complete")
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on,null,enabled = enabled)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(option.label)
                        option.description?.let { Text(it,style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
    r("releaseNotes") {
        val items = props.list("items").take(60)
        val limit = props.int("preview", 3, 1..60)
        var expanded by remember(items) { mutableStateOf(false) }
        OutlinedCard(modifier) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(props.text("title"),style = MaterialTheme.typography.titleMedium)
                props.textOrNull("version")?.let { Text(it,color = MaterialTheme.colorScheme.primary) }
                items.take(if (expanded) items.size else limit).forEach { Text("•  " + it.asText()) }
                if (items.size > limit) TextButton({ expanded = !expanded }) {
                    Text(if (expanded) props.textOrNull("less") ?: "Show less" else props.textOrNull("more") ?: "Show all")
                }
            }
        }
    }
    r("updateCard") {
        Card(modifier) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(props.text("title"),style = MaterialTheme.typography.titleLarge)
                Text(props.text("message"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ fire("update") }) { Text(props.textOrNull("action") ?: "Update") }
                    if (!props.bool("required")) TextButton({ fire("later") }) { Text(props.textOrNull("dismiss") ?: "Later") }
                }
            }
        }
    }
    r("comparisonBars") {
        val items = props.list("items").take(50).map { it.asMap() }
        fun amount(item: Map<String,Any?>) = item["value"].asNumber()?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val largest = items.maxOfOrNull(::amount)?.takeIf { it > 0 } ?: 1.0
        Column(modifier,verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { index, item ->
                val number = amount(item)
                Row(Modifier.fillMaxWidth()) {
                    Text(item["label"].asText(), Modifier.weight(1f))
                    Text(number.asText() + props.text("suffix"),style = MaterialTheme.typography.labelLarge)
                }
                LinearProgressIndicator(progress = { (number / largest).toFloat() },modifier = Modifier.fillMaxWidth(),
                    color = if (index % 2 == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
            }
        }
    }
    r("messageList") {
        val items = props.list("items").map { it.asMap() }.filter { it["id"].asText().isNotBlank() }.take(100)
        val read = bound().asList()
        val visible = items.filter { !props.bool("unreadOnly") || it["id"] !in read }
        Column(modifier) {
            if (visible.isEmpty()) Text(props.textOrNull("emptyText") ?: "No messages")
            visible.forEach { item ->
                val key = item["id"]
                val unread = key !in read
                TextButton({
                    if (unread) update(read + key)
                    fire("open", mapOf("value" to key))
                },Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item["title"].asText(), style = MaterialTheme.typography.titleSmall)
                        Text(item["text"].asText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (unread) Badge { Text(props.textOrNull("badge") ?: "New") }
                }
                HorizontalDivider()
            }
        }
    }
}
