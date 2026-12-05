package com.nexus.studio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.data.AgentProfile
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.BuildRecord
import com.nexus.studio.data.NexusProject

val NexusShape = RoundedCornerShape(16.dp)
val NexusShapeSmall = RoundedCornerShape(10.dp)

// ================= LIVE CLOCK =================

/** Ticks every [intervalMs] so elapsed timers recompose in real time. */
@Composable
fun rememberNow(intervalMs: Long = 1000L): Long {
    val now = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis())
    }
    androidx.compose.runtime.LaunchedEffect(intervalMs) {
        while (true) {
            kotlinx.coroutines.delay(intervalMs)
            now.longValue = System.currentTimeMillis()
        }
    }
    return now.longValue
}

/** "42s" / "3m 12s" / "1j 05m" elapsed formatting. */
fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${(s % 60)}s".let { if (s % 60 == 0L) "${s / 60}m" else it }
        else -> "${s / 3600}j ${String.format("%02d", (s % 3600) / 60)}m"
    }
}

// ================= SURFACES =================

@Composable
fun NexusCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = NexusShape,
        colors = CardDefaults.cardColors(containerColor = NexusColors.Surface),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            accent?.copy(alpha = 0.35f) ?: NexusColors.Border.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
fun NexusStatCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    NexusCard(modifier = modifier, accent = accent.copy(alpha = 0.4f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp)) }
                Spacer(Modifier.width(8.dp))
            }
            Column {
                Text(title.uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary)
                Text(value, style = MaterialTheme.typography.titleLarge,
                    color = accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ================= STATUS =================

/** Maps any internal status string to (label, color). */
fun nexusStatus(status: String): Pair<String, Color> = when (status) {
    "working", "in_progress", "running" -> "RUNNING" to NexusColors.Warning
    "queued" -> "QUEUED" to NexusColors.Secondary
    "done", "success", "completed" -> "OK" to NexusColors.Success
    "failed", "failure" -> "FAIL" to NexusColors.Error
    "cancelled" -> "CANCELLED" to NexusColors.TextSecondary
    "connected" -> "ONLINE" to NexusColors.Success
    "idle" -> "IDLE" to NexusColors.Primary
    "pending", "assigned" -> status.uppercase() to NexusColors.TextSecondary
    "waiting" -> "WAITING" to NexusColors.Warning
    "reviewing", "review" -> "REVIEW" to NexusColors.Secondary
    "planning" -> "PLANNING" to NexusColors.Secondary
    "paused" -> "PAUSED" to NexusColors.Warning
    else -> status.uppercase() to NexusColors.TextSecondary
}

@Composable
fun NexusStatusIndicator(status: String, modifier: Modifier = Modifier) {
    val (label, color) = nexusStatus(status)
    val animated by animateColorAsState(color, label = "statusColor")
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(animated.copy(alpha = 0.12f))
            .border(1.dp, animated.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(animated))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = animated)
    }
}

/** Backwards-compatible alias. */
@Composable
fun StatusChip(status: String, modifier: Modifier = Modifier) =
    NexusStatusIndicator(status, modifier)

@Composable
fun NexusProgressBar(
    progress: Int,
    modifier: Modifier = Modifier,
    color: Color = NexusColors.Primary,
    indeterminate: Boolean = false,
) {
    val shape = RoundedCornerShape(2.dp)
    if (indeterminate) {
        LinearProgressIndicator(
            modifier = modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(shape),
            color = color,
            trackColor = NexusColors.Border.copy(alpha = 0.5f),
        )
    } else {
        LinearProgressIndicator(
            progress = { (progress.coerceIn(0, 100)) / 100f },
            modifier = modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(shape),
            color = color,
            trackColor = NexusColors.Border.copy(alpha = 0.5f),
        )
    }
}

// ================= TEXT / HEADERS =================

@Composable
fun NexusSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(14.dp)
            .clip(RoundedCornerShape(2.dp)).background(NexusColors.Primary))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = NexusColors.TextPrimary, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun NexusEmptyState(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Default.Info,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape)
                .background(NexusColors.Elevated)
                .border(1.dp, NexusColors.Border, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = NexusColors.TextSecondary, modifier = Modifier.size(24.dp)) }
        Text(text, color = NexusColors.TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Backwards-compatible alias. */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) =
    NexusEmptyState(text, modifier)

// ================= BUTTONS =================

@Composable
fun NexusPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = NexusShapeSmall,
        colors = ButtonDefaults.buttonColors(
            containerColor = NexusColors.Primary,
            contentColor = Color(0xFF04222A),
            disabledContainerColor = NexusColors.Elevated,
            disabledContentColor = NexusColors.TextSecondary,
        ),
    ) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun NexusSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = NexusShapeSmall,
        border = androidx.compose.foundation.BorderStroke(1.dp, NexusColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = NexusColors.Primary,
        ),
    ) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, fontWeight = FontWeight.Medium)
    }
}

// ================= DOMAIN CARDS =================

