package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile
import kotlinx.coroutines.launch

@Composable
fun AgentsScreen(vm: NexusViewModel, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<AgentProfile?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, "Tambah agent")
            }
        }
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("AI Agent Hub", style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text("OpenAI-compatible endpoints. API key disimpan terenkripsi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (agents.isEmpty()) item { EmptyState("Belum ada agent. Tap + untuk tambah.") }
            items(agents, key = { it.id }) { a ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        Modifier.padding(14.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontWeight = FontWeight.Bold)
                            Text("${a.role.ifBlank { "agent" }} · ${a.baseUrl} · ${a.model.ifBlank { "default model" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(a.status)
                        androidx.compose.material3.Switch(
                            checked = a.enabled,
                            onCheckedChange = { vm.setAgentEnabled(a.id, it) }
                        )
                        TextButton(onClick = { editing = a }) { Text("Edit") }
                        TextButton(onClick = { nav.navigate("agent/${a.id}") }) { Text("Chat") }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AgentFormDialog(vm, null, onDismiss = { showAdd = false }) { agent ->
            vm.saveAgent(agent); showAdd = false
        }
    }
    editing?.let { a ->
        AgentFormDialog(vm, a, onDismiss = { editing = null }) { agent ->
            vm.saveAgent(agent); editing = null
        }
    }
}

@Composable
fun AgentChatScreen(vm: NexusViewModel, agentId: Long, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val agent = agents.firstOrNull { it.id == agentId }
    val messages by vm.db.agents().messages(agentId).collectAsState(initial = emptyList())
    var input by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { nav.popBackStack() }) { Text("‹ Back") }
                Column(Modifier.weight(1f)) {
                    Text(agent?.name ?: "Agent", fontWeight = FontWeight.Bold)
                    Text(agent?.model ?: "", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusChip(agent?.status ?: "idle")
                if (agent?.status == "working") {
                    TextButton(onClick = { vm.cancelTask(agentId) }) { Text("Cancel") }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(messages, key = { it.id }) { m -> MessageBubble(m) }
                if (messages.isEmpty()) item {
                    EmptyState("Kirim task ke agent ini.\nButuh baseUrl + model yang valid.")
                }
            }

            Row(
                Modifier.fillMaxWidth().imePadding().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Kirim task / prompt...") },
                    maxLines = 4
                )
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            vm.sendTask(agentId, input.trim()); input = ""
                        }
                    },
                    enabled = input.isNotBlank()
                ) { Icon(Icons.Default.Send, "Kirim", tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: AgentMessage) {
    val isUser = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement =
        if (isUser) Arrangement.End else Arrangement.Start) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                                  else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.fillMaxWidth(0.85f)
        ) {
            Text(
                m.content,
                modifier = Modifier.padding(10.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun AgentFormDialog(vm: NexusViewModel, existing: AgentProfile?, onDismiss: () -> Unit, onSave: (AgentProfile) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: "https://api.openai.com/v1") }
    var apiKey by remember { mutableStateOf(existing?.apiKey ?: "") }
    var model by remember { mutableStateOf(existing?.model ?: "") }
    var system by remember { mutableStateOf(existing?.systemPrompt ?: "") }
    var role by remember { mutableStateOf(existing?.role ?: "") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Agent baru" else "Edit agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nama") }, singleLine = true)
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL (OpenAI-compatible)") }, singleLine = true)
                OutlinedTextField(
                    apiKey, { apiKey = it },
                    label = { Text(if (existing == null) "API key" else "API key (kosong = tidak diubah)") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )
                OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true,
                    placeholder = { Text("cth: gpt-4o-mini") })
                Text("Role", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("" to "Custom", "architect" to "Architect", "ui" to "UI Dev", "backend" to "Backend")
                        .forEach { (r, l) ->
                            androidx.compose.material3.FilterChip(
                                role == r, {
                                    role = r
                                    ROLE_PRESETS[r]?.let { if (system.isBlank()) system = it }
                                }, label = { Text(l) })
                        }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Enabled", Modifier.weight(1f))
                    androidx.compose.material3.Switch(enabled, { enabled = it })
                }
                OutlinedTextField(system, { system = it }, label = { Text("System prompt (opsional)") },
                    modifier = Modifier.heightIn(max = 120.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(AgentProfile(
                    id = existing?.id ?: 0, name = name.ifBlank { "Agent" },
                    baseUrl = baseUrl.trim(), apiKey = apiKey.trim(),
                    model = model.trim(), systemPrompt = system.trim(),
                    role = role, enabled = enabled,
                ))
            }, enabled = baseUrl.isNotBlank()) { Text("Simpan") }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = {
                        vm.deleteAgent(existing.id); onDismiss()
                    }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Batal") }
            }
        }
    )
}
