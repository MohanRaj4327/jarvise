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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.ConnectionTransport
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.ui.components.HudCard
import com.jarvisassistant.ui.components.StatusChip
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisTextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(
    state: JarvisUiState,
    onEndpointChange: (String) -> Unit,
    onPinnedCertChange: (String) -> Unit,
    onSelectTransport: (ConnectionTransport, Boolean) -> Unit,
    onStartPairing: () -> Unit,
    onPinChange: (String) -> Unit,
    onCompletePairing: () -> Unit,
    onCheckConnection: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onDisconnectPc: () -> Unit,
    onDispatchCommand: (String) -> Unit,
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
                text = "PHONE-TO-PC CONNECTION",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(
                    label = if (state.pcPaired) "PAIRED: ${state.pcDeviceName}" else "NOT PAIRED",
                    active = state.pcPaired,
                )
                StatusChip(
                    label = if (state.wsConnected) "WS LIVE" else "WS OFFLINE",
                    active = state.wsConnected,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = state.pcEndpointUrl,
                onValueChange = onEndpointChange,
                label = { Text("Windows Companion URL (http://127.0.0.1:8765 or https://<ip>:8765)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = state.pinnedCertSha256,
                onValueChange = onPinnedCertChange,
                label = { Text("LAN TLS SHA-256 Pin (optional for Wi-Fi HTTPS)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { onSelectTransport(ConnectionTransport.USB_ADB, state.pcPaired) }) {
                    Text("USB / ADB")
                }
                FilledTonalButton(onClick = { onSelectTransport(ConnectionTransport.LAN_WIFI, state.pcPaired) }) {
                    Text("Wi-Fi LAN")
                }
                FilledTonalButton(onClick = onRunDiagnostics) {
                    Text("Diagnostics")
                }
                if (!state.pcPaired) {
                    FilledTonalButton(onClick = onStartPairing) {
                        Text("Start Pairing")
                    }
                } else {
                    FilledTonalButton(onClick = onCheckConnection) {
                        Text("Check Health")
                    }
                    OutlinedButton(onClick = onDisconnectPc) {
                        Text("Unpair")
                    }
                }
            }
            if (state.pairingId != null && !state.pcPaired) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.pairingPinInput,
                    onValueChange = onPinChange,
                    label = { Text("6-digit PIN from PC Console") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onCompletePairing) {
                    Text("Verify PIN & Pair")
                }
            }
            state.diagnosticsReport?.let { diag ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Diagnostics: $diag",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisCyan,
                )
            }
            state.pairingStatusMessage?.let { msg ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisCyan,
                )
            }
            state.pcTelemetrySummary?.let { telemetry ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = telemetry,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisTextMuted,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Uses HMAC-SHA256 + nonce/timestamp replay protection over /api/v1.",
                style = MaterialTheme.typography.bodyMedium,
                color = JarvisTextMuted,
            )
        }

        HudCard {
            Text(
                text = "ANDROID DEVICE CONTROLS",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, turn on my phone flashlight.") }) {
                    Text("Flashlight")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, check phone battery.") }) {
                    Text("Battery Info")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, capture phone screenshot.") }) {
                    Text("Screenshot")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, show phone app usage.") }) {
                    Text("App Usage")
                }
            }
        }

        HudCard {
            Text(
                text = "WINDOWS 11 PC CONTROLS",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, open Chrome on my PC.") }) {
                    Text("Open Chrome")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, get PC system info.") }) {
                    Text("System Info")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, set PC volume to 50.") }) {
                    Text("Volume 50%")
                }
                FilledTonalButton(onClick = { onDispatchCommand("Jarvis, lock my computer.") }) {
                    Text("Lock PC")
                }
            }
        }
    }
}