@Composable
fun NexusAgentCard(
    agent: AgentProfile,
    currentTask: AgentTask?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = nexusStatus(agent.status).second
    val now = rememberNow()
    NexusCard(
        modifier = modifier.clickable(onClick = onClick),
        accent = if (agent.status == "working") NexusColors.Warning else statusColor,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // avatar
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(NexusColors.Secondary.copy(alpha = 0.15f))
                    .border(1.dp, NexusColors.Secondary.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(agent.name.take(1).uppercase(),
                    color = NexusColors.Secondary,
                    fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(agent.name, style = MaterialTheme.typography.titleMedium,
                        color = NexusColors.TextPrimary, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    NexusStatusIndicator(agent.status)
                }
                Text(
                    "${agent.role.ifBlank { "agent" }} · ${providerOf(agent.baseUrl)} · ${modelLabel(agent.model)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary, maxLines = 1,
                )
                if (currentTask != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(currentTask.title, style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.Warning, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    NexusProgressBar(currentTask.progress.coerceIn(0, 100),
                        color = NexusColors.Warning,
                        indeterminate = currentTask.status == "running")
                    Text("${formatElapsed(now - currentTask.startedAt)} elapsed" +
                        if (currentTask.status != "running" && currentTask.progress in 1..99)
                            " · ${currentTask.progress}%" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                }
            }
        }
    }
}

private fun providerOf(baseUrl: String): String {
    val host = runCatching {
        java.net.URI(baseUrl.trim()).host ?: baseUrl.trim()
    }.getOrDefault(baseUrl.trim())
    return when {
        host.contains("openai", true) -> "OpenAI"
        host.contains("anthropic", true) -> "Anthropic"
        host.contains("google", true) || host.contains("gemini", true) -> "Google"
        host.contains("groq", true) -> "Groq"
        host.contains("openrouter", true) -> "OpenRouter"
        host.contains("localhost") || host.contains("127.0.0.1") -> "Local"
        else -> host
    }
}

@Composable
fun NexusProjectCard(
    project: NexusProject,
    latestBuild: BuildRecord?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buildStatus = latestBuild?.let {
        if (it.status == "completed") it.conclusion.ifBlank { "completed" } else it.status
    }
    NexusCard(modifier = modifier.clickable(onClick = onClick),
        accent = buildStatus?.let { nexusStatus(it).second }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                    .background(NexusColors.Primary.copy(alpha = 0.12f))
                    .border(1.dp, NexusColors.Primary.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(project.name.take(1).uppercase(), color = NexusColors.Primary,
                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleMedium,
                    color = NexusColors.TextPrimary, maxLines = 1)
                Text(project.packageName, style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary, maxLines = 1)
                Text(
                    "${project.language} · ${project.ui} · minSdk ${project.minSdk}" +
                        (project.repoFullName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary, maxLines = 1,
                )
            }
            if (buildStatus != null) NexusStatusIndicator(buildStatus)
        }
    }
}

@Composable
fun NexusBuildCard(
    build: BuildRecord,
    projectName: String,
    onLogs: () -> Unit,
    onDownload: () -> Unit,
    onGitHub: (() -> Unit)?,
    downloading: Boolean = false,
    apkReady: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (statusLabel, statusColor) = nexusStatus(
        if (build.status == "completed") build.conclusion.ifBlank { "completed" } else build.status
    )
    NexusCard(modifier = modifier, accent = statusColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(statusColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        build.status == "completed" && build.conclusion == "success" -> Icons.Default.CheckCircle
                        build.status == "completed" && build.conclusion == "failure" -> Icons.Default.Error
                        build.status == "completed" -> Icons.Default.HourglassEmpty
                        else -> Icons.Default.PlayCircle
                    },
                    null, tint = statusColor, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Run #${build.runNumber} · $projectName",
                    style = MaterialTheme.typography.titleMedium,
                    color = NexusColors.TextPrimary, maxLines = 1)
                Text(buildStatusLine(build),
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary, maxLines = 1)
            }
            NexusStatusIndicator(
                if (build.status == "completed") build.conclusion.ifBlank { "completed" } else build.status
            )
        }

        if (build.apkFileName.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("APK: ${build.apkFileName}", style = MaterialTheme.typography.labelSmall,
                color = NexusColors.Success)
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexusSecondaryButton("Logs", onLogs, Modifier.weight(1f))
            if (apkReady || build.apkFileName.isNotBlank()) {
                NexusPrimaryButton("Install", onDownload, Modifier.weight(1f))
            } else if (build.status == "completed" && build.conclusion == "success") {
                NexusPrimaryButton(
                    if (downloading) "Downloading…" else "APK",
                    onDownload, Modifier.weight(1f), enabled = !downloading)
            }
            if (onGitHub != null) {
                NexusSecondaryButton("GitHub", onGitHub, Modifier.weight(1f))
            }
        }
    }
}

private fun buildStatusLine(b: BuildRecord): String {

    val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("id", "ID"))
    val base = fmt.format(java.util.Date(b.createdAt))
    val dur = if (b.updatedAt > b.createdAt && b.status == "completed") {
        val secs = (b.updatedAt - b.createdAt) / 1000
        " · ${secs / 60}m ${secs % 60}s"
    } else ""
    return "$base$dur · ${b.status}" +
        if (b.conclusion.isNotBlank()) "/${b.conclusion}" else ""
}

/** Fire an install intent for a downloaded APK via FileProvider URI. */
internal fun launchApkInstall(context: android.content.Context, uri: android.net.Uri) {
    // Android 12+: the installer silently finishes unless the caller may
    // request package installs — send the user to the per-app toggle first.
    if (!context.packageManager.canRequestPackageInstalls()) {
        runCatching {
            context.startActivity(android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}")))
        }
        return
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        clipData = android.content.ClipData.newUri(context.contentResolver, "apk", uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent.setPackage("com.google.android.packageinstaller")) }
        .onFailure { runCatching { context.startActivity(intent) } }
}
