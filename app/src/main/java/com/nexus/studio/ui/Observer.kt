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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import com.nexus.studio.capability.CapState
import com.nexus.studio.capability.capabilitiesFor
import com.nexus.studio.data.AgentEvent
import com.nexus.studio.data.AgentExecution
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject
import com.nexus.studio.network.DiffLine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val obsTime = SimpleDateFormat("HH:mm", Locale("id", "ID"))
private val obsDateTime = SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))
private val obsDay = SimpleDateFormat("d MMM yyyy", Locale("id", "ID"))

// ---------- status derivation (spec §1) — real state only ----------

/** Connection = configured & enabled. We do NOT ping providers — honest label. */
private fun connStatus(a: AgentProfile): Pair<String, Color> =
    if (a.enabled && a.baseUrl.isNotBlank()) "ONLINE" to NexusColors.Success
    else "OFFLINE" to NexusColors.TextSecondary

/** Activity status from the agent's REAL current state: active task wins,
 *  otherwise the latest agent-scoped event, otherwise agent.status field. */
private fun activityStatus(
    a: AgentProfile, activeTask: AgentTask?, latestEvent: AgentEvent?,
    runningExec: AgentExecution? = null,
): Pair<String, Color> {
    if (!a.enabled) return "OFFLINE" to NexusColors.TextSecondary
    if (runningExec != null && runningExec.status == "running")
        return "EXECUTING_COMMAND" to NexusColors.Warning
    if (activeTask != null) {
        return when (activeTask.status) {
            "running" -> {
                val t = activeTask.title.lowercase()
                when {
                    t.contains("test") || t.contains("qa") -> "TESTING" to NexusColors.Warning
                    else -> "WORKING" to NexusColors.Warning
                }
            }
            "waiting" -> "WAITING" to NexusColors.Secondary
            "assigned" -> "RECEIVING_TASK" to NexusColors.Secondary
            "reviewing" -> "REVIEWING" to NexusColors.Primary
            else -> "WAITING" to NexusColors.Secondary
        }
    }
    latestEvent?.let { e ->
        val fresh = System.currentTimeMillis() - e.createdAt < 10 * 60_000L
        if (fresh) {
            val (label, color) = when (e.eventType) {
                "FILE_COMMITTED" -> "PROCESSING_FILES" to NexusColors.Warning
                "AGENT_MESSAGE" -> "WORKING" to NexusColors.Warning
                "TASK_PROGRESS" -> "WORKING" to NexusColors.Warning
                "TASK_STARTED" -> "WORKING" to NexusColors.Warning
                "TASK_COMPLETED" -> "COMPLETED" to NexusColors.Success
                "TASK_FAILED" -> "FAILED" to NexusColors.Error
                "TASK_CANCELLED" -> "WAITING" to NexusColors.TextSecondary
                else -> null
            } ?: return@let
            return label to color
        }
    }
    return when (a.status) {
        "working" -> "WORKING" to NexusColors.Warning
        "failed" -> "FAILED" to NexusColors.Error
        "done" -> "WAITING" to NexusColors.Success
        else -> "WAITING" to NexusColors.TextSecondary
    }
}

private fun providerOf(baseUrl: String): String =
    baseUrl.removePrefix("https://").removePrefix("http://")
        .removeSuffix("/v1").removeSuffix("/v1/").substringBefore("/")
        .ifBlank { "—" }

// ---------- event meta (icons/colors per type) ----------

private data class EvMeta(val icon: String, val color: Color, val label: String)

private fun evMeta(e: AgentEvent): EvMeta {
    val t = e.eventType
    return when {
        t == "TASK_CREATED" -> EvMeta("＋", NexusColors.Primary, "task dibuat")
        t == "TASK_ASSIGNED" -> EvMeta("→", NexusColors.Secondary, "tugas diterima")
        t == "TASK_STARTED" -> EvMeta("▶", NexusColors.Warning, "mulai bekerja")
        t == "TASK_PROGRESS" -> EvMeta("…", NexusColors.TextSecondary, "progress")
        t == "TASK_COMPLETED" -> EvMeta("✓", NexusColors.Success, "selesai")
        t == "TASK_FAILED" -> EvMeta("✗", NexusColors.Error, "gagal")
        t == "TASK_CANCELLED" -> EvMeta("⊘", NexusColors.TextSecondary, "dibatalkan")
        t == "FILE_COMMITTED" -> EvMeta("📄", NexusColors.Secondary, "file commit")
        t == "AGENT_MESSAGE" -> EvMeta("💬", NexusColors.TextSecondary, "pesan")
        t == "BUILD_TRIGGERED" -> EvMeta("⚙", NexusColors.Secondary, "build mulai")
        t == "BUILD_COMPLETED" -> EvMeta("⬇", NexusColors.Success, "build sukses")
        t == "BUILD_FAILED" -> EvMeta("⚠", NexusColors.Error, "build gagal")
        t == "COMMAND_RECEIVED" -> EvMeta("⌘", NexusColors.Primary, "perintah")
        t == "MEETING_STARTED" -> EvMeta("👥", NexusColors.Primary, "rapat")
        t == "PLAN_PROPOSED" -> EvMeta("📋", NexusColors.Secondary, "opsi rencana")
        t == "PLAN_CHOSEN" -> EvMeta("✅", NexusColors.Success, "rencana dipilih")
        t == "COMMAND_STATUS" -> EvMeta("⌘", NexusColors.TextSecondary, "status cmd")
        t.startsWith("EXECUTION_REQUESTED") || t.startsWith("EXECUTION_APPROVAL") ->
            EvMeta("⚡", NexusColors.Warning, "exec minta approval")
        t == "EXECUTION_APPROVED" -> EvMeta("✓", NexusColors.Primary, "exec disetujui")
        t == "EXECUTION_STARTED" -> EvMeta("▶", NexusColors.Warning, "exec jalan")
        t == "EXECUTION_OUTPUT" -> EvMeta("⌨", NexusColors.TextSecondary, "output exec")
        t == "EXECUTION_COMPLETED" -> EvMeta("✓", NexusColors.Success, "exec selesai")
        t == "EXECUTION_FAILED" -> EvMeta("✗", NexusColors.Error, "exec gagal")
        t == "EXECUTION_CANCELLED" -> EvMeta("⊘", NexusColors.TextSecondary, "exec dibatalkan")
        t == "EXECUTION_TIMEOUT" -> EvMeta("⏱", NexusColors.Error, "exec timeout")
        else -> EvMeta("•", NexusColors.TextSecondary, t)
    }
}

