package com.nexus.studio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val taskTime = SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))

val ROLE_PRESETS = mapOf(
    "architect" to "You are a solution architect. Analyze requirements, design architecture, break work into tasks with dependencies, and assign roles.",
    "ui" to "You are a UI developer. Build Jetpack Compose interfaces, reusable components, navigation, and responsive layouts.",
    "backend" to "You are a backend & build engineer. Implement app logic, APIs, databases, Gradle config, and analyze build errors.",
)

@Composable
fun TasksScreen(vm: NexusViewModel, nav: androidx.navigation.NavHostController? = null) {
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<AgentTask?>(null) }
    var tab by remember { mutableStateOf(0) }
    val now = rememberNow()

    val filtered = if (filter.isBlank()) tasks else tasks.filter { it.status == filter }
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "unassigned" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                NexusSectionHeader("Task Board")
                Text("Orkestrasi multi-agent — task paralel dengan dependensi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            Row {
                if (nav != null) TextButton(onClick = { nav.navigate("collab") }) {
                    Text("Collab", color = NexusColors.Primary,
                        style = MaterialTheme.typography.labelMedium) }
                NexusSecondaryButton("▶ Run ready", { vm.runReadyTasks() },
                    enabled = busy != "run-tasks")
            }
        }
        if (notice.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(notice, color = NexusColors.Primary,
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Board", "Timeline", "List").forEachIndexed { i, label ->
                FilterChip(tab == i, { tab = i }, label = { Text(label) })
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showNew = true }) {
                Text("+ Task", color = NexusColors.Primary) }
        }
        Spacer(Modifier.height(8.dp))

        when (tab) {
            0 -> HqBoardTab(vm, tasks, agents, projects) { detail = it }
            1 -> HqTimelineTab(vm, agents, projects)
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp),
            ) {
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Semua", "pending" to "Pending", "running" to "Running",
                            "waiting" to "Waiting", "completed" to "Done", "failed" to "Failed")
                            .forEach { (s, l) ->
                                FilterChip(filter == s, { filter = s }, label = { Text(l) })
                            }
                    }
                }
                item { AutoPlanCard(vm, agents, projects) }
                if (filtered.isEmpty()) item {
                    NexusEmptyState("Belum ada task. Buat manual atau pakai Auto-plan.")
                }
                items(filtered.size) { idx ->
                    val t = filtered[idx]
                    NexusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, fontWeight = FontWeight.SemiBold,
                                    color = NexusColors.TextPrimary)
                                Text("${agentName(t.agentId)} · prio ${t.priority}" +
                                    (projectName(t.projectId).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                                    if (t.dependsOn.isNotBlank()) " · deps:${t.dependsOn}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NexusColors.TextSecondary)
                                if (t.status == "running") {
                                    Spacer(Modifier.height(6.dp))
                                    NexusProgressBar(t.progress.coerceIn(0, 100), color = NexusColors.Warning)
                                    Text(
                                        "agent ${agentName(t.agentId)} · ${formatElapsed(now - t.startedAt)}" +
                                            " · ${t.progress.coerceIn(0, 100)}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NexusColors.Warning)
                                }
                                Text(taskTime.format(Date(t.createdAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NexusColors.TextSecondary)
                            }
                            NexusStatusIndicator(t.status)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { detail = t }) {
                                Text("Detail", color = NexusColors.Primary) }
                            if (t.status in listOf("pending", "assigned", "waiting")) {
                                TextButton(onClick = { vm.runReadyTasks() }) {
                                    Text("Run", color = NexusColors.Primary) }
                            }
                            TextButton(onClick = { vm.deleteTask(t.id) }) {
                                Text("Hapus", color = NexusColors.Error) }
                        }
                    }
                }
            }
        }
    }

    detail?.let { t ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(t.title) },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text("Status: ${t.status} · Agent: ${agentName(t.agentId)} · Prio: ${t.priority}")
                    if (t.dependsOn.isNotBlank()) Text("Depends on: ${t.dependsOn}")
                    if (t.description.isNotBlank()) {
                        Text("\n${t.description}", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (t.result.isNotBlank()) {
                        Text("\n--- RESULT ---\n${t.result.take(3000)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.Success)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Tutup") } }
        )
    }

    if (showNew) {
        TaskFormDialog(agents, projects, onDismiss = { showNew = false }) { t ->
            vm.addTask(t); showNew = false
        }
    }
}

@Composable
private fun AutoPlanCard(vm: NexusViewModel, agents: List<AgentProfile>,
                         projects: List<com.nexus.studio.data.NexusProject>) {
    val architects = agents.filter { it.role == "architect" && it.enabled }
    val planner = architects.firstOrNull() ?: agents.firstOrNull { it.enabled } ?: return
    var request by remember { mutableStateOf("") }
    var projectId by remember { mutableStateOf(0L) }
    val busy by vm.busy.collectAsState()
    NexusCard(accent = NexusColors.Secondary) {
        NexusSectionHeader("Auto-plan")
        Text("${planner.name} membagi request jadi task paralel.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(request, { request = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("cth: File manager dengan SAF, search, dan sort",
                color = NexusColors.TextSecondary) },
            maxLines = 3)
        if (projects.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Target project (opsional — agent nulis file ke repo):",
                style = MaterialTheme.typography.labelMedium,
                color = NexusColors.TextSecondary)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(projectId == 0L, { projectId = 0L }, label = { Text("—") })
                projects.forEach { p ->
                    FilterChip(projectId == p.id, { projectId = p.id }, label = { Text(p.name) })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        NexusPrimaryButton(
            if (busy == "autoplan") "Planning…" else "Generate tasks",
            { vm.autoPlan(planner.id, request, projectId); request = "" },
            enabled = request.isNotBlank() && busy != "autoplan",
            modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TaskFormDialog(
    agents: List<AgentProfile>, projects: List<com.nexus.studio.data.NexusProject>,
    onDismiss: () -> Unit, onSave: (AgentTask) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var agentId by remember { mutableStateOf(agents.firstOrNull()?.id ?: 0L) }
    var projectId by remember { mutableStateOf(0L) }
    var priority by remember { mutableStateOf(2) }
    var depText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Task baru") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Judul task") }, singleLine = true)
                OutlinedTextField(desc, { desc = it }, label = { Text("Deskripsi") }, maxLines = 4)
                Text("Agent", style = MaterialTheme.typography.labelLarge)
                agents.forEach { a ->
                    FilterChip(agentId == a.id, { agentId = a.id },
                        label = { Text("${a.name} (${a.role.ifBlank { "agent" }})") })
                }
                Text("Project (opsional)", style = MaterialTheme.typography.labelLarge)
                FilterChip(projectId == 0L, { projectId = 0L }, label = { Text("—") })
                projects.forEach { p ->
                    FilterChip(projectId == p.id, { projectId = p.id }, label = { Text(p.name) })
                }
                Text("Priority", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(priority == 1, { priority = 1 }, label = { Text("High") })
                    FilterChip(priority == 2, { priority = 2 }, label = { Text("Normal") })
                    FilterChip(priority == 3, { priority = 3 }, label = { Text("Low") })
                }
                OutlinedTextField(depText, { depText = it },
                    label = { Text("Depends on (task IDs, koma)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(AgentTask(
                    title = title.ifBlank { "Task" }, description = desc.trim(),
                    agentId = agentId, projectId = projectId, priority = priority,
                    dependsOn = depText.trim(),
                    branch = "task-${System.currentTimeMillis() % 100000}",
                ))
            }, enabled = title.isNotBlank()) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
