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
import androidx.compose.foundation.layout.fillMaxHeight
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

private val boardTime = SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))
private val eventTime = SimpleDateFormat("HH:mm:ss", Locale("id", "ID"))
private val eventDay = SimpleDateFormat("d MMM yyyy", Locale("id", "ID"))

// Spec columns: Inbox = pending tanpa agent, Planned = pending dengan agent.
private val BOARD_COLUMNS = listOf(
    "Inbox" to { t: AgentTask -> t.status == "pending" && t.agentId == 0L },
    "Planned" to { t: AgentTask -> t.status == "pending" && t.agentId != 0L },
    "Assigned" to { t: AgentTask -> t.status == "assigned" },
    "In Progress" to { t: AgentTask -> t.status == "running" },
    "Waiting" to { t: AgentTask -> t.status == "waiting" },
    "Review" to { t: AgentTask -> t.status == "reviewing" },
    "Completed" to { t: AgentTask -> t.status == "completed" },
    "Failed" to { t: AgentTask -> t.status == "failed" },
    "Cancelled" to { t: AgentTask -> t.status == "cancelled" },
)

private fun columnColor(label: String): Color = when (label) {
    "Inbox" -> NexusColors.TextSecondary
    "Planned" -> NexusColors.Secondary
    "Assigned" -> NexusColors.Primary
    "In Progress" -> NexusColors.Warning
    "Waiting" -> NexusColors.Secondary
    "Review" -> NexusColors.Primary
    "Completed" -> NexusColors.Success
    "Failed" -> NexusColors.Error
    else -> NexusColors.TextSecondary
}

// ================= TASK BOARD =================

@Composable
fun HqBoardTab(
    vm: NexusViewModel,
    tasks: List<AgentTask>,
    agents: List<AgentProfile>,
    projects: List<NexusProject>,
    onTaskClick: (AgentTask) -> Unit,
) {
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "—" }
    val agentColor = { id: Long ->
        agents.firstOrNull { it.id == id }?.let { agentAccent(it) } ?: NexusColors.TextSecondary
    }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }
    val now = rememberNow()

    Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        BOARD_COLUMNS.forEach { (label, match) ->
            val col = tasks.filter(match)
            Column(
                Modifier
                    .width(180.dp)
                    .fillMaxHeight()
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NexusColors.Surface)
                    .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape)
                        .background(columnColor(label)))
                    Spacer(Modifier.width(6.dp))
                    Text(label, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                        color = NexusColors.TextPrimary)
                    Spacer(Modifier.weight(1f))
                    Text("${col.size}", fontSize = 11.sp,
                        color = NexusColors.TextSecondary,
                        fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(col.size) { i ->
                        BoardCard(col[i], agentName, agentColor, projectName, now,
                            onClick = { onTaskClick(col[i]) })
                    }
                }
            }
        }
    }
}

/** Stable per-agent accent derived from id — visual identity, not random. */
private fun agentAccent(a: AgentProfile): Color {
    val palette = listOf(NexusColors.Primary, NexusColors.Secondary,
        NexusColors.Success, NexusColors.Warning, NexusColors.Error)
    return palette[(a.id % palette.size).toInt().coerceAtLeast(0)]
}

@Composable
private fun BoardCard(
    t: AgentTask,
    agentName: (Long) -> String,
    agentColor: (Long) -> Color,
    projectName: (Long) -> String,
    now: Long,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NexusColors.SurfaceSecondary)
            .border(1.dp, NexusColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("#${t.id}", fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                color = NexusColors.TextSecondary)
            Spacer(Modifier.weight(1f))
            NexusStatusIndicator(t.status)
        }
        Spacer(Modifier.height(4.dp))
        Text(t.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            color = NexusColors.TextPrimary, maxLines = 2)
        if (t.description.isNotBlank()) {
            Text(t.description, fontSize = 10.sp, maxLines = 2,
                color = NexusColors.TextSecondary)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape)
                .background(if (t.agentId > 0) agentColor(t.agentId)
                            else NexusColors.TextSecondary))
            Spacer(Modifier.width(4.dp))
            Text(agentName(t.agentId), fontSize = 10.sp,
                color = NexusColors.TextSecondary, maxLines = 1)
            projectName(t.projectId).takeIf { it.isNotBlank() }?.let {
                Text(" · $it", fontSize = 10.sp, color = NexusColors.TextSecondary,
                    maxLines = 1)
            }
        }
        if (t.status == "running") {
            Spacer(Modifier.height(5.dp))
            NexusProgressBar(t.progress.coerceIn(0, 100), color = NexusColors.Warning)
            Text("${formatElapsed(now - t.startedAt)} · ${t.progress.coerceIn(0, 100)}%",
                fontSize = 9.sp, color = NexusColors.Warning)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            buildString {
                append("dibuat ").append(boardTime.format(Date(t.createdAt)))
                if (t.startedAt > 0) append(" · mulai ").append(boardTime.format(Date(t.startedAt)))
                if (t.completedAt > 0) append(" · selesai ").append(boardTime.format(Date(t.completedAt)))
            },
            fontSize = 9.sp, color = NexusColors.TextSecondary)
    }
}

