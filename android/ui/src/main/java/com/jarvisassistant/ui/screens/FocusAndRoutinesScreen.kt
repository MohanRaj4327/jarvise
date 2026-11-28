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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.ui.components.HudCard
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisTextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusAndRoutinesScreen(
    state: JarvisUiState,
    onToggleStudyMode: (Boolean) -> Unit,
    onToggleRoutine: (String) -> Unit,
    onTriggerCrossDeviceRoutine: (String) -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "STUDY MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisCyan,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (state.studyModeActive) "Distracting apps restricted" else "Inactive",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Switch(
                    checked = state.studyModeActive,
                    onCheckedChange = onToggleStudyMode,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Restricted apps during Study Mode:",
                style = MaterialTheme.typography.bodyMedium,
                color = JarvisTextMuted,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.restrictedApps.forEach { app ->
                    AssistChip(onClick = {}, label = { Text(app) })
                }
            }
        }

        HudCard {
            Text(
                text = "SCHEDULED AUTOMATIONS",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(10.dp))
            state.routines.forEach { routine ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(text = routine.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = routine.scheduleLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisTextMuted,
                        )
                    }
                    Switch(
                        checked = routine.enabled,
                        onCheckedChange = { onToggleRoutine(routine.id) },
                    )
                }
            }
        }

        HudCard {
            Text(
                text = "CROSS-DEVICE AUTOMATIONS",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisCyan,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Coordinated workflows across your phone and paired Windows 11 PC.",
                style = MaterialTheme.typography.bodyMedium,
                color = JarvisTextMuted,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { onTriggerCrossDeviceRoutine("deep_study_sync") }) {
                    Text("Deep Study Sync")
                }
                FilledTonalButton(onClick = { onTriggerCrossDeviceRoutine("morning_briefing_sync") }) {
                    Text("Morning Briefing")
                }
                OutlinedButton(onClick = { onTriggerCrossDeviceRoutine("lockdown_sync") }) {
                    Text("Lockdown Sync")
                }
            }
        }
    }
}
