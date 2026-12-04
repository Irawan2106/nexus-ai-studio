package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dayFmt = SimpleDateFormat("d MMM, HH:mm", Locale("id", "ID"))

@Composable
fun DashboardScreen(vm: NexusViewModel, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val builds by vm.db.builds().recent().collectAsState(initial = emptyList())
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val token by vm.settings.githubToken.collectAsState()

    val enabledAgents = agents.count { it.enabled }
    val runningTasks = tasks.count { it.status == "running" }
    val okBuilds = builds.count { it.status == "completed" && it.conclusion == "success" }
    val failBuilds = builds.count { it.status == "completed" && it.conclusion == "failure" }
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val greet = if (hour < 11) "Selamat pagi" else if (hour < 15) "Selamat siang"
                else if (hour < 19) "Selamat sore" else "Selamat malam"

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- TOP: branding + status ----
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NEXUS AI STUDIO", style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text("$greet — AI Agent Hub + APK Factory",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End) {
                    StatusChip(if (token.isNotBlank()) "connected" else "idle")
                    Text(if (token.isNotBlank()) "GitHub" else "No token",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // ---- STATISTICS ----
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Projects", "${projects.size}", Color(0xFF22D3EE), Modifier.weight(1f))
                StatCard("Agents", "$enabledAgents", Color(0xFFA78BFA), Modifier.weight(1f))
                StatCard("Tasks", "$runningTasks", Color(0xFFFBBF24), Modifier.weight(1f))
                StatCard("Builds OK", "$okBuilds", Color(0xFF34D399), Modifier.weight(1f))
            }
        }
        if (failBuilds > 0) item {
            Text("$failBuilds build gagal — cek Console untuk logs",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }

        // ---- QUICK ACTIONS ----
        item {
            NexusCard {
                Text("Quick actions", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { nav.navigate("factory") }) { Text("New APK") }
                    OutlinedButton(onClick = { nav.navigate("agents") }) { Text("Agents") }
                    OutlinedButton(onClick = { nav.navigate("tasks") }) { Text("Tasks") }
                }
            }
        }

        // ---- ACTIVE AGENTS ----
        item {
            NexusCard {
                Text("Agents", style = MaterialTheme.typography.titleSmall)
                val active = agents.filter { it.status == "working" }
                if (agents.isEmpty()) {
                    EmptyState("Belum ada agent.\nTambah agent OpenAI-compatible di tab Agents.")
                    TextButton(onClick = { nav.navigate("agents") }) { Text("+ Tambah agent") }
                } else if (active.isEmpty()) {
                    Text("${agents.size} agent terdaftar, tidak ada yang working.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                active.forEach { a -> AgentRow(a) { nav.navigate("agent/${a.id}") } }
                agents.filter { it.enabled && it.status != "working" }.take(3).forEach { a ->
                    AgentRow(a) { nav.navigate("agent/${a.id}") }
                }
            }
        }

        // ---- RUNNING TASKS ----
        item {
            NexusCard {
                Text("Tasks", style = MaterialTheme.typography.titleSmall)
                val open = tasks.filter { it.status in listOf("running", "assigned", "waiting", "pending") }
                if (open.isEmpty()) {
                    Text("Tidak ada task aktif.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                open.take(5).forEach { t -> TaskRow(t, agents) }
                TextButton(onClick = { nav.navigate("tasks") }) { Text("Buka task board ›") }
            }
        }

        // ---- RECENT PROJECTS ----
        item {
            NexusCard {
                Text("Recent projects", style = MaterialTheme.typography.titleSmall)
                if (projects.isEmpty()) {
                    EmptyState("Belum ada project.\nBuat project Android di tab Factory.")
                    TextButton(onClick = { nav.navigate("factory") }) { Text("+ Buat project") }
                }
                projects.take(5).forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            Text(p.repoFullName.ifBlank { "no repo" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                        TextButton(onClick = { nav.navigate("project/${p.id}") }) { Text("Detail") }
                    }
                }
            }
        }

        // ---- RECENT BUILDS ----
        item {
            NexusCard {
                Text("Recent builds", style = MaterialTheme.typography.titleSmall)
                if (builds.isEmpty()) {
                    Text("Belum ada build.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val nameById = projects.associate { it.id to it.name }
                builds.take(6).forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("#${b.runNumber} · ${nameById[b.projectId] ?: "project ${b.projectId}"}",
                                style = MaterialTheme.typography.bodyMedium)
                            Text(dayFmt.format(Date(b.createdAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(if (b.status == "completed") b.conclusion.ifBlank { "completed" } else b.status)
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskRow(t: AgentTask, agents: List<AgentProfile>) {
    val agentName = agents.firstOrNull { it.id == t.agentId }?.name ?: "unassigned"
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text("$agentName · prio ${t.priority}" + if (t.dependsOn.isNotBlank()) " · deps" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StatusChip(t.status)
    }
}

@Composable
private fun AgentRow(a: AgentProfile, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(a.name, fontWeight = FontWeight.Bold)
                Text("${a.role.ifBlank { "agent" }} · ${a.model.ifBlank { "default model" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(a.status)
        }
    }
}
