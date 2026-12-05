package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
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

enum class ProjectSort { RECENT, NAME }

@Composable
fun ProjectsScreen(vm: NexusViewModel, nav: NavHostController) {
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val builds by vm.db.builds().recent().collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ProjectSort.RECENT) }

    val latestByProject = builds.groupBy { it.projectId }
        .mapValues { it.value.maxByOrNull { b -> b.createdAt } }

    val filtered = projects
        .filter {
            query.isBlank() || it.name.contains(query, true) ||
                it.packageName.contains(query, true) || it.repoFullName.contains(query, true)
        }
        .sortedWith(if (sort == ProjectSort.NAME) compareBy { it.name.lowercase() }
                     else compareByDescending { it.createdAt })

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            NexusSectionHeader("Projects")
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Cari project, package, repo…",
                    color = NexusColors.TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, null,
                    tint = NexusColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(sort == ProjectSort.RECENT, { sort = ProjectSort.RECENT },
                    label = { Text("Terbaru") })
                FilterChip(sort == ProjectSort.NAME, { sort = ProjectSort.NAME },
                    label = { Text("Nama") })
            }
        }
        if (filtered.isEmpty()) item {
            NexusEmptyState(
                if (projects.isEmpty()) "Belum ada project.\nBikin di tab APK Factory."
                else "Tidak ada project yang cocok dengan \"$query\".",
                icon = Icons.Default.FolderOpen,
            )
        }
        items(filtered, key = { it.id }) { p ->
            NexusProjectCard(p, latestByProject[p.id], { nav.navigate("project/${p.id}") })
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
    val uri = LocalUriHandler.current
    val ctx = LocalContext.current
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }

    LaunchedEffect(project) { project?.let { vm.pollBuilds(it) } }

    if (project == null) {
        LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
            item { NexusEmptyState("Project tidak ditemukan.") }
        }
        return
    }

    if (showRename) {
        var newName by remember { mutableStateOf(project.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = NexusColors.Surface,
            title = { Text("Rename project", color = NexusColors.TextPrimary) },
            text = { OutlinedTextField(newName, { newName = it },
                label = { Text("Nama") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) vm.renameProject(project.id, newName.trim())
                    showRename = false
                }) { Text("Simpan", color = NexusColors.Primary) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) {
                Text("Batal", color = NexusColors.TextSecondary) } },
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            containerColor = NexusColors.Surface,
            title = { Text("Hapus project?", color = NexusColors.TextPrimary) },
            text = { Text("'${project.name}' akan dihapus dari NEXUS. Repo GitHub TIDAK dihapus.",
                color = NexusColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { vm.deleteProject(project.id); showDelete = false; nav.popBackStack() }) {
                    Text("Hapus", color = NexusColors.Error)
                }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) {
                Text("Batal", color = NexusColors.TextSecondary) } },
        )
    }
    if (showFiles) {
        RepoBrowserDialog(project, vm) { showFiles = false }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back",
                        tint = NexusColors.TextPrimary)
                }
                Column(Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.titleLarge,
                        color = NexusColors.TextPrimary)
                    Text("${project.packageName} · ${project.language}/${project.ui} · minSdk ${project.minSdk}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
            }
            if (project.repoUrl.isNotBlank()) {
                Text(project.repoUrl, style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.Primary,
                    modifier = Modifier.clickable { uri.openUri(project.repoUrl) })
            }
        }

        item {
            NexusCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexusPrimaryButton(
                        if (busy == "trigger-build") "Triggering…" else "Trigger build",
                        { vm.triggerBuild(project) {} },
                        Modifier.weight(1f),
                        enabled = project.repoFullName.isNotBlank() && busy != "trigger-build",
                        icon = Icons.Default.PlayArrow,
                    )
                    NexusSecondaryButton("Rename", { showRename = true }, Modifier.weight(1f))
                    NexusSecondaryButton("Files", { showFiles = true }, Modifier.weight(1f),
                        enabled = project.repoFullName.isNotBlank())
                    NexusSecondaryButton("Delete", { showDelete = true }, Modifier.weight(1f))
                }
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(notice, color = NexusColors.Primary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item { NexusSectionHeader("Build History") }
        if (builds.isEmpty()) item {
            NexusEmptyState("Belum ada build.", icon = Icons.Default.Build)
        }
        items(builds, key = { it.id }) { b ->
            val apkFile = vm.apkFile(b)
            NexusBuildCard(
                build = b,
                projectName = project.name,
                onLogs = {
                    vm.fetchLogs(b, project) { logs ->
                        LogStore.set(b.id, logs)
                        nav.navigate("console")
                    }
                },
                onDownload = {
                    if (apkFile != null) {
                        vm.apkContentUri(b)?.let { launchApkInstall(ctx, it) }
                    } else {
                        vm.downloadApk(b, project) {}
                    }
                },
                onGitHub = {
                    if (b.htmlUrl.isNotBlank()) uri.openUri(b.htmlUrl)
                },
                downloading = busy == "download-apk",
                apkReady = apkFile != null,
            )
        }
    }
}

/** Simple read-only browser for the project's GitHub repo (Contents API). */
@Composable
internal fun RepoBrowserDialog(project: NexusProject, vm: NexusViewModel, onClose: () -> Unit) {
    var path by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<Triple<String, Boolean, String>>?>(null) }
    var fileView by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(path) {
        files = null
        vm.listRepoFiles(project, path) { files = it }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = NexusColors.Surface,
        title = {
            Text(if (fileView != null) fileView!!.first else "Files — ${project.repoFullName}",
                color = NexusColors.TextPrimary)
        },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (fileView != null) {
                    Text(fileView!!.second, style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextPrimary)
                    TextButton(onClick = { fileView = null }) {
                        Text("‹ Kembali ke daftar", color = NexusColors.Primary) }
                } else {
                    if (path.isNotBlank()) {
                        TextButton(onClick = {
                            path = path.substringBeforeLast('/', "")
                        }) { Text("‹ .. ($path)", color = NexusColors.Primary) }
                    }
                    when {
                        files == null -> Text("Loading…", color = NexusColors.TextSecondary)
                        files!!.isEmpty() -> Text("(kosong / error — cek notice)",
                            color = NexusColors.TextSecondary)
                        else -> files!!.forEach { (name, isDir, itemPath) ->
                            TextButton(onClick = {
                                if (isDir) path = itemPath
                                else vm.readRepoFile(project, itemPath) { content ->
                                    fileView = itemPath to content
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text((if (isDir) "[dir]  " else "      ") + name,
                                    color = if (isDir) NexusColors.Primary
                                            else NexusColors.TextPrimary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) {
            Text("Tutup", color = NexusColors.Primary) } }
    )
}
