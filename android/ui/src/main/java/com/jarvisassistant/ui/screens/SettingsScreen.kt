package com.jarvisassistant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.ui.components.HudCard
import com.jarvisassistant.ui.components.StatusChip
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisTextMuted

@Composable
fun SettingsScreen(
    state: JarvisUiState,
    onToggleWakeWord: (Boolean) -> Unit,
    onSelectTtsBackend: (TtsBackend) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HudCard {
            Text(
                text = "VOICE & WAKE WORD",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Vosk Wake Word ('${state.wakeWordPhrase}')", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Offline wake detection via foreground service",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisTextMuted,
                    )
                }
                Switch(
                    checked = state.wakeWordEnabled,
                    onCheckedChange = onToggleWakeWord,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text("TTS Output Engine", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TtsBackend.entries.forEach { backend ->
                    val label = when (backend) {
                        TtsBackend.GEMINI_ONLINE -> "Gemini"
                        TtsBackend.PIPER_OFFLINE -> "Piper"
                        TtsBackend.ANDROID_TTS -> "Android"
                    }
                    FilterChip(
                        selected = state.selectedTtsBackend == backend,
                        onClick = { onSelectTtsBackend(backend) },
                        label = { Text(label) },
                    )
                }
            }
        }

        HudCard {
            Text(
                text = "PERMISSIONS & SECURITY",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(10.dp))
            state.permissions.forEach { perm ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(perm.name, style = MaterialTheme.typography.titleMedium)
                        Text(perm.purpose, style = MaterialTheme.typography.bodyMedium, color = JarvisTextMuted)
                    }
                    StatusChip(
                        label = if (perm.granted) "GRANTED" else "REQUIRED",
                        active = perm.granted,
                    )
                }
            }
        }
    }
}
