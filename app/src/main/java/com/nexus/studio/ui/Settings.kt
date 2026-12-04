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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexus.studio.NexusViewModel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: NexusViewModel) {
    val scope = rememberCoroutineScope()
    val token by vm.settings.githubToken.collectAsState()
    var tokenInput by remember { mutableStateOf(token) }
    val notice by vm.notice.collectAsState()
    val busy by vm.busy.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary)

        NexusCard {
            Text("GitHub", style = MaterialTheme.typography.titleSmall)
            Text("Personal Access Token dengan scope: repo, workflow. " +
                "Disimpan di EncryptedSharedPreferences — tidak pernah di-commit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                label = { Text("GitHub PAT") },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    vm.settings.setGithubToken(tokenInput)
                }) { Text("Simpan") }
                Button(onClick = { vm.testGithub() },
                    enabled = tokenInput.isNotBlank() && busy != "github") {
                    Text(if (busy == "github") "Testing..." else "Test koneksi")
                }
            }
            if (notice.isNotBlank()) Text(notice,
                color = MaterialTheme.colorScheme.tertiary)
        }

        NexusCard {
            Text("Tentang", style = MaterialTheme.typography.titleSmall)
            Text("NEXUS AI Studio v${com.nexus.studio.BuildConfig.VERSION_NAME} — AI Agent Hub + Automated APK Factory. " +
                "Build APK lewat GitHub Actions di repo hasil generate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
