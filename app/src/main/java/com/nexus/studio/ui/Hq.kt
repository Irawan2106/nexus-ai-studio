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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

private val eventTime = SimpleDateFormat("HH:mm:ss", Locale("id", "ID"))
private val eventDay = SimpleDateFormat("d MMM", Locale("id", "ID"))

// Spec Part 8 columns → our real task statuses.
private val BOARD_COLUMNS = listOf(
    "pending" to "Inbox",
    "assigned" to "Assigned",
    "running" to "In Progress",
    "waiting" to "Waiting",
    "reviewing" to "Review",
    "completed" to "Completed",
    "failed" to "Failed",
    "cancelled" to "Cancelled",
)

private fun columnColor(status: String): Color = when (status) {
    "pending" -> NexusColors.TextSecondary
    "assigned" -> NexusColors.Secondary
    "running" -> NexusColors.Warning
    "waiting" -> NexusColors.Secondary
    "reviewing" -> NexusColors.Primary
    "completed" -> NexusColors.Success
    "failed" -> NexusColors.Error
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
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }
    val now = rememberNow()

    Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        BOARD_COLUMNS.forEach { (status, label) ->
            val col = tasks.filter { it.status == status }
            Column(
                Modifier
                    .width(168.dp)
                    .fillMaxHeight()
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NexusColors.Surface)
                    .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape)
                        .background(columnColor(status)))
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
                        BoardCard(col[i], agentName, projectName, now,
                            onClick = { onTaskClick(col[i]) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardCard(
    t: AgentTask,
    agentName: (Long) -> String,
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
        Text("#${t.id} ${t.title}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            color = NexusColors.TextPrimary, maxLines = 2)
        Spacer(Modifier.height(3.dp))
        Text(
            buildString {
                append(agentName(t.agentId))
                projectName(t.projectId).takeIf { it.isNotBlank() }?.let { append(" · $it") }
                if (t.status == "running" && t.startedAt > 0)
                    append(" · ${formatElapsed(now - t.startedAt)}")
            },
            fontSize = 10.sp, color = NexusColors.TextSecondary, maxLines = 1)
        if (t.status == "running") {
            Spacer(Modifier.height(5.dp))
            NexusProgressBar(t.progress.coerceIn(0, 100), color = NexusColors.Warning)
        }
    }
}

// ================= ACTIVITY TIMELINE =================

private data class EventMeta(val icon: String, val color: Color, val group: String)

private fun eventMeta(e: AgentEvent): EventMeta {
    val t = e.eventType
    return when {
        t.startsWith("TASK_") -> EventMeta(
            when (t) {
                "TASK_CREATED" -> "＋"; "TASK_ASSIGNED" -> "→"
                "TASK_STARTED" -> "▶"; "TASK_PROGRESS" -> "…"
                "TASK_COMPLETED" -> "✓"; "TASK_FAILED" -> "✗"
                else -> "•"
            },
            when (t) {
                "TASK_COMPLETED" -> NexusColors.Success
                "TASK_FAILED", "TASK_CANCELLED" -> NexusColors.Error
                "TASK_STARTED", "TASK_PROGRESS" -> NexusColors.Warning
                else -> NexusColors.Primary
            }, "task")
        t.startsWith("BUILD_") -> EventMeta(
            if (t == "BUILD_COMPLETED") "⬇" else if (t == "BUILD_FAILED") "⚠" else "⚙",
            if (t == "BUILD_COMPLETED") NexusColors.Success
            else if (t == "BUILD_FAILED") NexusColors.Error else NexusColors.Secondary, "build")
        t.startsWith("COMMAND_") || t == "MEETING_STARTED" || t == "PLAN_PROPOSED" || t == "PLAN_CHOSEN" ->
            EventMeta("⌘", NexusColors.Primary, "command")
        t == "FILE_COMMITTED" -> EventMeta("📄", NexusColors.Secondary, "file")
        t == "AGENT_MESSAGE" -> EventMeta("💬", NexusColors.TextSecondary, "message")
        else -> EventMeta("•", NexusColors.TextSecondary, "system")
    }
}

@Composable
fun HqTimelineTab(vm: NexusViewModel, agents: List<AgentProfile>,
                  projects: List<NexusProject>, limit: Int = 300) {
    val events by vm.db.events().recentEvents(limit).collectAsState(initial = emptyList())
    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "system" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    var agentFilter by remember { mutableStateOf(0L) }
    var groupFilter by remember { mutableStateOf("") }
    val now = rememberNow()

    val filtered = events.filter { e ->
        (agentFilter == 0L || e.agentId == agentFilter || e.agentId == 0L) &&
        (groupFilter.isBlank() || eventMeta(e).group == groupFilter)
    }

    Column(Modifier.fillMaxSize()) {
        // agent filter
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChipSmall(agentFilter == 0L, "Semua agent") { agentFilter = 0L }
            agents.forEach { a ->
                FilterChipSmall(agentFilter == a.id, a.name) { agentFilter = a.id }
            }
        }
        Spacer(Modifier.height(6.dp))
        // group filter
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("" to "Semua", "task" to "Task", "build" to "Build",
                "command" to "Command", "file" to "File", "message" to "Chat")
                .forEach { (g, l) ->
                    FilterChipSmall(groupFilter == g, l) { groupFilter = g }
                }
        }
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            NexusEmptyState("Belum ada aktivitas. Event akan muncul saat agent bekerja.")
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(NexusColors.Surface)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(m.icon, fontSize = 13.sp,
                            color = m.color, modifier = Modifier.width(22.dp))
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
                        }
                        Text(eventTime.format(Date(e.createdAt)),
                            fontSize = 10.sp, color = NexusColors.TextSecondary,
                            fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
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
