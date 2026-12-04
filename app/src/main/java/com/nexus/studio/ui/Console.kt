package com.nexus.studio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile

/** Developer console: build logs (from LogStore) + agent message history viewer. */
@Composable
fun ConsoleScreen(vm: NexusViewModel) {
    val clipboard = LocalClipboardManager.current
    var tab by remember { mutableStateOf("build") }
    var errorsOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val buildText = LogStore.text
    val filteredBuild = remember(buildText, errorsOnly, query) {
        buildText.lines().filter { line ->
            (!errorsOnly || line.contains("error", true) || line.contains("FAILED", true) ||
                line.contains("Exception", true)) &&
            (query.isBlank() || line.contains(query, true))
        }.joinToString("\n")
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Console", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(tab == "build", { tab = "build" }, label = { Text("Build logs") })
            FilterChip(tab == "agents", { tab = "agents" }, label = { Text("Agent history") })
        }

        if (tab == "build") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FilterChip(errorsOnly, { errorsOnly = !errorsOnly }, label = { Text("Errors only") })
                OutlinedTextField(query, { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Search...") }, singleLine = true)
                TextButton(onClick = { clipboard.setText(AnnotatedString(filteredBuild)) }) {
                    Text("Copy")
                }
            }
            Text(
                if (filteredBuild.isBlank()) "(kosong — buka Logs dari project detail)" else filteredBuild,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall,
                color = if (errorsOnly) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
            )
        } else {
            AgentHistoryTab(vm)
        }
    }
}

@Composable
private fun AgentHistoryTab(vm: NexusViewModel) {
    // Read-only viewer of stored agent conversations (Room flows need a composable scope;
    // simplest reliable approach: show via a small list keyed on agent id chosen from DB snapshot).
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf<Long?>(null) }
    val msgs by (selected?.let { vm.db.agents().messages(it) }
        ?: kotlinx.coroutines.flow.flowOf(emptyList<AgentMessage>())).collectAsState(initial = emptyList())

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            agents.forEach { a ->
                TextButton(onClick = { selected = a.id }, modifier = Modifier.fillMaxWidth()) {
                    Text("${a.name} (${a.status})")
                }
            }
        }
        Column(Modifier.weight(2f).verticalScroll(rememberScrollState())) {
            msgs.takeLast(50).forEach { m ->
                Text("[${m.role}] ${m.content.take(500)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}
