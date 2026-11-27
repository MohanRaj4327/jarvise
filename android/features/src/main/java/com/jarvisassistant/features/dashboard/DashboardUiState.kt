package com.jarvisassistant.features.dashboard

data class DashboardUiState(
    val assistantName: String = "J.A.R.V.I.S.",
    val statusLabel: String = "Systems Nominal",
    val pcConnected: Boolean = false,
    val wakeWordActive: Boolean = false,
    val studyModeActive: Boolean = false,
)
