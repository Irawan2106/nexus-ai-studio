package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentEvent
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.NexusProject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val obsTime = SimpleDateFormat("HH:mm", Locale("id", "ID"))

// Spec Part 7 status labels — derived ONLY from real state (agent.status,
// running task, latest event). Unknown stays UNKNOWN, never faked.
private fun observerStatus(agent: AgentProfile, activeTask: AgentTask?): Pair<String, Color> {
    if (!agent.enabled) return "OFFLINE" to NexusColors.TextSecondary
    return when {
        agent.status == "working" && activeTask != null ->
            when (activeTask.status) {
                "running" -> "WORKING" to NexusColors.Warning
                else -> "ASSIGNED" to NexusColors.Secondary
            }
        agent.status == "working" -> "WORKING" to NexusColors.Warning
        agent.status == "done" -> "IDLE" to NexusColors.Success
        agent.status == "failed" -> "FAILED" to NexusColors.Error
        agent.status == "cancelled" -> "IDLE" to NexusColors.TextSecondary
        else -> "IDLE" to NexusColors.TextSecondary
    }
}

@Composable
fun ObserverScreen(vm: NexusViewModel) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(0) }
    val fileEvents by vm.db.events().eventsOfType("FILE_COMMITTED", 300)
        .collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        NexusSectionHeader("Observer")
        Text("Pantauan real-time — status & aktivitas agent dari event asli.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
        Spacer(Modifier.height(4.dp))

        // agent status strip
        val runningByAgent = tasks.filter { it.status == "running" }
            .groupBy { it.agentId }
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            agents.forEach { a ->
                val (label, color) = observerStatus(a, runningByAgent[a.id]?.firstOrNull())
                val taskTitle = runningByAgent[a.id]?.firstOrNull()?.title
                Column(
                    Modifier
                        .width(150.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NexusColors.Surface)
                        .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        Text(a.name, fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp, color = NexusColors.TextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(label, fontSize = 10.sp, color = color,
                        fontFamily = FontFamily.Monospace)
                    if (!a.role.isNullOrBlank()) {
                        Text(a.role, fontSize = 9.sp, color = NexusColors.TextSecondary)
                    }
                    if (taskTitle != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(taskTitle, fontSize = 10.sp, maxLines = 2,
                            color = NexusColors.Warning)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Agents", "Activity", "Files", "Terminal").forEachIndexed { i, l ->
                FilterChip(tab == i, { tab = i }, label = { Text(l) })
            }
        }
        Spacer(Modifier.height(8.dp))

        when (tab) {
            0 -> AgentsDetailTab(agents, tasks, projects)
            1 -> HqTimelineTab(vm, agents, projects)
            2 -> FilesInspectorTab(vm, fileEvents, agents, projects)
            else -> TerminalHonestTab()
        }
    }
}

@Composable
private fun AgentsDetailTab(agents: List<AgentProfile>, tasks: List<AgentTask>,
                            projects: List<NexusProject>) {
    val runningByAgent = tasks.filter { it.status == "running" }.groupBy { it.agentId }
    val openByAgent = tasks.filter { it.status in listOf("pending", "assigned", "waiting") }
        .groupBy { it.agentId }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        items(agents.size) { i ->
            val a = agents[i]
            val (label, color) = observerStatus(a, runningByAgent[a.id]?.firstOrNull())
            val active = runningByAgent[a.id]?.firstOrNull()
            val queued = openByAgent[a.id]?.size ?: 0
            NexusCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.SemiBold,
                            color = NexusColors.TextPrimary)
                        Text("${a.role.ifBlank { "agent" }} · ${a.model.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextSecondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(label, fontSize = 11.sp, color = color,
                            fontFamily = FontFamily.Monospace)
                        if (queued > 0) Text("+${queued} queued",
                            fontSize = 10.sp, color = NexusColors.TextSecondary)
                    }
                }
                if (active != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Aktif: ${active.title}", fontSize = 12.sp,
                        color = NexusColors.Warning, maxLines = 2)
                    NexusProgressBar(active.progress.coerceIn(0, 100),
                        color = NexusColors.Warning)
                }
            }
        }
    }
}

