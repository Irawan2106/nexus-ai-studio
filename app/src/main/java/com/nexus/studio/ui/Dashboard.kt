package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.nexus.studio.BuildConfig
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val feedFmt = SimpleDateFormat("HH:mm", Locale("id", "ID"))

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
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
    ) {
        // ---- HEADER: branding + version + connection + settings ----
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape)
                                .background(if (token.isNotBlank()) NexusColors.Success else NexusColors.Warning)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("NEXUS", style = MaterialTheme.typography.headlineSmall,
                            color = NexusColors.Primary, fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = NexusColors.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NexusColors.Elevated)
                                .padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Text("AI Agent Hub + APK Factory",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                IconButton(onClick = { nav.navigate("settings") }) {
                    Icon(Icons.Default.Settings, "Settings", tint = NexusColors.TextSecondary)
                }
            }
        }

        // ---- WELCOME ----
        item {
            NexusCard(accent = NexusColors.Primary) {
                Text("Developer Command Center",
                    style = MaterialTheme.typography.titleLarge,
                    color = NexusColors.TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "$greet. " + when {
                        token.isBlank() -> "Hubungkan GitHub token di Settings untuk mulai build."
                        agents.isEmpty() -> "Semua sistem siap — tambahkan AI agent pertamamu."
                        runningTasks > 0 -> "$runningTasks task sedang berjalan, $enabledAgents agent aktif."
                        else -> "Semua sistem normal — ${projects.size} project, $enabledAgents agent aktif."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NexusColors.TextSecondary)
            }
        }

        // ---- STATISTICS ----
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexusStatCard("Projects", "${projects.size}", NexusColors.Primary,
                        Modifier.weight(1f), Icons.Default.Code)
                    NexusStatCard("Agents", "$enabledAgents", NexusColors.Secondary,
                        Modifier.weight(1f), Icons.Default.SmartToy)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexusStatCard("Running", "$runningTasks", NexusColors.Warning,
                        Modifier.weight(1f), Icons.Default.Refresh)
                    NexusStatCard("Builds OK", "$okBuilds", NexusColors.Success,
                        Modifier.weight(1f), Icons.Default.Build)
                }
            }
        }
        if (failBuilds > 0) item {
            Text("⚠ $failBuilds build gagal — cek Console untuk logs",
                color = NexusColors.Error, style = MaterialTheme.typography.bodySmall)
        }

        // ---- QUICK ACTIONS ----
        item {
            NexusCard {
                NexusSectionHeader("Quick Actions")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickAction("New Project", Icons.Default.Add, Modifier.weight(1f)) { nav.navigate("factory") }
                    QuickAction("Add Agent", Icons.Default.Code, Modifier.weight(1f)) { nav.navigate("agents") }
                    QuickAction("Start Build", Icons.Default.PlayArrow, Modifier.weight(1f)) { nav.navigate("factory") }
                    QuickAction("Console", Icons.Default.Terminal, Modifier.weight(1f)) { nav.navigate("console") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickAction("Task Board", Icons.Default.List, Modifier.weight(1f)) { nav.navigate("tasks") }
                }
            }
        }

        // ---- AGENT OVERVIEW ----
        item {
            NexusCard {
                NexusSectionHeader("Agent Overview") {
                    Text("Lihat semua ›", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Primary,
                        modifier = Modifier.clickable { nav.navigate("agents") })
                }
                Spacer(Modifier.height(10.dp))
                if (agents.isEmpty()) {
                    NexusEmptyState("Belum ada agent.\nTambah agent OpenAI-compatible.",
                        icon = Icons.Default.Code)
                } else {
                    agents.take(4).forEachIndexed { i, a ->
                        val task = tasks.firstOrNull { it.agentId == a.id && it.status == "running" }
                        AgentOverviewRow(a, task) { nav.navigate("agent/${a.id}") }
                        if (i < agents.take(4).lastIndex) Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        // ---- PROJECT OVERVIEW ----
        item {
            NexusCard {
                NexusSectionHeader("Project Overview") {
                    Text("Semua ›", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Primary,
                        modifier = Modifier.clickable { nav.navigate("projects") })
                }
                Spacer(Modifier.height(10.dp))
                if (projects.isEmpty()) {
                    NexusEmptyState("Belum ada project.\nBuat project Android di APK Factory.",
                        icon = Icons.Default.Build)
                } else {
                    val nameById = projects.associate { it.id to it }
                    projects.take(3).forEach { p ->
                        val latest = builds.firstOrNull { it.projectId == p.id }
                        NexusProjectCard(p, latest, { nav.navigate("project/${p.id}") })
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        // ---- ACTIVITY FEED ----
        item {
            NexusCard {
                NexusSectionHeader("Activity Feed") {
                    Text("Console ›", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Primary,
                        modifier = Modifier.clickable { nav.navigate("console") })
                }
                Spacer(Modifier.height(10.dp))
                val feed = buildFeed(builds, tasks, projects, agents)
                if (feed.isEmpty()) {
                    NexusEmptyState("Belum ada aktivitas.", icon = Icons.Default.Terminal)
                } else {
                    feed.take(8).forEach { f ->
                        ActivityRow(f)
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NexusColors.Elevated)
            .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = NexusColors.Primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = NexusColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun AgentOverviewRow(a: AgentProfile, task: AgentTask?, onClick: () -> Unit) {
    val now = rememberNow()
    val (statusLabel, statusColor) = nexusStatus(a.status)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(NexusColors.Secondary.copy(alpha = 0.15f))
                .border(1.dp, NexusColors.Secondary.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(a.name.take(1).uppercase(), color = NexusColors.Secondary,
                fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.name, style = MaterialTheme.typography.bodyMedium,
                    color = NexusColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(6.dp).clip(CircleShape)
                    .background(statusColor))
                Spacer(Modifier.width(4.dp))
                Text(statusLabel, style = MaterialTheme.typography.labelSmall,
                    color = statusColor, fontWeight = FontWeight.Bold)
            }
            Text(
                task?.let { "⚙ ${it.title.take(40)}" }
                    ?: "${a.role.ifBlank { "agent" }} · ${modelLabel(a.model)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (task != null) NexusColors.Warning else NexusColors.TextSecondary,
                maxLines = 1,
            )
            if (task != null) {
                Spacer(Modifier.height(4.dp))
                NexusProgressBar(task.progress.coerceIn(0, 100), color = NexusColors.Warning,
                    indeterminate = task.status == "running")
                Text("${formatElapsed(now - task.startedAt)} elapsed",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary)
            }
        }
    }
}

private data class FeedItem(
    val time: Long, val icon: ImageVector, val color: Color,
    val title: String, val subtitle: String,
)

private fun buildFeed(
    builds: List<BuildRecord>, tasks: List<AgentTask>,
    projects: List<NexusProject>, agents: List<AgentProfile>,
): List<FeedItem> {
    val nameById = projects.associate { it.id to it.name }
    val agentById = agents.associate { it.id to it.name }
    val items = mutableListOf<FeedItem>()
    builds.take(10).forEach { b ->
        val ok = b.status == "completed" && b.conclusion == "success"
        val failed = b.status == "completed" && b.conclusion == "failure"
        items += FeedItem(
            time = b.updatedAt.takeIf { it > 0 } ?: b.createdAt,
            icon = if (failed) Icons.Default.Build else Icons.Default.PlayArrow,
            color = when {
                failed -> NexusColors.Error
                ok -> NexusColors.Success
                else -> NexusColors.Warning
            },
            title = "Build #${b.runNumber} ${nameById[b.projectId] ?: ""}".trim(),
            subtitle = if (b.status == "completed") b.conclusion.ifBlank { "done" } else b.status,
        )
    }
    tasks.take(10).forEach { t ->
        items += FeedItem(
            time = t.completedAt.takeIf { it > 0 } ?: t.createdAt,
            icon = Icons.Default.PlayArrow,
            color = nexusStatus(t.status).second,
            title = t.title,
            subtitle = "${agentById[t.agentId] ?: "unassigned"} · ${t.status}",
        )
    }
    return items.sortedByDescending { it.time }
}

@Composable
private fun ActivityRow(f: FeedItem) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                .background(f.color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { Icon(f.icon, null, tint = f.color, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(f.title, style = MaterialTheme.typography.bodyMedium,
                color = NexusColors.TextPrimary, maxLines = 1)
            Text(f.subtitle, style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary, maxLines = 1)
        }
        Text(feedFmt.format(Date(f.time)), style = MaterialTheme.typography.labelSmall,
            color = NexusColors.TextSecondary)
    }
}
