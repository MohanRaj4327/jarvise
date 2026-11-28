package com.jarvisassistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.jarvisassistant.features.main.JarvisMainViewModel
import com.jarvisassistant.features.navigation.JarvisDestination
import com.jarvisassistant.ui.components.JarvisConfirmationDialog
import com.jarvisassistant.ui.components.StatusChip
import com.jarvisassistant.ui.screens.AssistantScreen
import com.jarvisassistant.ui.screens.DashboardScreen
import com.jarvisassistant.ui.screens.DevicesScreen
import com.jarvisassistant.ui.screens.FocusAndRoutinesScreen
import com.jarvisassistant.ui.screens.SettingsScreen
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisSurface
import com.jarvisassistant.ui.theme.JarvisVoid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisAppRoot(viewModel: JarvisMainViewModel) {
    val state by viewModel.uiState.collectAsState()
    val navController = rememberNavController()

    state.pendingConfirmation?.let { pending ->
        JarvisConfirmationDialog(
            pending = pending,
            onConfirm = { viewModel.resolveConfirmation(approved = true) },
            onDismiss = { viewModel.resolveConfirmation(approved = false) },
        )
    }

    Scaffold(
        containerColor = JarvisVoid,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = JarvisSurface),
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.assistantName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = JarvisCyan,
                        )
                        StatusChip(
                            label = if (state.pcPaired) "ONLINE" else "LOCAL",
                            active = state.pcPaired,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = JarvisSurface) {
                JarvisDestination.entries.forEach { dest ->
                    val icon = when (dest) {
                        JarvisDestination.DASHBOARD -> Icons.Default.Home
                        JarvisDestination.ASSISTANT -> Icons.Default.AutoAwesome
                        JarvisDestination.DEVICES -> Icons.Default.Devices
                        JarvisDestination.FOCUS -> Icons.Default.School
                        JarvisDestination.SETTINGS -> Icons.Default.Settings
                    }
                    NavigationBarItem(
                        selected = state.currentDestination == dest.route,
                        onClick = {
                            viewModel.navigateTo(dest)
                            navController.navigate(dest.route) {
                                popUpTo(JarvisDestination.DASHBOARD.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(icon, contentDescription = dest.label) },
                        label = { Text(dest.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = JarvisDestination.DASHBOARD.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(JarvisDestination.DASHBOARD.route) {
                DashboardScreen(
                    state = state,
                    onToggleVoice = viewModel::toggleVoiceListening,
                    onDraftChange = viewModel::updateDraftInput,
                    onSubmitCommand = { text ->
                        viewModel.submitQuery(text)
                        viewModel.navigateTo(JarvisDestination.ASSISTANT)
                        navController.navigate(JarvisDestination.ASSISTANT.route)
                    },
                    onToggleStudyMode = viewModel::toggleStudyMode,
                    onOpenDevices = {
                        viewModel.navigateTo(JarvisDestination.DEVICES)
                        navController.navigate(JarvisDestination.DEVICES.route)
                    },
                )
            }
            composable(JarvisDestination.ASSISTANT.route) {
                AssistantScreen(
                    state = state,
                    onDraftChange = viewModel::updateDraftInput,
                    onSubmitCommand = viewModel::submitQuery,
                    onToggleVoice = viewModel::toggleVoiceListening,
                )
            }
            composable(JarvisDestination.DEVICES.route) {
                DevicesScreen(
                    state = state,
                    onEndpointChange = viewModel::updatePcEndpointUrl,
                    onPinnedCertChange = viewModel::updatePinnedCertSha256,
                    onSelectTransport = viewModel::updateTransportStatus,
                    onStartPairing = viewModel::startPairing,
                    onPinChange = viewModel::updatePairingPinInput,
                    onCompletePairing = viewModel::completePairing,
                    onCheckConnection = viewModel::checkPcConnection,
                    onRunDiagnostics = viewModel::runConnectionDiagnostics,
                    onDisconnectPc = viewModel::disconnectAndForgetPc,
                    onDispatchCommand = { cmd ->
                        viewModel.submitQuery(cmd)
                        viewModel.navigateTo(JarvisDestination.ASSISTANT)
                        navController.navigate(JarvisDestination.ASSISTANT.route)
                    },
                )
            }
            composable(JarvisDestination.FOCUS.route) {
                FocusAndRoutinesScreen(
                    state = state,
                    onToggleStudyMode = viewModel::toggleStudyMode,
                    onToggleRestrictedApp = viewModel::toggleRestrictedApp,
                    onSelectStudyDuration = viewModel::selectStudyDuration,
                    onOpenAccessibilitySettings = viewModel::openAccessibilityGuardSettings,
                    onOpenUsageAccessSettings = viewModel::openUsageAccessGuardSettings,
                    onToggleRoutine = viewModel::toggleRoutine,
                    onTriggerCrossDeviceRoutine = viewModel::triggerCrossDeviceRoutine,
                )
            }
            composable(JarvisDestination.SETTINGS.route) {
                SettingsScreen(
                    state = state,
                    onToggleWakeWord = viewModel::toggleWakeWord,
                    onSelectTtsBackend = viewModel::selectTtsBackend,
                )
            }
        }
    }
}
