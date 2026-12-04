package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }

    LaunchedEffect(project) { project?.let { vm.pollBuilds(it) } }

    if (project == null) { EmptyState("Project tidak ditemukan."); return }

    if (showRename) {
        var newName by remember { mutableStateOf(project.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename project") },
            text = { OutlinedTextField(newName, { newName = it }, label = { Text("Nama") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) vm.renameProject(project.id, newName.trim())
                    showRename = false
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Batal") } }
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Hapus project?") },
            text = { Text("'${project.name}' akan dihapus dari NEXUS. Repo GitHub TIDAK dihapus.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteProject(project.id); showDelete = false; nav.popBackStack() }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Batal") } }
        )
    }
    if (showFiles) {
        RepoBrowserDialog(project, vm) { showFiles = false }
    }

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
                    TextButton(onClick = { showRename = true }) { Text("Rename") }
                    TextButton(
                        onClick = { showFiles = true },
                        enabled = project.repoFullName.isNotBlank()
                    ) { Text("Files") }
                    TextButton(onClick = { showDelete = true }) {
                        Text("Hapus", color = MaterialTheme.colorScheme.error)
                    }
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
            if (b.apkPath.isNotBlank() && vm.apkFile(b) != null) {
                val ctx = LocalContext.current
                TextButton(onClick = {
                    vm.apkContentUri(b)?.let { uri ->
                        val i = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            setPackage("com.google.android.packageinstaller")
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { ctx.startActivity(i) }.onFailure {
                            val j = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { ctx.startActivity(j) }
                        }
                    }
                }) { Text("Install") }
            } else if (b.status == "completed" && b.conclusion == "success" && b.apkPath.isBlank()) {
                TextButton(onClick = { vm.downloadApk(b, project) {} }) { Text("Download APK") }
            }
            if (b.htmlUrl.isNotBlank()) TextButton(onClick = { uri.openUri(b.htmlUrl) }) {
                Text("GitHub ↗")
            }
        }
    }
}

/** Simple read-only browser for the project's GitHub repo (Contents API). */
@Composable
private fun RepoBrowserDialog(project: NexusProject, vm: NexusViewModel, onClose: () -> Unit) {
    var path by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<Triple<String, Boolean, String>>?>(null) }
    var fileView by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(path) {
        files = null
        vm.listRepoFiles(project, path) { files = it }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (fileView != null) fileView!!.first else "Files — ${project.repoFullName}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (fileView != null) {
                    Text(fileView!!.second, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface)
                    TextButton(onClick = { fileView = null }) { Text("‹ Kembali ke daftar") }
                } else {
                    if (path.isNotBlank()) {
                        TextButton(onClick = {
                            path = path.substringBeforeLast('/', "")
                        }) { Text("‹ .. ($path)") }
                    }
                    when {
                        files == null -> Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        files!!.isEmpty() -> Text("(kosong / error — cek notice)",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> files!!.forEach { (name, isDir, itemPath) ->
                            TextButton(onClick = {
                                if (isDir) path = itemPath
                                else vm.readRepoFile(project, itemPath) { content ->
                                    fileView = itemPath to content
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text((if (isDir) "[dir]  " else "      ") + name,
                                    color = if (isDir) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Tutup") } }
    )
}