// ================= ACTIVITY TIMELINE =================

private data class EventMeta(val icon: String, val color: Color, val group: String,
                             val label: String)

private fun eventMeta(e: AgentEvent): EventMeta {
    val t = e.eventType
    return when {
        t == "TASK_CREATED" -> EventMeta("＋", NexusColors.Primary, "task", "task dibuat")
        t == "TASK_ASSIGNED" -> EventMeta("→", NexusColors.Secondary, "task", "agent menerima tugas")
        t == "TASK_STARTED" -> EventMeta("▶", NexusColors.Warning, "task", "agent mulai bekerja")
        t == "TASK_PROGRESS" -> EventMeta("…", NexusColors.TextSecondary, "task", "progress")
        t == "TASK_COMPLETED" -> EventMeta("✓", NexusColors.Success, "task", "pekerjaan selesai")
        t == "TASK_FAILED" -> EventMeta("✗", NexusColors.Error, "task", "task gagal")
        t == "TASK_CANCELLED" -> EventMeta("⊘", NexusColors.TextSecondary, "task", "task dibatalkan")
        t.startsWith("TASK_") -> EventMeta("•", NexusColors.Primary, "task", t)
        t == "BUILD_TRIGGERED" -> EventMeta("⚙", NexusColors.Secondary, "build", "build dimulai")
        t == "BUILD_COMPLETED" -> EventMeta("⬇", NexusColors.Success, "build", "build berhasil")
        t == "BUILD_FAILED" -> EventMeta("⚠", NexusColors.Error, "build", "build gagal")
        t.startsWith("BUILD_") -> EventMeta("⚙", NexusColors.Secondary, "build", t)
        t == "FILE_COMMITTED" -> EventMeta("📄", NexusColors.Secondary, "file", "file di-commit")
        t == "COMMAND_RECEIVED" -> EventMeta("⌘", NexusColors.Primary, "command", "perintah diterima")
        t == "MEETING_STARTED" -> EventMeta("👥", NexusColors.Primary, "command", "rapat dimulai")
        t == "PLAN_PROPOSED" -> EventMeta("📋", NexusColors.Secondary, "command", "opsi rencana")
        t == "PLAN_CHOSEN" -> EventMeta("✅", NexusColors.Success, "command", "rencana dipilih")
        t == "COMMAND_STATUS" -> EventMeta("⌘", NexusColors.TextSecondary, "command", "status perintah")
        t == "AGENT_MESSAGE" -> EventMeta("💬", NexusColors.TextSecondary, "message", "pesan agent")
        else -> EventMeta("•", NexusColors.TextSecondary, "system", t)
    }
}

