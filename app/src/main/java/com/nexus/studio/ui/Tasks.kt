package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
fun TasksScreen(vm: NexusViewModel) {
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<AgentTask?>(null) }

    val filtered = if (filter.isBlank()) tasks else tasks.filter { it.status == filter }
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "unassigned" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Task Board", style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text("Orkestrasi multi-agent — task paralel dengan dependensi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { vm.runReadyTasks() }, enabled = busy != "run-tasks") {
                Text("▶ Run ready")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("" to "Semua", "pending" to "Pending", "running" to "Running",
                "waiting" to "Waiting", "completed" to "Done", "failed" to "Failed")
                .forEach { (s, l) ->
                    FilterChip(filter == s, { filter = s }, label = { Text(l) })
                }
        }

        if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.bodySmall)

        Button(onClick = { showNew = true }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Task baru")
        }
        AutoPlanCard(vm, agents)

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (filtered.isEmpty()) {
                EmptyState("Belum ada task. Buat manual atau pakai Auto-plan.")
            }
            filtered.forEach { t ->
                NexusCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title, fontWeight = FontWeight.SemiBold)
                            Text("${agentName(t.agentId)} · prio ${t.priority}" +
                                (projectName(t.projectId).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                                if (t.dependsOn.isNotBlank()) " · deps:${t.dependsOn}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (t.progress in 1..99 && t.status == "running") {
                                Text("progress ${t.progress}%", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            Text(taskTime.format(Date(t.createdAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(t.status)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { detail = t }) { Text("Detail") }
                        if (t.status in listOf("pending", "assigned", "waiting")) {
                            TextButton(onClick = { vm.runReadyTasks() }) { Text("Run") }
                        }
                        TextButton(onClick = { vm.deleteTask(t.id) }) {
                            Text("Hapus", color = MaterialTheme.colorScheme.error)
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
                            color = MaterialTheme.colorScheme.tertiary)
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
private fun AutoPlanCard(vm: NexusViewModel, agents: List<AgentProfile>) {
    val architects = agents.filter { it.role == "architect" && it.enabled }
    val planner = architects.firstOrNull() ?: agents.firstOrNull { it.enabled } ?: return
    var request by remember { mutableStateOf("") }
    val busy by vm.busy.collectAsState()
    NexusCard {
        Text("Auto-plan", style = MaterialTheme.typography.titleSmall)
        Text("${planner.name} membagi request jadi task paralel.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(request, { request = it },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            placeholder = { Text("cth: File manager dengan SAF, search, dan sort") },
            maxLines = 3)
        Button(onClick = { vm.autoPlan(planner.id, request); request = "" },
            enabled = request.isNotBlank() && busy != "autoplan",
            modifier = Modifier.fillMaxWidth()) {
            Text(if (busy == "autoplan") "Planning..." else "Generate tasks")
        }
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