// ================= SCREEN =================

@Composable
fun ObserverScreen(vm: NexusViewModel) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val builds by vm.db.builds().recent().collectAsState(initial = emptyList())
    val events by vm.db.events().recentEvents(300).collectAsState(initial = emptyList())
    val executions by vm.db.executions().executions(100).collectAsState(initial = emptyList())

    var tab by remember { mutableStateOf(0) }
    var agentFilter by remember { mutableStateOf(0L) }
    var projectFilter by remember { mutableStateOf(0L) }
    var detailAgent by remember { mutableStateOf<AgentProfile?>(null) }

    val runningByAgent = tasks.filter { it.status == "running" }.groupBy { it.agentId }
    val latestByAgent = events.filter { it.agentId > 0 }
        .groupBy { it.agentId }.mapValues { it.value.first() }
    val runningExecByAgent = executions.filter { it.status == "running" }
        .groupBy { it.agentId }.mapValues { it.value.first() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        NexusSectionHeader("Observer")
        Text("Pantauan real-time seluruh agent — satu sumber: agent_events.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
        Spacer(Modifier.height(8.dp))

        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Overview", "Agents", "Activity", "Files", "Terminal", "Builds", "History")
                .forEachIndexed { i, l ->
                    val sel = tab == i
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) NexusColors.Primary.copy(alpha = 0.18f)
                                        else NexusColors.Surface)
                            .border(1.dp,
                                if (sel) NexusColors.Primary.copy(alpha = 0.6f) else NexusColors.Border,
                                RoundedCornerShape(20.dp))
                            .clickable { tab = i }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text(l, fontSize = 12.sp,
                        color = if (sel) NexusColors.Primary else NexusColors.TextSecondary) }
                }
        }
        Spacer(Modifier.height(10.dp))

        when (tab) {
            0 -> OverviewTab(agents, tasks, projects, builds, events,
                runningByAgent, latestByAgent, runningExecByAgent, vm,
                onAgentClick = { detailAgent = it })
            1 -> AgentsTab(agents, tasks, projects, events,
                runningByAgent, latestByAgent, runningExecByAgent,
                onAgentClick = { detailAgent = it },
                onShowActivity = { agentFilter = it.id; tab = 2 },
                onShowFiles = { agentFilter = it.id; tab = 3 })
            2 -> ActivityTab(vm, agents, projects, events,
                agentFilter, projectFilter,
                onAgentFilter = { agentFilter = it },
                onProjectFilter = { projectFilter = it })
            3 -> FilesTab(vm, agents, projects, events,
                agentFilter, projectFilter,
                onAgentFilter = { agentFilter = it },
                onProjectFilter = { projectFilter = it })
            4 -> TerminalTab(vm, agents, projects, events, executions)
            5 -> BuildsTab(vm, projects, builds, events, projectFilter,
                onProjectFilter = { projectFilter = it })
            else -> HistoryTab(agents, tasks, projects)
        }
    }

    detailAgent?.let { a ->
        AgentDetailDialog(vm, a, tasks, projects, events,
            runningByAgent[a.id]?.firstOrNull(), latestByAgent[a.id],
            runningExecByAgent[a.id],
            onDismiss = { detailAgent = null },
            onShowActivity = { agentFilter = a.id; detailAgent = null; tab = 2 },
            onShowFiles = { agentFilter = a.id; detailAgent = null; tab = 3 })
    }
}

// ---------- Overview ----------

