package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.NexusProject

@Composable
fun FactoryScreen(vm: NexusViewModel, nav: NavHostController) {
    val busy by vm.busy.collectAsState()
    val notice by vm.notice.collectAsState()

    var appName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("com.nexus.app") }
    var language by remember { mutableStateOf("kotlin") }
    var ui by remember { mutableStateOf("compose") }
    var minSdk by remember { mutableStateOf("26") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("APK Factory", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary)
        Text("Generate project Android + GitHub repo + GitHub Actions build. Butuh GitHub token di Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (notice.isNotBlank()) {
            NexusCard { Text(notice, color = MaterialTheme.colorScheme.tertiary) }
        }

        NexusCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Project baru", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(appName, { appName = it }, label = { Text("Nama app") }, singleLine = true)
                OutlinedTextField(packageName, { packageName = it },
                    label = { Text("Package ID") }, singleLine = true)
                OutlinedTextField(minSdk, { minSdk = it.filter(Char::isDigit) },
                    label = { Text("Min SDK") }, singleLine = true)

                Text("Bahasa", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(language == "kotlin", { language = "kotlin" }, label = { Text("Kotlin") })
                    FilterChip(language == "java", { language = "java" }, label = { Text("Java") })
                }
                Text("UI", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(ui == "compose", { ui = "compose" }, label = { Text("Compose") })
                    FilterChip(ui == "xml", { ui = "xml" }, label = { Text("XML") })
                }

                Button(
                    onClick = {
                        vm.createProject(
                            name = appName.ifBlank { "Nexus App" },
                            packageName = packageName.ifBlank { "com.nexus.app" },
                            language = language, ui = ui,
                            minSdk = minSdk.toIntOrNull() ?: 26,
                        ) { p -> if (p != null) nav.navigate("project/${p.id}") }
                    },
                    enabled = appName.isNotBlank() && busy != "create-project",
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy == "create-project") "Membuat repo + upload file..." else "Buat project di GitHub") }
            }
        }
    }
}