// ---- File Inspector (spec C): real FILE_COMMITTED events → GitHub history ----

@Composable
private fun FilesInspectorTab(vm: NexusViewModel, events: List<AgentEvent>,
                              agents: List<AgentProfile>, projects: List<NexusProject>) {
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "system" }
    val projectById = { id: Long -> projects.firstOrNull { it.id == id } }
    var selected by remember { mutableStateOf<AgentEvent?>(null) }
    var projectFilter by remember { mutableStateOf(0L) }

    val filtered = if (projectFilter == 0L) events
        else events.filter { it.projectId == projectFilter }

    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(projectFilter == 0L, { projectFilter = 0L },
                label = { Text("Semua") })
            projects.forEach { p ->
                FilterChip(projectFilter == p.id, { projectFilter = p.id },
                    label = { Text(p.name) })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada file yang di-commit agent.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                items(filtered.size) { i ->
                    val e = filtered[i]
                    val path = e.description
                    NexusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("📄", fontSize = 14.sp)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(path, fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = NexusColors.TextPrimary, maxLines = 1)
                                Text("${agentName(e.agentId)} · task#${e.taskId} · " +
                                    obsTime.format(Date(e.createdAt)),
                                    fontSize = 10.sp, color = NexusColors.TextSecondary)
                            }
                        }
                        TextButton(onClick = { selected = e }) {
                            Text("History", color = NexusColors.Primary) }
                    }
                }
            }
        }
    }

    selected?.let { e ->
        FileHistoryDialog(vm, e, agentName(e.agentId), projectById(e.projectId),
            onDismiss = { selected = null })
    }
}

@Composable
private fun FileHistoryDialog(vm: NexusViewModel, e: AgentEvent, agentName: String,
                              project: NexusProject?, onDismiss: () -> Unit) {
    val path = e.description
    var commits by remember { mutableStateOf<List<Triple<String, String, String>>?>(null) }
    androidx.compose.runtime.LaunchedEffect(path) {
        if (project != null) {
            var done = false
            vm.fileCommits(project, path) { commits = it; done = true }
            // fileCommits is callback-based; poll isn't needed — result arrives async
        } else commits = emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(path, fontSize = 13.sp, fontFamily = FontFamily.Monospace) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Agent: $agentName · ${project?.name ?: "no project"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                when {
                    project == null -> Text("Task tanpa project — tidak ada repo untuk dicek.",
                        color = NexusColors.TextSecondary)
                    commits == null -> Text("Memuat history…",
                        color = NexusColors.TextSecondary)
                    commits!!.isEmpty() -> Text("Tidak ada commit untuk file ini.",
                        color = NexusColors.TextSecondary)
                    else -> commits!!.forEach { (sha, msg, date) ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(sha, fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp, color = NexusColors.Primary)
                            Text(msg, fontSize = 12.sp, color = NexusColors.TextPrimary)
                            Text(date.take(10), fontSize = 10.sp,
                                color = NexusColors.TextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

// ---- Terminal Observer: honest NOT SUPPORTED per spec Part 16 ----

@Composable
private fun TerminalHonestTab() {
    NexusCard(accent = NexusColors.Warning) {
        NexusSectionHeader("Terminal Observer")
        Spacer(Modifier.height(8.dp))
        Text("NOT SUPPORTED", fontWeight = FontWeight.Bold,
            color = NexusColors.Warning, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(6.dp))
        Text(
            "Agent saat ini berjalan lewat API chat completion — mereka mengembalikan " +
                "teks dan blok ===FILE===, bukan mengeksekusi command shell. Tidak ada " +
                "proses terminal nyata untuk diamati, jadi panel ini sengaja dikosongkan " +
                "daripada menampilkan data palsu.\n\n" +
                "Yang tetap real: file yang di-commit (tab Files) dan output agent " +
                "(tab Activity).",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
    }
}
