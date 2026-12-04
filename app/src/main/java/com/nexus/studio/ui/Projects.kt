package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))

/** Holds the latest fetched log blob so the Console screen can display it. */
object LogStore {
    var buildId: Long = 0
    var text: String = ""
    fun set(id: Long, t: String) { buildId = id; text = t }
}

@Composable
fun ProjectsScreen(vm: NexusViewModel, nav: NavHostController) {
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Projects", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary)
        }
        if (projects.isEmpty()) item {
            EmptyState("Belum ada project. Bikin di tab APK Factory.")
        }
        items(projects, key = { it.id }) { p ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.Bold)
                            Text(p.packageName, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(p.repoFullName.ifBlank { "no repo" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                        TextButton(onClick = { nav.navigate("project/${p.id}") }) { Text("Detail") }
                    }
                }
            }
        }
    }
}

@Composable
fun ProjectDetailScreen(vm: NexusViewModel, projectId: Long, nav: NavHostController) {
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val project = projects.firstOrNull { it.id == projectId }
    val builds by vm.db.builds().builds(projectId).collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()

    LaunchedEffect(project) { project?.let { vm.pollBuilds(it) } }

    if (project == null) { EmptyState("Project tidak ditemukan."); return }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { nav.popBackStack() }) { Text("‹ Back") }
                Column(Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text("${project.packageName} · ${project.language}/${project.ui} · minSdk ${project.minSdk}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (project.repoUrl.isNotBlank()) Text(project.repoUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }

        item {
            NexusCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.triggerBuild(project) {} },
                        enabled = project.repoFullName.isNotBlank() && busy != "trigger-build"
                    ) { Text(if (busy == "trigger-build") "Triggering..." else "▶ Trigger build") }
                }
                if (notice.isNotBlank()) Text(notice,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }

        item { Text("Build history", style = MaterialTheme.typography.titleMedium) }
        if (builds.isEmpty()) item { EmptyState("Belum ada build.") }
        items(builds, key = { it.id }) { b -> BuildCard(vm, project, b, nav) }
    }
}

@Composable
private fun BuildCard(vm: NexusViewModel, project: NexusProject, b: BuildRecord,
                      nav: NavHostController) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    NexusCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Build, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text("Run #${b.runNumber} — ${b.status}" +
                    if (b.status == "completed" && b.conclusion.isNotBlank()) " (${b.conclusion})" else "",
                    fontWeight = FontWeight.SemiBold)
                Text(timeFmt.format(Date(b.createdAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(if (b.status == "completed") b.conclusion.ifBlank { "completed" } else b.status)
        }
        if (b.apkPath.isNotBlank()) {
            Text("APK: ${b.apkFileName}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                vm.fetchLogs(b, project) { logs ->
                    LogStore.set(b.id, logs)
                    nav.navigate("console")
                }
            }) { Text("Logs") }
            if (b.status == "completed" && b.apkPath.isBlank()) {
                TextButton(onClick = { vm.downloadApk(b, project) {} }) { Text("Download APK") }
            }
            if (b.htmlUrl.isNotBlank()) TextButton(onClick = { uri.openUri(b.htmlUrl) }) {
                Text("GitHub ↗")
            }
        }
    }
}