@Composable
private fun OverviewTab(
    agents: List<AgentProfile>, tasks: List<AgentTask>,
    projects: List<NexusProject>, builds: List<BuildRecord>,
    events: List<AgentEvent>,
    runningByAgent: Map<Long, List<AgentTask>>,
    latestByAgent: Map<Long, AgentEvent>,
    runningExecByAgent: Map<Long, AgentExecution>,
    vm: NexusViewModel,
    onAgentClick: (AgentProfile) -> Unit,
) {
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "system" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    LazyColumn(Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        item {
            Text("AGENT", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = NexusColors.TextSecondary)
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                agents.forEach { a ->
                    val active = runningByAgent[a.id]?.firstOrNull()
                    val (conn, connC) = connStatus(a)
                    val (act, actC) = activityStatus(a, active, latestByAgent[a.id],
                        runningExecByAgent[a.id])
                    val last = latestByAgent[a.id]?.createdAt
                    Column(
                        Modifier
                            .width(170.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(NexusColors.Surface)
                            .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
                            .clickable { onAgentClick(a) }
                            .padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(CircleShape)
                                .background(actC))
                            Spacer(Modifier.width(6.dp))
                            Text(a.name, fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp, color = NexusColors.TextPrimary,
                                maxLines = 1)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("$conn · $act", fontSize = 10.sp, color = actC,
                            fontFamily = FontFamily.Monospace)
                        Text(providerOf(a.baseUrl), fontSize = 9.sp,
                            color = NexusColors.TextSecondary, maxLines = 1)
                        if (last != null) {
                            Spacer(Modifier.height(2.dp))
                            Text("aktif ${obsDateTime.format(Date(last))}",
                                fontSize = 9.sp, color = NexusColors.TextSecondary)
                        }
                        if (active != null) {
                            Spacer(Modifier.height(3.dp))
                            Text(active.title, fontSize = 10.sp, maxLines = 2,
                                color = NexusColors.Warning)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Text("AKTIVITAS TERBARU", fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, color = NexusColors.TextSecondary)
        }
        items(events.take(8).size) { i ->
            val e = events[i]
            val m = evMeta(e)
            NexusCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.icon, fontSize = 14.sp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(vm.redactSecrets(e.description.ifBlank { m.label }),
                            fontSize = 12.sp, color = NexusColors.TextPrimary,
                            maxLines = 2)
                        Text("${agentName(e.agentId)}" +
                            projectName(e.projectId).takeIf { it.isNotBlank() }
                                ?.let { " · $it" }.orEmpty() +
                            " · ${obsTime.format(Date(e.createdAt))}",
                            fontSize = 10.sp, color = NexusColors.TextSecondary)
                    }
                }
            }
        }
        item {
            Text("BUILD TERBARU", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = NexusColors.TextSecondary)
        }
        items(builds.take(3).size) { i ->
            val b = builds[i]
            val p = projects.firstOrNull { it.id == b.projectId }
            NexusCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Build #${b.runNumber} — ${p?.name ?: "?"}",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = NexusColors.TextPrimary)
                        Text(b.status + if (b.conclusion.isNotBlank()) " · ${b.conclusion}" else "",
                            fontSize = 10.sp,
                            color = if (b.conclusion == "success") NexusColors.Success
                                    else if (b.conclusion == "failure") NexusColors.Error
                                    else NexusColors.TextSecondary)
                    }
                    Text(obsDateTime.format(Date(b.createdAt)), fontSize = 10.sp,
                        color = NexusColors.TextSecondary)
                }
            }
        }
    }
}

// ---------- Agents ----------

@Composable
private fun AgentsTab(
    agents: List<AgentProfile>, tasks: List<AgentTask>, projects: List<NexusProject>,
    events: List<AgentEvent>,
    runningByAgent: Map<Long, List<AgentTask>>,
    latestByAgent: Map<Long, AgentEvent>,
    runningExecByAgent: Map<Long, AgentExecution>,
    onAgentClick: (AgentProfile) -> Unit,
    onShowActivity: (AgentProfile) -> Unit,
    onShowFiles: (AgentProfile) -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        items(agents.size) { i ->
            val a = agents[i]
            val active = runningByAgent[a.id]?.firstOrNull()
            val (conn, connC) = connStatus(a)
            val (act, actC) = activityStatus(a, active, latestByAgent[a.id],
                runningExecByAgent[a.id])
            val last = latestByAgent[a.id]?.createdAt
            NexusCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { onAgentClick(a) }) {
                        Text(a.name, fontWeight = FontWeight.SemiBold,
                            color = NexusColors.TextPrimary)
                        Text("${providerOf(a.baseUrl)} · ${a.model.ifBlank { "auto" }}" +
                            (a.role.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextSecondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("$conn", fontSize = 10.sp, color = connC,
                            fontFamily = FontFamily.Monospace)
                        Text("$act", fontSize = 11.sp, color = actC,
                            fontFamily = FontFamily.Monospace)
                    }
                }
                if (active != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Aktif: ${active.title}", fontSize = 12.sp,
                        color = NexusColors.Warning, maxLines = 2)
                    NexusProgressBar(active.progress.coerceIn(0, 100),
                        color = NexusColors.Warning)
                }
                if (last != null) {
                    Text("Aktivitas terakhir: ${obsDateTime.format(Date(last))}",
                        fontSize = 10.sp, color = NexusColors.TextSecondary)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onShowActivity(a) }) {
                        Text("Activity", color = NexusColors.Primary, fontSize = 12.sp) }
                    TextButton(onClick = { onShowFiles(a) }) {
                        Text("Files", color = NexusColors.Primary, fontSize = 12.sp) }
                }
            }
        }
    }
}

// ---------- Agent Detail Inspector (spec §5) ----------

