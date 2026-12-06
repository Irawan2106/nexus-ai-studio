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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.Collaboration
import com.nexus.studio.data.NexusProject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val collabTime = SimpleDateFormat("d MMM · HH:mm", Locale("id", "ID"))

/**
 * Slice 6D — Collaboration Center. Everything on this screen comes from
 * real DB rows: collaborations, member agent_tasks, agent profiles.
 * No simulated progress, no fake agents.
 */
@Composable
fun CollabScreen(vm: NexusViewModel, nav: NavHostController) {
    val colls by vm.collaborations().collectAsState(initial = emptyList())
    val tasks by vm.db.tasks().tasks().collectAsState(initial = emptyList())
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val reviewGate by vm.reviewGate.collectAsState()
    val notice by vm.notice.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    var detail by remember { mutableStateOf<Collaboration?>(null) }

    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "agent #$id" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }
    val active = colls.count { it.status in listOf("planning", "running", "review", "paused") }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                NexusSectionHeader("Collaboration Center")
                Text(
                    if (active > 0) "$active sesi aktif — supervisor memecah request, " +
                        "agent mengerjakan paralel, review gate mengecek hasil."
                    else "Sesi multi-agent terstruktur — dekomposisi, dependensi, review.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            NexusSecondaryButton("+ Session",
                { showNew = true },
                icon = null)
        }

        // review gate — one compact settings row, not a floating toggle
        NexusCard(modifier = Modifier.padding(top = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Review gate", fontWeight = FontWeight.SemiBold,
                        color = NexusColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium)
                    Text("Task yang commit file dicek supervisor sebelum selesai",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                }
                Switch(checked = reviewGate, onCheckedChange = { vm.setReviewGate(it) })
            }
        }

        if (notice.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(notice, color = NexusColors.Primary,
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))

        if (colls.isEmpty()) {
            NexusEmptyState(
                "Belum ada collaboration.\n\nTap \"+ Session\" — supervisor akan memecah " +
                    "request jadi task, agent mengerjakan paralel (maks 3), " +
                    "dan hasil yang commit file dicek review dulu.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                items(colls, key = { it.id }) { c ->
                    val members = tasks.filter { it.collaborationId == c.id }
                    SessionCard(
                        c = c,
                        members = members,
                        agents = agents,
                        agentName = agentName,
                        projectName = projectName,
                        expanded = c.id in expanded,
                        onToggle = {
                            expanded = if (c.id in expanded) expanded - c.id else expanded + c.id
                        },
                        onDetail = { detail = c },
                        onAction = { status -> vm.setCollaborationStatus(c.id, status) },
                        onResumeDispatch = { vm.setCollaborationStatus(c.id, "running"); vm.runReadyTasks() },
                    )
                }
            }
        }
    }

    detail?.let { c ->
        val members = tasks.filter { it.collaborationId == c.id }
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text("Collaboration #${c.id}") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(c.request, style = MaterialTheme.typography.bodyMedium,
                        color = NexusColors.TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text("Supervisor: ${agentName(c.supervisorId)}" +
                        (projectName(c.projectId).takeIf { it.isNotBlank() }
                            ?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                    Text(collabTime.format(Date(c.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    members.sortedBy { it.id }.forEach { t ->
                        CollabTaskRow(t, agentName(t.agentId))
                        Spacer(Modifier.height(6.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Tutup") } }
        )
    }

    if (showNew) NewCollabDialog(vm, projects, agents) { showNew = false }
}

@Composable
private fun SessionCard(
    c: Collaboration,
    members: List<AgentTask>,
    agents: List<AgentProfile>,
    agentName: (Long) -> String,
    projectName: (Long) -> String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDetail: () -> Unit,
    onAction: (String) -> Unit,
    onResumeDispatch: () -> Unit,
) {
    val done = members.count { it.status == "completed" }
    val failed = members.count { it.status == "failed" }
    val reviewing = members.count { it.status == "reviewing" }
    val running = members.count { it.status in listOf("running", "waiting", "assigned") }
    val pct = if (members.isEmpty()) 0 else done * 100 / members.size
    // distinct agents involved, with their live status color
    val involved = members.map { it.agentId }.distinct()
        .mapNotNull { id -> agents.firstOrNull { it.id == id } }

    NexusCard(accent = when (c.status) {
        "completed" -> NexusColors.Success
        "failed", "cancelled" -> NexusColors.Error
        "running" -> NexusColors.Warning
        else -> NexusColors.Secondary
    }) {
        // ---- header: status + time ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            NexusStatusIndicator(c.status)
            Spacer(Modifier.weight(1f))
            Text(collabTime.format(Date(c.createdAt)),
                style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
        }
        Spacer(Modifier.height(8.dp))
        // ---- request ----
        Text("#${c.id}  ${c.request}",
            fontWeight = FontWeight.SemiBold,
            color = NexusColors.TextPrimary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(buildString {
            append("Supervisor: ${agentName(c.supervisorId)}")
            projectName(c.projectId).takeIf { it.isNotBlank() }?.let { append(" · $it") }
            append(" · ${members.size} task")
        }, style = MaterialTheme.typography.bodySmall, color = NexusColors.TextSecondary)

        // ---- involved agents with live status dots ----
        if (involved.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                involved.take(6).forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val dotColor = nexusStatus(a.status).second
                        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                        Spacer(Modifier.width(4.dp))
                        Text(a.name.take(12),
                            style = MaterialTheme.typography.labelSmall,
                            color = NexusColors.TextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // ---- progress ----
        if (members.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            NexusProgressBar(pct, color = when {
                failed > 0 -> NexusColors.Error
                done == members.size -> NexusColors.Success
                else -> NexusColors.Primary
            })
            Spacer(Modifier.height(4.dp))
            Text(buildString {
                append("$done/${members.size} selesai")
                if (running > 0) append(" · $running berjalan")
                if (reviewing > 0) append(" · $reviewing review")
                if (failed > 0) append(" · $failed gagal")
            }, style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
        }

        // ---- actions ----
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onToggle) {
                Text(if (expanded) "Sembunyikan" else "Tasks",
                    color = NexusColors.Primary,
                    style = MaterialTheme.typography.labelMedium) }
            TextButton(onClick = onDetail) {
                Text("Detail", color = NexusColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium) }
            Spacer(Modifier.weight(1f))
            when (c.status) {
                "running" -> TextButton(onClick = { onAction("paused") }) {
                    Text("Pause", color = NexusColors.Warning,
                        style = MaterialTheme.typography.labelMedium) }
                "paused" -> TextButton(onClick = onResumeDispatch) {
                    Text("Resume", color = NexusColors.Success,
                        style = MaterialTheme.typography.labelMedium) }
                "planning", "review" -> TextButton(onClick = { onAction("cancelled") }) {
                    Text("Cancel", color = NexusColors.Error,
                        style = MaterialTheme.typography.labelMedium) }
                else -> {}
            }
        }

        // ---- expanded member tasks ----
        if (expanded && members.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NexusColors.Elevated)
                    .border(1.dp, NexusColors.Border.copy(alpha = 0.6f),
                        RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                members.sortedBy { it.id }.forEachIndexed { i, t ->
                    if (i > 0) Spacer(Modifier.height(6.dp))
                    CollabTaskRow(t, agentName(t.agentId))
                }
            }
        }
    }
}

@Composable
private fun CollabTaskRow(t: AgentTask, agent: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val (label, color) = nexusStatus(t.status)
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("#${t.id}  ${t.title}",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(buildString {
                append(agent)
                if (t.dependsOn.isNotBlank()) append(" · deps ${t.dependsOn}")
                if (t.status == "running" && t.progress in 1..99)
                    append(" · ${t.progress}%")
            }, style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun NewCollabDialog(
    vm: NexusViewModel,
    projects: List<NexusProject>,
    agents: List<AgentProfile>,
    onDismiss: () -> Unit,
) {
    var request by remember { mutableStateOf("") }
    var projectId by remember { mutableStateOf(0L) }
    val eligible = agents.filter { it.enabled && it.baseUrl.isNotBlank() }
    // preselect architect if present
    val initialSup = eligible.firstOrNull { it.role == "architect" }?.id
        ?: eligible.firstOrNull()?.id ?: 0L
    var supervisorId by remember { mutableStateOf(initialSup) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Collaboration") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("Apa yang harus dikerjakan bareng?",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = request, onValueChange = { request = it.take(500) },
                    label = { Text("Request") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )

                Spacer(Modifier.height(12.dp))
                Text("Project (opsional)",
                    style = MaterialTheme.typography.labelMedium,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(projectId == 0L, { projectId = 0L },
                        label = { Text("Tanpa project") })
                    projects.forEach { p ->
                        FilterChip(projectId == p.id, { projectId = p.id },
                            label = { Text(p.name.take(14), maxLines = 1,
                                overflow = TextOverflow.Ellipsis) })
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Supervisor — memecah task & review hasil",
                    style = MaterialTheme.typography.labelMedium,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                eligible.forEach { a ->
                    val sel = supervisorId == a.id
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (sel) NexusColors.Primary.copy(alpha = 0.12f)
                                else NexusColors.Elevated)
                            .border(1.dp,
                                if (sel) NexusColors.Primary
                                else NexusColors.Border.copy(alpha = 0.6f),
                                RoundedCornerShape(10.dp))
                            .clickable { supervisorId = a.id }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontWeight = FontWeight.Medium,
                                color = NexusColors.TextPrimary,
                                style = MaterialTheme.typography.bodyMedium)
                            Text("${a.role.ifBlank { "agent" }} · ${a.model.take(24)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (sel) Text("✓", color = NexusColors.Primary,
                            fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (eligible.isEmpty()) {
                    Text("Tidak ada agent eligible — aktifkan agent dengan baseUrl dulu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.Warning)
                }
            }
        },
        confirmButton = {
            NexusPrimaryButton(
                "Start Collaboration",
                {
                    if (request.isNotBlank() && supervisorId != 0L) {
                        vm.startCollaboration(projectId, request.trim(), supervisorId)
                        onDismiss()
                    }
                },
                enabled = request.isNotBlank() && supervisorId != 0L)
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
