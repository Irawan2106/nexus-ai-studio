package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject

@Composable
fun FactoryScreen(vm: NexusViewModel, nav: NavHostController) {
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()
    val uri = LocalUriHandler.current

    var selectedId by remember { mutableLongStateOf(0L) }
    val selected = projects.firstOrNull { it.id == selectedId } ?: projects.firstOrNull()
    LaunchedEffect(projects) { if (selected == null) selectedId = 0 }

    var appName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("com.nexus.app") }
    var language by remember { mutableStateOf("kotlin") }
    var ui by remember { mutableStateOf("compose") }
    var minSdk by remember { mutableStateOf("26") }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            NexusSectionHeader("APK Factory")
            Text("Generate project Android + GitHub repo + GitHub Actions build.",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
        }

        if (notice.isNotBlank()) item {
            NexusCard(accent = NexusColors.Primary) { Text(notice, color = NexusColors.TextPrimary) }
        }

        // ---- NEW PROJECT FORM ----
        item {
            NexusCard(accent = NexusColors.Primary) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Add, null, tint = NexusColors.Primary,
                        modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Project baru", style = MaterialTheme.typography.titleMedium,
                        color = NexusColors.TextPrimary)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(appName, { appName = it },
                    label = { Text("Nama app") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(packageName, { packageName = it },
                    label = { Text("Package ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(minSdk, { minSdk = it.filter(Char::isDigit) },
                    label = { Text("Min SDK") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text("Bahasa", style = MaterialTheme.typography.labelLarge,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(language == "kotlin", { language = "kotlin" },
                        label = { Text("Kotlin") })
                    FilterChip(language == "java", { language = "java" },
                        label = { Text("Java") })
                }
                Spacer(Modifier.height(10.dp))
                Text("UI", style = MaterialTheme.typography.labelLarge,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(ui == "compose", { ui = "compose" },
                        label = { Text("Compose") })
                    FilterChip(ui == "xml", { ui = "xml" },
                        label = { Text("XML") })
                }
                Spacer(Modifier.height(14.dp))
                NexusPrimaryButton(
                    label = if (busy == "create-project") "Membuat repo + upload file…"
                            else "Buat project di GitHub",
                    onClick = {
                        vm.createProject(
                            name = appName.ifBlank { "Nexus App" },
                            packageName = packageName.ifBlank { "com.nexus.app" },
                            language = language, ui = ui,
                            minSdk = minSdk.toIntOrNull() ?: 26,
                        ) { p -> if (p != null) nav.navigate("project/${p.id}") }
                    },
                    enabled = appName.isNotBlank() && busy != "create-project",
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Default.Build,
                )
            }
        }

        // ---- PRODUCTION LINE ----
        item {
            NexusSectionHeader("Production Line") {
                Text("${projects.size} project", style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary)
            }
        }

        if (projects.isEmpty()) {
            item { NexusEmptyState("Belum ada project.\nBuat project baru di atas.",
                icon = Icons.Default.Build) }
        } else {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    projects.forEach { p ->
                        val active = selected?.id == p.id
                        FilterChip(
                            selected = active,
                            onClick = { selectedId = p.id },
                            label = { Text(p.name, maxLines = 1) },
                        )
                    }
                }
            }
            selected?.let { p ->
                item { ProductionPanel(vm, p, nav, uri, busy) }
                item { BuildHistorySection(vm, p, nav, busy) }
            }
        }
    }
}

@Composable
private fun ProductionPanel(
    vm: NexusViewModel, p: NexusProject, nav: NavHostController,
    uri: androidx.compose.ui.platform.UriHandler, busy: String,
) {
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }

    NexusCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium,
                    color = NexusColors.TextPrimary)
                Text(p.repoFullName.ifBlank { "no repo" },
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.Primary, maxLines = 1)
            }
            if (p.repoUrl.isNotBlank()) {
                TextButton(onClick = { uri.openUri(p.repoUrl) }) {
                    Text("GitHub ↗", color = NexusColors.Primary)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexusPrimaryButton(
                if (busy == "trigger-build") "Triggering…" else "Trigger build",
                { vm.triggerBuild(p) {} },
                Modifier.weight(1f),
                enabled = p.repoFullName.isNotBlank() && busy != "trigger-build",
                icon = Icons.Default.PlayArrow,
            )
            NexusSecondaryButton("Files", { showFiles = true }, Modifier.weight(1f),
                enabled = p.repoFullName.isNotBlank())
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexusSecondaryButton("Rename", { showRename = true }, Modifier.weight(1f))
            NexusSecondaryButton("Detail", { nav.navigate("project/${p.id}") }, Modifier.weight(1f))
            NexusSecondaryButton("Delete", { showDelete = true }, Modifier.weight(1f))
        }
    }

    if (showRename) {
        var newName by remember { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = NexusColors.Surface,
            title = { Text("Rename project", color = NexusColors.TextPrimary) },
            text = {
                OutlinedTextField(newName, { newName = it },
                    label = { Text("Nama") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) vm.renameProject(p.id, newName.trim())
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
            text = { Text("'${p.name}' akan dihapus dari NEXUS. Repo GitHub TIDAK dihapus.",
                color = NexusColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { vm.deleteProject(p.id); showDelete = false }) {
                    Text("Hapus", color = NexusColors.Error) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) {
                Text("Batal", color = NexusColors.TextSecondary) } },
        )
    }
    if (showFiles) {
        RepoBrowserDialog(p, vm) { showFiles = false }
    }
}

@Composable
private fun BuildHistorySection(
    vm: NexusViewModel, p: NexusProject, nav: NavHostController, busy: String,
) {
    val builds by vm.db.builds().builds(p.id).collectAsState(initial = emptyList())
    val ctx = LocalContext.current
    LaunchedEffect(p.id) { vm.pollBuilds(p) }

    NexusCard {
        NexusSectionHeader("Build History")
        Spacer(Modifier.height(10.dp))
        if (builds.isEmpty()) {
            Text("Belum ada build. Tap Trigger build untuk mulai.",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
        } else {
            builds.forEach { b ->
                val apkFile = vm.apkFile(b)
                NexusBuildCard(
                    build = b,
                    projectName = p.name,
                    onLogs = {
                        vm.fetchLogs(b, p) { logs ->
                            LogStore.set(b.id, logs)
                            nav.navigate("console")
                        }
                    },
                    onDownload = {
                        if (apkFile != null) {
                            vm.apkContentUri(b)?.let { launchApkInstall(ctx, it) }
                        } else {
                            vm.downloadApk(b, p) {}
                        }
                    },
                    onGitHub = { if (b.htmlUrl.isNotBlank())
                        runCatching { nav.context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(b.htmlUrl))) } },
                    downloading = busy == "download-apk",
                    apkReady = apkFile != null,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
    }
}
