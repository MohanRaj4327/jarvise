package com.jarvisassistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.ChatEntry
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.ui.theme.JarvisBlue
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisNominal
import com.jarvisassistant.ui.theme.JarvisSurfaceElevated
import com.jarvisassistant.ui.theme.JarvisTextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(
    state: JarvisUiState,
    onDraftChange: (String) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onToggleVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggestions = listOf(
        "Jarvis, open Chrome on my PC.",
        "Jarvis, call my father.",
        "Jarvis, open YouTube and search for Hukum by Anirudh.",
        "Jarvis, activate study mode.",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            suggestions.forEach { prompt ->
                AssistChip(
                    onClick = { onSubmitCommand(prompt) },
                    label = { Text(prompt, maxLines = 1) },
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.chatEntries, key = { it.id }) { entry ->
                ChatBubble(entry = entry)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = state.draftInput,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Speak or type a multi-step command...") },
            trailingIcon = {
                Row {
                    IconButton(onClick = onToggleVoice) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice", tint = JarvisCyan)
                    }
                    IconButton(onClick = { onSubmitCommand(state.draftInput) }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = JarvisNominal)
                    }
                }
            },
        )
    }
}

@Composable
private fun ChatBubble(entry: ChatEntry) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (entry.isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (entry.isUser) JarvisBlue.copy(alpha = 0.28f) else JarvisSurfaceElevated,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (entry.isUser) "YOU" else "J.A.R.V.I.S.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.isUser) JarvisNominal else JarvisCyan,
                    )
                    entry.statusBadge?.let { badge ->
                        Text(
                            text = "[$badge]",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisTextMuted,
                        )
                    }
                }
                Text(text = entry.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
