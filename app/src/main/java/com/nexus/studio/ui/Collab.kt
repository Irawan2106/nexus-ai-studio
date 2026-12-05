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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.Collaboration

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
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }

    val agentName = { id: Long -> agents.firstOrNull { it.id == id }?.name ?: "agent #$id" }
    val projectName = { id: Long -> projects.firstOrNull { it.id == id }?.name ?: "" }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                NexusSectionHeader("Collaboration Center")
                Text("Sesi multi-agent terstruktur — dekomposisi supervisor, " +
                    "dependensi, review gate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            TextButton(onClick = { showNew = true }) {
                Text("+ New", color = NexusColors.Primary) }
        }
        // review gate toggle — supervisor checks repo-writing tasks
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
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
        if (notice.isNotBlank()) {
            Text(notice, color = NexusColors.Primary,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(8.dp))

        if (colls.isEmpty()) {
            NexusEmptyState("Belum ada collaboration. Tap + New untuk mulai sesi multi-agent.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                items(colls, key = { it.id }) { c ->
                    val members = tasks.filter { it.collaborationId == c.id }
                    val done = members.count { it.status == "completed" }
                    val failed = members.count { it.status == "failed" }
                    val open = members.size - done - failed
                    val isOpen = c.id in expanded
                    NexusCard {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("#${c.id} · ${c.request.take(80)}",
                                        fontWeight = FontWeight.SemiBold,
                                        color = NexusColors.TextPrimary)
                                    Text(
                                        "supervisor: ${agentName(c.supervisorId)}" +
                                            (projectName(c.projectId).takeIf { it.isNotBlank() }
                                                ?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NexusColors.TextSecondary)
                                }
                                NexusStatusIndicator(c.status)
                            }
                            Spacer(Modifier.height(6.dp))
                            NexusProgressBar(
                                if (members.isEmpty()) 0
                                else (done * 100 / members.size),
                                color = when {
                                    failed > 0 -> NexusColors.Error
                                    open == 0 && members.isNotEmpty() -> NexusColors.Success
                                    else -> NexusColors.Primary
                                })
                            Text("$done/${members.size} selesai" +
                                (if (failed > 0) " · $failed gagal" else "") +
                                (if (open > 0) " · $open berjalan" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.TextSecondary)
                            if (members.isNotEmpty()) {
                                TextButton(onClick = {
                                    expanded = if (isOpen) expanded - c.id else expanded + c.id
                                }) { Text(if (isOpen) "Sembunyikan task" else "Lihat ${members.size} task") }
                            }
                            if (isOpen) {
                                members.sortedBy { it.id }.forEach { t ->
                                    CollabTaskRow(t, agentName(t.agentId))
                                }
                            }
                            // lifecycle actions — real state changes only
                            if (c.status in listOf("planning", "running", "review")) {
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (c.status == "running")
                                        TextButton(onClick = {
                                            vm.setCollaborationStatus(c.id, "paused")
                                        }) { Text("Pause", color = NexusColors.Warning) }
                                    if (c.status == "paused")
                                        TextButton(onClick = {
                                            vm.setCollaborationStatus(c.id, "running")
                                            vm.runReadyTasks()
                                        }) { Text("Resume", color = NexusColors.Success) }
                                    TextButton(onClick = {
                                        vm.setCollaborationStatus(c.id, "cancelled")
                                    }) { Text("Cancel", color = NexusColors.Error) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNew) NewCollabDialog(vm, projects, agents) { showNew = false }
}

@Composable
private fun CollabTaskRow(t: AgentTask, agent: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        NexusStatusIndicator(t.status, Modifier.padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text("#${t.id} ${t.title.take(48)}",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextPrimary,
                fontWeight = FontWeight.Medium)
            Text("$agent · ${t.status}" +
                (if (t.progress in 1..99 && t.status == "running") " · ${t.progress}%" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
        }
    }
}

@Composable
private fun NewCollabDialog(
    vm: NexusViewModel,
    projects: List<com.nexus.studio.data.NexusProject>,
    agents: List<com.nexus.studio.data.AgentProfile>,
    onDismiss: () -> Unit,
) {
    var request by remember { mutableStateOf("") }
    var projectId by remember { mutableStateOf(0L) }
    var supervisorId by remember { mutableStateOf(0L) }
    val enabled = agents.filter { it.enabled && it.baseUrl.isNotBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Collaboration") },
        text = {
            Column {
                Text("Project", style = MaterialTheme.typography.labelMedium,
                    color = NexusColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(projectId == 0L, { projectId = 0L },
                        label = { Text("None") })
                    projects.take(3).forEach { p ->
                        FilterChip(projectId == p.id, { projectId = p.id },
                            label = { Text(p.name.take(10)) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Supervisor (pendecompose + review)",
                    style = MaterialTheme.typography.labelMedium,
                    color = NexusColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    enabled.forEach { a ->
                        FilterChip(supervisorId == a.id, { supervisorId = a.id },
                            label = { Text(a.name.take(10)) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = request, onValueChange = { request = it.take(500) },
                    label = { Text("Request") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (request.isNotBlank() && supervisorId != 0L) {
                        vm.startCollaboration(projectId, request.trim(), supervisorId)
                        onDismiss()
                    }
                },
                enabled = request.isNotBlank() && supervisorId != 0L,
            ) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
