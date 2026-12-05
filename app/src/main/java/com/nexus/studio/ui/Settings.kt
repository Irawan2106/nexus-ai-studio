package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.BuildConfig
import com.nexus.studio.NexusViewModel

@Composable
fun SettingsScreen(vm: NexusViewModel, nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val token by vm.settings.githubToken.collectAsState()
    var tokenInput by remember { mutableStateOf(token) }
    val notice by vm.notice.collectAsState()
    val busy by vm.busy.collectAsState()
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    val projects by vm.db.projects().projects().collectAsState(initial = emptyList())

    val apkDir = remember {
        java.io.File(ctx.getExternalFilesDir(null), "apks")
    }
    val apkCount = remember(apkDir) {
        apkDir.listFiles { f -> f.extension == "apk" }?.size ?: 0
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            NexusSectionHeader("Settings")
            Text("Konfigurasi NEXUS AI Studio.",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
        }

        // ---- APPEARANCE ----
        item {
            SettingsSection("Appearance", Icons.Default.Palette) {
                SettingRow("Theme", "NEXUS Dark — command center")
                SettingRow("Accent", "Cyan #22D3EE / Violet #A78BFA")
            }
        }

        // ---- AI PROVIDERS ----
        item {
            SettingsSection("AI Providers", Icons.Default.Code) {
                SettingRow("Agents terdaftar", "${agents.size} (${agents.count { it.enabled }} aktif)")
                agents.take(3).forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text("• ${a.name}", color = NexusColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            modifier = Modifier.weight(1f))
                        NexusStatusIndicator(a.status)
                    }
                }
                SettingsLink("Kelola agents & API keys") { nav.navigate("agents") }
            }
        }

        // ---- API CONFIGURATION / GITHUB ----
        item {
            SettingsSection("GitHub Integration", Icons.Default.Settings) {
                Text("Personal Access Token dengan scope: repo, workflow. " +
                    "Disimpan di EncryptedSharedPreferences — tidak pernah di-commit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub PAT") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexusPrimaryButton("Simpan",
                        { vm.settings.setGithubToken(tokenInput) },
                        Modifier.weight(1f),
                        enabled = tokenInput.isNotBlank())
                    NexusSecondaryButton(
                        if (busy == "github") "Testing…" else "Test koneksi",
                        { vm.testGithub() },
                        Modifier.weight(1f),
                        enabled = tokenInput.isNotBlank() && busy != "github")
                }
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(notice, color = NexusColors.Primary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // ---- BUILD CONFIGURATION ----
        item {
            SettingsSection("Build Configuration", Icons.Default.Code) {
                SettingRow("Engine", "GitHub Actions (workflow_dispatch)")
                SettingRow("Artifact", "app-apk / nexus-apk")
                SettingRow("Projects", "${projects.size} project terdaftar")
                SettingsLink("Buka APK Factory") { nav.navigate("factory") }
            }
        }

        // ---- STORAGE ----
        item {
            SettingsSection("Storage", Icons.Default.Storage) {
                SettingRow("APK cache", "$apkCount file · ${apkDir.absolutePath}")
                SettingRow("Database", "nexus.db (Room, lokal)")
                SettingRow("Secrets", "EncryptedSharedPreferences")
            }
        }

        // ---- ABOUT ----
        item {
            SettingsSection("About NEXUS", Icons.Default.Info) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(NexusColors.Primary.copy(alpha = 0.15f))
                            .border(1.dp, NexusColors.Primary.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("N", color = NexusColors.Primary,
                            fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text("NEXUS AI Studio", style = MaterialTheme.typography.titleMedium,
                            color = NexusColors.TextPrimary, fontWeight = FontWeight.Bold)
                        Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelSmall,
                            color = NexusColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "AI Agent Hub + Automated APK Factory. " +
                        "Multi-agent task orchestration, auto-commit ke GitHub repo, " +
                        "dan build APK via GitHub Actions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                SettingRow("Creator", "Harli Ade Irawan")
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { uriHandler.openUri("https://github.com/Irawan2106") }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Code, null, tint = NexusColors.Primary,
                        modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("github.com/Irawan2106", color = NexusColors.Primary,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                            content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    NexusCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = NexusColors.Primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = NexusColors.TextPrimary)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = NexusColors.TextSecondary,
            style = MaterialTheme.typography.bodyMedium)
        Text(value, color = NexusColors.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun SettingsLink(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(top = 4.dp)) {
        Text(label, color = NexusColors.Primary,
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.size(2.dp))
        Icon(Icons.Default.ChevronRight, null, tint = NexusColors.Primary,
            modifier = Modifier.size(16.dp))
    }
}
