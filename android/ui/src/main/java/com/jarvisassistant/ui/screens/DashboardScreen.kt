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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.AssistantMode
import com.jarvisassistant.features.dashboard.ConnectionTransport
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.ui.components.AudioWaveBars
import com.jarvisassistant.ui.components.HudCard
import com.jarvisassistant.ui.components.JarvisReactorOrb
import com.jarvisassistant.ui.components.StatusChip
import com.jarvisassistant.ui.theme.JarvisAmber
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisNominal
import com.jarvisassistant.ui.theme.JarvisTextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: JarvisUiState,
    onToggleVoice: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onToggleStudyMode: (Boolean) -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HudCard {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = state.statusHeadline.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisCyan,
                )
                Spacer(modifier = Modifier.height(12.dp))
                JarvisReactorOrb(
                    mode = state.assistantMode,
                    onClick = onToggleVoice,
                )
                Spacer(modifier = Modifier.height(10.dp))
                AudioWaveBars(active = state.assistantMode == AssistantMode.LISTENING)
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusChip(
                        label = if (state.pcPaired) "PC LINKED" else "PC OFFLINE",
                        active = state.pcPaired,
                    )
                    StatusChip(
                        label = if (state.wakeWordEnabled) "WAKE: JARVIS" else "WAKE OFF",
                        active = state.wakeWordEnabled,
                        activeColor = JarvisCyan,
                    )
                    StatusChip(
                        label = if (state.studyModeActive) "STUDY ON" else "STUDY OFF",
                        active = state.studyModeActive,
                        activeColor = JarvisAmber,
                    )
                }
            }
        }

        HudCard {
            Text(
                text = "COMMAND CONSOLE",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = state.draftInput,
                onValueChange = onDraftChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Ask Jarvis to act on Phone or PC...") },
                singleLine = true,
                trailingIcon = {
                    Row {
                        IconButton(onClick = onToggleVoice) {
                            Icon(Icons.Default.Mic, contentDescription = "Voice Input", tint = JarvisCyan)
                        }
                        IconButton(onClick = { onSubmitCommand(state.draftInput) }) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Command", tint = JarvisNominal)
                        }
                    }
                },
            )
        }

        HudCard {
            Text(
                text = "QUICK ACTIONS",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionButton(
                    icon = Icons.Default.FlashlightOn,
                    label = "Flashlight",
                    onClick = { onSubmitCommand("Jarvis, turn on my phone flashlight.") },
                )
                QuickActionButton(
                    icon = Icons.Default.Computer,
                    label = "Open Chrome PC",
                    onClick = { onSubmitCommand("Jarvis, open Chrome on my PC.") },
                )
                QuickActionButton(
                    icon = Icons.Default.Lock,
                    label = "Lock PC",
                    onClick = { onSubmitCommand("Jarvis, lock my computer.") },
                )
                QuickActionButton(
                    icon = Icons.Default.School,
                    label = if (state.studyModeActive) "End Study" else "Study Mode",
                    onClick = { onToggleStudyMode(!state.studyModeActive) },
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when (state.connectionTransport) {
                    ConnectionTransport.DISCONNECTED -> "PC Bridge: Disconnected — tap Devices to pair."
                    ConnectionTransport.USB_ADB -> "PC Bridge: USB ADB Tunnel (127.0.0.1:8765)"
                    ConnectionTransport.LAN_WIFI -> "PC Bridge: Authenticated Wi-Fi (${state.pcEndpointUrl})"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = JarvisTextMuted,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FilledTonalButton(onClick = onOpenDevices) {
                Text("Manage Phone-to-PC Connection")
            }
        }
    }
}

@Composable
private fun QuickActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick) {
        Icon(icon, contentDescription = null)
        Spacer(modifier = Modifier.padding(horizontal = 4.dp))
        Text(label)
    }
}
