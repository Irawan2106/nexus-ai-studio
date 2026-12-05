package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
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
import com.nexus.studio.core.designsystem.NexusColors
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.network.AgentClient

/** Human-friendly model label — "auto" means provider free-model fallback. */
fun modelLabel(m: String) =
    if (m == AgentClient.AUTO_MODEL) "auto · gratis" else m.ifBlank { "default model" }

@Composable
fun AgentsScreen(vm: NexusViewModel, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val enabled = agents.count { it.enabled }
    val working = agents.count { it.status == "working" }
    var editing by remember { mutableStateOf<AgentProfile?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = NexusColors.Primary,
                contentColor = Color(0xFF04222A),
                shape = RoundedCornerShape(16.dp),
            ) { Icon(Icons.Default.Add, "Tambah agent") }
        }
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item {
                NexusSectionHeader("AI Agents")
                Text("$enabled aktif · $working working — API key terenkripsi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            if (agents.isEmpty()) item {
                NexusEmptyState("Belum ada agent.\nTap + untuk tambah agent OpenAI-compatible.")
            }
            items(agents, key = { it.id }) { a ->
                val task = tasks.firstOrNull { it.agentId == a.id && it.status == "running" }
                AgentListCard(vm, a, task, nav) { editing = a }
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
private fun AgentListCard(
    vm: NexusViewModel, a: AgentProfile, task: AgentTask?,
    nav: NavHostController, onEdit: () -> Unit,
) {
    NexusCard(accent = if (a.status == "working") NexusColors.Warning else nexusStatus(a.status).second) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(CircleShape)
                    .background(NexusColors.Secondary.copy(alpha = 0.15f))
                    .border(1.dp, NexusColors.Secondary.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(a.name.take(1).uppercase(), color = NexusColors.Secondary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name, style = MaterialTheme.typography.titleMedium,
                        color = NexusColors.TextPrimary, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    NexusStatusIndicator(a.status)
                }
                Text(
                    "${a.role.ifBlank { "agent" }} · ${modelLabel(a.model)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary, maxLines = 1)
                if (task != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("⚙ ${task.title.take(48)} · ${task.progress}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Warning, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    NexusProgressBar(task.progress.coerceIn(0, 100), color = NexusColors.Warning,
                        indeterminate = task.status == "running")
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NexusSecondaryButton("Chat", { nav.navigate("agent/${a.id}") },
                Modifier.weight(1f))
            NexusSecondaryButton("Edit", onEdit, Modifier.weight(1f))
            androidx.compose.material3.Switch(
                checked = a.enabled,
                onCheckedChange = { vm.setAgentEnabled(a.id, it) },
            )
        }
    }
}

@Composable
fun AgentChatScreen(vm: NexusViewModel, agentId: Long, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val agent = agents.firstOrNull { it.id == agentId }
    val messages by vm.db.agents().messages(agentId).collectAsState(initial = emptyList())
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold(containerColor = NexusColors.Background) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // header
            Row(
                Modifier.fillMaxWidth()
                    .background(NexusColors.Surface)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = NexusColors.TextPrimary)
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(NexusColors.Secondary.copy(alpha = 0.15f))
                        .border(1.dp, NexusColors.Secondary.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text((agent?.name ?: "A").take(1).uppercase(),
                        color = NexusColors.Secondary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(agent?.name ?: "Agent", style = MaterialTheme.typography.titleMedium,
                        color = NexusColors.TextPrimary)
                    Text(modelLabel(agent?.model ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                NexusStatusIndicator(agent?.status ?: "idle")
                if (agent?.status == "working") {
                    TextButton(onClick = { vm.cancelTask(agentId) }) {
                        Text("Stop", color = NexusColors.Error)
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                items(messages, key = { it.id }) { m -> ChatBubble(m) }
                if (messages.isEmpty()) item {
                    NexusEmptyState("Kirim task ke agent ini.\nButuh baseUrl + model yang valid.")
                }
            }

            // input bar
            Row(
                Modifier.fillMaxWidth().imePadding()
                    .background(NexusColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Kirim task / prompt...", color = NexusColors.TextSecondary) },
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            vm.sendTask(agentId, input.trim()); input = ""
                        }
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (input.isNotBlank()) NexusColors.Primary else NexusColors.Elevated),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Kirim",
                        tint = if (input.isNotBlank()) Color(0xFF04222A) else NexusColors.TextSecondary,
                        modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(m: AgentMessage) {
    val isUser = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement =
        if (isUser) Arrangement.End else Arrangement.Start) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) NexusColors.Primary.copy(alpha = 0.16f)
                                  else NexusColors.SurfaceSecondary
            ),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isUser) NexusColors.Primary.copy(alpha = 0.4f) else NexusColors.Border,
            ),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(Modifier.padding(10.dp)) {
                if (!isUser) {
                    Text("AGENT", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Secondary)
                    Spacer(Modifier.height(2.dp))
                }
                Text(m.content, style = MaterialTheme.typography.bodyMedium,
                    color = NexusColors.TextPrimary)
            }
        }
    }
}

/** (label, baseUrl, suggested model) — all OpenAI-compatible chat endpoints. */
private val PROVIDER_PRESETS = listOf(
    Triple("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    Triple("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/", "gemini-3.1-flash-lite"),
    Triple("xAI Grok", "https://api.x.ai/v1", "grok-3-mini"),
    Triple("Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b"),
    Triple("OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free"),
    Triple("Devin Local", "http://127.0.0.1:8787/v1", "devin"),
    Triple("OpenCode Local", "http://127.0.0.1:8787/v1", "opencode"),
)

@Composable
fun AgentFormDialog(vm: NexusViewModel, existing: AgentProfile?, onDismiss: () -> Unit, onSave: (AgentProfile) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: "https://api.openai.com/v1") }
    var apiKey by remember { mutableStateOf(existing?.apiKey ?: "") }
    var model by remember { mutableStateOf(existing?.model ?: "") }
    var system by remember { mutableStateOf(existing?.systemPrompt ?: "") }
    var role by remember { mutableStateOf(existing?.role ?: "") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var fetchedModels by remember { mutableStateOf<List<String>?>(null) }
    var fetchingModels by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NexusColors.Surface,
        title = { Text(if (existing == null) "Agent baru" else "Edit agent",
            color = NexusColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nama") }, singleLine = true)
                val activePreset = PROVIDER_PRESETS.firstOrNull { it.second == baseUrl.trim() }?.first
                Text("Provider", style = MaterialTheme.typography.labelLarge,
                    color = NexusColors.TextSecondary)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PROVIDER_PRESETS.forEach { (label, url, mdl) ->
                        androidx.compose.material3.FilterChip(
                            activePreset == label, {
                                baseUrl = url
                                if (model.isBlank()) model = mdl
                                if (name.isBlank()) name = label
                            }, label = { Text(label) })
                    }
                }
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL (OpenAI-compatible)") }, singleLine = true)
                OutlinedTextField(
                    apiKey, { apiKey = it },
                    label = { Text(if (existing == null) "API key" else "API key (kosong = tidak diubah)") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(model, { model = it },
                        label = { Text("Model") }, singleLine = true,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("cth: gpt-4o-mini") })
                    Spacer(Modifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TextButton(onClick = { model = AgentClient.AUTO_MODEL }) {
                            Text("Auto", fontSize = 12.sp,
                                color = if (model == AgentClient.AUTO_MODEL)
                                    NexusColors.Primary else NexusColors.TextSecondary)
                        }
                        Box {
                            TextButton(onClick = {
                                showModels = true
                                if (fetchedModels == null && !fetchingModels) {
                                    fetchingModels = true
                                    val key = apiKey.ifBlank {
                                        existing?.id?.let { vm.settings.agentKey(it) } ?: ""
                                    }
                                    scope.launch {
                                        fetchedModels = try {
                                            vm.fetchAgentModels(baseUrl, key)
                                        } catch (_: Exception) { emptyList() }
                                        fetchingModels = false
                                    }
                                }
                            }, enabled = !fetchingModels) {
                                Text(if (fetchingModels) "…" else "Daftar",
                                    fontSize = 12.sp, color = NexusColors.TextSecondary)
                            }
                            DropdownMenu(expanded = showModels,
                                onDismissRequest = { showModels = false }) {
                                fetchedModels?.forEach { m ->
                                    DropdownMenuItem(
                                        text = { Text(m, fontSize = 12.sp) },
                                        onClick = { model = m; showModels = false })
                                }
                                if (fetchedModels?.isEmpty() == true) {
                                    DropdownMenuItem(
                                        text = { Text("Tidak ada / gagal fetch",
                                            fontSize = 12.sp,
                                            color = NexusColors.TextSecondary) },
                                        onClick = { showModels = false })
                                }
                            }
                        }
                    }
                }
                Text("Auto = provider pilih model gratis sendiri; kalau quota/token model " +
                    "habis, otomatis fallback ke model gratis.",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary)
                Text("Role", style = MaterialTheme.typography.labelLarge,
                    color = NexusColors.TextPrimary)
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
                    Text("Enabled", Modifier.weight(1f), color = NexusColors.TextPrimary)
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
            }, enabled = baseUrl.isNotBlank()) { Text("Simpan", color = NexusColors.Primary) }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = {
                        vm.deleteAgent(existing.id); onDismiss()
                    }) { Text("Hapus", color = NexusColors.Error) }
                }
                TextButton(onClick = onDismiss) { Text("Batal", color = NexusColors.TextSecondary) }
            }
        }
    )
}
