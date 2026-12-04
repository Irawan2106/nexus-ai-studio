package com.nexus.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun NexusCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) { Column(Modifier.padding(14.dp)) { content() } }
}

@Composable
fun StatCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall,
                color = accent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun StatusChip(status: String) {
    val (label, color) = when (status) {
        "working", "in_progress", "queued" -> "RUNNING" to Color(0xFFFBBF24)
        "done", "success", "completed" -> "OK" to Color(0xFF34D399)
        "failed", "failure" -> "FAIL" to Color(0xFFF87171)
        "cancelled" -> "CANCEL" to Color(0xFF9AA7BD)
        "connected" -> "ONLINE" to Color(0xFF34D399)
        "idle" -> "IDLE" to Color(0xFF22D3EE)
        "pending", "assigned" -> status.uppercase() to Color(0xFF9AA7BD)
        "waiting" -> "WAIT" to Color(0xFFFBBF24)
        "reviewing" -> "REVIEW" to Color(0xFFA78BFA)
        else -> status.uppercase() to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
