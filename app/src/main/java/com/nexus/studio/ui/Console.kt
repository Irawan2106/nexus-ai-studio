package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.studio.NexusViewModel
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentProfile

/** Developer console: build logs (from LogStore) + agent message history viewer. */
@Composable
fun ConsoleScreen(vm: NexusViewModel) {
    val clipboard = LocalClipboardManager.current
    var tab by remember { mutableStateOf("build") }
    var errorsOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }

    val buildText = LogStore.text
    val filteredLines = remember(buildText, errorsOnly, query) {
        buildText.lines().filter { line ->
            (!errorsOnly || line.contains("error", true) || line.contains("FAILED", true) ||
                line.contains("Exception", true) || line.contains("failed", true)) &&
            (query.isBlank() || line.contains(query, true))
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(filteredLines.size, autoScroll) {
        if (autoScroll && filteredLines.isNotEmpty()) {
            listState.animateScrollToItem(filteredLines.size - 1)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        NexusSectionHeader("Console")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(tab == "build", { tab = "build" }, label = { Text("Build logs") })
            FilterChip(tab == "agents", { tab = "agents" }, label = { Text("Agent history") })
        }
        Spacer(Modifier.height(10.dp))

        if (tab == "build") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilterChip(errorsOnly, { errorsOnly = !errorsOnly },
                    label = { Text("Errors") })
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search logs…", color = NexusColors.TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, null,
                    tint = NexusColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(8.dp))

            // terminal window
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexusColors.TerminalBg)
                    .border(1.dp, NexusColors.Border, RoundedCornerShape(14.dp)),
            ) {
                // terminal title bar
                Row(
                    Modifier.fillMaxWidth()
                        .background(NexusColors.SurfaceSecondary)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(NexusColors.Error))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(NexusColors.Warning))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(NexusColors.Success))
                    Spacer(Modifier.width(10.dp))
                    Text("nexus@build:~", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary,
                        fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.weight(1f))
                    Text("${filteredLines.size} lines", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(filteredLines.joinToString("\n")))
                    }) {
                        Icon(Icons.Default.ContentCopy, "Copy",
                            tint = NexusColors.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("auto", style = MaterialTheme.typography.labelSmall,
                            color = NexusColors.TextSecondary)
                        Switch(
                            checked = autoScroll,
                            onCheckedChange = { autoScroll = it },
                            modifier = Modifier.height(24.dp),
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = NexusColors.Primary,
                                uncheckedTrackColor = NexusColors.Elevated,
                            ),
                        )
                    }
                }

                if (filteredLines.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        Text(
                            if (buildText.isBlank()) "(kosong — buka Logs dari project detail)"
                            else "(tidak ada baris yang cocok)",
                            color = NexusColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        items(filteredLines.size) { i ->
                            LogLine(i + 1, filteredLines[i])
                        }
                    }
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) { AgentHistoryTab(vm) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun LogLine(num: Int, line: String) {
    val lower = line.lowercase()
    val color = when {
        "error" in lower || "failed" in lower || "exception" in lower ||
            "fatal" in lower || "✗" in line -> NexusColors.Error
        "warn" in lower || "warning" in lower -> NexusColors.Warning
        "success" in lower || "passed" in lower || "✓" in line -> NexusColors.Success
        line.trimStart().startsWith("#") || "info" in lower -> NexusColors.Primary
        else -> NexusColors.TextSecondary
    }
    Row {
        Text("${"%4d".format(num)} ", color = NexusColors.Border,
            fontFamily = FontFamily.Monospace, fontSize = 10.sp,
            modifier = Modifier.width(34.dp))
        Text(line, color = color, fontFamily = FontFamily.Monospace,
            fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun AgentHistoryTab(vm: NexusViewModel) {
    val agents by vm.db.agents().agents().collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf<Long?>(null) }
    val msgs by (selected?.let { vm.db.agents().messages(it) }
        ?: kotlinx.coroutines.flow.flowOf(emptyList<AgentMessage>())).collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            agents.forEach { a ->
                FilterChip(selected == a.id, { selected = a.id },
                    label = { Text(a.name, maxLines = 1) })
            }
            if (agents.isEmpty()) Text("Belum ada agent.",
                color = NexusColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxSize().weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(NexusColors.TerminalBg)
                .border(1.dp, NexusColors.Border, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selected == null) {
                Text("Pilih agent untuk melihat history.",
                    color = NexusColors.TextSecondary,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            } else if (msgs.isEmpty()) {
                Text("(belum ada pesan)", color = NexusColors.TextSecondary,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            } else {
                msgs.takeLast(100).forEach { m ->
                    val isUser = m.role == "user"
                    Column {
                        Text(
                            "[${m.role.uppercase()}]",
                            color = if (isUser) NexusColors.Primary else NexusColors.Secondary,
                            fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(m.content, color = NexusColors.TextSecondary,
                            fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                            lineHeight = 15.sp)
                    }
                }
            }
        }
    }
}
