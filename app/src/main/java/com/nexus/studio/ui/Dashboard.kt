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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject
import kotlinx.coroutines.flow.flowOf

@Composable
fun DashboardScreen(vm: NexusViewModel, nav: NavHostController) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val builds by vm.db.builds().recent().collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("NEXUS AI STUDIO", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary)
            Text("AI Agent Hub + APK Factory",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Agents", "${agents.size}", Color(0xFF22D3EE), Modifier.weight(1f))
                StatCard("Projects", "${projects.size}", Color(0xFFA78BFA), Modifier.weight(1f))
                StatCard("Builds", "${builds.size}", Color(0xFF34D399), Modifier.weight(1f))
            }
        }

        item {
            NexusCard {
                Text("Quick actions", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { nav.navigate("factory") }) { Text("New APK") }
                    Button(onClick = { nav.navigate("agents") }) { Text("Agents") }
                    Button(onClick = { nav.navigate("console") }) { Text("Console") }
                }
            }
        }

        item {
            NexusCard {
                Text("Active agents", style = MaterialTheme.typography.titleSmall)
                val active = agents.filter { it.status == "working" }
                if (active.isEmpty()) Text("Tidak ada agent yang working.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                active.forEach { a -> AgentRow(a) { nav.navigate("agent/${a.id}") } }
            }
        }

        item {
            NexusCard {
                Text("Running builds", style = MaterialTheme.typography.titleSmall)
                val running = builds.filter { it.status != "completed" }
                if (running.isEmpty()) Text("Tidak ada build berjalan.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                running.forEach { b -> BuildRow(b) }
            }
        }

        item {
            NexusCard {
                Text("Recent projects", style = MaterialTheme.typography.titleSmall)
                if (projects.isEmpty()) Text("Belum ada project.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                projects.take(5).forEach { p ->
                    Text("• ${p.name}  (${p.repoFullName.ifBlank { "no repo" }})",
                        modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }

        item {
            NexusCard {
                Text("Recent activity", style = MaterialTheme.typography.titleSmall)
                if (builds.isEmpty()) Text("Belum ada build.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val nameById = projects.associate { it.id to it.name }
                builds.take(5).forEach { b ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Build #${b.runNumber} · ${nameById[b.projectId] ?: "project ${b.projectId}"}")
                        StatusChip(if (b.status == "completed") b.conclusion.ifBlank { "completed" } else b.status)
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentRow(a: AgentProfile, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(a.name, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(a.model, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(a.status)
        }
    }
}

@Composable
private fun BuildRow(b: BuildRecord) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Run #${b.runNumber} · ${b.status}",
            style = MaterialTheme.typography.bodyMedium)
        StatusChip(if (b.status == "completed") b.conclusion.ifBlank { "completed" } else b.status)
    }
}