@Composable
private fun AgentDetailDialog(
    vm: NexusViewModel, a: AgentProfile, tasks: List<AgentTask>,
    projects: List<NexusProject>, events: List<AgentEvent>,
    activeTask: AgentTask?, latestEvent: AgentEvent?,
    runningExec: AgentExecution?,
    onDismiss: () -> Unit,
    onShowActivity: () -> Unit, onShowFiles: () -> Unit,
) {
    val (conn, connC) = connStatus(a)
    val (act, actC) = activityStatus(a, activeTask, latestEvent, runningExec)
    val agentTasks = tasks.filter { it.agentId == a.id }
        .sortedByDescending { it.createdAt }
    val agentEvents = events.filter { it.agentId == a.id }.take(10)
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                // A. Identity
                Text("IDENTITAS", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = NexusColors.TextSecondary)
                Text("Provider: ${providerOf(a.baseUrl)}\n" +
                    "Model: ${a.model.ifBlank { "auto" }}\n" +
                    "Koneksi: $conn · Aktivitas: $act\n" +
                    "Terakhir aktif: " +
                    (latestEvent?.let { obsDateTime.format(Date(it.createdAt)) } ?: "—"),
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary)

                // B. Current work
                Spacer(Modifier.height(10.dp))
                Text("PEKERJAAN AKTIF", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = NexusColors.TextSecondary)
                if (activeTask != null) {
                    Text("${activeTask.title} · ${activeTask.status} · " +
                        "${activeTask.progress}%\nProject: " +
                        (projectName(activeTask.projectId).ifBlank { "—" }) +
                        "\nMulai: " +
                        (if (activeTask.startedAt > 0) obsDateTime.format(Date(activeTask.startedAt)) else "—"),
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextPrimary)
                } else Text("Tidak ada task berjalan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)

                // C. Activity
                Spacer(Modifier.height(10.dp))
                Text("AKTIVITAS", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = NexusColors.TextSecondary)
                agentEvents.forEach { e ->
                    val m = evMeta(e)
                    Text("${m.icon} ${vm.redactSecrets(e.description.ifBlank { m.label }).take(80)}" +
                        " · ${obsTime.format(Date(e.createdAt))}",
                        fontSize = 11.sp, color = NexusColors.TextSecondary)
                }
                if (agentEvents.isEmpty()) Text("Belum ada event.",
                    fontSize = 11.sp, color = NexusColors.TextSecondary)

                // D. History
                Spacer(Modifier.height(10.dp))
                Text("RIWAYAT TASK", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = NexusColors.TextSecondary)
                agentTasks.take(6).forEach { t ->
                    Text("#${t.id} ${t.title.take(50)} — ${t.status}" +
                        (projectName(t.projectId).takeIf { it.isNotBlank() }
                            ?.let { " · $it" } ?: ""),
                        fontSize = 11.sp, color = NexusColors.TextSecondary)
                }
                if (agentTasks.isEmpty()) Text("Belum ada task.",
                    fontSize = 11.sp, color = NexusColors.TextSecondary)

                // capabilities (Slice 3.5 §1)
                Spacer(Modifier.height(10.dp))
                Text("CAPABILITIES", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = NexusColors.TextSecondary)
                capabilitiesFor(a, vm.settings.hasGithubToken, vm.settings.hasExecBridge)
                    .forEach { c ->
                        val cColor = when (c.state) {
                            CapState.SUPPORTED -> NexusColors.Success
                            CapState.PARTIAL -> NexusColors.Warning
                            CapState.UNSUPPORTED -> NexusColors.Error
                            CapState.UNKNOWN -> NexusColors.TextSecondary
                        }
                        Text("${c.name}: ${c.state} — ${c.source.take(60)}",
                            fontSize = 10.sp, color = cColor)
                    }

                // E. Actions
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onShowActivity) {
                        Text("Lihat Activity", color = NexusColors.Primary, fontSize = 12.sp) }
                    TextButton(onClick = onShowFiles) {
                        Text("Lihat Files", color = NexusColors.Primary, fontSize = 12.sp) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

// ---------- Live Activity feed (spec §2, §8) ----------

@Composable
private fun ActivityTab(
    vm: NexusViewModel, agents: List<AgentProfile>, projects: List<NexusProject>,
    recent: List<AgentEvent>,
    agentFilter: Long, projectFilter: Long,
    onAgentFilter: (Long) -> Unit, onProjectFilter: (Long) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf("") }
    var rangeFilter by remember { mutableStateOf(0L) }
    var older by remember { mutableStateOf<List<AgentEvent>>(emptyList()) }
    var loadingMore by remember { mutableStateOf(false) }
    var exhausted by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<AgentEvent?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val now = rememberNow()

    val all = (recent + older).distinctBy { it.id }
    val q = search.trim().lowercase()
    val filtered = all.filter { e ->
        (agentFilter == 0L || e.agentId == agentFilter || e.agentId == 0L) &&
        (projectFilter == 0L || e.projectId == projectFilter || e.projectId == 0L) &&
        (groupFilter.isBlank() || e.eventType.startsWith(groupFilter)) &&
        (rangeFilter == 0L || now - e.createdAt <= rangeFilter * 3600_000L) &&
        (q.isBlank() || e.description.lowercase().contains(q) ||
            e.eventType.lowercase().contains(q))
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(search, { search = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Cari aktivitas…", color = NexusColors.TextSecondary) },
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        FilterRow2 {
            FilterChipSmall2(agentFilter == 0L, "Semua agent") { onAgentFilter(0L) }
            agents.forEach { a ->
                FilterChipSmall2(agentFilter == a.id, a.name) { onAgentFilter(a.id) }
            }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow2 {
            FilterChipSmall2(projectFilter == 0L, "Semua proyek") { onProjectFilter(0L) }
            projects.forEach { p ->
                FilterChipSmall2(projectFilter == p.id, p.name) { onProjectFilter(p.id) }
            }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow2 {
            listOf("" to "Semua", "TASK_" to "Task", "BUILD_" to "Build",
                "COMMAND" to "Cmd", "FILE_" to "File", "AGENT_" to "Chat", "MEETING" to "Rapat",
                "PLAN_" to "Plan")
                .forEach { (g, l) -> FilterChipSmall2(groupFilter == g, l) { groupFilter = g } }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow2 {
            listOf(0L to "Semua waktu", 1L to "1 jam", 24L to "24 jam", 168L to "7 hari")
                .forEach { (h, l) -> FilterChipSmall2(rangeFilter == h, l) { rangeFilter = h } }
        }
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada aktivitas yang cocok.")
        } else {
            LazyColumn(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)) {
                items(filtered.size) { i ->
                    val e = filtered[i]
                    val m = evMeta(e)
                    val prev = filtered.getOrNull(i + 1)
                    val sameDay = prev != null &&
                        obsDay.format(Date(e.createdAt)) == obsDay.format(Date(prev.createdAt))
                    ActivityRow(e, m, agents, projects, vm,
                        showDay = !sameDay,
                        onClick = { detail = e })
                }
                item {
                    if (!exhausted) {
                        TextButton(onClick = {
                            loadingMore = true
                            scope.launch {
                                val before = all.minOfOrNull { it.id } ?: Long.MAX_VALUE
                                if (before == Long.MAX_VALUE) { exhausted = true }
                                else {
                                    val page = vm.db.events().eventsBeforeId(before, 200)
                                    if (page.isEmpty()) exhausted = true
                                    else older = older + page
                                }
                                loadingMore = false
                            }
                        }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                            Text(if (loadingMore) "Memuat…" else "Muat aktivitas lebih lama",
                                color = NexusColors.Primary)
                        }
                    }
                }
            }
        }
    }

    detail?.let { e -> EventDetailDialog(vm, e, agents, projects) { detail = null } }
}

@Composable
private fun ActivityRow(
    e: AgentEvent, m: EvMeta,
    agents: List<AgentProfile>, projects: List<NexusProject>, vm: NexusViewModel,
    showDay: Boolean, onClick: () -> Unit,
) {
    val agentName = agents.firstOrNull { it.id == e.agentId }?.name ?: "system"
    val projectName = projects.firstOrNull { it.id == e.projectId }?.name.orEmpty()
    Column(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(NexusColors.Surface)
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 7.dp)) {
        if (showDay) {
            Text(obsDay.format(Date(e.createdAt)), fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold, color = NexusColors.TextSecondary)
            Spacer(Modifier.height(3.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.icon, fontSize = 13.sp, color = m.color)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(buildString {
                    append(agentName)
                    if (projectName.isNotBlank()) append(" · $projectName")
                    if (e.taskId > 0) append(" · task#${e.taskId}")
                }, fontSize = 10.sp, color = NexusColors.TextSecondary,
                    fontFamily = FontFamily.Monospace)
                if (e.description.isNotBlank()) {
                    Text(vm.redactSecrets(e.description), fontSize = 12.sp,
                        color = NexusColors.TextPrimary, maxLines = 3)
                }
                Text("${m.label} · ${obsTime.format(Date(e.createdAt))}",
                    fontSize = 9.sp, color = m.color)
            }
            if (e.status.isNotBlank()) {
                NexusStatusIndicator(e.status)
            }
        }
    }
}

@Composable
private fun EventDetailDialog(
    vm: NexusViewModel, e: AgentEvent,
    agents: List<AgentProfile>, projects: List<NexusProject>,
    onDismiss: () -> Unit,
) {
    val m = evMeta(e)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(m.label, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Text(vm.redactSecrets(e.description.ifBlank { "(tanpa deskripsi)" }),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NexusColors.TextPrimary)
                Spacer(Modifier.height(10.dp))
                listOf(
                    "Tipe" to e.eventType,
                    "Status" to e.status.ifBlank { "-" },
                    "Agent" to (agents.firstOrNull { it.id == e.agentId }?.name ?: "-"),
                    "Project" to (projects.firstOrNull { it.id == e.projectId }?.name ?: "-"),
                    "Task ID" to (e.taskId.takeIf { it > 0 }?.toString() ?: "-"),
                    "Command ID" to (e.commandId.takeIf { it > 0 }?.toString() ?: "-"),
                    "Waktu" to obsDay.format(Date(e.createdAt)) + " " + obsTime.format(Date(e.createdAt)),
                ).forEach { (k, v) ->
                    Row {
                        Text(k, fontSize = 11.sp, color = NexusColors.TextSecondary,
                            modifier = Modifier.width(90.dp))
                        Text(v, fontSize = 11.sp, color = NexusColors.TextPrimary,
                            fontFamily = FontFamily.Monospace)
                    }
                }
                if (e.metadata.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("metadata", fontSize = 11.sp, color = NexusColors.TextSecondary)
                    Text(vm.redactSecrets(e.metadata), fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace, color = NexusColors.TextSecondary)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

// ---------- File Inspector (spec §3) ----------

@Composable
private fun FilesTab(
    vm: NexusViewModel, agents: List<AgentProfile>, projects: List<NexusProject>,
    events: List<AgentEvent>,
    agentFilter: Long, projectFilter: Long,
    onAgentFilter: (Long) -> Unit, onProjectFilter: (Long) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<AgentEvent?>(null) }
    val q = search.trim().lowercase()
    val filtered = events.filter { e ->
        e.eventType == "FILE_COMMITTED" &&
        (agentFilter == 0L || e.agentId == agentFilter || e.agentId == 0L) &&
        (projectFilter == 0L || e.projectId == projectFilter || e.projectId == 0L) &&
        (q.isBlank() || e.description.lowercase().contains(q))
    }
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "system" }
    val projectById = { id: Long -> projects.firstOrNull { it.id == id } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(search, { search = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Cari file…", color = NexusColors.TextSecondary) },
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        FilterRow2 {
            FilterChipSmall2(agentFilter == 0L, "Semua agent") { onAgentFilter(0L) }
            agents.forEach { a ->
                FilterChipSmall2(agentFilter == a.id, a.name) { onAgentFilter(a.id) }
            }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow2 {
            FilterChipSmall2(projectFilter == 0L, "Semua proyek") { onProjectFilter(0L) }
            projects.forEach { p ->
                FilterChipSmall2(projectFilter == p.id, p.name) { onProjectFilter(p.id) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada file yang di-commit agent.")
        } else {
            LazyColumn(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                items(filtered.size) { i ->
                    val e = filtered[i]
                    NexusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("📄", fontSize = 14.sp)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(vm.redactSecrets(e.description), fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = NexusColors.TextPrimary, maxLines = 1)
                                Text("${agentName(e.agentId)} · task#${e.taskId} · " +
                                    projectById(e.projectId)?.name.orEmpty() +
                                    " · ${obsDateTime.format(Date(e.createdAt))}",
                                    fontSize = 10.sp, color = NexusColors.TextSecondary)
                            }
                        }
                        TextButton(onClick = { selected = e }) {
                            Text("Inspect", color = NexusColors.Primary) }
                    }
                }
            }
        }
    }

    selected?.let { e ->
        FileInspectorDialog(vm, e, agentName(e.agentId), projectById(e.projectId),
            onDismiss = { selected = null })
    }
}

@Composable
private fun FileInspectorDialog(
    vm: NexusViewModel, e: AgentEvent, agentName: String,
    project: NexusProject?, onDismiss: () -> Unit,
) {
    val path = e.description
    var commits by remember { mutableStateOf<List<Triple<String, String, String>>?>(null) }
    var diffSha by remember { mutableStateOf<String?>(null) }
    var diff by remember { mutableStateOf<List<DiffLine>?>(null) }
    var diffLoading by remember { mutableStateOf(false) }

    LaunchedEffect(path, project?.id) {
        if (project != null) {
            vm.fileCommits(project, path) { commits = it }
        } else commits = emptyList()
    }

    fun loadDiff(sha: String) {
        if (project == null) return
        diffSha = sha; diff = null; diffLoading = true
        vm.filePatch(project, path, sha) { lines ->
            diff = lines; diffLoading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(path, fontSize = 13.sp, fontFamily = FontFamily.Monospace) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text("Agent: $agentName · ${project?.name ?: "no project"} · task#${e.taskId}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                when {
                    project == null -> Text("Task tanpa project — tidak ada repo untuk dicek.",
                        color = NexusColors.TextSecondary)
                    commits == null -> Text("Memuat commit…", color = NexusColors.TextSecondary)
                    commits!!.isEmpty() -> Text("Tidak ada commit untuk file ini di repo.",
                        color = NexusColors.TextSecondary)
                    else -> commits!!.forEach { (sha, msg, date) ->
                        val isOpen = diffSha == sha
                        NexusCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(sha.take(7), fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp, color = NexusColors.Primary)
                                    Text(vm.redactSecrets(msg).take(80), fontSize = 12.sp,
                                        color = NexusColors.TextPrimary, maxLines = 2)
                                    Text(date.take(10), fontSize = 10.sp,
                                        color = NexusColors.TextSecondary)
                                }
                                TextButton(onClick = { loadDiff(sha) }) {
                                    Text(if (isOpen) "Tutup" else "Diff",
                                        color = NexusColors.Primary, fontSize = 12.sp) }
                            }
                            if (isOpen) {
                                when {
                                    diffLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(Modifier.size(14.dp),
                                            strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Memuat diff…", fontSize = 11.sp,
                                            color = NexusColors.TextSecondary)
                                    }
                                    diff == null -> Text(
                                        "Detail perubahan belum tersedia (UNAVAILABLE): " +
                                            "binary, terlalu besar, versi lama tidak ada, " +
                                            "atau GitHub tidak mengirim patch.",
                                        fontSize = 11.sp, color = NexusColors.Warning)
                                    else -> {
                                        val src = diff!!.firstOrNull()?.source ?: "GITHUB_PATCH"
                                        Text("Sumber diff: $src",
                                            fontSize = 9.sp, color = NexusColors.TextSecondary)
                                        DiffView(diff!!)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
private fun DiffView(lines: List<DiffLine>) {
    Column(Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(Color(0xFF0D1117))
        .padding(6.dp)) {
        lines.take(300).forEach { l ->
            val bg = when (l.kind) {
                '+' -> Color(0xFF0E4429)
                '-' -> Color(0xFF3D1F24)
                '@' -> NexusColors.SurfaceSecondary
                else -> Color.Transparent
            }
            Row(Modifier.fillMaxWidth()
                .background(bg)
                .padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text(if (l.oldNo > 0) "${l.oldNo}" else " ",
                    fontSize = 9.sp, fontFamily = FontFamily.Monospace,
                    color = NexusColors.TextSecondary,
                    modifier = Modifier.width(34.dp))
                Text(if (l.newNo > 0) "${l.newNo}" else " ",
                    fontSize = 9.sp, fontFamily = FontFamily.Monospace,
                    color = NexusColors.TextSecondary,
                    modifier = Modifier.width(34.dp))
                Text(
                    (if (l.kind == ' ') " " else l.kind.toString()) + l.text,
                    fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                    color = when (l.kind) {
                        '+' -> Color(0xFF7EE787)
                        '-' -> Color(0xFFFF7B72)
                        '@' -> NexusColors.Secondary
                        else -> NexusColors.TextPrimary
                    })
            }
        }
        if (lines.size > 300) {
            Text("… ${lines.size - 300} baris lagi dipotong",
                fontSize = 10.sp, color = NexusColors.TextSecondary)
        }
    }
}

// ---------- Terminal / Execution Observer (Slice 3.5 §3) ----------

@Composable
private fun TerminalTab(
    vm: NexusViewModel, agents: List<AgentProfile>,
    projects: List<NexusProject>, events: List<AgentEvent>,
    executions: List<AgentExecution>,
) {
    var cmd by remember { mutableStateOf("") }
    var projectId by remember { mutableStateOf(0L) }
    var detail by remember { mutableStateOf<AgentExecution?>(null) }
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "user" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name.orEmpty() }
    val bridgeOn = vm.settings.hasExecBridge

    LazyColumn(Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {

        // manual runner — user-typed commands are the authorized path
        item {
            NexusCard {
                NexusSectionHeader("Jalankan command")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(cmd, { cmd = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("cth: ls -la, git status, ./gradlew test",
                        color = NexusColors.TextSecondary) },
                    singleLine = true)
                if (projects.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChipSmall2(projectId == 0L, "workspace") { projectId = 0L }
                        projects.take(4).forEach { p ->
                            FilterChipSmall2(projectId == p.id, p.name) { projectId = p.id }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                NexusPrimaryButton(
                    if (bridgeOn) "Request execution" else "Bridge OFF — set token di Settings",
                    {
                        vm.requestExecution(agentId = 0, projectId = projectId,
                            taskId = 0, commandId = 0, command = cmd)
                        cmd = ""
                    },
                    enabled = cmd.isNotBlank() && bridgeOn,
                    modifier = Modifier.fillMaxWidth())
                if (!bridgeOn) {
                    Spacer(Modifier.height(4.dp))
                    Text("ExecBridge nonaktif — tambahkan token di Settings untuk " +
                        "eksekusi nyata lewat agent-bridge /v1/exec.",
                        fontSize = 10.sp, color = NexusColors.Warning)
                }
            }
        }

        item {
            Text("EXECUTIONS", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = NexusColors.TextSecondary)
        }

        if (executions.isEmpty()) {
            item { NexusEmptyState("Belum ada execution. Agent ===EXEC=== atau ketik command di atas.") }
        }
        items(executions.size) { i ->
            val e = executions[i]
            ExecCard(e, agentName(e.agentId), projectName(e.projectId), vm) { detail = e }
        }

        // office command pipeline events (bukan shell — transparan)
        val cmdEvents = events.filter { it.commandId > 0 ||
            it.eventType.startsWith("COMMAND") || it.eventType.startsWith("MEETING") ||
            it.eventType.startsWith("PLAN_") }.take(15)
        if (cmdEvents.isNotEmpty()) {
            item {
                Text("PIPELINE PERINTAH OFFICE (bukan shell agent)",
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = NexusColors.TextSecondary)
            }
            items(cmdEvents.size) { i ->
                val e = cmdEvents[i]
                val m = evMeta(e)
                NexusCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.icon, fontSize = 13.sp, color = m.color)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(vm.redactSecrets(e.description.ifBlank { e.eventType }),
                                fontSize = 12.sp, color = NexusColors.TextPrimary, maxLines = 2)
                            Text("cmd#${e.commandId} · ${obsDateTime.format(Date(e.createdAt))}",
                                fontSize = 10.sp, color = NexusColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }

    detail?.let { e -> ExecDetailDialog(vm, e, agentName(e.agentId),
        projectName(e.projectId), onDismiss = { detail = null }) }
}

private fun execStatusColor(s: String): Color = when (s) {
    "completed" -> NexusColors.Success
    "running" -> NexusColors.Warning
    "awaiting_approval" -> NexusColors.Primary
    "failed", "timeout" -> NexusColors.Error
    else -> NexusColors.TextSecondary
}

@Composable
private fun ExecCard(e: AgentExecution, agentName: String, projectName: String,
                     vm: NexusViewModel, onClick: () -> Unit) {
    NexusCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onClick)) {
                Text("#${e.id} ${vm.redactSecrets(e.command).take(80)}",
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    color = NexusColors.TextPrimary, maxLines = 2)
                Text("$agentName" +
                    projectName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() +
                    (e.cwd.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                    " · ${obsDateTime.format(Date(e.requestedAt))}",
                    fontSize = 10.sp, color = NexusColors.TextSecondary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(e.status.uppercase(), fontSize = 10.sp,
                    color = execStatusColor(e.status), fontFamily = FontFamily.Monospace)
                if (e.exitCode >= 0) Text("exit ${e.exitCode}", fontSize = 9.sp,
                    color = NexusColors.TextSecondary, fontFamily = FontFamily.Monospace)
            }
        }
        if (e.status == "awaiting_approval") {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NexusPrimaryButton("Approve & run", { vm.approveExecution(e.id) })
                NexusSecondaryButton("Reject", { vm.rejectExecution(e.id) })
            }
        }
        if (e.status == "running") {
            Spacer(Modifier.height(6.dp))
            NexusSecondaryButton("Cancel", { vm.cancelExecution(e.id) })
        }
    }
}

@Composable
private fun ExecDetailDialog(vm: NexusViewModel, e: AgentExecution,
                             agentName: String, projectName: String,
                             onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Execution #${e.id}", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("$agentName · ${projectName.ifBlank { "workspace" }} · " +
                    e.status.uppercase() +
                    (if (e.exitCode >= 0) " · exit ${e.exitCode}" else "") +
                    " · ${formatElapsed((e.endedAt - e.startedAt).coerceAtLeast(0))}",
                    fontSize = 11.sp, color = execStatusColor(e.status))
                Spacer(Modifier.height(8.dp))
                Text("$ "+vm.redactSecrets(e.command), fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace, color = NexusColors.Primary)
                if (e.cwd.isNotBlank()) {
                    Text("cwd: ${e.cwd}", fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = NexusColors.TextSecondary)
                }
                if (e.error.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("error: ${vm.redactSecrets(e.error)}", fontSize = 11.sp,
                        color = NexusColors.Error)
                }
                if (e.stdout.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("STDOUT", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        color = NexusColors.TextSecondary)
                    TerminalText(vm, e.stdout, NexusColors.Success)
                }
                if (e.stderr.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("STDERR", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        color = NexusColors.TextSecondary)
                    TerminalText(vm, e.stderr, NexusColors.Error)
                }
                if (e.status == "awaiting_approval") {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NexusPrimaryButton("Approve & run", { vm.approveExecution(e.id) })
                        NexusSecondaryButton("Reject", { vm.rejectExecution(e.id) })
                    }
                }
                if (e.status == "running") {
                    Spacer(Modifier.height(10.dp))
                    NexusSecondaryButton("Cancel execution", { vm.cancelExecution(e.id) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
private fun TerminalText(vm: NexusViewModel, text: String, color: Color) {
    Box(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(Color(0xFF0D1117))
        .padding(8.dp)) {
        Text(vm.redactSecrets(text), fontSize = 10.sp,
            fontFamily = FontFamily.Monospace, color = color)
    }
}

// ---------- Build Monitor (spec §7) ----------

@Composable
private fun BuildsTab(
    vm: NexusViewModel, projects: List<NexusProject>, builds: List<BuildRecord>,
    events: List<AgentEvent>, projectFilter: Long,
    onProjectFilter: (Long) -> Unit,
) {
    val filtered = if (projectFilter == 0L) builds
        else builds.filter { it.projectId == projectFilter }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "?" }

    Column(Modifier.fillMaxSize()) {
        FilterRow2 {
            FilterChipSmall2(projectFilter == 0L, "Semua proyek") { onProjectFilter(0L) }
            projects.forEach { p ->
                FilterChipSmall2(projectFilter == p.id, p.name) { onProjectFilter(p.id) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada build tercatat.")
        } else {
            LazyColumn(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                items(filtered.size) { i ->
                    val b = filtered[i]
                    val dur = if (b.updatedAt > b.createdAt)
                        formatElapsed(b.updatedAt - b.createdAt) else "—"
                    NexusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Build #${b.runNumber} — ${projectName(b.projectId)}",
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    color = NexusColors.TextPrimary)
                                Text("${b.status}" +
                                    b.conclusion.takeIf { it.isNotBlank() }
                                        ?.let { " · $it" }.orEmpty() +
                                    " · durasi $dur",
                                    fontSize = 10.sp,
                                    color = when (b.conclusion) {
                                        "success" -> NexusColors.Success
                                        "failure" -> NexusColors.Error
                                        else -> NexusColors.TextSecondary
                                    })
                                Text(obsDateTime.format(Date(b.createdAt)),
                                    fontSize = 10.sp, color = NexusColors.TextSecondary)
                            }
                            NexusStatusIndicator(
                                if (b.conclusion.isNotBlank()) b.conclusion else b.status)
                        }
                        if (b.htmlUrl.isNotBlank()) {
                            Text(b.htmlUrl, fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = NexusColors.Primary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

// ---------- History (spec §5.D + nav) ----------

@Composable
private fun HistoryTab(
    agents: List<AgentProfile>, tasks: List<AgentTask>, projects: List<NexusProject>,
) {
    val history = tasks.filter { it.status in listOf("completed", "failed", "cancelled") }
        .sortedByDescending { it.completedAt.takeIf { t -> t > 0 } ?: it.createdAt }
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "unassigned" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name.orEmpty() }

    if (history.isEmpty()) {
        NexusEmptyState("Belum ada riwayat task selesai.")
    } else {
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
            items(history.size) { i ->
                val t = history[i]
                NexusCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("#${t.id} ${t.title}", fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NexusColors.TextPrimary, maxLines = 2)
                            Text("${agentName(t.agentId)}" +
                                projectName(t.projectId).takeIf { it.isNotBlank() }
                                    ?.let { " · $it" }.orEmpty(),
                                fontSize = 10.sp, color = NexusColors.TextSecondary)
                            val dur = if (t.completedAt > 0 && t.startedAt > 0)
                                formatElapsed(t.completedAt - t.startedAt) else ""
                            Text(obsDateTime.format(Date(
                                t.completedAt.takeIf { it > 0 } ?: t.createdAt)) +
                                dur.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                                fontSize = 10.sp, color = NexusColors.TextSecondary)
                        }
                        NexusStatusIndicator(t.status)
                    }
                    if (t.result.isNotBlank() && t.status == "completed") {
                        Spacer(Modifier.height(4.dp))
                        Text(t.result.take(300), fontSize = 10.sp,
                            color = NexusColors.TextSecondary, maxLines = 4)
                    }
                }
            }
        }
    }
}

// ---------- shared chips ----------

@Composable
private fun FilterRow2(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun FilterChipSmall2(selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) NexusColors.Primary.copy(alpha = 0.18f)
                        else NexusColors.Surface)
            .border(1.dp,
                if (selected) NexusColors.Primary.copy(alpha = 0.6f) else NexusColors.Border,
                RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(label, fontSize = 11.sp,
            color = if (selected) NexusColors.Primary else NexusColors.TextSecondary)
    }
}