@Composable
fun HqTimelineTab(vm: NexusViewModel, agents: List<AgentProfile>,
                  projects: List<NexusProject>, limit: Int = 300) {
    val events by vm.db.events().recentEvents(limit).collectAsState(initial = emptyList())
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "system" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    var agentFilter by remember { mutableStateOf(0L) }
    var projectFilter by remember { mutableStateOf(0L) }
    var groupFilter by remember { mutableStateOf("") }
    var rangeFilter by remember { mutableStateOf(0L) } // 0=all, else hours back
    var detail by remember { mutableStateOf<AgentEvent?>(null) }
    val now = rememberNow()

    val filtered = events.filter { e ->
        (agentFilter == 0L || e.agentId == agentFilter || e.agentId == 0L) &&
        (projectFilter == 0L || e.projectId == projectFilter || e.projectId == 0L) &&
        (groupFilter.isBlank() || eventMeta(e).group == groupFilter) &&
        (rangeFilter == 0L || now - e.createdAt <= rangeFilter * 3600_000L)
    }

    Column(Modifier.fillMaxSize()) {
        // live indicator + filters
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(NexusColors.Success))
            Spacer(Modifier.width(5.dp))
            Text("LIVE", fontSize = 10.sp, color = NexusColors.Success,
                fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text("update ${eventTime.format(Date(now))}",
                fontSize = 10.sp, color = NexusColors.TextSecondary,
                fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(6.dp))
        FilterRow(Modifier.horizontalScroll(rememberScrollState())) {
            FilterChipSmall(agentFilter == 0L, "Semua agent") { agentFilter = 0L }
            agents.forEach { a ->
                FilterChipSmall(agentFilter == a.id, a.name) { agentFilter = a.id }
            }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow(Modifier.horizontalScroll(rememberScrollState())) {
            FilterChipSmall(projectFilter == 0L, "Semua proyek") { projectFilter = 0L }
            projects.forEach { p ->
                FilterChipSmall(projectFilter == p.id, p.name) { projectFilter = p.id }
            }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("" to "Semua", "task" to "Task", "build" to "Build",
                "command" to "Command", "file" to "File", "message" to "Chat")
                .forEach { (g, l) ->
                    FilterChipSmall(groupFilter == g, l) { groupFilter = g }
                }
        }
        Spacer(Modifier.height(4.dp))
        FilterRow(Modifier.horizontalScroll(rememberScrollState())) {
            listOf(0L to "Semua waktu", 1L to "1 jam", 24L to "24 jam", 168L to "7 hari")
                .forEach { (h, l) ->
                    FilterChipSmall(rangeFilter == h, l) { rangeFilter = h }
                }
        }
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada aktivitas yang cocok dengan filter.")
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
            ) {
                items(filtered.size) { i ->
                    val e = filtered[i]
                    val m = eventMeta(e)
                    val prev = filtered.getOrNull(i + 1)
                    val showDay = prev == null ||
                        eventDay.format(Date(e.createdAt)) != eventDay.format(Date(prev.createdAt))
                    if (showDay) {
                        Text(eventDay.format(Date(e.createdAt)),
                            fontSize = 11.sp, color = NexusColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    }
                    TimelineRow(e, m, agentName, projectName, showConnector = prev != null &&
                        eventDay.format(Date(e.createdAt)) == eventDay.format(Date(prev.createdAt)),
                        onClick = { detail = e })
                }
            }
        }
    }

    detail?.let { e ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(eventMeta(e).label, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    Text(e.description.ifBlank { "(tanpa deskripsi)" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = NexusColors.TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    listOf(
                        "Tipe" to e.eventType,
                        "Status" to e.status.ifBlank { "-" },
                        "Agent ID" to (e.agentId.takeIf { it > 0 }?.toString() ?: "-"),
                        "Project ID" to (e.projectId.takeIf { it > 0 }?.toString() ?: "-"),
                        "Task ID" to (e.taskId.takeIf { it > 0 }?.toString() ?: "-"),
                        "Command ID" to (e.commandId.takeIf { it > 0 }?.toString() ?: "-"),
                        "Waktu" to eventDay.format(Date(e.createdAt)) + " " + eventTime.format(Date(e.createdAt)),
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
                        Text(e.metadata, fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = NexusColors.TextSecondary)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Tutup") } }
        )
    }
}

@Composable
private fun FilterRow(modifier: Modifier, content: @Composable () -> Unit) {
    // NOTE: callers pass Modifier.horizontalScroll(...) — do NOT add another
    // scrollable here; nested horizontalScroll gives children infinite width
    // constraints and crashes the measure pass.
    Row(modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = { content() })
}

@Composable
private fun TimelineRow(
    e: AgentEvent, m: EventMeta,
    agentName: (Long) -> String, projectName: (Long) -> String,
    showConnector: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(NexusColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // vertical timeline rail
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(22.dp)) {
            Text(m.icon, fontSize = 13.sp, color = m.color)
            if (showConnector) {
                Box(Modifier.width(2.dp).height(100.dp)
                    .background(NexusColors.Border))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                buildString {
                    append(agentName(e.agentId))
                    projectName(e.projectId).takeIf { it.isNotBlank() }
                        ?.let { append(" · $it") }
                    e.taskId.takeIf { it > 0 }?.let { append(" · task#$it") }
                },
                fontSize = 10.sp, color = NexusColors.TextSecondary,
                fontFamily = FontFamily.Monospace)
            if (e.description.isNotBlank()) {
                Text(e.description, fontSize = 12.sp,
                    color = NexusColors.TextPrimary, maxLines = 3)
            }
            Text(m.label, fontSize = 9.sp, color = m.color)
        }
        Text(eventTime.format(Date(e.createdAt)),
            fontSize = 10.sp, color = NexusColors.TextSecondary,
            fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun FilterChipSmall(selected: Boolean, label: String, onClick: () -> Unit) {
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
